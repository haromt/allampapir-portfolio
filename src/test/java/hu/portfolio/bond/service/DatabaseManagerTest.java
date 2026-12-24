package hu.portfolio.bond.service;

import hu.portfolio.bond.db.DatabaseManager;
import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.MarketPrice;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DatabaseManagerTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void replacingCurrentPeriodLeavesHistoricalCouponRatesUnchanged() throws Exception {
        DatabaseManager db = newDatabase("periods.db");
        String isin = "TEST-PERIODS";
        db.insertSecurity(security(isin));
        CouponPeriod historical = new CouponPeriod(null, isin,
                LocalDate.of(2024, 1, 1), LocalDate.of(2025, 1, 1), new BigDecimal("0.05"));
        db.insertCouponPeriod(historical);
        db.insertCouponPeriod(new CouponPeriod(null, isin,
                LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 1), new BigDecimal("0.06")));

        db.replaceCurrentCouponPeriod(new CouponPeriod(null, isin,
                LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 1), new BigDecimal("0.07")));

        List<CouponPeriod> periods = db.getPeriodsForIsin(isin);
        assertEquals(2, periods.size());
        assertEquals(new BigDecimal("0.05"), periods.get(0).annualRate());
        assertEquals(new BigDecimal("0.07"), periods.get(1).annualRate());
    }

    @Test
    public void failedTransactionBatchRollsBackAllRows() throws Exception {
        DatabaseManager db = newDatabase("transactions.db");
        Transaction valid = transaction("TEST-PERIODS");
        Transaction missingSecurity = transaction("MISSING-SECURITY");

        try {
            db.insertTransactionsIfAbsent(List.of(valid, missingSecurity));
        } catch (RuntimeException expected) {
            assertEquals(0, db.getAllTransactions().size());
            return;
        }
        throw new AssertionError("Expected foreign-key violation");
    }

    @Test
    public void failedMarketPriceBatchRollsBackAllRows() throws Exception {
        DatabaseManager db = newDatabase("prices.db");
        LocalDate date = LocalDate.of(2026, 12, 24);
        try {
            db.upsertMarketPrices(List.of(
                    new MarketPrice("TEST-PERIODS", date, new BigDecimal("99.5")),
                    new MarketPrice("MISSING-SECURITY", date, new BigDecimal("100"))
            ));
        } catch (RuntimeException expected) {
            assertEquals(0, db.getMarketPricesForDate(date).size());
            return;
        }
        throw new AssertionError("Expected foreign-key violation");
    }

    @Test
    public void failedOfficialDataBatchRollsBackMaturityAndCouponChanges() throws Exception {
        DatabaseManager db = newDatabase("official-data.db");
        LocalDate originalMaturity = LocalDate.of(2028, 1, 1);
        CouponPeriod invalidPeriod = new CouponPeriod(null, "MISSING-SECURITY",
                LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1), new BigDecimal("0.06"));

        try {
            db.applyBondDataUpdates(Map.of("TEST-PERIODS", LocalDate.of(2029, 1, 1)),
                    List.of(invalidPeriod));
        } catch (RuntimeException expected) {
            assertEquals(originalMaturity, db.getAllSecurities().get(0).maturityDate());
            assertEquals(0, db.getPeriodsForIsin("TEST-PERIODS").size());
            return;
        }
        throw new AssertionError("Expected foreign-key violation");
    }

    @Test
    public void migratesUnversionedDatabaseWithoutLosingData() throws Exception {
        DatabaseManager db = newDatabase("legacy.db");
        db.insertTransaction(transaction("TEST-PERIODS"));
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db.getDatabasePath());
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA user_version = 0");
        }

        DatabaseManager migrated = new DatabaseManager(db.getDatabasePath());

        assertEquals(1, migrated.getAllTransactions().size());
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + migrated.getDatabasePath());
             Statement statement = connection.createStatement();
             var rs = statement.executeQuery("PRAGMA user_version")) {
            rs.next();
             assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    public void firstRunSeedsRequestedDemoPortfolioAndKeepsDemoMarkerAcrossLaunches() throws Exception {
        File databaseFile = new File(temporaryFolder.newFolder(), "first-run.db");
        DatabaseManager firstRun = new DatabaseManager(databaseFile.toPath(), true);

        assertTrue(firstRun.wasCreatedOnFirstRun());
        assertTrue(firstRun.isDemoData());
        assertEquals(4, firstRun.getAllSecurities().size());
        assertEquals(4, firstRun.getAllTransactions().size());
        assertTrue(firstRun.getCashBalances().isEmpty());
        assertEquals(new BigDecimal("100.0000"),
                firstRun.getMarketPricesForDate(LocalDate.now()).get("2036/I1").valuationPricePct());
        assertEquals(new BigDecimal("0.0550"), firstRun.getPeriodsForIsin("2029/Q2").get(0).annualRate());
        assertEquals(new BigDecimal("0.0525"), firstRun.getPeriodsForIsin("2032/R1").get(0).annualRate());
        assertEquals(new BigDecimal("0.0450"), firstRun.getPeriodsForIsin("2036/I1").get(0).annualRate());
        assertEquals(new BigDecimal("0.02642"), firstRun.getPeriodsForIsin("2029/U_EUR").get(0).annualRate());
        for (Security security : firstRun.getAllSecurities()) {
            BigDecimal held = BondCalculator.calculateHeldFaceValue(
                    firstRun.getAllTransactions(), security.isin(), LocalDate.now());
            CouponPeriod currentPeriod = CouponPeriodResolver.resolveCurrentPeriod(
                    security, firstRun.getPeriodsForIsin(security.isin()), null, LocalDate.now()
            ).orElseThrow();
            var position = BondCalculator.evaluatePosition(
                    security, List.of(currentPeriod), held, LocalDate.now());
            assertTrue(position.currentAnnualRatePct().signum() > 0);
        }

        DatabaseManager nextRun = new DatabaseManager(databaseFile.toPath(), true);
        assertFalse(nextRun.wasCreatedOnFirstRun());
        assertTrue(nextRun.isDemoData());
        assertEquals(4, nextRun.getAllTransactions().size());
    }

    @Test
    public void upgradesLegacyDemoDataAndLeavesRegularCashUnchanged() throws Exception {
        File databaseFile = new File(temporaryFolder.newFolder(), "demo-upgrade.db");
        new DatabaseManager(databaseFile.toPath(), true);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
             Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM transactions");
            statement.execute("DELETE FROM coupon_periods");
            statement.execute("DELETE FROM market_prices");
            statement.execute("DELETE FROM daily_prices");
            statement.execute("DELETE FROM securities");
            statement.execute("""
                    INSERT INTO securities(isin, name, bond_type, currency, face_value, issue_date, maturity_date,
                                           redemption_fee_pct, day_count_conv)
                    VALUES('DEMO-DKJ241018', 'DKJ241018', 'DKJ', 'HUF', '1',
                           '2023-10-18', '2024-10-18', '0.0100', 'ACT/365')
                    """);
            statement.execute("INSERT INTO transactions(isin, tx_date, tx_type, quantity, clean_price_pct, "
                    + "accrued_interest, total_amount) VALUES('DEMO-DKJ241018', '"
                    + LocalDate.now() + "', 'BUY', '110000', '100.00', '0', '110000')");
            statement.execute("INSERT INTO cash_balances(currency, amount, as_of_date) VALUES('EUR', '152.00', '"
                    + LocalDate.now() + "')");
            statement.execute("UPDATE app_metadata SET value = '1' WHERE key = 'demo_data_version'");
        }

        DatabaseManager upgraded = new DatabaseManager(databaseFile.toPath());

        assertTrue(upgraded.getCashBalances().isEmpty());
        assertTrue(upgraded.isDemoData());
        assertEquals(4, upgraded.getAllSecurities().size());
        assertEquals(4, upgraded.getAllTransactions().size());
        assertTrue(upgraded.getAllSecurities().stream().noneMatch(
                security -> security.isin().startsWith("DEMO-")));

        DatabaseManager regularDatabase = newDatabase("regular.db");
        regularDatabase.updateCashBalance("EUR", new BigDecimal("152.00"), LocalDate.now());
        DatabaseManager reopenedRegularDatabase = new DatabaseManager(regularDatabase.getDatabasePath());
        assertEquals(new BigDecimal("152.00"), reopenedRegularDatabase.getCashBalances().get(0).amount());
    }

    @Test
    public void removesEurCashFromVersionThreeDemoDatabase() throws Exception {
        File databaseFile = new File(temporaryFolder.newFolder(), "demo-v3.db");
        DatabaseManager db = new DatabaseManager(databaseFile.toPath(), true);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO cash_balances(currency, amount, as_of_date) VALUES('EUR', '330.00', '"
                    + LocalDate.now() + "')");
            statement.execute("UPDATE app_metadata SET value = '3' WHERE key = 'demo_data_version'");
        }

        DatabaseManager upgraded = new DatabaseManager(databaseFile.toPath());

        assertTrue(upgraded.getCashBalances().isEmpty());
        assertEquals(4, upgraded.getAllSecurities().size());
        assertEquals(4, upgraded.getAllTransactions().size());
        assertTrue(upgraded.isDemoData());
    }

    @Test
    public void backupAndRestorePreserveDataAndKeepAutomaticSafetyBackup() throws Exception {
        DatabaseManager db = newDatabase("active.db");
        java.nio.file.Path backup = temporaryFolder.newFolder().toPath().resolve("saved.db");
        db.insertTransaction(transaction("TEST-PERIODS"));
        db.createBackup(backup);
        db.insertSecurity(security("SECOND-SECURITY"));

        java.nio.file.Path safetyBackup = db.restoreFrom(backup);

        assertEquals(1, db.getAllSecurities().size());
        assertEquals(1, db.getAllTransactions().size());
        assertTrue(Files.isRegularFile(safetyBackup));
        assertTrue(Files.isRegularFile(backup));
    }

    @Test
    public void invalidRestoreFileDoesNotChangeActiveDatabase() throws Exception {
        DatabaseManager db = newDatabase("invalid-restore.db");
        java.nio.file.Path invalidBackup = temporaryFolder.newFolder().toPath().resolve("not-a-db.db");
        Files.writeString(invalidBackup, "not a SQLite database", StandardCharsets.UTF_8);

        try {
            db.restoreFrom(invalidBackup);
        } catch (java.io.IOException expected) {
            assertEquals(1, db.getAllSecurities().size());
            return;
        }
        throw new AssertionError("Expected invalid backup to be rejected");
    }

    private DatabaseManager newDatabase(String filename) throws Exception {
        DatabaseManager db = new DatabaseManager(
                new File(temporaryFolder.newFolder(), filename).toPath()
        );
        db.insertSecurity(security("TEST-PERIODS"));
        return db;
    }

    private Security security(String isin) {
        return new Security(isin, "Test bond", "PMAP", "HUF",
                BigDecimal.ONE, LocalDate.of(2023, 1, 1), LocalDate.of(2028, 1, 1),
                BigDecimal.ZERO, "ACT/365");
    }

    private Transaction transaction(String isin) {
        return new Transaction(null, isin, LocalDate.of(2026, 12, 1), "BUY",
                new BigDecimal("100"), new BigDecimal("100"), BigDecimal.ZERO,
                new BigDecimal("100"));
    }
}
