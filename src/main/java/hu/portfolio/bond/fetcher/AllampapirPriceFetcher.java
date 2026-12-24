package hu.portfolio.bond.fetcher;

import hu.portfolio.bond.model.CouponPeriod;

import java.io.IOException;
import java.text.Normalizer;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AllampapirPriceFetcher {
    private static final Logger LOGGER = Logger.getLogger(AllampapirPriceFetcher.class.getName());
    private static final String API_URL = "https://www.akk.hu/api/data/xpose3-dwh/data";
    private static final Pattern MATURITY_PATTERN = Pattern.compile("\"maturity\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})");

    private static final Pattern OBJECT_PATTERN = Pattern.compile("\\{[^{}]*\\}");
    private static final Pattern NAME_PATTERN = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern RATE_PATTERN = Pattern.compile("\"rate\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern EHM_PATTERN = Pattern.compile("\"ehm\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern TYPE_PATTERN = Pattern.compile("\"type\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern VALID_FROM_PATTERN = Pattern.compile("\"validFrom\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})\"");
    private static final Pattern VALID_TO_PATTERN = Pattern.compile("\"validTo\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})\"");
    private static final Pattern NUMBER_PATTERN = Pattern.compile("(\\d+(?:[.,]\\d+)?)");

    private final HttpClient httpClient;

    public AllampapirPriceFetcher() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public FetchedBondData fetchBondData(Set<String> targetIsins) throws IOException, InterruptedException {
        String validFrom = LocalDate.now().minusDays(730).toString();
        String url = API_URL + "?query=getRetailInterestExt&validFrom=" + validFrom;

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "AllampapirPortfolio/1.0 (personal monitoring)")
                .header("Accept", "application/json, text/plain, */*")
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("ÁKK API HTTP hiba: " + response.statusCode());
        }
        return parseJson(response.body(), targetIsins, LocalDate.now());
    }

    FetchedBondData parseJson(String json, Set<String> targetIsins, LocalDate asOfDate) {
        Map<String, SeriesMetadata> seriesMetadata = new LinkedHashMap<>();
        Map<String, LocalDate> latestValidFrom = new LinkedHashMap<>();
        Map<String, CouponPeriod> currentCouponPeriods = new LinkedHashMap<>();
        Map<String, List<CouponPeriod>> publishedCouponPeriods = new LinkedHashMap<>();
        Set<String> warnings = new LinkedHashSet<>();
        Matcher objMatcher = OBJECT_PATTERN.matcher(json);
        int foundTotal = 0;

        while (objMatcher.find()) {
            String obj = objMatcher.group();
            String name = extractString(NAME_PATTERN, obj);
            if (name == null) continue;
            foundTotal++;

            String matchedKey = findMatchingKey(targetIsins, name);
            if (matchedKey == null) continue;

            String rateStr = extractString(RATE_PATTERN, obj);
            if (rateStr == null || rateStr.isBlank()) {
                rateStr = extractString(EHM_PATTERN, obj);
            }

            LocalDate maturityDate = parseDate(MATURITY_PATTERN, obj);
            LocalDate periodStart = parseDate(VALID_FROM_PATTERN, obj);
            LocalDate periodEnd = parseDate(VALID_TO_PATTERN, obj);
            LocalDate previousValidFrom = latestValidFrom.get(matchedKey);
            if (!seriesMetadata.containsKey(matchedKey)
                    || (periodStart != null && (previousValidFrom == null || periodStart.isAfter(previousValidFrom)))) {
                if (maturityDate != null) {
                    seriesMetadata.put(matchedKey, new SeriesMetadata(matchedKey, name, maturityDate));
                }
                latestValidFrom.put(matchedKey, periodStart);
            }

            BigDecimal annualRate = parseRatePercent(rateStr);
            if (annualRate == null) {
                warnings.add("Nem értelmezhető kamatadat: " + name);
                continue;
            }

            String type = extractString(TYPE_PATTERN, obj);
            if (periodStart != null && periodEnd != null && isCouponRateType(type)) {
                CouponPeriod couponPeriod = new CouponPeriod(
                        null, matchedKey, periodStart, periodEnd.plusDays(1), annualRate
                );
                publishedCouponPeriods.computeIfAbsent(matchedKey, key -> new ArrayList<>()).add(couponPeriod);
                if (!asOfDate.isBefore(periodStart) && !asOfDate.isAfter(periodEnd)) {
                    currentCouponPeriods.put(matchedKey, couponPeriod);
                }
            }
        }

        List<SeriesMetadata> results = new ArrayList<>(seriesMetadata.values());
        if (results.isEmpty() && currentCouponPeriods.isEmpty()
                && publishedCouponPeriods.isEmpty() && targetIsins != null && !targetIsins.isEmpty()) {
            warnings.add("Az ÁKK-adatban nem találtam a portfólióhoz illeszkedő sorozatadatot.");
        }
        publishedCouponPeriods.values().forEach(periods -> periods.sort(
                (left, right) -> left.startDate().compareTo(right.startDate())));
        LOGGER.log(Level.INFO, "ÁKK API feldolgozva. Összes sor: {0}, egyezés a portfólióddal: {1}, figyelmeztetés: {2}",
                new Object[]{foundTotal, results.size(), warnings.size()});
        return new FetchedBondData(results, currentCouponPeriods, publishedCouponPeriods,
                new ArrayList<>(warnings));
    }

    private LocalDate parseDate(Pattern pattern, String text) {
        String value = extractString(pattern, text);
        return value == null ? null : LocalDate.parse(value);
    }

    private boolean isCouponRateType(String type) {
        if (type == null) return false;
        String normalized = Normalizer.normalize(type, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toUpperCase(Locale.ROOT);
        return normalized.contains("FIXMAP")
                || normalized.contains("BMAP")
                || normalized.contains("PMAP")
                || normalized.contains("EMAP")
                || normalized.contains("MAP+")
                || normalized.contains("MAPP")
                || normalized.contains("MAP PLUSZ")
                || normalized.contains("MAGYAR ALLAMPAPIR PLUSZ");
    }

    private String findMatchingKey(Set<String> targets, String apiName) {
        if (targets == null || targets.isEmpty()) return apiName;
        for (String t : targets) {
            if (t.equalsIgnoreCase(apiName)) return t;
            // Pl. "Fix Magyar Állampapír 2028/Q2" -> kinyerjük a "2028/Q2" kódot
            String[] parts = t.split("\\s+");
            String shortCode = parts[parts.length - 1];
            if (shortCode.contains("/") && apiName.endsWith(shortCode)) {
                return t;
            }
        }
        return null;
    }

    private String extractString(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1).trim() : null;
    }

    private BigDecimal parseRatePercent(String raw) {
        if (raw == null || raw.isBlank()) return null;
        Matcher m = NUMBER_PATTERN.matcher(raw);
        if (!m.find()) return null;
        try {
            String num = m.group(1).replace(",", ".");
            return new BigDecimal(num).movePointLeft(2);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public record SeriesMetadata(String isin, String name, LocalDate maturityDate) {}

    public record FetchedBondData(
            List<SeriesMetadata> seriesMetadata,
            Map<String, CouponPeriod> currentCouponPeriods,
            Map<String, List<CouponPeriod>> publishedCouponPeriods,
            List<String> warnings
    ) {}
}