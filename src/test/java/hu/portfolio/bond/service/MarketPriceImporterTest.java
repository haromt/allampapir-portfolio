package hu.portfolio.bond.service;

import hu.portfolio.bond.model.Security;
import org.junit.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class MarketPriceImporterTest {
    @Test
    public void importsWebKincstarValuationRowsBySecurityName() {
        Security security = new Security("TEST-ISIN", "Fix Magyar Állampapír 2028/Q2",
                "FIXMAP", "HUF", BigDecimal.ONE, LocalDate.of(2024, 1, 1),
                LocalDate.of(2028, 4, 27), new BigDecimal("0.01"), "ACT/365");
        LocalDate quoteDate = LocalDate.now().minusDays(1);
        String statement = "Megnevezés\tNévérték\tDevizanem\tPiaci érték\tÉrtékelési árfolyam\n"
                + "Fix Magyar Állampapír 2028/Q2\t3 134 527\tHUF\t3 137 508\t100.0951%";

        var result = MarketPriceImporter.parseWithReport(
                statement, List.of(security), quoteDate
        );

        assertEquals(1, result.prices().size());
        assertEquals(1, result.ignoredLines());
        assertEquals(security.isin(), result.prices().get(0).isin());
        assertEquals(new BigDecimal("100.0951"), result.prices().get(0).valuationPricePct());
        assertEquals(quoteDate, result.prices().get(0).priceDate());
    }

    @Test
    public void reportsNonPriceLinesButRejectsMalformedKnownBondRows() {
        Security security = security();
        LocalDate quoteDate = LocalDate.now().minusDays(1);
        String statement = "Értékpapír-számla\t\t\t\t\n"
                + "Megnevezés\tNévérték\tDevizanem\tPiaci érték\tÉrtékelési árfolyam\n"
                + "Fix Magyar Állampapír 2028/Q2\t3 134 527\tHUF\t3 137 508\t100.0951%\n"
                + "Szabad pénzegyenleg\t302 806\tHUF\t302 806\t";

        var result = MarketPriceImporter.parseWithReport(
                statement, List.of(security), quoteDate
        );
        assertEquals(1, result.prices().size());
        assertEquals(3, result.ignoredLines());

        String malformed = statement.replace("100.0951%", "");
        assertThrows(IllegalArgumentException.class, () -> MarketPriceImporter.parseWithReport(
                malformed, List.of(security), quoteDate
        ));
    }

    @Test
    public void rejectsUnknownBondRowsAndFutureQuoteDates() {
        Security security = security();
        LocalDate quoteDate = LocalDate.now().minusDays(1);
        String unknownBond = "Unknown State Bond\t1000\tHUF\t1000\t100%";
        assertThrows(IllegalArgumentException.class, () -> MarketPriceImporter.parseWithReport(
                unknownBond, List.of(security), quoteDate
        ));
        assertThrows(IllegalArgumentException.class, () -> MarketPriceImporter.parseWithReport(
                "Fix Magyar Állampapír 2028/Q2\t1000\tHUF\t1000\t100%",
                List.of(security), LocalDate.now().plusDays(1)
        ));
    }

    @Test
    public void rejectsDuplicateSecurityQuotesInOneImport() {
        Security security = security();
        LocalDate quoteDate = LocalDate.now().minusDays(1);
        String repeatedQuote = "Fix Magyar Állampapír 2028/Q2\t1000\tHUF\t1000\t100%";
        assertThrows(IllegalArgumentException.class, () -> MarketPriceImporter.parseWithReport(
                repeatedQuote + "\n" + repeatedQuote,
                List.of(security), quoteDate
        ));
    }

    private Security security() {
        return new Security("TEST-ISIN", "Fix Magyar Állampapír 2028/Q2",
                "FIXMAP", "HUF", BigDecimal.ONE, LocalDate.of(2024, 1, 1),
                LocalDate.of(2028, 4, 27), new BigDecimal("0.01"), "ACT/365");
    }
}
