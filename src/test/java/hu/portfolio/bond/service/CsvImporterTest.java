package hu.portfolio.bond.service;

import hu.portfolio.bond.db.DatabaseManager;
import hu.portfolio.bond.model.Security;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.LocalDate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;
import static org.junit.Assert.assertTrue;

public class CsvImporterTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void repeatedImportSkipsDuplicateTransactions() throws Exception {
        DatabaseManager db = newDatabase();
        File csv = csv("ISIN;Dátum;Típus;Mennyiség;Árfolyam%\n"
                + "TEST-CSV;2026.01.01;Vétel;1000;100\n");

        CsvImporter.ImportResult first = CsvImporter.importTransactions(csv, db);
        CsvImporter.ImportResult second = CsvImporter.importTransactions(csv, db);

        assertEquals(1, first.imported());
        assertEquals(0, first.duplicatesSkipped());
        assertEquals(0, second.imported());
        assertEquals(1, second.duplicatesSkipped());
        assertEquals(1, db.getAllTransactions().size());
    }

    @Test
    public void rejectsUnknownTransactionTypesBeforeWritingAnyRows() throws Exception {
        DatabaseManager db = newDatabase();
        File csv = csv("ISIN;Dátum;Típus;Mennyiség;Árfolyam%\n"
                + "TEST-CSV;2026.01.01;Vétel;1000;100\n"
                + "TEST-CSV;2026.01.02;OTHER;50;100\n");

        try {
            CsvImporter.importTransactions(csv, db);
            fail("Expected malformed CSV to be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("CSV sor 3"));
        }
        assertEquals(0, db.getAllTransactions().size());
    }

    @Test
    public void rejectsUnknownSecuritiesInsteadOfCreatingEstimatedSeries() throws Exception {
        DatabaseManager db = newDatabase();
        File csv = csv("ISIN;Dátum;Típus;Mennyiség;Árfolyam%\n"
                + "TEST-CSV;2026.01.01;Vétel;1000;100\n"
                + "MISSING-SERIES;2026.01.02;Vétel;50;100\n");

        try {
            CsvImporter.importTransactions(csv, db);
            fail("Expected unknown security to be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("Ismeretlen sorozat"));
        }
        assertEquals(1, db.getAllSecurities().size());
        assertEquals(0, db.getAllTransactions().size());
    }

    @Test
    public void rejectsHeaderlessCsvInsteadOfDroppingItsFirstTransaction() throws Exception {
        DatabaseManager db = newDatabase();
        File csv = csv("TEST-CSV;2026.01.01;Vétel;1000;100\n");

        try {
            CsvImporter.importTransactions(csv, db);
            fail("Expected a missing header to be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("fejléc"));
        }
        assertEquals(0, db.getAllTransactions().size());
    }

    @Test
    public void recognizesDocumentedEnglishCouponAndMaturityTypes() throws Exception {
        DatabaseManager db = newDatabase();
        File csv = csv("ISIN;Dátum;Típus;Mennyiség;Árfolyam%\n"
                + "TEST-CSV;2026.01.01;COUPON;10;100\n"
                + "TEST-CSV;2026.02.01;MATURITY;100;100\n");

        CsvImporter.ImportResult result = CsvImporter.importTransactions(csv, db);

        assertEquals(2, result.imported());
        assertEquals("COUPON", db.getAllTransactions().get(1).txType());
        assertEquals("MATURITY", db.getAllTransactions().get(0).txType());
    }

    private DatabaseManager newDatabase() throws Exception {
        File databaseFile = new File(temporaryFolder.newFolder(), "test.db");
        DatabaseManager db = new DatabaseManager(databaseFile.toPath());
        db.insertSecurity(new Security("TEST-CSV", "Test bond", "FIXMAP", "HUF",
                BigDecimal.ONE, LocalDate.of(2025, 1, 1), LocalDate.of(2028, 1, 1),
                BigDecimal.ZERO, "ACT/365"));
        return db;
    }

    private File csv(String contents) throws Exception {
        File file = temporaryFolder.newFile("transactions.csv");
        Files.writeString(file.toPath(), contents);
        return file;
    }
}
