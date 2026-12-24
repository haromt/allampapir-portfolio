package hu.portfolio.bond.service;

import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;
import org.junit.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class BondCalculatorTest {
    @Test
    public void calculatesActActAccrualAcrossLeapYearBoundary() {
        Security security = new Security("TEST-ACT-ACT", "Test bond", "PMAP", "HUF",
                BigDecimal.ONE, LocalDate.of(2023, 1, 1), LocalDate.of(2025, 1, 1),
                BigDecimal.ZERO, "ACT/ACT");
        CouponPeriod period = new CouponPeriod(null, security.isin(),
                LocalDate.of(2023, 12, 1), LocalDate.of(2024, 12, 1), new BigDecimal("0.10"));

        var position = BondCalculator.evaluatePosition(
                security, List.of(period), new BigDecimal("100000"), LocalDate.of(2024, 2, 1)
        );

        assertEquals(new BigDecimal("1696"), position.accruedInterest());
    }

    @Test
    public void holdingsIncludeOnlyTransactionsOnOrBeforeValuationDate() {
        String isin = "TEST-DATE";
        List<Transaction> transactions = List.of(
                transaction(isin, LocalDate.of(2026, 1, 1), "BUY", "100"),
                transaction(isin, LocalDate.of(2026, 1, 10), "SELL", "30"),
                transaction(isin, LocalDate.of(2026, 1, 20), "BUY", "50")
        );

        assertEquals(new BigDecimal("70"), BondCalculator.calculateHeldFaceValue(
                transactions, isin, LocalDate.of(2026, 1, 15)
        ));
    }

    private Transaction transaction(String isin, LocalDate date, String type, String quantity) {
        BigDecimal amount = new BigDecimal(quantity);
        return new Transaction(null, isin, date, type, amount, new BigDecimal("100"),
                BigDecimal.ZERO, amount);
    }
}
