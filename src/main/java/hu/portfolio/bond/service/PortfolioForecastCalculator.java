package hu.portfolio.bond.service;

import hu.portfolio.bond.model.CashBalance;
import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.MarketPrice;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class PortfolioForecastCalculator {
    private PortfolioForecastCalculator() {}

    public static Projection project(
            List<Security> securities,
            List<Transaction> transactions,
            Map<String, List<CouponPeriod>> periodsByIsin,
            Map<String, MarketPrice> marketPricesByIsin,
            List<CashBalance> cashBalances,
            LocalDate asOfDate,
            LocalDate forecastDate
    ) {
        FutureBalanceCalculator.Projection cashProjection = FutureBalanceCalculator.project(
                securities, transactions, periodsByIsin, cashBalances, asOfDate, forecastDate
        );
        Totals totals = new Totals();
        totals.addGross("HUF", cashProjection.hufCash());
        totals.addGross("EUR", cashProjection.eurCash());
        totals.addNet("HUF", cashProjection.hufCash());
        totals.addNet("EUR", cashProjection.eurCash());

        for (Security security : securities) {
            if (!security.maturityDate().isAfter(forecastDate)) {
                continue;
            }
            BigDecimal held = BondCalculator.calculateHeldFaceValue(
                    transactions, security.isin(), asOfDate
            );
            if (held.signum() <= 0) {
                continue;
            }

            List<CouponPeriod> periods = periodsByIsin.getOrDefault(security.isin(), List.of());
            List<CouponPeriod> calculationPeriods = CouponPeriodResolver
                    .resolveCurrentPeriod(security, periods, null, forecastDate)
                    .map(List::of)
                    .orElse(periods);
            MarketPrice marketPrice = forecastDate.equals(asOfDate)
                    ? marketPricesByIsin.get(security.isin())
                    : null;
            var position = BondCalculator.evaluatePosition(
                    security, calculationPeriods, held, forecastDate, marketPrice
            );
            totals.addPosition(security.currency(), position.grossValue(),
                    position.netExitValue(), position.accruedInterest());
        }

        return totals.toProjection(
                cashProjection.hufCash(),
                cashProjection.eurCash(),
                cashProjection.hufReinvestmentRate(),
                cashProjection.eurReinvestmentRate(),
                cashProjection.cashFlows()
        );
    }

    public record Projection(
            BigDecimal grossHuf,
            BigDecimal grossEur,
            BigDecimal netHuf,
            BigDecimal netEur,
            BigDecimal accruedHuf,
            BigDecimal accruedEur,
            BigDecimal cashHuf,
            BigDecimal cashEur,
            BigDecimal hufReinvestmentRate,
            BigDecimal eurReinvestmentRate,
            List<FutureBalanceCalculator.CashFlow> cashFlows
    ) {}

    private static final class Totals {
        private BigDecimal grossHuf = BigDecimal.ZERO;
        private BigDecimal grossEur = BigDecimal.ZERO;
        private BigDecimal netHuf = BigDecimal.ZERO;
        private BigDecimal netEur = BigDecimal.ZERO;
        private BigDecimal accruedHuf = BigDecimal.ZERO;
        private BigDecimal accruedEur = BigDecimal.ZERO;

        private void addGross(String currency, BigDecimal value) {
            if ("EUR".equalsIgnoreCase(currency)) {
                grossEur = grossEur.add(value);
            } else if ("HUF".equalsIgnoreCase(currency)) {
                grossHuf = grossHuf.add(value);
            }
        }

        private void addNet(String currency, BigDecimal value) {
            if ("EUR".equalsIgnoreCase(currency)) {
                netEur = netEur.add(value);
            } else if ("HUF".equalsIgnoreCase(currency)) {
                netHuf = netHuf.add(value);
            }
        }

        private void addPosition(
                String currency,
                BigDecimal gross,
                BigDecimal net,
                BigDecimal accrued
        ) {
            if ("EUR".equalsIgnoreCase(currency)) {
                grossEur = grossEur.add(gross);
                netEur = netEur.add(net);
                accruedEur = accruedEur.add(accrued);
            } else if ("HUF".equalsIgnoreCase(currency)) {
                grossHuf = grossHuf.add(gross);
                netHuf = netHuf.add(net);
                accruedHuf = accruedHuf.add(accrued);
            }
        }

        private Projection toProjection(
                BigDecimal cashHuf,
                BigDecimal cashEur,
                BigDecimal hufReinvestmentRate,
                BigDecimal eurReinvestmentRate,
                List<FutureBalanceCalculator.CashFlow> cashFlows
        ) {
            return new Projection(grossHuf, grossEur, netHuf, netEur,
                    accruedHuf, accruedEur, cashHuf, cashEur,
                    hufReinvestmentRate, eurReinvestmentRate, cashFlows);
        }
    }
}
