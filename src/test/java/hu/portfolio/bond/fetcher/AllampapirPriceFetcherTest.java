package hu.portfolio.bond.fetcher;

import hu.portfolio.bond.model.CouponPeriod;
import org.junit.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public class AllampapirPriceFetcherTest {
    @Test
    public void importsPublishedMapPlusRateStepsAsCouponPeriods() {
        String name = "Magyar Állampapír Plusz 2031/M1";
        String json = """
                [
                  {"name":"Magyar Állampapír Plusz 2031/M1","type":"Magyar Állampapír Plusz","rate":"5,25",
                   "maturity":"2031-02-01","validFrom":"2026-02-01","validTo":"2027-01-31"},
                  {"name":"Magyar Állampapír Plusz 2031/M1","type":"MÁP+","rate":"5,50",
                   "maturity":"2031-02-01","validFrom":"2027-02-01","validTo":"2028-01-31"}
                ]
                """;

        AllampapirPriceFetcher.FetchedBondData result =
                new AllampapirPriceFetcher().parseJson(json, Set.of(name), LocalDate.of(2026, 12, 24));

        assertEquals(2, result.publishedCouponPeriods().get(name).size());
        assertEquals(new BigDecimal("0.0525"), result.currentCouponPeriods().get(name).annualRate());
        assertEquals(0, result.warnings().size());
        CouponPeriod nextPeriod = result.publishedCouponPeriods().get(name).get(1);
        assertEquals(LocalDate.of(2027, 2, 1), nextPeriod.startDate());
        assertEquals(LocalDate.of(2028, 2, 1), nextPeriod.endDate());
        assertEquals(new BigDecimal("0.0550"), nextPeriod.annualRate());
    }

    @Test
    public void importsFixMapAndEurMapCouponPeriods() {
        String json = """
                [
                  {"name":"2029/Q2","type":"FixMÁP","rate":"5.50",
                   "maturity":"2029-10-25","validFrom":"2026-10-01","validTo":"2027-01-24"},
                  {"name":"2029/U_EUR","type":"EMÁP","rate":"2.642",
                   "maturity":"2029-10-25","validFrom":"2026-10-25","validTo":"2027-01-24"}
                ]
                """;

        AllampapirPriceFetcher.FetchedBondData result =
                new AllampapirPriceFetcher().parseJson(json,
                        Set.of("2029/Q2", "2029/U_EUR"), LocalDate.of(2026, 12, 24));

        assertEquals(new BigDecimal("0.0550"), result.currentCouponPeriods().get("2029/Q2").annualRate());
        assertEquals(new BigDecimal("0.02642"), result.currentCouponPeriods().get("2029/U_EUR").annualRate());
    }
}
