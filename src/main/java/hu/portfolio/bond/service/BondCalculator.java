package hu.portfolio.bond.service;

import hu.portfolio.bond.dto.PositionSummaryDto;
import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.MarketPrice;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

public class BondCalculator {

    public static Optional<CouponPeriod> getActivePeriod(List<CouponPeriod> periods, LocalDate asOfDate) {
        return periods.stream()
                .filter(p -> !asOfDate.isBefore(p.startDate()) && asOfDate.isBefore(p.endDate()))
                .findFirst();
    }

    public static BigDecimal calculateHeldFaceValue(
            List<Transaction> transactions,
            String isin,
            LocalDate asOfDate
    ) {
        BigDecimal held = BigDecimal.ZERO;
        for (Transaction tx : transactions) {
            if (!tx.isin().equals(isin)) continue;
            if (tx.txDate().isAfter(asOfDate)) continue;
            if ("BUY".equalsIgnoreCase(tx.txType())) {
                held = held.add(tx.quantity());
            } else if ("SELL".equalsIgnoreCase(tx.txType()) || "MATURITY".equalsIgnoreCase(tx.txType())) {
                held = held.subtract(tx.quantity());
            }
        }
        return held.max(BigDecimal.ZERO);
    }

    public static PositionSummaryDto evaluatePosition(
            Security security,
            List<CouponPeriod> periods,
            BigDecimal heldFaceValue,
            LocalDate asOfDate
    ) {
        BigDecimal accrued = BigDecimal.ZERO;
        BigDecimal annualRatePct = BigDecimal.ZERO;

        if (!"DKJ".equalsIgnoreCase(security.bondType())) {
            Optional<CouponPeriod> optPeriod = getActivePeriod(periods, asOfDate);
            if (optPeriod.isPresent()) {
                CouponPeriod p = optPeriod.get();
                annualRatePct = p.annualRate().multiply(new BigDecimal("100"));
                accrued = calculateAccruedInterest(
                        heldFaceValue, p.annualRate(), p.startDate(), asOfDate, security.dayCountConv()
                );
            }
        }

        BigDecimal grossValue = heldFaceValue.add(accrued);
        BigDecimal fee = asOfDate.isBefore(security.maturityDate())
                ? heldFaceValue.multiply(security.redemptionFeePct()).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        BigDecimal netExit = grossValue.subtract(fee);

        return new PositionSummaryDto(
        	    security.isin(),
        	    security.name(),
        	    security.bondType(),
        	    security.currency(), 
        	    security.maturityDate(),
        	    heldFaceValue.setScale(0, RoundingMode.HALF_UP),
        	    accrued.setScale(0, RoundingMode.HALF_UP),
        	    grossValue.setScale(0, RoundingMode.HALF_UP),
        	    fee.setScale(0, RoundingMode.HALF_UP),
        	    netExit.setScale(0, RoundingMode.HALF_UP),
        	    annualRatePct.setScale(2, RoundingMode.HALF_UP)
        	);
    }

    private static BigDecimal calculateAccruedInterest(
            BigDecimal principal,
            BigDecimal annualRate,
            LocalDate startDate,
            LocalDate endDate,
            String dayCountConvention
    ) {
        if (!endDate.isAfter(startDate)) {
            return BigDecimal.ZERO;
        }
        if (!"ACT/ACT".equalsIgnoreCase(dayCountConvention)) {
            long days = ChronoUnit.DAYS.between(startDate, endDate);
            return principal.multiply(annualRate)
                    .multiply(BigDecimal.valueOf(days))
                    .divide(BigDecimal.valueOf(365), 2, RoundingMode.HALF_UP);
        }

        BigDecimal accrued = BigDecimal.ZERO;
        LocalDate segmentStart = startDate;
        while (segmentStart.isBefore(endDate)) {
            LocalDate nextYear = LocalDate.of(segmentStart.getYear() + 1, 1, 1);
            LocalDate segmentEnd = endDate.isBefore(nextYear) ? endDate : nextYear;
            long days = ChronoUnit.DAYS.between(segmentStart, segmentEnd);
            int daysInYear = segmentStart.isLeapYear() ? 366 : 365;
            accrued = accrued.add(principal.multiply(annualRate)
                    .multiply(BigDecimal.valueOf(days))
                    .divide(BigDecimal.valueOf(daysInYear), 10, RoundingMode.HALF_UP));
            segmentStart = segmentEnd;
        }
        return accrued.setScale(2, RoundingMode.HALF_UP);
    }

    public static PositionSummaryDto evaluatePosition(
        	    Security security,
        	    List<CouponPeriod> periods,
        	    BigDecimal heldFaceValue,
        	    LocalDate asOfDate,
        	    MarketPrice marketPrice
    ) {
        PositionSummaryDto estimate = evaluatePosition(security, periods, heldFaceValue, asOfDate);
        if (marketPrice == null || !marketPrice.priceDate().equals(asOfDate)) {
        	    return estimate;
        }

        int valueScale = "EUR".equalsIgnoreCase(security.currency()) ? 2 : 0;
        BigDecimal marketValue = heldFaceValue.multiply(marketPrice.valuationPricePct())
        	        .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP)
        	        .setScale(valueScale, RoundingMode.HALF_UP);
        return new PositionSummaryDto(
        	        estimate.isin(),
        	        estimate.name(),
        	        estimate.bondType(),
        	        estimate.currency(),
        	        estimate.maturityDate(),
        	        estimate.faceValueHeld(),
        	        estimate.accruedInterest(),
        	        marketValue,
        	        estimate.redemptionFee(),
        	        marketValue,
        	        estimate.currentAnnualRatePct()
        );
    }
}
