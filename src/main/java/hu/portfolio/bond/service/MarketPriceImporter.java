package hu.portfolio.bond.service;

import hu.portfolio.bond.model.MarketPrice;
import hu.portfolio.bond.model.Security;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class MarketPriceImporter {
    private MarketPriceImporter() {}

    public static List<MarketPrice> parse(
            String text,
            List<Security> securities,
            LocalDate priceDate
    ) {
        return parseWithReport(text, securities, priceDate).prices();
    }

    public static ImportResult parseWithReport(
            String text,
            List<Security> securities,
            LocalDate priceDate
    ) {
        if (priceDate.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("Az értékelési dátum nem lehet a jövőben.");
        }
        Map<String, Security> securitiesByName = new HashMap<>();
        for (Security security : securities) {
            securitiesByName.put(normalize(security.name()), security);
        }

        List<MarketPrice> prices = new ArrayList<>();
        Set<String> importedIsins = new HashSet<>();
        String[] lines = text.split("\\R");
        int ignoredLines = 0;
        for (int lineNumber = 0; lineNumber < lines.length; lineNumber++) {
            if (lines[lineNumber].isBlank()) {
                continue;
            }
            String[] columns = lines[lineNumber].split("\\t", -1);
            String name = columns[0].trim();
            Security security = securitiesByName.get(normalize(name));
            boolean hasRateColumn = columns.length >= 5;
            String rawPrice = hasRateColumn ? columns[4].trim() : "";
            boolean looksLikePriceRow = rawPrice.contains("%");
            if (security == null && !looksLikePriceRow) {
                ignoredLines++;
                continue;
            }
            if (security == null) {
                throw new IllegalArgumentException(
                        "A(z) " + (lineNumber + 1) + ". sorozat nem található: " + name
                );
            }
            if (!hasRateColumn || !rawPrice.endsWith("%")) {
                throw new IllegalArgumentException(
                        "Hiányzó vagy hibás értékelési árfolyam a(z) " + (lineNumber + 1) + ". sorban."
                );
            }
            if (!importedIsins.add(security.isin())) {
                throw new IllegalArgumentException("Duplikált sorozat a(z) "
                        + (lineNumber + 1) + ". sorban: " + security.name());
            }

            rawPrice = rawPrice.substring(0, rawPrice.length() - 1)
                    .replace(" ", "")
                    .replace("\u00A0", "")
                    .replace(",", ".");
            BigDecimal pricePct;
            try {
                pricePct = new BigDecimal(rawPrice);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException(
                        "Hibás értékelési árfolyam a(z) " + (lineNumber + 1) + ". sorban: " + columns[4].trim(),
                        ex
                );
            }
            if (pricePct.signum() <= 0 || pricePct.compareTo(new BigDecimal("200")) > 0) {
                throw new IllegalArgumentException(
                        "Érvénytelen értékelési árfolyam a(z) " + (lineNumber + 1) + ". sorban."
                );
            }
            prices.add(new MarketPrice(security.isin(), priceDate, pricePct));
        }

        if (prices.isEmpty()) {
            throw new IllegalArgumentException("Nem található importálható értékpapír-árfolyam.");
        }
        return new ImportResult(prices, ignoredLines);
    }

    private static String normalize(String value) {
        return value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    public record ImportResult(List<MarketPrice> prices, int ignoredLines) {}
}
