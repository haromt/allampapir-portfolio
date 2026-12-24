package hu.portfolio.bond.service;

import hu.portfolio.bond.model.CashBalance;
import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

public final class FutureBalanceCalculator {
    private FutureBalanceCalculator() {}

    public static Projection project(
            List<Security> securities,
            List<Transaction> transactions,
            Map<String, List<CouponPeriod>> periodsByIsin,
            List<CashBalance> cashBalances,
            LocalDate asOfDate,
            LocalDate forecastDate
    ) {
        Map<String, BigDecimal> reinvestmentRates = calculateReinvestmentRates(
                securities, transactions, periodsByIsin, asOfDate
        );
        BigDecimal hufStartingCash = BigDecimal.ZERO;
        BigDecimal eurStartingCash = BigDecimal.ZERO;
        Map<LocalDate, CashFlowAmounts> hufCashFlows = new TreeMap<>();
        Map<LocalDate, CashFlowAmounts> eurCashFlows = new TreeMap<>();
        for (CashBalance balance : cashBalances) {
            if ("HUF".equalsIgnoreCase(balance.currency())) {
                hufStartingCash = hufStartingCash.add(balance.amount());
            } else if ("EUR".equalsIgnoreCase(balance.currency())) {
                eurStartingCash = eurStartingCash.add(balance.amount());
            }
        }

        for (Security security : securities) {
            BigDecimal held = BondCalculator.calculateHeldFaceValue(
                    transactions, security.isin(), asOfDate
            );
            if (held.signum() <= 0 || !security.maturityDate().isAfter(asOfDate)
                    || forecastDate.isBefore(asOfDate)) {
                continue;
            }

            List<CouponPeriod> periods = periodsByIsin.getOrDefault(security.isin(), List.of());
            Optional<CouponPeriod> resolved = CouponPeriodResolver.resolveCurrentPeriod(
                    security, periods, null, asOfDate
            );
            int intervalMonths = CouponPeriodResolver.couponIntervalMonths(security.bondType());
            if (resolved.isEmpty() || intervalMonths == 0) {
                if (!security.maturityDate().isAfter(forecastDate)) {
                    addCashFlow(security.currency(), security.maturityDate(), held,
                            false, hufCashFlows, eurCashFlows);
                }
                continue;
            }

            CouponPeriod period = resolved.get();
            LocalDate periodStart = period.startDate();
            LocalDate paymentDate = period.endDate();
            BigDecimal latestRate = period.annualRate();
            boolean principalPaid = false;

            for (int count = 0; count < 160 && !paymentDate.isAfter(security.maturityDate()); count++) {
                latestRate = rateForPeriod(periods, periodStart, latestRate);
                if (paymentDate.isAfter(asOfDate) && !paymentDate.isAfter(forecastDate)) {
                    BigDecimal coupon = calculateCoupon(
                            held, latestRate, periodStart, paymentDate, security.dayCountConv()
                    );
                    addCashFlow(security.currency(), paymentDate, coupon, true,
                            hufCashFlows, eurCashFlows);
                }

                if (paymentDate.equals(security.maturityDate())) {
                    if (!paymentDate.isAfter(forecastDate)) {
                        addCashFlow(security.currency(), paymentDate, held, false,
                                hufCashFlows, eurCashFlows);
                        principalPaid = true;
                    }
                    break;
                }

                LocalDate nextStart = paymentDate;
                Optional<CouponPeriod> knownNextPeriod = periods.stream()
                        .filter(p -> p.startDate().equals(nextStart))
                        .min(Comparator.comparing(CouponPeriod::startDate));
                if (knownNextPeriod.isPresent()) {
                    period = knownNextPeriod.get();
                    periodStart = period.startDate();
                    paymentDate = period.endDate();
                    latestRate = period.annualRate();
                } else {
                    periodStart = nextStart;
                    paymentDate = nextPaymentDateAfter(
                            security.maturityDate(), intervalMonths, periodStart
                    );
                }
            }

            if (!principalPaid && !security.maturityDate().isAfter(forecastDate)) {
                addCashFlow(security.currency(), security.maturityDate(), held,
                        false, hufCashFlows, eurCashFlows);
            }
        }

        BigDecimal hufRate = reinvestmentRates.get("HUF");
        BigDecimal eurRate = reinvestmentRates.get("EUR");
        List<CashFlow> cashFlows = new ArrayList<>();
        cashFlows.addAll(toCashFlows("HUF", hufCashFlows));
        cashFlows.addAll(toCashFlows("EUR", eurCashFlows));
        return new Projection(
                growCashFlows(hufStartingCash, hufCashFlows, hufRate, asOfDate, forecastDate),
                growCashFlows(eurStartingCash, eurCashFlows, eurRate, asOfDate, forecastDate),
                hufRate,
                eurRate,
                List.copyOf(cashFlows)
        );
    }

