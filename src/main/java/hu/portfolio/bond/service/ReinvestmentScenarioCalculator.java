package hu.portfolio.bond.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public final class ReinvestmentScenarioCalculator {
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private ReinvestmentScenarioCalculator() {}

    public static List<YearProjection> projectThreeYears(
            BigDecimal principal,
            LocalDate investmentDate,
            List<Allocation> allocations,
            BigDecimal baselineAnnualRate
    ) {
        if (principal.signum() <= 0) {
            throw new IllegalArgumentException("A befektetendő összegnek nullánál nagyobbnak kell lennie.");
        }
        if (baselineAnnualRate.signum() < 0) {
            throw new IllegalArgumentException("Az alapkamata nem lehet negatív.");
        }
        validateAllocations(allocations);
        BigDecimal[] allocatedAmounts = calculateAllocations(principal, allocations);

        List<YearProjection> projections = new ArrayList<>();
        for (int year = 1; year <= 3; year++) {
            LocalDate projectionDate = investmentDate.plusMonths(year * 12L);
            BigDecimal planBalance = BigDecimal.ZERO;
            for (int part = 0; part < allocations.size(); part++) {
                BigDecimal annualRate = allocations.get(part).annualRate();
                planBalance = planBalance.add(FutureBalanceCalculator.compoundMonthly(
                        allocatedAmounts[part], annualRate, investmentDate, projectionDate
                ));
            }
            BigDecimal baselineBalance = FutureBalanceCalculator.compoundMonthly(
                    principal, baselineAnnualRate, investmentDate, projectionDate
            );
            projections.add(new YearProjection(
                    year,
                    projectionDate,
                    planBalance,
                    planBalance.subtract(principal),
                    baselineBalance,
                    planBalance.subtract(baselineBalance)
            ));
        }
        return List.copyOf(projections);
    }

    private static void validateAllocations(List<Allocation> allocations) {
        if (allocations.isEmpty()) {
            throw new IllegalArgumentException("Legalább egy befektetési részt meg kell adni.");
        }
        BigDecimal totalPercentage = BigDecimal.ZERO;
        for (Allocation allocation : allocations) {
            if (allocation.percentage().signum() < 0 || allocation.annualRate().signum() < 0) {
                throw new IllegalArgumentException("Az arányok és a kamatok nem lehetnek negatívak.");
            }
            totalPercentage = totalPercentage.add(allocation.percentage());
        }
        if (totalPercentage.compareTo(ONE_HUNDRED) != 0) {
            throw new IllegalArgumentException("A befektetési részek arányának összege pontosan 100% legyen.");
        }
    }

    private static BigDecimal[] calculateAllocations(
            BigDecimal principal,
            List<Allocation> allocations
    ) {
        BigDecimal[] amounts = new BigDecimal[allocations.size()];
        BigDecimal allocated = BigDecimal.ZERO;
        for (int index = 0; index < allocations.size() - 1; index++) {
            amounts[index] = principal.multiply(allocations.get(index).percentage())
                    .divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP);
            allocated = allocated.add(amounts[index]);
        }
        amounts[amounts.length - 1] = principal.subtract(allocated);
        return amounts;
    }

    public record Allocation(BigDecimal percentage, BigDecimal annualRate) {}

    public record YearProjection(
            int year,
            LocalDate projectionDate,
            BigDecimal planBalance,
            BigDecimal planReturn,
            BigDecimal baselineBalance,
            BigDecimal difference
    ) {}
}
