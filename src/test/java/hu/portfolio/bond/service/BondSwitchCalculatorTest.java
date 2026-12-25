package hu.portfolio.bond.service;

import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.Security;
import org.junit.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BondSwitchCalculatorTest {
    private static final LocalDate AS_OF = LocalDate.of(2026, 1, 1);

    @Test
    public void estimatesSwitchBreakEvenAndWeightedPortfolioRate() {
        Security sourceSecurity = security("OLD", "FIXMAP", LocalDate.of(2028, 1, 1));
        Security targetSecurity = security("NEW", "FIXMAP", LocalDate.of(2029, 1, 1));
        BondSwitchCalculator.HeldPosition source = held(sourceSecurity, "100000", "100000", "5");

        BondSwitchCalculator.Result result = BondSwitchCalculator.calculate(
                source,
                new BigDecimal("1"),
                List.of(new BondSwitchCalculator.PortfolioHolding(
                        sourceSecurity, new BigDecimal("100000"), new BigDecimal("5")
                )),
                targetSecurity,
                List.of(),
                new BigDecimal("5"),
                new BigDecimal("7"),
                new BigDecimal("6"),
                new BigDecimal("100"),
                AS_OF,
                1
        );

        assertEquals(new BigDecimal("1000"), result.redemptionCost());
        assertEquals(new BigDecimal("99000"), result.purchaseBudget());
        assertNotNull(result.breakEvenDate());
        assertTrue(result.breakEvenDate().isAfter(AS_OF));
        assertEquals(new BigDecimal("5.0000"), result.weightedAverageBeforePct());
        assertEquals(new BigDecimal("6.0000"), result.weightedAverageAfterPct());
        assertTrue(result.differenceAtHorizon().signum() > 0);
    }

    @Test
    public void reportsNoBreakEvenWhenRateAdvantageDoesNotRecoverTheSwitchCost() {
        Security sourceSecurity = security("OLD-LOW", "FIXMAP", LocalDate.of(2030, 1, 1));
        Security targetSecurity = security("NEW-LOW", "FIXMAP", LocalDate.of(2031, 1, 1));

        BondSwitchCalculator.Result result = BondSwitchCalculator.calculate(
                held(sourceSecurity, "100000", "100000", "5"),
                new BigDecimal("1"),
                List.of(),
                targetSecurity,
                List.of(),
                new BigDecimal("5"),
                new BigDecimal("5.2"),
                new BigDecimal("5.2"),
                new BigDecimal("100"),
                AS_OF,
                2
        );

        assertNull(result.breakEvenDate());
        assertTrue(result.differenceAtHorizon().signum() < 0);
    }

    @Test
    public void accountsForAccruedInterestInTheTargetPurchasePrice() {
        Security sourceSecurity = security("OLD-ACCRUED", "FIXMAP", LocalDate.of(2028, 1, 1));
        Security targetSecurity = security("NEW-ACCRUED", "FIXMAP", LocalDate.of(2029, 1, 1));
        List<CouponPeriod> targetPeriods = List.of(new CouponPeriod(
                null, targetSecurity.isin(), LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 4, 1), new BigDecimal("0.07")
        ));

        BondSwitchCalculator.Result result = BondSwitchCalculator.calculate(
                held(sourceSecurity, "100000", "100000", "5"),
                new BigDecimal("1"),
                List.of(),
                targetSecurity,
                targetPeriods,
                new BigDecimal("5"),
                new BigDecimal("7"),
                new BigDecimal("7"),
                new BigDecimal("100"),
                LocalDate.of(2026, 2, 1),
                1
        );

        assertTrue(result.targetFaceValue().compareTo(new BigDecimal("99000")) < 0);
        assertEquals(new BigDecimal("99000"), result.purchaseBudget());
    }

    private BondSwitchCalculator.HeldPosition held(
            Security security,
            String face,
            String gross,
            String rate
    ) {
        return new BondSwitchCalculator.HeldPosition(
                security,
                new BigDecimal(face),
                new BigDecimal(gross),
                new BigDecimal(rate),
                List.of()
        );
    }

    private Security security(String isin, String type, LocalDate maturity) {
        return new Security(isin, isin, type, "HUF", BigDecimal.ONE,
                LocalDate.of(2025, 1, 1), maturity, new BigDecimal("0.01"), "ACT/365");
    }
}
