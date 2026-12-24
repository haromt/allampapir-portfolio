package hu.portfolio.bond.service;

import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.Security;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public final class CouponPeriodResolver {
    private CouponPeriodResolver() {}

    public static Optional<CouponPeriod> resolveCurrentPeriod(
            Security security,
            List<CouponPeriod> existingPeriods,
            CouponPeriod officialPeriod,
            LocalDate asOfDate
    ) {
        if (officialPeriod != null) {
            return Optional.of(officialPeriod);
        }

        int months = couponIntervalMonths(security.bondType());
        if (months == 0 || !asOfDate.isBefore(security.maturityDate())) {
            return Optional.empty();
        }

        Optional<CouponPeriod> activePeriod = BondCalculator.getActivePeriod(existingPeriods, asOfDate);
        if (activePeriod.isPresent()
                && ChronoUnit.DAYS.between(activePeriod.get().startDate(), activePeriod.get().endDate())
                <= months * 31L + 6) {
            return activePeriod;
        }

        Optional<CouponPeriod> latestPeriod = existingPeriods.stream()
                .max((left, right) -> left.startDate().compareTo(right.startDate()));
        if (latestPeriod.isEmpty()) {
            return Optional.empty();
        }

        int intervalsBack = 0;
        while (paymentDate(security.maturityDate(), months, intervalsBack).isAfter(asOfDate)) {
            intervalsBack++;
        }
        LocalDate periodStart = paymentDate(security.maturityDate(), months, intervalsBack);
        LocalDate periodEnd = intervalsBack == 0
                ? security.maturityDate()
                : paymentDate(security.maturityDate(), months, intervalsBack - 1);

        return Optional.of(new CouponPeriod(
                null,
                security.isin(),
                periodStart,
                periodEnd,
                latestPeriod.get().annualRate()
        ));
    }

    public static int couponIntervalMonths(String bondType) {
        return switch (bondType.toUpperCase(Locale.ROOT)) {
            case "BMAP", "FIXMAP" -> 3;
            case "PMAP", "MAPP", "EMAP" -> 12;
            default -> 0;
        };
    }

    private static LocalDate paymentDate(LocalDate maturityDate, int intervalMonths, int intervalsBack) {
        YearMonth month = YearMonth.from(maturityDate).minusMonths((long) intervalMonths * intervalsBack);
        return month.atDay(Math.min(maturityDate.getDayOfMonth(), month.lengthOfMonth()));
    }
}
