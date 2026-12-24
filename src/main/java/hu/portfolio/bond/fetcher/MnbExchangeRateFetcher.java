package hu.portfolio.bond.fetcher;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

public class MnbExchangeRateFetcher {
    private static final String PAGE_URL = "https://www.mnb.hu/arfolyamok";
    private static final Pattern RATE_DATE_PATTERN = Pattern.compile(
            "Napi árfolyamok:\\s*(\\d{4})\\.\\s+(\\p{L}+)\\s+(\\d{1,2})\\.");

    private final HttpClient httpClient = createHttpClient();

    private static HttpClient createHttpClient() {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL);

        if (System.getProperty("os.name").startsWith("Windows")) {
            try {
                KeyStore windowsRoots = KeyStore.getInstance("Windows-ROOT");
                windowsRoots.load(null, null);
                TrustManagerFactory trustManagers =
                        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                trustManagers.init(windowsRoots);
                SSLContext sslContext = SSLContext.getInstance("TLS");
                sslContext.init(null, trustManagers.getTrustManagers(), null);
                builder.sslContext(sslContext);
            } catch (GeneralSecurityException | IOException e) {
                throw new IllegalStateException("Nem sikerült betölteni a Windows tanúsítványtárát.", e);
            }
        }

        return builder.build();
    }

    public ExchangeRate fetchCurrentEurHufRate() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(PAGE_URL))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "AllampapirPortfolio/1.0 (personal monitoring)")
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Az MNB árfolyamoldal HTTP hibát adott: " + response.statusCode());
        }

        Document page = Jsoup.parse(response.body());
        BigDecimal unit = null;
        BigDecimal value = null;
        for (Element row : page.select("table tr")) {
            Elements cells = row.select("td");
            if (cells.size() >= 4 && "EUR".equalsIgnoreCase(cells.get(0).text().trim())) {
                unit = parseHungarianNumber(cells.get(2).text());
                value = parseHungarianNumber(cells.get(3).text());
                break;
            }
        }
        if (unit == null || value == null || unit.signum() <= 0) {
            throw new IOException("Az MNB oldalán nem található érvényes EUR árfolyam.");
        }

        Matcher dateMatcher = RATE_DATE_PATTERN.matcher(page.text());
        if (!dateMatcher.find()) {
            throw new IOException("Az MNB oldalán nem található az árfolyam dátuma.");
        }
        LocalDate rateDate = parseHungarianDate(dateMatcher);
        BigDecimal hufPerEur = value.divide(unit, 6, RoundingMode.HALF_UP);
        return new ExchangeRate(hufPerEur, rateDate);
    }

    private BigDecimal parseHungarianNumber(String value) throws IOException {
        try {
            return new BigDecimal(value.trim().replace(" ", "").replace(",", "."));
        } catch (NumberFormatException e) {
            throw new IOException("Érvénytelen számformátum az MNB árfolyamoldalán: " + value, e);
        }
    }

    private LocalDate parseHungarianDate(Matcher matcher) throws IOException {
        int year = Integer.parseInt(matcher.group(1));
        int month = switch (matcher.group(2).toLowerCase(Locale.forLanguageTag("hu-HU"))) {
            case "január" -> 1;
            case "február" -> 2;
            case "március" -> 3;
            case "április" -> 4;
            case "május" -> 5;
            case "június" -> 6;
            case "július" -> 7;
            case "augusztus" -> 8;
            case "szeptember" -> 9;
            case "október" -> 10;
            case "november" -> 11;
            case "december" -> 12;
            default -> throw new IOException("Ismeretlen hónapnév az MNB árfolyamoldalán.");
        };
        int day = Integer.parseInt(matcher.group(3));
        return LocalDate.of(year, month, day);
    }

    public record ExchangeRate(BigDecimal hufPerEur, LocalDate rateDate) {}
}
