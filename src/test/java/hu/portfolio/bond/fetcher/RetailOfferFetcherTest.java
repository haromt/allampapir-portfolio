package hu.portfolio.bond.fetcher;

import org.junit.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RetailOfferFetcherTest {
    @Test
    public void parsesCurrentOffersAndRanksByEffectiveYieldWithinCurrency() throws Exception {
        LocalDate today = LocalDate.of(2026, 12, 24);
        String escapedAccent = "\\" + "u00c1";
        String json = """
                {"data":{"data":{
                  "1":{"underIssue":true,"name":"2029/Q2","type":"FixM%sP","rate":"5,50 %%","ehm":"5,62 %%","duration":"3 év","maturity":"2029-10-25","validFrom":"2026.10.01","validTo":null},
                  "2":{"underIssue":true,"name":"2032/R1","type":"BM%sP","rate":"5,25 %%","ehm":null,"duration":"6 év","maturity":"2032-06-22","validFrom":"2026.12.22","validTo":"2027-03-21"},
                  "3":{"underIssue":true,"name":"2029/U_EUR","type":"EM%sP","rate":"2,642 %%","ehm":null,"duration":"4 év","maturity":"2029-10-25","validFrom":"2026.10.25","validTo":"2027-01-24"},
                  "4":{"underIssue":false,"name":"2027/OLD","type":"FixM%sP","rate":"9,00 %%","ehm":"9,00 %%","duration":"1 év","maturity":"2027-01-01","validFrom":"2025.01.01","validTo":"2026-01-01"},
                  "5":{"underIssue":true,"name":"2033/R2","type":"BM%sP","rate":"5,25 %%","ehm":null,"duration":"6 év","maturity":"2033-06-22","validFrom":"2026.12.22","validTo":"2027-03-21"}
                }}}
                """.formatted(escapedAccent, escapedAccent, escapedAccent, escapedAccent, escapedAccent);

        List<RetailOfferFetcher.Offer> parsed = RetailOfferFetcher.parseOffers(json, today);
        List<RetailOfferFetcher.Offer> ranked = RetailOfferFetcher.rankOffers(parsed);

        assertEquals(4, ranked.size());
        RetailOfferFetcher.Offer fixMap = ranked.get(0);
        assertEquals("FixMÁP", fixMap.type());
        assertEquals(new BigDecimal("5.62"), fixMap.rankingYield());
        assertEquals(1, fixMap.rank());
        assertEquals(3, fixMap.rankCount());
        assertEquals(5, fixMap.score());
        assertFalse(fixMap.variableRate());

        RetailOfferFetcher.Offer bmap = ranked.get(1);
        assertEquals("BMÁP", bmap.type());
        assertEquals(new BigDecimal("5.25"), bmap.rankingYield());
        assertTrue(bmap.variableRate());
        assertEquals(2, bmap.rank());
        assertEquals(3, bmap.score());
        assertEquals(2, ranked.get(2).rank());
        assertEquals(3, ranked.get(2).score());
        assertEquals("EUR", ranked.get(3).currency());
        assertEquals(1, ranked.get(3).rankCount());
    }
}
