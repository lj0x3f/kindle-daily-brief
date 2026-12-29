package io.github.lj0x3f.kindlebrief;

import com.rometools.rome.feed.synd.SyndEntry;
import com.rometools.rome.io.SyndFeedInput;
import com.rometools.rome.io.XmlReader;
import io.github.lj0x3f.kindlebrief.BriefProperties.Feed;
import io.github.lj0x3f.kindlebrief.FeedItem.Kind;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Downloads all configured feeds at once. A broken feed is logged and skipped. */
@Component
public class FeedReader {

    private static final Logger log = LoggerFactory.getLogger(FeedReader.class);
    private static final int MAX_DESCRIPTION = 500;

    private final BriefProperties.Feeds feeds;
    private final Clock clock;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public FeedReader(BriefProperties properties, Clock clock) {
        this.feeds = properties.feeds();
        this.clock = clock;
    }

    public List<FeedItem> readAll() {
        List<Future<List<FeedItem>>> pending = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            feeds.news().forEach(f -> pending.add(executor.submit(() -> read(f, Kind.NEWS, feeds.newsMaxAge()))));
            feeds.commentary().forEach(f ->
                    pending.add(executor.submit(() -> read(f, Kind.COMMENTARY, feeds.commentaryMaxAge()))));
        }

        // Ids are given out here, after the same article in two feeds is reduced to one.
        List<FeedItem> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Future<List<FeedItem>> result : pending) {
            for (FeedItem i : result.resultNow()) {
                if (seen.add(i.url())) {
                    items.add(new FeedItem(items.size() + 1, i.kind(), i.source(), i.title(), i.description(), i.url()));
                }
            }
        }
        if (items.stream().noneMatch(i -> i.kind() == Kind.NEWS)) {
            throw new IllegalStateException("No recent news in any feed. Check the network and brief.feeds.news");
        }
        return items;
    }

    private List<FeedItem> read(Feed feed, Kind kind, Duration maxAge) {
        try {
            Instant oldest = clock.instant().minus(maxAge);
            List<FeedItem> items = new SyndFeedInput()
                    .build(new XmlReader(new ByteArrayInputStream(download(feed.url()))))
                    .getEntries().stream()
                    .filter(e -> isWebLink(e.getLink()) && !text(e.getTitle()).isBlank())
                    .filter(e -> publishedAfter(e, oldest))
                    .limit(feeds.maxItemsPerFeed())
                    .map(e -> new FeedItem(0, kind, feed.name(), text(e.getTitle()), description(e), e.getLink().strip()))
                    .toList();
            log.info("{}: {} recent items", feed.name(), items.size());
            return items;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (Exception e) {
            log.warn("Skipping feed {} ({}): {}", feed.name(), feed.url(), e.toString());
            return List.of();
        }
    }

    private byte[] download(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "Mozilla/5.0 (compatible; daily-brief-rss-reader)")
                .build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode());
        }
        return response.body();
    }

    private static boolean isWebLink(String link) {
        return link != null && link.strip().matches("(?i)https?://.+");
    }

    private static boolean publishedAfter(SyndEntry entry, Instant oldest) {
        Date date = entry.getPublishedDate() != null ? entry.getPublishedDate() : entry.getUpdatedDate();
        return date == null || date.toInstant().isAfter(oldest);
    }

    private static String description(SyndEntry entry) {
        String text = entry.getDescription() == null ? "" : text(entry.getDescription().getValue());
        return text.length() <= MAX_DESCRIPTION ? text : text.substring(0, MAX_DESCRIPTION) + "...";
    }

    private static String text(String html) {
        return html == null ? "" : Jsoup.parse(html).text();
    }
}