    private static Map<String, BigDecimal> calculateReinvestmentRates(
            List<Security> securities,
            List<Transaction> transactions,
            Map<String, List<CouponPeriod>> periodsByIsin,
            LocalDate asOfDate
    ) {
        Map<String, BigDecimal> investedAmounts = new HashMap<>();
        Map<String, BigDecimal> weightedRates = new HashMap<>();
        investedAmounts.put("HUF", BigDecimal.ZERO);
        investedAmounts.put("EUR", BigDecimal.ZERO);
        weightedRates.put("HUF", BigDecimal.ZERO);
        weightedRates.put("EUR", BigDecimal.ZERO);

        for (Security security : securities) {
            String currency = security.currency().toUpperCase(java.util.Locale.ROOT);
            if (!investedAmounts.containsKey(currency) || !security.maturityDate().isAfter(asOfDate)) {
                continue;
            }
            BigDecimal held = BondCalculator.calculateHeldFaceValue(
                    transactions, security.isin(), asOfDate
            );
            if (held.signum() <= 0) {
                continue;
            }

            BigDecimal rate = CouponPeriodResolver.resolveCurrentPeriod(
                    security, periodsByIsin.getOrDefault(security.isin(), List.of()), null, asOfDate
            ).map(CouponPeriod::annualRate).orElse(BigDecimal.ZERO);
            investedAmounts.merge(currency, held, BigDecimal::add);
            weightedRates.merge(currency, held.multiply(rate), BigDecimal::add);
        }

        Map<String, BigDecimal> result = new HashMap<>();
        for (String currency : List.of("HUF", "EUR")) {
            BigDecimal invested = investedAmounts.get(currency);
            BigDecimal rate = invested.signum() == 0
                    ? BigDecimal.ZERO
                    : weightedRates.get(currency).divide(invested, 12, RoundingMode.HALF_UP);
            result.put(currency, rate);
        }
        return result;
    }

    private static void addCashFlow(
            String currency,
            LocalDate date,
            BigDecimal amount,
            boolean coupon,
            Map<LocalDate, CashFlowAmounts> hufCashFlows,
            Map<LocalDate, CashFlowAmounts> eurCashFlows
    ) {
        Map<LocalDate, CashFlowAmounts> cashFlows;
        if ("HUF".equalsIgnoreCase(currency)) {
            cashFlows = hufCashFlows;
        } else if ("EUR".equalsIgnoreCase(currency)) {
            cashFlows = eurCashFlows;
        } else {
            return;
        }
        CashFlowAmounts amounts = cashFlows.computeIfAbsent(date, ignored -> new CashFlowAmounts());
        if (coupon) {
            amounts.coupon = amounts.coupon.add(amount);
        } else {
            amounts.principal = amounts.principal.add(amount);
        }
    }

    private static BigDecimal growCashFlows(
            BigDecimal startingCash,
            Map<LocalDate, CashFlowAmounts> cashFlows,
            BigDecimal annualRate,
            LocalDate asOfDate,
            LocalDate forecastDate
    ) {
        BigDecimal balance = compoundMonthly(startingCash, annualRate, asOfDate, forecastDate);
        for (Map.Entry<LocalDate, CashFlowAmounts> cashFlow : cashFlows.entrySet()) {
            balance = balance.add(compoundMonthly(
                    cashFlow.getValue().total(), annualRate, cashFlow.getKey(), forecastDate
            ));
        }
        return balance;
    }

    private static List<CashFlow> toCashFlows(
            String currency,
            Map<LocalDate, CashFlowAmounts> cashFlows
    ) {
        List<CashFlow> result = new ArrayList<>();
        for (Map.Entry<LocalDate, CashFlowAmounts> entry : cashFlows.entrySet()) {
            CashFlowAmounts amounts = entry.getValue();
            result.add(new CashFlow(entry.getKey(), currency, amounts.coupon, amounts.principal));
        }
        return result;
    }

