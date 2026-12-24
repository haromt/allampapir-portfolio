package hu.portfolio.bond.service;

import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.Security;
import org.junit.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class CouponPeriodResolverTest {
    @Test
    public void resolvesFixedMapCouponDatesFromMaturityInsteadOfImportDate() {
        Security security = new Security(
                "FIXMAP-2028-Q2",
                "FixMÁP 2028/Q2",
                "FIXMAP",
                "HUF",
                BigDecimal.ONE,
                LocalDate.of(2026, 11, 30),
                LocalDate.of(2028, 4, 27),
                new BigDecimal("0.0100"),
                "ACT/365"
        );
        CouponPeriod importedPeriod = new CouponPeriod(
                null,
                security.isin(),
                LocalDate.of(2026, 11, 30),
                LocalDate.of(2029, 11, 30),
                new BigDecimal("0.0650")
        );

        CouponPeriod resolved = CouponPeriodResolver.resolveCurrentPeriod(
                security, List.of(importedPeriod), null, LocalDate.of(2026, 12, 24)
        ).orElseThrow();

        assertEquals(LocalDate.of(2026, 10, 27), resolved.startDate());
        assertEquals(LocalDate.of(2027, 1, 27), resolved.endDate());
        assertEquals(new BigDecimal("0.0650"), resolved.annualRate());
    }

    @Test
    public void prefersTheOfficialCouponPeriodWhenAvailable() {
        Security security = new Security(
                "PMAP-2028-J",
                "PMÁP 2028/J",
                "PMAP",
                "HUF",
                BigDecimal.ONE,
                LocalDate.of(2026, 11, 30),
                LocalDate.of(2028, 4, 20),
                new BigDecimal("0.0100"),
                "ACT/365"
        );
        CouponPeriod importedPeriod = new CouponPeriod(
                null,
                security.isin(),
                LocalDate.of(2026, 11, 30),
                LocalDate.of(2029, 11, 30),
                new BigDecimal("0.0500")
        );
        CouponPeriod officialPeriod = new CouponPeriod(
                null,
                security.isin(),
                LocalDate.of(2026, 4, 20),
                LocalDate.of(2027, 4, 20),
                new BigDecimal("0.0590")
        );

        CouponPeriod resolved = CouponPeriodResolver.resolveCurrentPeriod(
                security, List.of(importedPeriod), officialPeriod, LocalDate.of(2026, 12, 24)
        ).orElseThrow();

        assertEquals(officialPeriod, resolved);
    }
}
