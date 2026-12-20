package com.finflow.service;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.stereotype.Service;
import org.w3c.dom.Element;

@Service
public class FinancialWebSearch {
    private static final Pattern CURRENT = Pattern.compile(
            "\\b(current(?:ly)?|latest|today|now|recent(?:ly)?|live|updated?|news|this (?:week|month|quarter|year)|"
                    + "as of|right now|new|changed|announced|market price|share price|stock price|exchange rate|"
                    + "20\\d{2})\\b");
    private static final Pattern FINANCIAL = Pattern.compile(
            "\\b(financ\\w*|econom\\w*|inflation|cpi|wpi|gdp|rbi|repo|interest|bank\\w*|tax\\w*|gst|budget|"
                    + "market\\w*|stocks?|shares?|equity|investment\\w*|funds?|sip|gold|silver|oil|crude|currency|"
                    + "exchange|rupee|dollar|forex|nifty|sensex|bond\\w*|yield|loan\\w*|mortgage|insurance|"
                    + "dividend\\w*|earnings|unemployment|fiscal|monetary|recession|crypto\\w*|bitcoin|"
                    + "commodity|commodities|fd|ppf|epf|nps|pension|deposit\\w*|sebi|ipo|price|prices)\\b");
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private final java.util.concurrent.Semaphore searchSlots = new java.util.concurrent.Semaphore(4);

    public record Source(String title, String publisher, String date, String url, String summary) {}

    static boolean needsSearch(String query) {
        String normalized = query.toLowerCase(Locale.ROOT);
        return CURRENT.matcher(normalized).find() && FINANCIAL.matcher(normalized).find();
    }

    public List<Source> search(String question) {
        if (!searchSlots.tryAcquire()) return List.of();
        try {
            return searchFeeds(question);
        } finally {
            searchSlots.release();
        }
    }

    private List<Source> searchFeeds(String question) {
        String query = question.strip().replaceFirst("(?i)^(?:(?:uh|um|hey|hi)[, ]+)?(?:can you tell me|could you tell me|please tell me|tell me)\\s+", "")
                .replaceFirst("(?i)^(?:what (?:is|are)|how much is|show me)\\s+", "")
                .replaceAll("[?]+$", "");
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
        String bing = "https://www.bing.com/news/search?q=" + encoded + "&format=rss";
        String google = "https://news.google.com/rss/search?q=" + encoded + "&hl=en-IN&gl=IN&ceid=IN:en";
        var first = java.util.concurrent.CompletableFuture.supplyAsync(() -> feed(bing));
        var second = java.util.concurrent.CompletableFuture.supplyAsync(() -> feed(google));
        List<Source> all = new ArrayList<>();
        var direct = first.join();
        var other = second.join();
        for (int i = 0; i < Math.max(direct.size(), other.size()); i++) {
            if (i < direct.size()) all.add(direct.get(i));
            if (i < other.size()) all.add(other.get(i));
        }
        // Prefer distinct reports, with direct publisher links where the feed provides them.
        var unique = new LinkedHashMap<String, Source>();
        for (Source source : all) unique.putIfAbsent(source.title().toLowerCase(Locale.ROOT), source);
        return unique.values().stream().limit(10).toList();
    }

    private List<Source> feed(String url) {
        try {
            var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(14))
                    .header("User-Agent", "FINFLOW/1.0 (financial news reader)").GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var body = response.body()) {
                if (response.statusCode() != 200) return List.of();
                byte[] bytes = body.readNBytes(2 * 1024 * 1024 + 1);
                if (bytes.length > 2 * 1024 * 1024) return List.of();
                return parse(bytes);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (Exception unavailable) {
            return List.of();
        }
    }

    static List<Source> parse(byte[] bytes) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setExpandEntityReferences(false);
        var document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
        var items = document.getElementsByTagName("item");
        var sources = new ArrayList<Source>();
        for (int i = 0; i < Math.min(items.getLength(), 10); i++) {
            var item = (Element) items.item(i);
            String title = clean(value(item, "title"), 300);
            String url = value(item, "link").strip();
            if (title.isBlank() || !safeLink(url)) continue;
            String publisher = clean(value(item, "source"), 100);
            if (publisher.isBlank()) publisher = URI.create(url).getHost();
            sources.add(new Source(title, publisher, clean(value(item, "pubDate"), 100), url,
                    clean(value(item, "description"), 600)));
        }
        return sources;
    }

    private static String value(Element item, String tag) {
        var nodes = item.getElementsByTagName(tag);
        return nodes.getLength() == 0 ? "" : nodes.item(0).getTextContent();
    }

    private static String clean(String value, int maxLength) {
        String text = value.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").strip();
        return text.substring(0, Math.min(maxLength, text.length()));
    }

    private static boolean safeLink(String url) {
        try {
            var uri = URI.create(url);
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null && url.length() <= 1800;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
