package hu.portfolio.bond.service;

import hu.portfolio.bond.model.CashBalance;
import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;
import org.junit.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class FutureBalanceCalculatorTest {
    @Test
    public void addsCouponAndPrincipalToCashOnMaturity() {
        Security security = security("FIXMAP", LocalDate.of(2027, 3, 1));
        CouponPeriod currentPeriod = new CouponPeriod(
                null, security.isin(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2027, 3, 1), new BigDecimal("0.12")
        );
        Transaction buy = transaction(security, "1000");

        FutureBalanceCalculator.Projection projection = FutureBalanceCalculator.project(
                List.of(security),
                List.of(buy),
                Map.of(security.isin(), List.of(currentPeriod)),
                List.of(new CashBalance("HUF", new BigDecimal("100"), LocalDate.of(2026, 12, 1))),
                LocalDate.of(2026, 12, 24),
                LocalDate.of(2027, 3, 1)
        );

        assertEquals(new BigDecimal("1131.78"), projection.hufCash());
        assertEquals(BigDecimal.ZERO, projection.eurCash());
        assertEquals(List.of(new FutureBalanceCalculator.CashFlow(
                LocalDate.of(2027, 3, 1),
                "HUF",
                new BigDecimal("29.59"),
                new BigDecimal("1000")
        )), projection.cashFlows());
    }

    @Test
    public void reinvestsExistingCashAtThePortfolioWeightedRate() {
        Security security = security("FIXMAP", LocalDate.of(2028, 3, 1));
        CouponPeriod currentPeriod = new CouponPeriod(
                null, security.isin(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2027, 3, 1), new BigDecimal("0.12")
        );

        FutureBalanceCalculator.Projection projection = FutureBalanceCalculator.project(
                List.of(security),
                List.of(transaction(security, "1000")),
                Map.of(security.isin(), List.of(currentPeriod)),
                List.of(new CashBalance("HUF", new BigDecimal("100"), LocalDate.of(2026, 12, 1))),
                LocalDate.of(2026, 12, 24),
                LocalDate.of(2027, 1, 24)
        );

        assertEquals(new BigDecimal("101.00"), projection.hufCash());
        assertEquals(new BigDecimal("0.120000000000"), projection.hufReinvestmentRate());
    }

    @Test
    public void reinvestsCouponAfterItsPaymentDate() {
        Security security = security("FIXMAP", LocalDate.of(2027, 9, 1));
        CouponPeriod currentPeriod = new CouponPeriod(
                null, security.isin(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2027, 3, 1), new BigDecimal("0.12")
        );
        CouponPeriod nextPeriod = new CouponPeriod(
                null, security.isin(), LocalDate.of(2027, 3, 1),
                LocalDate.of(2027, 6, 1), new BigDecimal("0.10")
        );

        FutureBalanceCalculator.Projection projection = FutureBalanceCalculator.project(
                List.of(security),
                List.of(transaction(security, "1000")),
                Map.of(security.isin(), List.of(currentPeriod, nextPeriod)),
                List.of(),
                LocalDate.of(2026, 12, 24),
                LocalDate.of(2027, 4, 1)
        );

        assertEquals(new BigDecimal("29.89"), projection.hufCash());
    }

    @Test
    public void calculatesWeightedReinvestmentRatesSeparatelyForEachCurrency() {
        Security hufSecurityOne = security("FIXMAP", LocalDate.of(2028, 3, 1));
        Security hufSecurityTwo = new Security("TEST-FIXMAP-2", "Second test bond", "FIXMAP", "HUF",
                BigDecimal.ONE, LocalDate.of(2024, 1, 1), LocalDate.of(2028, 3, 1),
                BigDecimal.ZERO, "ACT/365");
        Security eurSecurity = new Security("TEST-EMAP", "Euro test bond", "EMAP", "EUR",
                BigDecimal.ONE, LocalDate.of(2024, 1, 1), LocalDate.of(2028, 12, 1),
                BigDecimal.ZERO, "ACT/365");
        LocalDate asOfDate = LocalDate.of(2026, 12, 24);
        CouponPeriod hufPeriodOne = new CouponPeriod(
                null, hufSecurityOne.isin(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2027, 3, 1), new BigDecimal("0.12")
        );
        CouponPeriod hufPeriodTwo = new CouponPeriod(
                null, hufSecurityTwo.isin(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2027, 3, 1), new BigDecimal("0.06")
        );
        CouponPeriod eurPeriod = new CouponPeriod(
                null, eurSecurity.isin(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2027, 12, 1), new BigDecimal("0.03")
        );

        FutureBalanceCalculator.Projection projection = FutureBalanceCalculator.project(
                List.of(hufSecurityOne, hufSecurityTwo, eurSecurity),
                List.of(transaction(hufSecurityOne, "1000"),
                        transaction(hufSecurityTwo, "1000"),
                        transaction(eurSecurity, "1000")),
                Map.of(
                        hufSecurityOne.isin(), List.of(hufPeriodOne),
                        hufSecurityTwo.isin(), List.of(hufPeriodTwo),
                        eurSecurity.isin(), List.of(eurPeriod)
                ),
                List.of(new CashBalance("HUF", new BigDecimal("100"), asOfDate),
                        new CashBalance("EUR", new BigDecimal("100"), asOfDate)),
                asOfDate,
                LocalDate.of(2027, 1, 24)
        );

        assertEquals(new BigDecimal("100.75"), projection.hufCash());
        assertEquals(new BigDecimal("100.25"), projection.eurCash());
        assertEquals(new BigDecimal("0.090000000000"), projection.hufReinvestmentRate());
        assertEquals(new BigDecimal("0.030000000000"), projection.eurReinvestmentRate());
    }

    @Test
    public void usesPublishedFutureRatePeriodForTheNextCoupon() {
        Security security = security("FIXMAP", LocalDate.of(2027, 9, 1));
        CouponPeriod currentPeriod = new CouponPeriod(
                null, security.isin(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2027, 3, 1), new BigDecimal("0.12")
        );
        CouponPeriod nextPeriod = new CouponPeriod(
                null, security.isin(), LocalDate.of(2027, 3, 1),
                LocalDate.of(2027, 6, 1), new BigDecimal("0.10")
        );

        FutureBalanceCalculator.Projection projection = FutureBalanceCalculator.project(
                List.of(security),
                List.of(transaction(security, "1000")),
                Map.of(security.isin(), List.of(currentPeriod, nextPeriod)),
                List.of(new CashBalance("HUF", new BigDecimal("100"), LocalDate.of(2026, 12, 1))),
                LocalDate.of(2026, 12, 24),
                LocalDate.of(2027, 6, 1)
        );

        assertEquals(new BigDecimal("161.07"), projection.hufCash());
    }

    @Test
    public void usesPublishedMapPlusStepRatesInTheForecast() {
        Security security = security("MAPP", LocalDate.of(2028, 2, 1));
        CouponPeriod currentPeriod = new CouponPeriod(
                null, security.isin(), LocalDate.of(2026, 2, 1),
                LocalDate.of(2027, 2, 1), new BigDecimal("0.05")
        );
        CouponPeriod nextPeriod = new CouponPeriod(
                null, security.isin(), LocalDate.of(2027, 2, 1),
                LocalDate.of(2028, 2, 1), new BigDecimal("0.06")
        );

        FutureBalanceCalculator.Projection projection = FutureBalanceCalculator.project(
                List.of(security),
                List.of(transaction(security, "100000")),
                Map.of(security.isin(), List.of(currentPeriod, nextPeriod)),
                List.of(),
                LocalDate.of(2026, 12, 24),
                LocalDate.of(2028, 2, 1)
        );

        assertEquals(new BigDecimal("111255.81"), projection.hufCash());
    }

    private Security security(String type, LocalDate maturity) {
        return new Security("TEST-" + type, "Test bond", type, "HUF",
                BigDecimal.ONE, LocalDate.of(2024, 1, 1), maturity,
                BigDecimal.ZERO, "ACT/365");
    }

    private Transaction transaction(Security security, String quantity) {
        BigDecimal faceValue = new BigDecimal(quantity);
        return new Transaction(null, security.isin(), LocalDate.of(2026, 11, 30),
                "BUY", faceValue, new BigDecimal("100"), BigDecimal.ZERO, faceValue);
    }
}
