package hu.portfolio.bond.service;

import hu.portfolio.bond.db.DatabaseManager;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class PortfolioSnapshotImporter {
    private static final BigDecimal PAR_PRICE = new BigDecimal("100.00");

    private PortfolioSnapshotImporter() {
    }

    public static ImportResult importSnapshot(File csvFile, DatabaseManager db) throws IOException {
        return importSnapshot(csvFile, db, LocalDate.now());
    }

    static ImportResult importSnapshot(File csvFile, DatabaseManager db, LocalDate asOfDate) throws IOException {
        Map<String, Security> securitiesByIsin = new HashMap<>();
        for (Security security : db.getAllSecurities()) {
            securitiesByIsin.put(normalizeIsin(security.isin()), security);
        }

        Map<String, BigDecimal> desiredHoldings = parseSnapshot(csvFile, securitiesByIsin);
        List<Transaction> existingTransactions = db.getAllTransactions();
        List<Transaction> adjustments = new ArrayList<>();
        int positionsAdjusted = 0;

        for (Security security : securitiesByIsin.values()) {
            BigDecimal currentHolding = signedHeldFaceValue(existingTransactions, security.isin(), asOfDate);
            BigDecimal desiredHolding = desiredHoldings.getOrDefault(
                    normalizeIsin(security.isin()), BigDecimal.ZERO
            );
            BigDecimal difference = desiredHolding.subtract(currentHolding);
            if (difference.signum() == 0) {
                continue;
            }
            positionsAdjusted++;
            BigDecimal quantity = difference.abs();
            adjustments.add(new Transaction(
                    null,
                    security.isin(),
                    asOfDate,
                    difference.signum() > 0 ? "BUY" : "SELL",
                    quantity,
                    PAR_PRICE,
                    BigDecimal.ZERO,
                    quantity
            ));
        }

        int importedTransactions = db.insertSnapshotAdjustmentsAndMarkDemoReplaced(adjustments);
        return new ImportResult(importedTransactions, positionsAdjusted, asOfDate);
    }

    public static void writeTemplate(File file) throws IOException {
        Files.writeString(file.toPath(), "ISIN;Névérték" + System.lineSeparator(), StandardCharsets.UTF_8);
    }

    private static Map<String, BigDecimal> parseSnapshot(
            File csvFile,
            Map<String, Security> securitiesByIsin
    ) throws IOException {
        Map<String, BigDecimal> holdings = new HashMap<>();
        Set<String> seenIsins = new HashSet<>();
        boolean isHeader = true;
        int lineNumber = 0;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(csvFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                if (isHeader && line.startsWith("\uFEFF")) {
                    line = line.substring(1);
                }
                if (isHeader) {
                    validateHeader(line, lineNumber);
                    isHeader = false;
                    continue;
                }

                String[] columns = line.split(";", -1);
                try {
                    if (columns.length != 2) {
                        throw new IllegalArgumentException("Két oszlop szükséges: ISIN és névérték.");
                    }
                    String isin = normalizeIsin(columns[0]);
                    if (isin.isEmpty()) {
                        throw new IllegalArgumentException("Hiányzik az ISIN.");
                    }
                    if (!securitiesByIsin.containsKey(isin)) {
                        throw new IllegalArgumentException(
                                "Ismeretlen ISIN: " + columns[0].trim()
                                        + ". Előbb vedd fel vagy frissítsd az értékpapírtörzset."
                        );
                    }
                    if (!seenIsins.add(isin)) {
                        throw new IllegalArgumentException("Az ISIN többször szerepel: " + columns[0].trim());
                    }
                    BigDecimal faceValue = parseHungarianDecimal(columns[1]);
                    if (faceValue.signum() <= 0) {
                        throw new IllegalArgumentException("A névértéknek pozitívnak kell lennie.");
                    }
                    holdings.put(isin, faceValue);
                } catch (RuntimeException exception) {
                    throw new IOException("CSV sor " + lineNumber + ": " + exception.getMessage(), exception);
                }
            }
        }

        if (isHeader) {
            throw new IOException("A CSV fájl üres vagy hiányzik a fejléc.");
        }
        if (holdings.isEmpty()) {
            throw new IOException("A CSV fájl nem tartalmaz importálható állományt.");
        }
        return holdings;
    }

    private static void validateHeader(String line, int lineNumber) throws IOException {
        String[] columns = line.split(";", -1);
        if (columns.length != 2
                || !containsAny(columns[0], "isin", "azonosító")
                || !containsAny(columns[1], "névérték", "mennyiség", "face value", "quantity")) {
            throw new IOException(
                    "CSV sor " + lineNumber + ": a fejléc legyen ISIN;Névérték."
            );
        }
    }

    private static boolean containsAny(String value, String... tokens) {
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (String token : tokens) {
            if (normalized.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeIsin(String isin) {
        return isin.trim().toUpperCase(Locale.ROOT);
    }

    private static BigDecimal parseHungarianDecimal(String raw) {
        return new BigDecimal(raw.replace("\u00A0", "").replace(" ", "").replace(",", ".").trim());
    }

    private static BigDecimal signedHeldFaceValue(
            List<Transaction> transactions,
            String isin,
            LocalDate asOfDate
    ) {
        BigDecimal held = BigDecimal.ZERO;
        for (Transaction transaction : transactions) {
            if (!transaction.isin().equalsIgnoreCase(isin) || transaction.txDate().isAfter(asOfDate)) {
                continue;
            }
            if ("BUY".equalsIgnoreCase(transaction.txType())) {
                held = held.add(transaction.quantity());
            } else if ("SELL".equalsIgnoreCase(transaction.txType())
                    || "MATURITY".equalsIgnoreCase(transaction.txType())) {
                held = held.subtract(transaction.quantity());
            }
        }
        return held;
    }

    public record ImportResult(int adjustmentsAdded, int positionsAdjusted, LocalDate asOfDate) {
    }
}
