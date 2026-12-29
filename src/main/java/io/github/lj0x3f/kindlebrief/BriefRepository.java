package io.github.lj0x3f.kindlebrief;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class BriefRepository {

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock clock;

    public BriefRepository(JdbcClient jdbc, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** Saves the content as the next version for that date. */
    public Brief save(LocalDate date, String model, BriefContent content) {
        return jdbc.sql("""
                INSERT INTO daily_brief (brief_date, version, id, model, content, created_at)
                SELECT :date, COALESCE(MAX(version), 0) + 1, :id, :model, :content::jsonb, :now
                FROM daily_brief WHERE brief_date = :date
                RETURNING *
                """)
                .param("date", date)
                .param("id", UUID.randomUUID())
                .param("model", model)
                .param("content", json.writeValueAsString(content))
                .param("now", now())
                .query(this::toBrief)
                .single();
    }

    public Optional<Brief> findLatest(LocalDate date) {
        return jdbc.sql("SELECT * FROM daily_brief WHERE brief_date = :date ORDER BY version DESC LIMIT 1")
                .param("date", date)
                .query(this::toBrief)
                .optional();
    }

    public Optional<Brief> find(LocalDate date, int version) {
        return jdbc.sql("SELECT * FROM daily_brief WHERE brief_date = :date AND version = :version")
                .param("date", date)
                .param("version", version)
                .query(this::toBrief)
                .optional();
    }

    public List<Brief> findRecent(int limit) {
        return jdbc.sql("SELECT * FROM daily_brief ORDER BY brief_date DESC, version DESC LIMIT :limit")
                .param("limit", limit)
                .query(this::toBrief)
                .list();
    }

    public History history(LocalDate before, int days) {
        List<BriefContent> past = jdbc.sql("""
                SELECT * FROM daily_brief WHERE brief_date < :before AND brief_date >= :from
                ORDER BY brief_date DESC, version DESC
                """)
                .param("before", before)
                .param("from", before.minusDays(days))
                .query(this::toBrief)
                .list().stream().map(Brief::content).toList();
        return new History(
                past.stream().flatMap(c -> c.stories().stream()).map(BriefContent.Story::headline).distinct().toList(),
                past.stream().flatMap(c -> c.words().stream()).map(BriefContent.Word::word).distinct().toList());
    }

    public Set<String> recipientsSent(Brief brief) {
        return new HashSet<>(jdbc.sql("SELECT recipient FROM delivery WHERE brief_id = :id AND status = 'SENT'")
                .param("id", brief.id())
                .query(String.class)
                .list());
    }

    /** Records the outcome of one email. A null error means it was sent. */
    public void recordDelivery(Brief brief, String recipient, String error) {
        jdbc.sql("""
                INSERT INTO delivery (brief_date, version, brief_id, recipient, status, error, updated_at)
                VALUES (:date, :version, :id, :recipient, :status, :error, :now)
                ON CONFLICT (brief_date, version, brief_id, recipient)
                DO UPDATE SET status = EXCLUDED.status, error = EXCLUDED.error, updated_at = EXCLUDED.updated_at
                """)
                .param("date", brief.date())
                .param("version", brief.version())
                .param("id", brief.id())
                .param("recipient", recipient)
                .param("status", error == null ? "SENT" : "FAILED")
                .param("error", error)
                .param("now", now())
                .update();
    }

    private Brief toBrief(ResultSet rs, int row) throws SQLException {
        return new Brief(
                rs.getObject("brief_date", LocalDate.class),
                rs.getInt("version"),
                rs.getObject("id", UUID.class),
                rs.getString("model"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                json.readValue(rs.getString("content"), BriefContent.class));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
    }
}
