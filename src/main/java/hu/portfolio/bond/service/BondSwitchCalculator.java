package hu.portfolio.bond.service;

import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.Security;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class BondSwitchCalculator {
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private BondSwitchCalculator() {}

    public static Result calculate(
            HeldPosition source,
            BigDecimal redemptionFeePct,
            List<PortfolioHolding> portfolio,
            Security target,
            List<CouponPeriod> targetPeriods,
            BigDecimal sourceAssumedAnnualRatePct,
            BigDecimal targetAssumedAnnualRatePct,
            BigDecimal targetCurrentAnnualRatePct,
            BigDecimal targetPurchasePricePct,
            LocalDate asOfDate,
            int horizonYears
    ) {
        validate(source, redemptionFeePct, target, sourceAssumedAnnualRatePct, targetAssumedAnnualRatePct,
                targetCurrentAnnualRatePct, targetPurchasePricePct, asOfDate, horizonYears);

        int currencyScale = "EUR".equalsIgnoreCase(source.security().currency()) ? 2 : 0;
        BigDecimal redemptionCost = source.faceValue().multiply(redemptionFeePct)
                .divide(ONE_HUNDRED, 8, RoundingMode.HALF_UP)
                .setScale(currencyScale, RoundingMode.HALF_UP);
        BigDecimal proceeds = source.grossValue().subtract(redemptionCost).max(BigDecimal.ZERO);
        if (proceeds.signum() <= 0) {
            throw new IllegalArgumentException("A visszaváltás után nem marad befektethető összeg.");
        }
        BigDecimal sourceRate = sourceAssumedAnnualRatePct.divide(ONE_HUNDRED, 12, RoundingMode.HALF_UP);
        BigDecimal targetRate = targetAssumedAnnualRatePct.divide(ONE_HUNDRED, 12, RoundingMode.HALF_UP);
        BondPath sourcePath = createPath(source.security(), source.periods(), sourceRate,
                source.faceValue(), asOfDate);

        BondPath targetUnitPath = createPath(target, targetPeriods, targetRate,
                ONE_HUNDRED, asOfDate);
        BigDecimal targetAccruedPerHundred = targetUnitPath.accruedAt(asOfDate);
        BigDecimal dirtyPurchasePricePct = targetPurchasePricePct.add(targetAccruedPerHundred);
        if (dirtyPurchasePricePct.signum() <= 0) {
            throw new IllegalArgumentException("A vételi árfolyam és a felhalmozott kamat összege legyen pozitív.");
        }
        BigDecimal targetFaceValue = proceeds.multiply(ONE_HUNDRED)
                .divide(dirtyPurchasePricePct, 8, RoundingMode.DOWN)
                .setScale("EUR".equalsIgnoreCase(target.currency()) ? 2 : 0, RoundingMode.DOWN);
        if (targetFaceValue.signum() <= 0) {
            throw new IllegalArgumentException("Az összegből nem vásárolható pozitív névérték.");
        }
        BigDecimal targetAccrued = targetAccruedPerHundred.multiply(targetFaceValue)
                .divide(ONE_HUNDRED, 8, RoundingMode.HALF_UP);
        BondPath targetPath = createPath(target, targetPeriods, targetRate,
                targetFaceValue, asOfDate);

        LocalDate horizonDate = asOfDate.plusYears(horizonYears);
        LocalDate breakEvenDate = null;
        BigDecimal keepValueAtHorizon = BigDecimal.ZERO;
        BigDecimal switchValueAtHorizon = BigDecimal.ZERO;
        BigDecimal sourceBaseValue = sourcePath.nominalValueAt(asOfDate);
        BigDecimal targetBaseValue = targetFaceValue.add(targetAccrued);

        for (LocalDate date = asOfDate; !date.isAfter(horizonDate); date = date.plusDays(1)) {
            BigDecimal keepValue = source.grossValue()
                    .add(sourcePath.nominalValueAt(date).subtract(sourceBaseValue));
            BigDecimal switchValue = proceeds
                    .add(targetPath.nominalValueAt(date).subtract(targetBaseValue));
            if (breakEvenDate == null && switchValue.compareTo(keepValue) >= 0) {
                breakEvenDate = date;
            }
            if (date.equals(horizonDate)) {
                keepValueAtHorizon = keepValue;
                switchValueAtHorizon = switchValue;
            }
        }

        WeightedRates weightedRates = calculateWeightedRates(
                portfolio, source, targetFaceValue,
                source.currentAnnualRatePct(), targetCurrentAnnualRatePct
        );
        return new Result(
                redemptionCost,
                proceeds,
                targetFaceValue,
                horizonDate,
                keepValueAtHorizon,
                switchValueAtHorizon,
                switchValueAtHorizon.subtract(keepValueAtHorizon),
                breakEvenDate,
                weightedRates.beforePct(),
                weightedRates.afterPct()
        );
    }

    private static BondPath createPath(
            Security security,
            List<CouponPeriod> savedPeriods,
            BigDecimal assumedAnnualRate,
            BigDecimal faceValue,
            LocalDate asOfDate
    ) {
        int intervalMonths = CouponPeriodResolver.couponIntervalMonths(security.bondType());
        List<CouponSegment> segments = new ArrayList<>();
        if (intervalMonths > 0 && security.maturityDate().isAfter(asOfDate)) {
            List<LocalDate> paymentDates = new ArrayList<>();
            for (int interval = 0; ; interval++) {
                LocalDate paymentDate = security.maturityDate().minusMonths((long) intervalMonths * interval);
                if (!paymentDate.isAfter(asOfDate)) {
                    break;
                }
                paymentDates.add(paymentDate);
            }
            savedPeriods.stream()
                    .map(CouponPeriod::endDate)
                    .filter(date -> date.isAfter(asOfDate) && !date.isAfter(security.maturityDate()))
                    .forEach(paymentDates::add);
            paymentDates = paymentDates.stream().distinct().sorted().toList();

            for (LocalDate paymentDate : paymentDates) {
                CouponPeriod saved = savedPeriods.stream()
                        .filter(period -> period.endDate().equals(paymentDate))
                        .findFirst()
                        .orElseGet(() -> savedPeriods.stream()
                                .filter(period -> !paymentDate.minusDays(1).isBefore(period.startDate())
                                        && paymentDate.minusDays(1).isBefore(period.endDate()))
                                .findFirst()
                                .orElse(null));
                LocalDate startDate = saved != null && saved.endDate().equals(paymentDate)
                        ? saved.startDate()
                        : paymentDate.minusMonths(intervalMonths);
                BigDecimal annualRate = saved == null ? assumedAnnualRate : saved.annualRate();
                segments.add(new CouponSegment(startDate, paymentDate, annualRate));
            }
        }
        segments.sort(Comparator.comparing(CouponSegment::endDate));

        List<CouponPayment> payments = new ArrayList<>();
        for (CouponSegment segment : segments) {
            if (!segment.endDate().isAfter(asOfDate)) {
                continue;
            }
            BigDecimal amount = BondCalculator.calculateAccruedInterest(
                    faceValue, segment.annualRate(), segment.startDate(), segment.endDate(),
                    security.dayCountConv()
            );
            payments.add(new CouponPayment(segment.endDate(), amount));
        }
        return new BondPath(security, faceValue, segments, payments);
    }

    private static WeightedRates calculateWeightedRates(
            List<PortfolioHolding> portfolio,
            HeldPosition source,
            BigDecimal targetFaceValue,
            BigDecimal sourceRatePct,
            BigDecimal targetCurrentRatePct
    ) {
        BigDecimal totalFace = BigDecimal.ZERO;
        BigDecimal totalWeightedRate = BigDecimal.ZERO;
        for (PortfolioHolding holding : portfolio) {
            if (!holding.security().currency().equalsIgnoreCase(source.security().currency())
                    || CouponPeriodResolver.couponIntervalMonths(holding.security().bondType()) == 0) {
                continue;
            }
            totalFace = totalFace.add(holding.faceValue());
            totalWeightedRate = totalWeightedRate.add(
                    holding.faceValue().multiply(holding.currentAnnualRatePct())
            );
        }

        BigDecimal beforePct = weightedAverage(totalFace, totalWeightedRate);
        BigDecimal afterFace = totalFace.subtract(source.faceValue()).add(targetFaceValue);
        BigDecimal afterWeightedRate = totalWeightedRate
                .subtract(source.faceValue().multiply(sourceRatePct))
                .add(targetFaceValue.multiply(targetCurrentRatePct));
        BigDecimal afterPct = weightedAverage(afterFace, afterWeightedRate);
        return new WeightedRates(beforePct, afterPct);
    }

    private static BigDecimal weightedAverage(BigDecimal totalFace, BigDecimal weightedRate) {
        if (totalFace.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return weightedRate.divide(totalFace, 4, RoundingMode.HALF_UP);
    }

    private static void validate(
            HeldPosition source,
            BigDecimal redemptionFeePct,
            Security target,
            BigDecimal sourceRatePct,
            BigDecimal targetRatePct,
            BigDecimal targetCurrentRatePct,
            BigDecimal purchasePricePct,
            LocalDate asOfDate,
            int horizonYears
    ) {
        if (source == null || target == null || asOfDate == null) {
            throw new IllegalArgumentException("Válassz meglévő és célállampapírt.");
        }
        if (!source.security().currency().equalsIgnoreCase(target.currency())) {
            throw new IllegalArgumentException("Csak azonos devizájú állampapírok hasonlíthatók össze.");
        }
        if (source.security().isin().equals(target.isin())) {
            throw new IllegalArgumentException("A célpapír nem lehet azonos a meglévő papírral.");
        }
        if (CouponPeriodResolver.couponIntervalMonths(source.security().bondType()) == 0
                || CouponPeriodResolver.couponIntervalMonths(target.bondType()) == 0) {
            throw new IllegalArgumentException("A kalkulátor kamatfizető állampapírokkal használható.");
        }
        if (!target.maturityDate().isAfter(asOfDate)) {
            throw new IllegalArgumentException("A célpapír már lejárt.");
        }
        if (source.faceValue().signum() <= 0 || source.grossValue().signum() <= 0) {
            throw new IllegalArgumentException("A kiválasztott állomány nem váltható át.");
        }
        if (redemptionFeePct.signum() < 0 || sourceRatePct.signum() < 0 || targetRatePct.signum() < 0
                || targetCurrentRatePct.signum() < 0
                || purchasePricePct.signum() <= 0) {
            throw new IllegalArgumentException("A kamat nem lehet negatív, a vételi árfolyamnak pozitívnak kell lennie.");
        }
        if (horizonYears < 1 || horizonYears > 10) {
            throw new IllegalArgumentException("Az összehasonlítás időtávja 1 és 10 év közé essen.");
        }
    }

    private static BigDecimal accruedAt(
            Security security,
            List<CouponSegment> segments,
            BigDecimal faceValue,
            LocalDate date
    ) {
        if (!date.isBefore(security.maturityDate())) {
            return BigDecimal.ZERO;
        }
        for (CouponSegment segment : segments) {
            if (!date.isBefore(segment.startDate()) && date.isBefore(segment.endDate())) {
                return BondCalculator.calculateAccruedInterest(
                        faceValue, segment.annualRate(), segment.startDate(), date, security.dayCountConv()
                );
            }
        }
        return BigDecimal.ZERO;
    }

    private record CouponSegment(LocalDate startDate, LocalDate endDate, BigDecimal annualRate) {}

    private record CouponPayment(LocalDate paymentDate, BigDecimal amount) {}

    private record WeightedRates(BigDecimal beforePct, BigDecimal afterPct) {}

    private static final class BondPath {
        private final Security security;
        private final BigDecimal faceValue;
        private final List<CouponSegment> segments;
        private final List<CouponPayment> payments;

        private BondPath(
                Security security,
                BigDecimal faceValue,
                List<CouponSegment> segments,
                List<CouponPayment> payments
        ) {
            this.security = security;
            this.faceValue = faceValue;
            this.segments = List.copyOf(segments);
            this.payments = List.copyOf(payments);
        }

        private BigDecimal accruedAt(LocalDate date) {
            return BondSwitchCalculator.accruedAt(security, segments, faceValue, date);
        }

        private BigDecimal nominalValueAt(LocalDate date) {
            BigDecimal value = faceValue.add(accruedAt(date));
            for (CouponPayment payment : payments) {
                if (!payment.paymentDate().isAfter(date)) {
                    value = value.add(payment.amount());
                }
            }
            return value;
        }

    }

    public record HeldPosition(
            Security security,
            BigDecimal faceValue,
            BigDecimal grossValue,
            BigDecimal currentAnnualRatePct,
            List<CouponPeriod> periods
    ) {
        public HeldPosition {
            periods = List.copyOf(periods);
        }
    }

    public record PortfolioHolding(Security security, BigDecimal faceValue, BigDecimal currentAnnualRatePct) {}

    public record Result(
            BigDecimal redemptionCost,
            BigDecimal purchaseBudget,
            BigDecimal targetFaceValue,
            LocalDate horizonDate,
            BigDecimal keepValueAtHorizon,
            BigDecimal switchValueAtHorizon,
            BigDecimal differenceAtHorizon,
            LocalDate breakEvenDate,
            BigDecimal weightedAverageBeforePct,
            BigDecimal weightedAverageAfterPct
    ) {}
}
