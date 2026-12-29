package io.github.lj0x3f.kindlebrief;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** The daily job: read feeds, write the brief, save it, email it. */
@Service
public class BriefService {

    public static class AlreadyRunningException extends RuntimeException {
        AlreadyRunningException() {
            super("A brief is already being prepared");
        }
    }

    /** failed lists the recipients that still have not received this brief. */
    public record Result(Brief brief, boolean created, List<String> sent, List<String> failed) {}

    private static final Logger log = LoggerFactory.getLogger(BriefService.class);

    private final BriefProperties properties;
    private final FeedReader feedReader;
    private final BriefWriter writer;
    private final BriefRepository repository;
    private final EpubRenderer epub;
    private final KindleMailer mailer;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();

    public BriefService(BriefProperties properties, FeedReader feedReader, BriefWriter writer,
            BriefRepository repository, EpubRenderer epub, KindleMailer mailer, Clock clock) {
        this.properties = properties;
        this.feedReader = feedReader;
        this.writer = writer;
        this.repository = repository;
        this.epub = epub;
        this.mailer = mailer;
        this.clock = clock;
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(properties.schedule().zone()));
    }

    /**
     * Makes sure today's brief exists and has reached every recipient. It is safe to call again: it
     * reuses a saved brief and skips recipients that already have it.
     *
     * @param newVersion write a new version even if today already has a brief
     */
    public Result run(boolean newVersion) {
        if (!lock.tryLock()) {
            throw new AlreadyRunningException();
        }
        try {
            LocalDate date = today();
            Brief existing = newVersion ? null : repository.findLatest(date).orElse(null);
            Brief brief = existing != null ? existing : create(date);
            return deliver(brief, existing == null);
        } finally {
            lock.unlock();
        }
    }

    public boolean isComplete(LocalDate date) {
        return repository.findLatest(date)
                .map(b -> repository.recipientsSent(b).containsAll(properties.delivery().recipients()))
                .orElse(false);
    }

    private Brief create(LocalDate date) {
        List<FeedItem> items = feedReader.readAll();
        log.info("Writing the brief for {} from {} feed items", date, items.size());
        BriefContent content = writer.write(date, items,
                repository.history(date, properties.content().historyDays()));
        Brief brief = repository.save(date, properties.llm().model(), content);
        log.info("Saved brief {} version {}: {} stories, {} words",
                date, brief.version(), content.stories().size(), content.words().size());
        return brief;
    }

    private Result deliver(Brief brief, boolean created) {
        Set<String> done = repository.recipientsSent(brief);
        List<String> pending = properties.delivery().recipients().stream().filter(r -> !done.contains(r)).toList();
        if (properties.delivery().recipients().isEmpty()) {
            log.warn("No recipients in brief.delivery.recipients, so nothing was emailed");
        }

        byte[] file = epub.render(brief);
        List<String> sent = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (String recipient : pending) {
            String error = null;
            try {
                mailer.send(recipient, brief.fileName(), file);
                sent.add(recipient);
                log.info("Emailed {} to {}", brief.fileName(), recipient);
            } catch (Exception e) {
                error = e.toString();
                failed.add(recipient);
                log.error("Could not email {} to {}", brief.fileName(), recipient, e);
            }
            repository.recordDelivery(brief, recipient, error);
        }
        return new Result(brief, created, sent, failed);
    }
}
