package hu.portfolio.bond.service;

import hu.portfolio.bond.db.DatabaseManager;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.LocalDate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PortfolioSnapshotImporterTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void snapshotReconcilesAllPositionsAndCanBeImportedRepeatedly() throws Exception {
        DatabaseManager db = newDatabase();
        LocalDate snapshotDate = LocalDate.of(2026, 6, 24);
        db.insertTransaction(transaction("TEST-ONE", "BUY", "1000"));
        db.insertTransaction(transaction("TEST-TWO", "BUY", "800"));
        File csv = csv("ISIN;Névérték\nTEST-ONE;2 500,50\n");

        PortfolioSnapshotImporter.ImportResult first =
                PortfolioSnapshotImporter.importSnapshot(csv, db, snapshotDate);
        PortfolioSnapshotImporter.ImportResult second =
                PortfolioSnapshotImporter.importSnapshot(csv, db, snapshotDate);

        assertEquals(2, first.adjustmentsAdded());
        assertEquals(2, first.positionsAdjusted());
        assertEquals(0, second.adjustmentsAdded());
        assertEquals(0, second.positionsAdjusted());
        assertEquals(new BigDecimal("2500.50"), held(db, "TEST-ONE", snapshotDate));
        assertEquals(BigDecimal.ZERO, held(db, "TEST-TWO", snapshotDate));
    }

    @Test
    public void rejectsInvalidSnapshotBeforeChangingAnyPositions() throws Exception {
        DatabaseManager db = newDatabase();
        db.insertTransaction(transaction("TEST-ONE", "BUY", "1000"));
        File csv = csv("ISIN;Névérték\nTEST-ONE;2000\nUNKNOWN;500\n");

        try {
            PortfolioSnapshotImporter.importSnapshot(csv, db, LocalDate.of(2026, 6, 24));
            fail("Expected unknown ISIN to be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("Ismeretlen ISIN"));
        }

        assertEquals(1, db.getAllTransactions().size());
        assertEquals(new BigDecimal("1000"), held(db, "TEST-ONE", LocalDate.of(2026, 6, 24)));
    }

    @Test
    public void successfulSnapshotImportReplacesDemoMarker() throws Exception {
        File databaseFile = new File(temporaryFolder.newFolder(), "demo.db");
        DatabaseManager db = new DatabaseManager(databaseFile.toPath(), true);
        LocalDate snapshotDate = LocalDate.now().plusDays(1);
        File csv = csv("ISIN;Névérték\n2029/Q2;110000\n");

        PortfolioSnapshotImporter.importSnapshot(csv, db, snapshotDate);

        assertFalse(db.isDemoData());
        assertEquals(BigDecimal.ZERO, held(db, "2032/R1", snapshotDate));
        assertEquals(new BigDecimal("110000"), held(db, "2029/Q2", snapshotDate));
    }

    private DatabaseManager newDatabase() throws Exception {
        File databaseFile = new File(temporaryFolder.newFolder(), "test.db");
        DatabaseManager db = new DatabaseManager(databaseFile.toPath());
        db.insertSecurity(new Security("TEST-ONE", "Test bond one", "FIXMAP", "HUF",
                BigDecimal.ONE, LocalDate.of(2025, 1, 1), LocalDate.of(2028, 1, 1),
                BigDecimal.ZERO, "ACT/365"));
        db.insertSecurity(new Security("TEST-TWO", "Test bond two", "FIXMAP", "HUF",
                BigDecimal.ONE, LocalDate.of(2025, 1, 1), LocalDate.of(2028, 1, 1),
                BigDecimal.ZERO, "ACT/365"));
        return db;
    }

    private Transaction transaction(String isin, String type, String amount) {
        BigDecimal value = new BigDecimal(amount);
        return new Transaction(null, isin, LocalDate.of(2025, 1, 1), type,
                value, new BigDecimal("100"), BigDecimal.ZERO, value);
    }

    private BigDecimal held(DatabaseManager db, String isin, LocalDate asOfDate) {
        return BondCalculator.calculateHeldFaceValue(db.getAllTransactions(), isin, asOfDate);
    }

    private File csv(String contents) throws Exception {
        File file = temporaryFolder.newFile("snapshot.csv");
        Files.writeString(file.toPath(), contents);
        return file;
    }
}
