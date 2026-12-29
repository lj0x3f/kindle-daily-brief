package io.github.lj0x3f.kindlebrief;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Real database, SMTP, HTTP and Claude SDK. Only the servers at the far end are local fakes. */
@SpringBootTest(properties = {
    "brief.schedule.enabled=false", "brief.llm.api-key=test-key",
    "brief.delivery.from=me@example.com",
    "brief.delivery.recipients=one@kindle.com,two@kindle.com",
    "spring.mail.host=127.0.0.1", "spring.mail.username=", "spring.mail.password=",
    "spring.mail.properties.mail.smtp.auth=false",
    "spring.mail.properties.mail.smtp.starttls.enable=false",
    "spring.mail.properties.mail.smtp.starttls.required=false"
})
class DailyBriefFlowTest {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    static final GreenMail MAIL = new GreenMail(new ServerSetup(0, "127.0.0.1", "smtp"));
    static final HttpServer WEB;
    static final JsonMapper JSON = new JsonMapper();
    static volatile String claudeRequest;
    static volatile String stopReason;
    static volatile int claudeCalls;

    static {
        POSTGRES.start();
        MAIL.start();
        try {
            WEB = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        WEB.createContext("/news", x -> reply(x, 200, "application/rss+xml", rss("Big storm", "https://n.example/1",
                "Old story", "https://n.example/old")));
        WEB.createContext("/opinion", x -> reply(x, 200, "application/rss+xml", rss("Storm lessons",
                "https://o.example/1", "Old view", "https://o.example/old")));
        WEB.createContext("/broken", x -> reply(x, 500, "text/plain", "no"));
        WEB.createContext("/v1/messages", x -> {
            claudeCalls++;
            claudeRequest = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            reply(x, 200, "application/json", claudeReply());
        });
        WEB.start();
    }

    @DynamicPropertySource
    static void servers(DynamicPropertyRegistry registry) {
        String base = "http://127.0.0.1:" + WEB.getAddress().getPort();
        registry.add("spring.mail.port", () -> MAIL.getSmtp().getPort());
        registry.add("brief.llm.base-url", () -> base);
        registry.add("brief.feeds.news[0].name", () -> "Test News");
        registry.add("brief.feeds.news[0].url", () -> base + "/news");
        registry.add("brief.feeds.news[1].name", () -> "Broken");
        registry.add("brief.feeds.news[1].url", () -> base + "/broken");
        registry.add("brief.feeds.commentary[0].name", () -> "Test Opinion");
        registry.add("brief.feeds.commentary[0].url", () -> base + "/opinion");
    }

    @AfterAll
    static void stop() {
        WEB.stop(0);
        MAIL.stop();
    }

    @Autowired BriefService service;
    @Autowired BriefRepository repository;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void clean() throws Exception {
        jdbc.sql("TRUNCATE daily_brief, delivery").update();
        MAIL.purgeEmailFromAllMailboxes();
        claudeCalls = 0;
        stopReason = "end_turn";
    }

    @Test
    void writesSavesAndEmailsTheBrief() throws Exception {
        BriefService.Result result = service.run(false);

        assertThat(result.created()).isTrue();
        assertThat(result.sent()).containsExactly("one@kindle.com", "two@kindle.com");
        assertThat(service.isComplete(service.today())).isTrue();

        // The made-up item 99 is gone, as is the story that had no real source.
        BriefContent saved = repository.findLatest(service.today()).orElseThrow().content();
        assertThat(saved.stories()).hasSize(1);
        assertThat(saved.stories().getFirst().sources()).extracting(BriefContent.Source::url)
                .containsExactly("https://n.example/1", "https://o.example/1");
        assertThat(saved.words().getFirst().chinese()).isEqualTo("韧性");

        JsonNode request = JSON.readTree(claudeRequest);
        assertThat(request.at("/model").asString()).isEqualTo("claude-opus-5-6");
        assertThat(request.at("/output_config/effort").asString()).isEqualTo("medium");
        assertThat(request.at("/output_config/format/type").asString()).isEqualTo("json_schema");
        assertThat(request.at("/fallbacks").asString()).isEqualTo("default");
        assertThat(claudeRequest).contains("Big storm", "Storm lessons").doesNotContain("Old story", "Old view");

        MimeMessage[] mails = MAIL.getReceivedMessages();
        assertThat(mails).hasSize(2);
        assertThat(mails[0].getAllRecipients()).hasSize(1);
        Part attachment = ((MimeMultipart) mails[0].getContent()).getBodyPart(1);
        assertThat(attachment.getFileName()).isEqualTo("Daily-Brief-" + service.today() + ".epub");
        assertThat(attachment.getContentType()).startsWith("application/epub+zip");
        assertThat(attachment.getInputStream().readAllBytes()).startsWith('P', 'K');
    }

    @Test
    void secondRunReusesTheBriefAndSendsNothing() {
        service.run(false);
        BriefService.Result again = service.run(false);
        assertThat(again.created()).isFalse();
        assertThat(again.sent()).isEmpty();
        assertThat(claudeCalls).isEqualTo(1);
    }

    @Test
    void newVersionGetsTheNextNumber() {
        service.run(false);
        assertThat(service.run(true).brief().version()).isEqualTo(2);
        assertThat(repository.findRecent(10)).extracting(Brief::version).containsExactly(2, 1);
    }

    @Test
    void retriesOnlyTheRecipientThatFailed() {
        Brief brief = service.run(false).brief();
        repository.recordDelivery(brief, "two@kindle.com", "mail server down");
        assertThat(service.isComplete(service.today())).isFalse();
        assertThat(service.run(false).sent()).containsExactly("two@kindle.com");
        assertThat(claudeCalls).isEqualTo(1);
    }

    @Test
    void savesNothingWhenTheModelDoesNotFinish() {
        stopReason = "max_tokens";
        assertThatThrownBy(() -> service.run(false)).hasMessageContaining("max_tokens");
        assertThat(repository.findRecent(10)).isEmpty();
        assertThat(MAIL.getReceivedMessages()).isEmpty();
    }

    @Test
    void historyCoversEarlierDaysOnly() {
        Brief today = service.run(false).brief();
        assertThat(repository.history(today.date(), 7).words()).isEmpty();
        History tomorrow = repository.history(today.date().plusDays(1), 7);
        assertThat(tomorrow.words()).containsExactly("resilience");
        assertThat(tomorrow.headlines()).containsExactly("Storm hits coast");
    }

    private static String claudeReply() {
        Map<String, Object> real = Map.of("headline", "Storm hits coast", "topic", "World", "summary", "A storm hit.",
                "commentary", "Test Opinion wants better defences.",
                "newsItems", List.of(1, 99), "commentaryItems", List.of(2));
        Map<String, Object> invented = Map.of("headline", "Invented", "topic", "World", "summary", "No.",
                "commentary", "", "newsItems", List.of(99), "commentaryItems", List.of());
        Map<String, Object> word = Map.of("word", "resilience", "pronunciation", "/rɪˈzɪliəns/", "partOfSpeech", "noun",
                "chinese", "韧性", "meaning", "Ability to recover", "example", "Her resilience is clear.",
                "usageScenario", "At work.");
        String draft = JSON.writeValueAsString(Map.of("stories", List.of(real, invented), "words", List.of(word)));
        return JSON.writeValueAsString(Map.of("id", "msg_1", "type", "message", "role", "assistant",
                "model", "claude-opus-5-6", "stop_reason", stopReason,
                "content", List.of(Map.of("type", "text", "text", draft)),
                "usage", Map.of("input_tokens", 10, "output_tokens", 20)));
    }

    private static String rss(String title, String url, String oldTitle, String oldUrl) {
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        DateTimeFormatter format = DateTimeFormatter.RFC_1123_DATE_TIME;
        return """
                <?xml version="1.0"?><rss version="2.0"><channel><title>t</title><link>https://e.example</link>
                <description>d</description>
                <item><title>%s</title><link>%s</link><description>&lt;p&gt;Text&lt;/p&gt;</description><pubDate>%s</pubDate></item>
                <item><title>%s</title><link>%s</link><pubDate>%s</pubDate></item>
                </channel></rss>""".formatted(title, url, format.format(now.minusHours(1)),
                oldTitle, oldUrl, format.format(now.minusDays(9)));
    }

    private static void reply(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