    public static BigDecimal compoundMonthly(
            BigDecimal amount,
            BigDecimal annualRate,
            LocalDate startDate,
            LocalDate endDate
    ) {
        if (amount.signum() == 0 || annualRate.signum() <= 0 || !endDate.isAfter(startDate)) {
            return amount;
        }

        MathContext mathContext = MathContext.DECIMAL128;
        BigDecimal monthlyRate = annualRate.divide(BigDecimal.valueOf(12), mathContext);
        BigDecimal monthlyFactor = BigDecimal.ONE.add(monthlyRate);
        BigDecimal grown = amount;
        int fullMonths = 0;
        LocalDate completedThrough = startDate;
        LocalDate nextAnniversary = startDate.plusMonths(1);
        while (!nextAnniversary.isAfter(endDate)) {
            grown = grown.multiply(monthlyFactor, mathContext);
            completedThrough = nextAnniversary;
            fullMonths++;
            nextAnniversary = startDate.plusMonths(fullMonths + 1L);
        }

        if (completedThrough.isBefore(endDate)) {
            long partialDays = ChronoUnit.DAYS.between(completedThrough, endDate);
            long daysInMonth = ChronoUnit.DAYS.between(completedThrough, nextAnniversary);
            BigDecimal partialMonth = BigDecimal.valueOf(partialDays)
                    .divide(BigDecimal.valueOf(daysInMonth), mathContext);
            BigDecimal partialFactor = BigDecimal.ONE.add(monthlyRate.multiply(partialMonth, mathContext));
            grown = grown.multiply(partialFactor, mathContext);
        }
        return grown.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal rateForPeriod(
            List<CouponPeriod> periods,
            LocalDate periodStart,
            BigDecimal fallbackRate
    ) {
        return periods.stream()
                .filter(p -> !periodStart.isBefore(p.startDate()) && periodStart.isBefore(p.endDate()))
                .max(Comparator.comparing(CouponPeriod::startDate))
                .map(CouponPeriod::annualRate)
                .orElse(fallbackRate);
    }

    private static BigDecimal calculateCoupon(
            BigDecimal principal,
            BigDecimal annualRate,
            LocalDate startDate,
            LocalDate endDate,
            String dayCountConvention
    ) {
        if ("ACT/ACT".equalsIgnoreCase(dayCountConvention)) {
            BigDecimal interest = BigDecimal.ZERO;
            LocalDate segmentStart = startDate;
            while (segmentStart.isBefore(endDate)) {
                LocalDate nextYear = LocalDate.of(segmentStart.getYear() + 1, 1, 1);
                LocalDate segmentEnd = endDate.isBefore(nextYear) ? endDate : nextYear;
                long days = ChronoUnit.DAYS.between(segmentStart, segmentEnd);
                int daysInYear = segmentStart.isLeapYear() ? 366 : 365;
                interest = interest.add(principal.multiply(annualRate)
                        .multiply(BigDecimal.valueOf(days))
                        .divide(BigDecimal.valueOf(daysInYear), 10, RoundingMode.HALF_UP));
                segmentStart = segmentEnd;
            }
            return interest.setScale(2, RoundingMode.HALF_UP);
        }

        long days = ChronoUnit.DAYS.between(startDate, endDate);
        return principal.multiply(annualRate)
                .multiply(BigDecimal.valueOf(days))
                .divide(BigDecimal.valueOf(365), 2, RoundingMode.HALF_UP);
    }

    private static LocalDate nextPaymentDateAfter(
            LocalDate maturityDate,
            int intervalMonths,
            LocalDate date
    ) {
        for (int intervalsBack = 0; intervalsBack < 160; intervalsBack++) {
            YearMonth month = YearMonth.from(maturityDate).minusMonths((long) intervalMonths * intervalsBack);
            LocalDate candidate = month.atDay(Math.min(maturityDate.getDayOfMonth(), month.lengthOfMonth()));
            if (candidate.isAfter(date)) {
                return candidate;
            }
        }
        return maturityDate;
    }

    public record Projection(
            BigDecimal hufCash,
            BigDecimal eurCash,
            BigDecimal hufReinvestmentRate,
            BigDecimal eurReinvestmentRate,
            List<CashFlow> cashFlows
    ) {}

    public record CashFlow(
            LocalDate paymentDate,
            String currency,
            BigDecimal couponAmount,
            BigDecimal principalAmount
    ) {}

    private static final class CashFlowAmounts {
        private BigDecimal coupon = BigDecimal.ZERO;
        private BigDecimal principal = BigDecimal.ZERO;

        private BigDecimal total() {
            return coupon.add(principal);
        }
    }
}
