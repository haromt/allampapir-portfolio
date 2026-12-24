package hu.portfolio.bond.service;

import hu.portfolio.bond.model.CashBalance;
import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.MarketPrice;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;
import org.junit.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class PortfolioForecastCalculatorTest {
    @Test
    public void updatesSummaryValuesAfterCouponPayment() {
        Security security = new Security("TEST-FIXMAP", "Test bond", "FIXMAP", "HUF",
                BigDecimal.ONE, LocalDate.of(2024, 1, 1), LocalDate.of(2027, 9, 1),
                new BigDecimal("0.01"), "ACT/365");
        CouponPeriod currentPeriod = new CouponPeriod(
                null, security.isin(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2027, 3, 1), new BigDecimal("0.12")
        );
        CouponPeriod nextPeriod = new CouponPeriod(
                null, security.isin(), LocalDate.of(2027, 3, 1),
                LocalDate.of(2027, 6, 1), new BigDecimal("0.10")
        );
        Transaction buy = new Transaction(null, security.isin(), LocalDate.of(2026, 11, 30),
                "BUY", new BigDecimal("1000"), new BigDecimal("100"),
                BigDecimal.ZERO, new BigDecimal("1000"));

        PortfolioForecastCalculator.Projection projection = PortfolioForecastCalculator.project(
                List.of(security),
                List.of(buy),
                Map.of(security.isin(), List.of(currentPeriod, nextPeriod)),
                Map.of(),
                List.of(new CashBalance("HUF", new BigDecimal("100"), LocalDate.of(2026, 12, 1))),
                LocalDate.of(2026, 12, 24),
                LocalDate.of(2027, 3, 1)
        );

        assertEquals(new BigDecimal("1131.78"), projection.grossHuf());
        assertEquals(new BigDecimal("1121.78"), projection.netHuf());
        assertEquals(BigDecimal.ZERO, projection.accruedHuf());
        assertEquals(new BigDecimal("131.78"), projection.cashHuf());
    }

    @Test
    public void keepsMaturedPrincipalInNetPortfolioValue() {
        Security security = new Security("TEST-MATURITY", "Test bond", "FIXMAP", "HUF",
                BigDecimal.ONE, LocalDate.of(2024, 1, 1), LocalDate.of(2027, 3, 1),
                new BigDecimal("0.01"), "ACT/365");
        CouponPeriod period = new CouponPeriod(
                null, security.isin(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2027, 3, 1), new BigDecimal("0.12")
        );
        Transaction buy = new Transaction(null, security.isin(), LocalDate.of(2026, 11, 30),
                "BUY", new BigDecimal("1000"), new BigDecimal("100"),
                BigDecimal.ZERO, new BigDecimal("1000"));

        PortfolioForecastCalculator.Projection projection = PortfolioForecastCalculator.project(
                List.of(security),
                List.of(buy),
                Map.of(security.isin(), List.of(period)),
                Map.of(),
                List.of(new CashBalance("HUF", new BigDecimal("100"), LocalDate.of(2026, 12, 1))),
                LocalDate.of(2026, 12, 24),
                LocalDate.of(2027, 3, 1)
        );

        assertEquals(new BigDecimal("1131.78"), projection.grossHuf());
        assertEquals(new BigDecimal("1131.78"), projection.netHuf());
        assertEquals(BigDecimal.ZERO, projection.accruedHuf());
    }

    @Test
    public void usesImportedWebKincstarPriceForTheValuationDate() {
        Security security = new Security("TEST-PRICE", "Test bond", "FIXMAP", "HUF",
                BigDecimal.ONE, LocalDate.of(2024, 1, 1), LocalDate.of(2027, 9, 1),
                new BigDecimal("0.01"), "ACT/365");
        CouponPeriod period = new CouponPeriod(
                null, security.isin(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2027, 3, 1), new BigDecimal("0.12")
        );
        Transaction buy = new Transaction(null, security.isin(), LocalDate.of(2026, 11, 30),
                "BUY", new BigDecimal("1000"), new BigDecimal("100"),
                BigDecimal.ZERO, new BigDecimal("1000"));
        LocalDate valuationDate = LocalDate.of(2026, 12, 24);

        PortfolioForecastCalculator.Projection projection = PortfolioForecastCalculator.project(
                List.of(security),
                List.of(buy),
                Map.of(security.isin(), List.of(period)),
                Map.of(security.isin(), new MarketPrice(
                        security.isin(), valuationDate, new BigDecimal("99.5911")
                )),
                List.of(new CashBalance("HUF", new BigDecimal("100"), valuationDate)),
                valuationDate,
                valuationDate
        );

        assertEquals(new BigDecimal("1096"), projection.grossHuf());
        assertEquals(new BigDecimal("1096"), projection.netHuf());
        assertEquals(new BigDecimal("8"), projection.accruedHuf());
    }

    @Test
    public void doesNotCountTransactionsAfterProjectionStartDate() {
        Security security = new Security("TEST-FUTURE-TX", "Test bond", "FIXMAP", "HUF",
                BigDecimal.ONE, LocalDate.of(2024, 1, 1), LocalDate.of(2027, 9, 1),
                BigDecimal.ZERO, "ACT/365");
        Transaction futureBuy = new Transaction(null, security.isin(), LocalDate.of(2027, 1, 1),
                "BUY", new BigDecimal("1000"), new BigDecimal("100"),
                BigDecimal.ZERO, new BigDecimal("1000"));
        LocalDate asOfDate = LocalDate.of(2026, 12, 24);

        PortfolioForecastCalculator.Projection projection = PortfolioForecastCalculator.project(
                List.of(security),
                List.of(futureBuy),
                Map.of(),
                Map.of(),
                List.of(new CashBalance("HUF", new BigDecimal("100"), asOfDate)),
                asOfDate,
                asOfDate
        );

        assertEquals(new BigDecimal("100"), projection.grossHuf());
        assertEquals(new BigDecimal("100"), projection.netHuf());
    }
}
