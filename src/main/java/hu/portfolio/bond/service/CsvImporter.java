package hu.portfolio.bond.service;

import hu.portfolio.bond.db.DatabaseManager;
import hu.portfolio.bond.model.Transaction;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class CsvImporter {

    /**
     * Beolvas egy pontosvesszővel elválasztott CSV fájlt.
     * Várt oszlopsorrend (fejléc után):
     * ISIN;Dátum (2025.05.10 vagy 2025-05-10);Típus (BUY/SELL/COUPON);Mennyiség;Árfolyam%
     */
    public static ImportResult importTransactions(File csvFile, DatabaseManager db) throws IOException {
        Set<String> knownSecurities = new HashSet<>();
        db.getAllSecurities().forEach(security -> knownSecurities.add(security.isin()));
        List<ParsedTransaction> parsedRows = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(csvFile), StandardCharsets.UTF_8))) {

            String line;
            boolean isHeader = true;
            int lineNumber = 0;

            while ((line = br.readLine()) != null) {
                lineNumber++;
                line = line.trim();
                if (line.isEmpty()) continue;

                // BOM karakter levágása Excel UTF-8 CSV-knél
                if (isHeader && line.startsWith("\uFEFF")) {
                    line = line.substring(1);
                }
                if (isHeader) {
                    validateHeader(line, lineNumber);
                    isHeader = false;
                    continue;
                }

                String[] cols = line.split(";", -1);
                try {
                    if (cols.length < 4 || cols.length > 5) {
                        throw new IllegalArgumentException("4 vagy 5 oszlop szükséges.");
                    }
                    String isin = cols[0].trim();
                    if (isin.isEmpty()) {
                        throw new IllegalArgumentException("Hiányzik az ISIN vagy sorozatnév.");
                    }
                    if (!knownSecurities.contains(isin)) {
                        throw new IllegalArgumentException(
                                "Ismeretlen sorozat: " + isin + ". Előbb vedd fel az értékpapírt."
                        );
                    }
                    String dateStr = cols[1].trim().replace('.', '-');
                    if (dateStr.endsWith("-")) {
                        dateStr = dateStr.substring(0, dateStr.length() - 1);
                    }
                    LocalDate txDate = LocalDate.parse(dateStr);
                    String txType = mapTxType(cols[2].trim());
                    BigDecimal quantity = parseHuDecimal(cols[3]);
                    if (quantity.signum() <= 0) {
                        throw new IllegalArgumentException("A mennyiségnek pozitívnak kell lennie.");
                    }
                    BigDecimal price = cols.length == 5 && !cols[4].isBlank()
                            ? parseHuDecimal(cols[4])
                            : new BigDecimal("100.00");
                    if (price.signum() <= 0) {
                        throw new IllegalArgumentException("Az árfolyamnak pozitívnak kell lennie.");
                    }
                    BigDecimal total = quantity.multiply(price).divide(new BigDecimal("100"));
                    parsedRows.add(new ParsedTransaction(new Transaction(
                            null, isin, txDate, txType, quantity, price, BigDecimal.ZERO, total
                    )));
                } catch (RuntimeException ex) {
                    throw new IOException("CSV sor " + lineNumber + ": " + ex.getMessage(), ex);
                }
            }
        }

        List<Transaction> parsedTransactions = parsedRows.stream()
                .map(ParsedTransaction::transaction)
                .toList();
        int imported = db.insertTransactionsIfAbsent(parsedTransactions);
        return new ImportResult(imported, parsedTransactions.size() - imported);
    }

    private static void validateHeader(String line, int lineNumber) throws IOException {
        String[] columns = line.split(";", -1);
        if (columns.length < 4 || columns.length > 5
                || !columns[0].trim().equalsIgnoreCase("ISIN")
                || !containsAny(columns[1], "dátum", "date")
                || !containsAny(columns[2], "típus", "type")
                || !containsAny(columns[3], "mennyiség", "quantity")
                || (columns.length == 5 && !containsAny(columns[4], "árfolyam", "price", "rate"))) {
            throw new IOException("CSV sor " + lineNumber + ": hiányzó vagy hibás oszlopfejléc.");
        }
    }

    private static boolean containsAny(String value, String... tokens) {
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
        for (String token : tokens) {
            if (normalized.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static String mapTxType(String raw) {
        String lower = raw.toLowerCase();
        if (lower.contains("vétel") || lower.contains("jegyzés") || lower.equals("buy")) return "BUY";
        if (lower.contains("eladás") || lower.contains("visszaváltás") || lower.equals("sell")) return "SELL";
        if (lower.equals("coupon") || lower.contains("kamat")) return "COUPON";
        if (lower.equals("maturity") || lower.contains("lejárat")) return "MATURITY";
        throw new IllegalArgumentException("Ismeretlen tranzakciótípus: " + raw);
    }

    private static BigDecimal parseHuDecimal(String raw) {
        return new BigDecimal(raw.replace("\u00A0", "").replace(" ", "").replace("%", "").replace(",", ".").trim());
    }

    private record ParsedTransaction(Transaction transaction) {}

    public record ImportResult(int imported, int duplicatesSkipped) {}
}