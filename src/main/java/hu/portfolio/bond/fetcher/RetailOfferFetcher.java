package hu.portfolio.bond.fetcher;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RetailOfferFetcher {
    private static final String BASE_URL = "https://www.allampapir.hu";
    private static final Pattern OFFER_PATTERN = Pattern.compile("\"(\\d+)\"\\s*:\\s*\\{([^{}]*)}");
    private static final Pattern NUMBER_PATTERN = Pattern.compile("(\\d+(?:[.,]\\d+)?)");
    private final HttpClient httpClient;

    public RetailOfferFetcher() {
        CookieManager cookieManager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        httpClient = HttpClient.newBuilder()
                .cookieHandler(cookieManager)
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public List<Offer> fetchAvailableOffers() throws IOException, InterruptedException {
        String csrfToken = fetchCsrfToken();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/api/retailInterest/get_data_with_filter"))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "AllampapirPortfolio/1.0 (personal monitoring)")
                .header("Referer", BASE_URL + "/")
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", csrfToken)
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Az ÁKK állampapír-ajánlati adatok letöltése sikertelen (HTTP "
                    + response.statusCode() + ").");
        }
        return rankOffers(parseOffers(response.body(), LocalDate.now()));
    }

    private String fetchCsrfToken() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/api/csrf"))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "AllampapirPortfolio/1.0 (personal monitoring)")
                .header("Referer", BASE_URL + "/")
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Az ÁKK adatforrás CSRF-tokenje nem tölthető le (HTTP "
                    + response.statusCode() + ").");
        }
        String token = stringField("token", response.body());
        if (token == null || token.isBlank()) {
            throw new IOException("Az ÁKK adatforrás válaszából hiányzik a CSRF-token.");
        }
        return token;
    }

    static List<Offer> parseOffers(String json, LocalDate asOfDate) throws IOException {
        List<Offer> offers = new ArrayList<>();
        Matcher matcher = OFFER_PATTERN.matcher(json);
        while (matcher.find()) {
            String item = matcher.group(2);
            String name = stringField("name", item);
            if (name == null || !booleanField("underIssue", item)) {
                continue;
            }
            LocalDate validFrom = parseDate(stringField("validFrom", item));
            LocalDate validTo = parseDate(stringField("validTo", item));
            if ((validFrom != null && validFrom.isAfter(asOfDate))
                    || (validTo != null && validTo.isBefore(asOfDate))) {
                continue;
            }

            String type = valueOr(stringField("type", item), "Állampapír");
            String currentRate = valueOr(stringField("rate", item), "Nincs adat");
            String ehm = stringField("ehm", item);
            BigDecimal rankingYield = firstNumber(ehm);
            if (rankingYield == null) {
                rankingYield = firstNumber(currentRate);
            }
            if (rankingYield == null) {
                continue;
            }
            String currency = determineCurrency(type, name);
            offers.add(new Offer(
                    name,
                    type,
                    currency,
                    currentRate,
                    valueOr(ehm, "Nincs adat"),
                    valueOr(stringField("duration", item), valueOr(stringField("tenor", item), "Nincs adat")),
                    parseDate(stringField("maturity", item)),
                    validFrom,
                    validTo,
                    rankingYield,
                    isVariableRate(type)
            ));
        }
        if (offers.isEmpty()) {
            throw new IOException("Az ÁKK válaszában nem található jelenleg forgalmazott, értékelhető állampapír.");
        }
        return offers;
    }

    static List<Offer> rankOffers(List<Offer> offers) {
        Map<String, List<Offer>> byCurrency = new LinkedHashMap<>();
        for (Offer offer : offers) {
            byCurrency.computeIfAbsent(offer.currency(), currency -> new ArrayList<>()).add(offer);
        }

        List<Offer> ranked = new ArrayList<>();
        for (Map.Entry<String, List<Offer>> entry : byCurrency.entrySet()) {
            List<Offer> currencyOffers = entry.getValue();
            currencyOffers.sort(Comparator.comparing(Offer::rankingYield).reversed()
                    .thenComparing(Offer::series));
            int count = currencyOffers.size();
            int distinctYieldCount = 1;
            for (int index = 1; index < count; index++) {
                if (currencyOffers.get(index).rankingYield()
                        .compareTo(currencyOffers.get(index - 1).rankingYield()) != 0) {
                    distinctYieldCount++;
                }
            }

            int index = 0;
            int yieldGroup = 0;
            while (index < count) {
                int groupEnd = index + 1;
                while (groupEnd < count && currencyOffers.get(groupEnd).rankingYield()
                        .compareTo(currencyOffers.get(index).rankingYield()) == 0) {
                    groupEnd++;
                }
                int score = Math.max(1, 5 - yieldGroup * 5 / distinctYieldCount);
                for (int tiedIndex = index; tiedIndex < groupEnd; tiedIndex++) {
                    ranked.add(currencyOffers.get(tiedIndex).withRank(index + 1, count, score));
                }
                index = groupEnd;
                yieldGroup++;
            }
        }
        ranked.sort(Comparator.comparingInt((Offer offer) -> "HUF".equals(offer.currency()) ? 0 : 1)
                .thenComparingInt(Offer::rank));
        return ranked;
    }

    private static String determineCurrency(String type, String series) {
        String normalized = normalize(type + " " + series);
        return normalized.contains("EUR") || normalized.contains("EMAP") || normalized.contains("PEMAP")
                ? "EUR" : "HUF";
    }

    private static boolean isVariableRate(String type) {
        String normalized = normalize(type);
        return normalized.contains("PMAP") || normalized.contains("BMAP")
                || normalized.contains("EMAP") || normalized.contains("BABA")
                || normalized.contains("BABAKOTVENY");
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toUpperCase(Locale.ROOT);
    }

    private static String stringField(String field, String json) {
        Pattern pattern = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\"([^\"]*)\"");
        Matcher matcher = pattern.matcher(json);
        return matcher.find() ? unescapeJsonString(matcher.group(1).trim()) : null;
    }

    private static String unescapeJsonString(String value) {
        StringBuilder result = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character != '\\' || index + 1 >= value.length()) {
                result.append(character);
                continue;
            }
            char escaped = value.charAt(++index);
            switch (escaped) {
                case '"', '\\', '/' -> result.append(escaped);
                case 'b' -> result.append('\b');
                case 'f' -> result.append('\f');
                case 'n' -> result.append('\n');
                case 'r' -> result.append('\r');
                case 't' -> result.append('\t');
                case 'u' -> {
                    if (index + 4 >= value.length()) {
                        throw new IllegalArgumentException("Hibás Unicode escape az ÁKK válaszában.");
                    }
                    try {
                        result.append((char) Integer.parseInt(value.substring(index + 1, index + 5), 16));
                        index += 4;
                    } catch (NumberFormatException exception) {
                        throw new IllegalArgumentException("Hibás Unicode escape az ÁKK válaszában.", exception);
                    }
                }
                default -> result.append(escaped);
            }
        }
        return result.toString();
    }

    private static boolean booleanField(String field, String json) {
        Pattern pattern = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*true");
        return pattern.matcher(json).find();
    }

    private static LocalDate parseDate(String value) throws IOException {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            if (value.matches("\\d{4}\\.\\d{2}\\.\\d{2}")) {
                return LocalDate.parse(value.replace('.', '-'));
            }
            return LocalDate.parse(value);
        } catch (RuntimeException exception) {
            throw new IOException("Érvénytelen dátum az ÁKK válaszában: " + value, exception);
        }
    }

    private static BigDecimal firstNumber(String value) {
        if (value == null) {
            return null;
        }
        Matcher matcher = NUMBER_PATTERN.matcher(value);
        if (!matcher.find()) {
            return null;
        }
        try {
            return new BigDecimal(matcher.group(1).replace(',', '.'));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    public record Offer(
            String series,
            String type,
            String currency,
            String currentRate,
            String ehm,
            String duration,
            LocalDate maturity,
            LocalDate validFrom,
            LocalDate validTo,
            BigDecimal rankingYield,
            boolean variableRate,
            int rank,
            int rankCount,
            int score
    ) {
        private Offer(
                String series,
                String type,
                String currency,
                String currentRate,
                String ehm,
                String duration,
                LocalDate maturity,
                LocalDate validFrom,
                LocalDate validTo,
                BigDecimal rankingYield,
                boolean variableRate
        ) {
            this(series, type, currency, currentRate, ehm, duration, maturity, validFrom, validTo,
                    rankingYield, variableRate, 0, 0, 0);
        }

        private Offer withRank(int rank, int rankCount, int score) {
            return new Offer(series, type, currency, currentRate, ehm, duration, maturity,
                    validFrom, validTo, rankingYield, variableRate, rank, rankCount, score);
        }
    }
}
