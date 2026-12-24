package hu.portfolio.bond.db;

import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.CashBalance;
import hu.portfolio.bond.model.MarketPrice;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;

import java.math.BigDecimal;
import java.sql.*;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DatabaseManager {
    private static final int CURRENT_SCHEMA_VERSION = 2;
    private static final DateTimeFormatter BACKUP_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private final Path databasePath;
    private final String dbUrl;
    private final boolean createdOnFirstRun;

    public DatabaseManager() {
        this(Path.of("portfolio.db"), true);
    }

    public DatabaseManager(Path databasePath) {
        this(databasePath, false);
    }

    public DatabaseManager(Path databasePath, boolean seedDemoDataIfNew) {
        boolean databaseDidNotExist = !Files.exists(databasePath);
        this.databasePath = databasePath.toAbsolutePath().normalize();
        this.dbUrl = "jdbc:sqlite:" + this.databasePath;
        this.createdOnFirstRun = seedDemoDataIfNew && databaseDidNotExist;
        try {
            Path parent = this.databasePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException("Az adatbázis könyvtára nem hozható létre: " + this.databasePath, e);
        }
        initSchema();
        if (createdOnFirstRun) {
            seedDemoData();
        } else {
            migrateExistingDemoData();
        }
    }

    public Path getDatabasePath() {
        return databasePath;
    }

    public boolean wasCreatedOnFirstRun() {
        return createdOnFirstRun;
    }

    public boolean isDemoData() {
        String sql = "SELECT value FROM app_metadata WHERE key = 'demo_data'";
        try (Connection conn = connect(); Statement statement = conn.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            return rs.next() && Boolean.parseBoolean(rs.getString("value"));
        } catch (SQLException e) {
            throw new RuntimeException("A demoadat-állapot lekérdezése nem sikerült.", e);
        }
    }

    private Connection connect() throws SQLException {
        Connection connection = DriverManager.getConnection(dbUrl);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            return connection;
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
    }
    
    public void applyBondDataUpdates(Map<String, LocalDate> maturityDates, List<CouponPeriod> periods) {
        String maturitySql = "UPDATE securities SET maturity_date = ? WHERE isin = ?";
        try (Connection conn = connect()) {
            conn.setAutoCommit(false);
            try (PreparedStatement maturityUpdate = conn.prepareStatement(maturitySql)) {
                for (Map.Entry<String, LocalDate> entry : maturityDates.entrySet()) {
                    if (entry.getValue() == null) continue;
                    maturityUpdate.setString(1, entry.getValue().toString());
                    maturityUpdate.setString(2, entry.getKey());
                    maturityUpdate.addBatch();
                }
                maturityUpdate.executeBatch();
                for (CouponPeriod period : periods) {
                    replaceCurrentCouponPeriod(conn, period);
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException("A kamatadatok mentése nem sikerült; az adatbázis változatlan maradt.", e);
        }
    }

    private void initSchema() {
        String createSecurities = """
            CREATE TABLE IF NOT EXISTS securities (
                isin TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                bond_type TEXT NOT NULL,
                currency TEXT DEFAULT 'HUF',
                face_value TEXT DEFAULT '1',
                issue_date TEXT NOT NULL,
                maturity_date TEXT NOT NULL,
                redemption_fee_pct TEXT DEFAULT '0.0100',
                day_count_conv TEXT DEFAULT 'ACT/365'
            );
            """;

        String createPeriods = """
            CREATE TABLE IF NOT EXISTS coupon_periods (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                isin TEXT NOT NULL,
                start_date TEXT NOT NULL,
                end_date TEXT NOT NULL,
                annual_rate TEXT NOT NULL,
                FOREIGN KEY (isin) REFERENCES securities(isin)
            );
            """;

        String createTransactions = """
            CREATE TABLE IF NOT EXISTS transactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                isin TEXT NOT NULL,
                tx_date TEXT NOT NULL,
                tx_type TEXT NOT NULL,
                quantity TEXT NOT NULL,
                clean_price_pct TEXT,
                accrued_interest TEXT DEFAULT '0',
                total_amount TEXT NOT NULL,
                FOREIGN KEY (isin) REFERENCES securities(isin)
            );
            """;
        String createTransactionIndex = """
            CREATE INDEX IF NOT EXISTS idx_transactions_isin_date
            ON transactions(isin, tx_date);
            """;

        String createDailyPrices = """
            CREATE TABLE IF NOT EXISTS daily_prices (
                isin TEXT NOT NULL,
                price_date TEXT NOT NULL,
                net_bid_pct TEXT,
                accrued_interest_pct TEXT,
                PRIMARY KEY (isin, price_date),
                FOREIGN KEY (isin) REFERENCES securities(isin)
            );
            """;

        String createCashBalances = """
            CREATE TABLE IF NOT EXISTS cash_balances (
                currency TEXT PRIMARY KEY,
                amount TEXT NOT NULL,
                as_of_date TEXT NOT NULL
            );
            """;

        String createMarketPrices = """
            CREATE TABLE IF NOT EXISTS market_prices (
                isin TEXT NOT NULL,
                price_date TEXT NOT NULL,
                valuation_price_pct TEXT NOT NULL,
                PRIMARY KEY (isin, price_date),
                FOREIGN KEY (isin) REFERENCES securities(isin)
            );
            """;

        String createAppMetadata = """
            CREATE TABLE IF NOT EXISTS app_metadata (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );
            """;

        try (Connection conn = connect(); Statement stmt = conn.createStatement()) {
            int currentVersion = readSchemaVersion(stmt);
            if (currentVersion > CURRENT_SCHEMA_VERSION) {
                throw new SQLException("Nem támogatott adatbázis-sémaverzió: " + currentVersion);
            }
            verifyConnection(conn);
            conn.setAutoCommit(false);
            try {
                if (currentVersion < 1) {
                    stmt.execute(createSecurities);
                    stmt.execute(createPeriods);
                    stmt.execute(createTransactions);
                    stmt.execute(createTransactionIndex);
                    stmt.execute(createDailyPrices);
                    stmt.execute(createCashBalances);
                    stmt.execute(createMarketPrices);
                    stmt.execute("PRAGMA user_version = 1");
                }
                if (currentVersion < 2) {
                    stmt.execute(createAppMetadata);
                    stmt.execute("PRAGMA user_version = 2");
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Adatbázis inicializálási hiba", e);
        }
        try {
            verifyDatabaseFile(databasePath);
        } catch (java.io.IOException e) {
            throw new RuntimeException("Az adatbázis ellenőrzése sikertelen: " + databasePath, e);
        }
    }

    private int readSchemaVersion(Statement statement) throws SQLException {
        try (ResultSet rs = statement.executeQuery("PRAGMA user_version")) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static void verifyConnection(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA quick_check")) {
            if (!rs.next() || !"ok".equalsIgnoreCase(rs.getString(1))) {
                throw new SQLException("SQLite quick_check jelezte, hogy az adatbázis sérült.");
            }
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA foreign_key_check")) {
            if (rs.next()) {
                throw new SQLException("Az adatbázis idegenkulcs-sértést tartalmaz: " + rs.getString(1));
            }
        }
    }

    private static int verifyDatabaseFile(Path path) throws java.io.IOException {
        if (!Files.isRegularFile(path)) {
            throw new java.io.IOException("Az adatbázisfájl nem található: " + path);
        }
        String url = "jdbc:sqlite:" + path.toAbsolutePath().normalize();
        try (Connection connection = DriverManager.getConnection(url);
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            verifyConnection(connection);
            int version;
            try (ResultSet rs = statement.executeQuery("PRAGMA user_version")) {
                version = rs.next() ? rs.getInt(1) : 0;
            }
            if (version > CURRENT_SCHEMA_VERSION) {
                throw new java.io.IOException("Nem támogatott adatbázis-sémaverzió: " + version);
            }
            java.util.Set<String> tableNames = new java.util.HashSet<>();
            try (ResultSet rs = statement.executeQuery(
                    "SELECT name FROM sqlite_master WHERE type = 'table'")) {
                while (rs.next()) {
                    tableNames.add(rs.getString(1));
                }
            }
            if (!tableNames.contains("securities") || !tableNames.contains("transactions")) {
                throw new java.io.IOException("A fájl nem érvényes portfólió-adatbázis.");
            }
            if (version >= CURRENT_SCHEMA_VERSION && !tableNames.containsAll(List.of(
                    "coupon_periods", "cash_balances", "market_prices", "daily_prices", "app_metadata"
            ))) {
                throw new java.io.IOException("A portfólió-adatbázisból hiányzik egy szükséges tábla.");
            }
            return version;
        } catch (SQLException e) {
            throw new java.io.IOException("Az adatbázisfájl nem olvasható vagy sérült: " + path, e);
        }
    }

    public Path createBackup(Path backupPath) throws java.io.IOException {
        Path destination = backupPath.toAbsolutePath().normalize();
        if (destination.equals(databasePath)) {
            throw new java.io.IOException("A biztonsági mentés célja nem lehet az aktív adatbázis.");
        }
        if (Files.exists(destination)) {
            throw new java.io.IOException("A mentés célfájlja már létezik: " + destination);
        }
        Path parent = destination.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        String escapedPath = destination.toString().replace("'", "''");
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("VACUUM INTO '" + escapedPath + "'");
        } catch (SQLException e) {
            throw new java.io.IOException("Az adatbázis biztonsági mentése nem sikerült.", e);
        }
        verifyDatabaseFile(destination);
        return destination;
    }

    public Path restoreFrom(Path backupFile) throws java.io.IOException {
        Path source = backupFile.toAbsolutePath().normalize();
        if (source.equals(databasePath)) {
            throw new java.io.IOException("Az aktív adatbázis nem állítható vissza önmagából.");
        }
        verifyDatabaseFile(source);

        String backupName = databasePath.getFileName() + ".before-restore-"
                + LocalDateTime.now().format(BACKUP_TIMESTAMP) + ".db";
        Path safetyBackup = databasePath.resolveSibling(backupName);
        createBackup(safetyBackup);

        Path candidate = Files.createTempFile(databasePath.getParent(), "portfolio-restore-", ".db");
        try {
            Files.copy(source, candidate, StandardCopyOption.REPLACE_EXISTING);
            verifyDatabaseFile(candidate);
            try {
                Files.move(candidate, databasePath,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(candidate, databasePath, StandardCopyOption.REPLACE_EXISTING);
            }
            initSchema();
            return safetyBackup;
        } catch (RuntimeException | java.io.IOException e) {
            try {
                Files.copy(safetyBackup, databasePath, StandardCopyOption.REPLACE_EXISTING);
                initSchema();
            } catch (RuntimeException | java.io.IOException recoveryError) {
                e.addSuppressed(recoveryError);
            }
            throw new java.io.IOException(
                    "Visszaállítás nem sikerült; a korábbi adatbázis mentése: " + safetyBackup, e
            );
        } finally {
            Files.deleteIfExists(candidate);
        }
    }

    private void seedDemoData() {
        LocalDate asOfDate = LocalDate.now();
        String insertDemoMarkerSql = "INSERT INTO app_metadata(key, value) VALUES('demo_data', 'true')";
        String insertDemoVersionSql = "INSERT INTO app_metadata(key, value) VALUES('demo_data_version', '4')";
        try (Connection conn = connect()) {
            conn.setAutoCommit(false);
            try (Statement demoMarkerInsert = conn.createStatement()) {
                insertDemoHoldings(conn, asOfDate);
                demoMarkerInsert.executeUpdate(insertDemoMarkerSql);
                demoMarkerInsert.executeUpdate(insertDemoVersionSql);
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Az induló demo portfólió létrehozása nem sikerült.", e);
        }
    }

    private List<DemoHolding> demoHoldings() {
        return List.of(
                new DemoHolding("2029/Q2", "Fix Magyar Állampapír 2029/Q2", "FIXMAP", "HUF",
                        new BigDecimal("400000"), new BigDecimal("100.0000"),
                        LocalDate.of(2026, 10, 1), LocalDate.of(2029, 10, 25),
                        LocalDate.of(2026, 10, 25), LocalDate.of(2027, 1, 25),
                        new BigDecimal("0.0550")),
                new DemoHolding("2032/R1", "Bónusz Magyar Állampapír 2032/R1", "BMAP", "HUF",
                        new BigDecimal("400000"), new BigDecimal("100.0000"),
                        LocalDate.of(2026, 12, 22), LocalDate.of(2032, 6, 22),
                        LocalDate.of(2026, 12, 22), LocalDate.of(2027, 3, 22),
                        new BigDecimal("0.0525")),
                new DemoHolding("2036/I1", "Prémium Magyar Állampapír 2036/I1", "PMAP", "HUF",
                        new BigDecimal("400000"), new BigDecimal("100.0000"),
                        LocalDate.of(2026, 7, 17), LocalDate.of(2036, 2, 21),
                        LocalDate.of(2026, 7, 17), LocalDate.of(2027, 2, 21),
                        new BigDecimal("0.0450")),
                new DemoHolding("2029/U_EUR", "Euró Magyar Állampapír 2029/U_EUR", "EMAP", "EUR",
                        new BigDecimal("1000.00"), new BigDecimal("100.0000"),
                        LocalDate.of(2026, 10, 25), LocalDate.of(2029, 10, 25),
                        LocalDate.of(2026, 10, 25), LocalDate.of(2027, 1, 25),
                        new BigDecimal("0.02642"))
        );
    }

    private void migrateExistingDemoData() {
        if (!isDemoData()) {
            return;
        }
        try (Connection conn = connect()) {
            conn.setAutoCommit(false);
            try (PreparedStatement versionQuery = conn.prepareStatement(
                    "SELECT value FROM app_metadata WHERE key = 'demo_data_version'");
                 ResultSet rs = versionQuery.executeQuery()) {
                int version = rs.next() ? Integer.parseInt(rs.getString("value")) : 0;
                if (version < 2) {
                    try (PreparedStatement cashUpdate = conn.prepareStatement(
                            "UPDATE cash_balances SET amount = '330.00' "
                                    + "WHERE currency = 'EUR' AND amount = '152.00'");
                         PreparedStatement versionUpdate = conn.prepareStatement("""
                             INSERT INTO app_metadata(key, value) VALUES('demo_data_version', '2')
                             ON CONFLICT(key) DO UPDATE SET value = excluded.value
                             """)) {
                        cashUpdate.executeUpdate();
                        versionUpdate.executeUpdate();
                    }
                }
                if (version < 3) {
                    removeLegacyDemoHoldings(conn);
                    insertDemoHoldings(conn, LocalDate.now());
                    try (PreparedStatement versionUpdate = conn.prepareStatement("""
                            INSERT INTO app_metadata(key, value) VALUES('demo_data_version', '3')
                            ON CONFLICT(key) DO UPDATE SET value = excluded.value
                            """)) {
                        versionUpdate.executeUpdate();
                    }
                }
                if (version < 4) {
                    try (PreparedStatement cashDelete = conn.prepareStatement(
                            "DELETE FROM cash_balances WHERE upper(currency) = 'EUR' AND amount = '330.00'");
                         PreparedStatement versionUpdate = conn.prepareStatement("""
                            INSERT INTO app_metadata(key, value) VALUES('demo_data_version', '4')
                            ON CONFLICT(key) DO UPDATE SET value = excluded.value
                            """)) {
                        cashDelete.executeUpdate();
                        versionUpdate.executeUpdate();
                    }
                }
                conn.commit();
            } catch (SQLException | NumberFormatException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException | NumberFormatException e) {
            throw new RuntimeException("A demo pénzegyenleg frissítése nem sikerült.", e);
        }
    }

    private void removeLegacyDemoHoldings(Connection conn) throws SQLException {
        try (Statement statement = conn.createStatement()) {
            statement.executeUpdate("DELETE FROM coupon_periods WHERE isin LIKE 'DEMO-%'");
            statement.executeUpdate("DELETE FROM market_prices WHERE isin LIKE 'DEMO-%'");
            statement.executeUpdate("DELETE FROM daily_prices WHERE isin LIKE 'DEMO-%'");
            statement.executeUpdate("DELETE FROM transactions WHERE isin LIKE 'DEMO-%'");
            statement.executeUpdate("DELETE FROM securities WHERE isin LIKE 'DEMO-%'");
        }
    }

    private void insertDemoHoldings(Connection conn, LocalDate asOfDate) throws SQLException {
        String insertSecuritySql = """
            INSERT INTO securities(isin, name, bond_type, currency, face_value, issue_date, maturity_date,
                                   redemption_fee_pct, day_count_conv)
            VALUES(?,?,?,?,?,?,?,?,?)
            """;
        String insertTransactionSql = """
            INSERT INTO transactions(isin, tx_date, tx_type, quantity, clean_price_pct, accrued_interest, total_amount)
            VALUES(?,?,?,?,?,?,?)
            """;
        String insertMarketPriceSql =
                "INSERT INTO market_prices(isin, price_date, valuation_price_pct) VALUES(?,?,?)";
        String insertCouponPeriodSql =
                "INSERT INTO coupon_periods(isin, start_date, end_date, annual_rate) VALUES(?,?,?,?)";
        try (PreparedStatement securityInsert = conn.prepareStatement(insertSecuritySql);
             PreparedStatement transactionInsert = conn.prepareStatement(insertTransactionSql);
             PreparedStatement marketPriceInsert = conn.prepareStatement(insertMarketPriceSql);
             PreparedStatement couponPeriodInsert = conn.prepareStatement(insertCouponPeriodSql)) {
            for (DemoHolding holding : demoHoldings()) {
                securityInsert.setString(1, holding.isin());
                securityInsert.setString(2, holding.name());
                securityInsert.setString(3, holding.type());
                securityInsert.setString(4, holding.currency());
                securityInsert.setString(5, "1");
                securityInsert.setString(6, holding.issueDate().toString());
                securityInsert.setString(7, holding.maturityDate().toString());
                securityInsert.setString(8, "0.0100");
                securityInsert.setString(9, "ACT/365");
                securityInsert.addBatch();

                transactionInsert.setString(1, holding.isin());
                transactionInsert.setString(2, asOfDate.toString());
                transactionInsert.setString(3, "BUY");
                transactionInsert.setString(4, holding.faceValue().toPlainString());
                transactionInsert.setString(5, "100.00");
                transactionInsert.setString(6, "0");
                transactionInsert.setString(7, holding.faceValue().toPlainString());
                transactionInsert.addBatch();

                marketPriceInsert.setString(1, holding.isin());
                marketPriceInsert.setString(2, asOfDate.toString());
                marketPriceInsert.setString(3, holding.marketPricePct().toPlainString());
                marketPriceInsert.addBatch();

                couponPeriodInsert.setString(1, holding.isin());
                couponPeriodInsert.setString(2, holding.couponStartDate().toString());
                couponPeriodInsert.setString(3, holding.couponEndDate().toString());
                couponPeriodInsert.setString(4, holding.annualRate().toPlainString());
                couponPeriodInsert.addBatch();
            }
            securityInsert.executeBatch();
            transactionInsert.executeBatch();
            marketPriceInsert.executeBatch();
            couponPeriodInsert.executeBatch();
        }
    }

    private record DemoHolding(
            String isin,
            String name,
            String type,
            String currency,
            BigDecimal faceValue,
            BigDecimal marketPricePct,
            LocalDate issueDate,
            LocalDate maturityDate,
            LocalDate couponStartDate,
            LocalDate couponEndDate,
            BigDecimal annualRate
    ) {}

    public void insertSecurity(Security s) {
        String sql = """
            INSERT INTO securities(isin, name, bond_type, currency, face_value, issue_date, maturity_date,
                                   redemption_fee_pct, day_count_conv)
            VALUES(?,?,?,?,?,?,?,?,?)
            ON CONFLICT(isin) DO UPDATE SET
                name = excluded.name,
                bond_type = excluded.bond_type,
                currency = excluded.currency,
                face_value = excluded.face_value,
                issue_date = excluded.issue_date,
                maturity_date = excluded.maturity_date,
                redemption_fee_pct = excluded.redemption_fee_pct,
                day_count_conv = excluded.day_count_conv
            """;
        try (Connection conn = connect(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, s.isin());
            ps.setString(2, s.name());
            ps.setString(3, s.bondType());
            ps.setString(4, s.currency());
            ps.setString(5, s.faceValue().toPlainString());
            ps.setString(6, s.issueDate().toString());
            ps.setString(7, s.maturityDate().toString());
            ps.setString(8, s.redemptionFeePct().toPlainString());
            ps.setString(9, s.dayCountConv());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public List<Security> getAllSecurities() {
        List<Security> list = new ArrayList<>();
        String sql = "SELECT * FROM securities ORDER BY name";
        try (Connection conn = connect(); Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                list.add(new Security(
                    rs.getString("isin"),
                    rs.getString("name"),
                    rs.getString("bond_type"),
                    rs.getString("currency"),
                    new BigDecimal(rs.getString("face_value")),
                    LocalDate.parse(rs.getString("issue_date")),
                    LocalDate.parse(rs.getString("maturity_date")),
                    new BigDecimal(rs.getString("redemption_fee_pct")),
                    rs.getString("day_count_conv")
                ));
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
        return list;
    }

    public void insertCouponPeriod(CouponPeriod p) {
        String sql = "INSERT INTO coupon_periods(isin, start_date, end_date, annual_rate) VALUES(?,?,?,?)";
        try (Connection conn = connect(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, p.isin());
            ps.setString(2, p.startDate().toString());
            ps.setString(3, p.endDate().toString());
            ps.setString(4, p.annualRate().toPlainString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public void replaceCurrentCouponPeriod(CouponPeriod p) {
        try (Connection conn = connect()) {
            conn.setAutoCommit(false);
            try {
                replaceCurrentCouponPeriod(conn, p);
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Kamatperiódus frissítési hiba: " + p.isin(), e);
        }
    }

    private void replaceCurrentCouponPeriod(Connection conn, CouponPeriod p) throws SQLException {
        String deleteSql = "DELETE FROM coupon_periods WHERE isin = ? AND start_date < ? AND end_date > ?";
        String insertSql = "INSERT INTO coupon_periods(isin, start_date, end_date, annual_rate) VALUES(?,?,?,?)";
        try (PreparedStatement delete = conn.prepareStatement(deleteSql);
             PreparedStatement insert = conn.prepareStatement(insertSql)) {
            delete.setString(1, p.isin());
            delete.setString(2, p.endDate().toString());
            delete.setString(3, p.startDate().toString());
            delete.executeUpdate();
            insert.setString(1, p.isin());
            insert.setString(2, p.startDate().toString());
            insert.setString(3, p.endDate().toString());
            insert.setString(4, p.annualRate().toPlainString());
            insert.executeUpdate();
        }
    }

    public List<CouponPeriod> getPeriodsForIsin(String isin) {
        List<CouponPeriod> list = new ArrayList<>();
        String sql = "SELECT * FROM coupon_periods WHERE isin = ? ORDER BY start_date";
        try (Connection conn = connect(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, isin);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new CouponPeriod(
                        rs.getLong("id"),
                        rs.getString("isin"),
                        LocalDate.parse(rs.getString("start_date")),
                        LocalDate.parse(rs.getString("end_date")),
                        new BigDecimal(rs.getString("annual_rate"))
                    ));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
        return list;
    }

    public List<CashBalance> getCashBalances() {
        List<CashBalance> balances = new ArrayList<>();
        String sql = "SELECT currency, amount, as_of_date FROM cash_balances ORDER BY currency";
        try (Connection conn = connect(); Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                balances.add(new CashBalance(
                        rs.getString("currency"),
                        new BigDecimal(rs.getString("amount")),
                        LocalDate.parse(rs.getString("as_of_date"))
                ));
            }
        } catch (SQLException e) {
            throw new RuntimeException("Pénzegyenleg lekérési hiba", e);
        }
        return balances;
    }

    public void updateCashBalance(String currency, BigDecimal amount, LocalDate asOfDate) {
        if (!"HUF".equalsIgnoreCase(currency) && !"EUR".equalsIgnoreCase(currency)) {
            throw new IllegalArgumentException("Csak HUF és EUR pénzegyenleg rögzíthető.");
        }
        String sql = """
            INSERT INTO cash_balances(currency, amount, as_of_date) VALUES(?,?,?)
            ON CONFLICT(currency) DO UPDATE SET amount = excluded.amount, as_of_date = excluded.as_of_date
            """;
        try (Connection conn = connect(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, currency.toUpperCase());
            ps.setString(2, amount.toPlainString());
            ps.setString(3, asOfDate.toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Pénzegyenleg mentési hiba: " + currency, e);
        }
    }

    public void insertTransaction(Transaction t) {
        String sql = "INSERT INTO transactions(isin, tx_date, tx_type, quantity, clean_price_pct, accrued_interest, total_amount) VALUES(?,?,?,?,?,?,?)";
        try (Connection conn = connect(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, t.isin());
            ps.setString(2, t.txDate().toString());
            ps.setString(3, t.txType());
            ps.setString(4, t.quantity().toPlainString());
            ps.setString(5, t.cleanPricePct() != null ? t.cleanPricePct().toPlainString() : "100.00");
            ps.setString(6, t.accruedInterest() != null ? t.accruedInterest().toPlainString() : "0");
            ps.setString(7, t.totalAmount().toPlainString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public int insertTransactionsIfAbsent(List<Transaction> transactions) {
        return insertTransactionsIfAbsent(transactions, false);
    }

    public int insertSnapshotAdjustmentsAndMarkDemoReplaced(List<Transaction> transactions) {
        return insertTransactionsIfAbsent(transactions, true);
    }

    private int insertTransactionsIfAbsent(List<Transaction> transactions, boolean markDemoReplaced) {
        String sql = """
            INSERT INTO transactions(isin, tx_date, tx_type, quantity, clean_price_pct, accrued_interest, total_amount)
            SELECT ?,?,?,?,?,?,?
            WHERE NOT EXISTS (
                SELECT 1 FROM transactions
                WHERE isin = ? AND tx_date = ? AND tx_type = ? AND quantity = ?
                  AND clean_price_pct = ? AND accrued_interest = ? AND total_amount = ?
            )
            """;
        try (Connection conn = connect()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                int inserted = 0;
                for (Transaction transaction : transactions) {
                    String price = transaction.cleanPricePct() != null
                            ? transaction.cleanPricePct().toPlainString() : "100.00";
                    String accrued = transaction.accruedInterest() != null
                            ? transaction.accruedInterest().toPlainString() : "0";
                    ps.setString(1, transaction.isin());
                    ps.setString(2, transaction.txDate().toString());
                    ps.setString(3, transaction.txType());
                    ps.setString(4, transaction.quantity().toPlainString());
                    ps.setString(5, price);
                    ps.setString(6, accrued);
                    ps.setString(7, transaction.totalAmount().toPlainString());
                    ps.setString(8, transaction.isin());
                    ps.setString(9, transaction.txDate().toString());
                    ps.setString(10, transaction.txType());
                    ps.setString(11, transaction.quantity().toPlainString());
                    ps.setString(12, price);
                    ps.setString(13, accrued);
                    ps.setString(14, transaction.totalAmount().toPlainString());
                    inserted += ps.executeUpdate();
                }
                if (markDemoReplaced) {
                    try (PreparedStatement metadataUpdate = conn.prepareStatement(
                            "UPDATE app_metadata SET value = 'false' WHERE key = 'demo_data'")) {
                        metadataUpdate.executeUpdate();
                    }
                }
                conn.commit();
                return inserted;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException("A CSV-tranzakciók mentése nem sikerült; a tranzakció visszagörgetve.", e);
        }
    }

    public List<Transaction> getAllTransactions() {
        List<Transaction> list = new ArrayList<>();
        String sql = "SELECT * FROM transactions ORDER BY tx_date DESC, id DESC";
        try (Connection conn = connect(); Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                list.add(new Transaction(
                    rs.getLong("id"),
                    rs.getString("isin"),
                    LocalDate.parse(rs.getString("tx_date")),
                    rs.getString("tx_type"),
                    new BigDecimal(rs.getString("quantity")),
                    new BigDecimal(rs.getString("clean_price_pct")),
                    new BigDecimal(rs.getString("accrued_interest")),
                    new BigDecimal(rs.getString("total_amount"))
                ));
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
        return list;
    }

    public void upsertMarketPrices(List<MarketPrice> prices) {
        String sql = "INSERT OR REPLACE INTO market_prices(isin, price_date, valuation_price_pct) VALUES(?,?,?)";
        try (Connection conn = connect()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (MarketPrice price : prices) {
                    ps.setString(1, price.isin());
                    ps.setString(2, price.priceDate().toString());
                    ps.setString(3, price.valuationPricePct().toPlainString());
                    ps.addBatch();
                }
                ps.executeBatch();
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Értékelési árfolyamok mentési hibája", e);
        }
    }

    public Map<String, MarketPrice> getMarketPricesForDate(LocalDate priceDate) {
        Map<String, MarketPrice> prices = new HashMap<>();
        String sql = "SELECT * FROM market_prices WHERE price_date = ?";
        try (Connection conn = connect(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, priceDate.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    MarketPrice price = new MarketPrice(
                            rs.getString("isin"),
                            LocalDate.parse(rs.getString("price_date")),
                            new BigDecimal(rs.getString("valuation_price_pct"))
                    );
                    prices.put(price.isin(), price);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Értékelési árfolyam lekérdezési hiba", e);
        }
        return prices;
    }

    public Map<String, MarketPrice> getLatestMarketPrices() {
        Map<String, MarketPrice> prices = new HashMap<>();
        String sql = """
            SELECT p.isin, p.price_date, p.valuation_price_pct
            FROM market_prices p
            JOIN (
                SELECT isin, MAX(price_date) AS latest_date
                FROM market_prices
                GROUP BY isin
            ) latest ON latest.isin = p.isin AND latest.latest_date = p.price_date
            """;
        try (Connection conn = connect(); Statement statement = conn.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                MarketPrice price = new MarketPrice(
                        rs.getString("isin"),
                        LocalDate.parse(rs.getString("price_date")),
                        new BigDecimal(rs.getString("valuation_price_pct"))
                );
                prices.put(price.isin(), price);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Legutóbbi értékelési árfolyam lekérdezési hiba", e);
        }
        return prices;
    }
}
