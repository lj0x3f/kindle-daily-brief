package io.github.lj0x3f.kindlebrief;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Checks every minute whether today's brief is due and unfinished. Unlike a cron trigger, this
 * catches up when the computer was off or asleep at the scheduled time.
 */
@Component
@ConditionalOnBooleanProperty("brief.schedule.enabled")
public class DailyJob {

    private static final Logger log = LoggerFactory.getLogger(DailyJob.class);

    private final BriefProperties.Schedule schedule;
    private final BriefService service;
    private final Clock clock;

    private LocalDate attemptsDate;
    private int attempts;
    private Instant nextAttempt = Instant.MIN;

    public DailyJob(BriefProperties properties, BriefService service, Clock clock) {
        this.schedule = properties.schedule();
        this.service = service;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 1, initialDelay = 0, timeUnit = TimeUnit.MINUTES)
    public void tick() {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(schedule.zone()));
        LocalDate today = now.toLocalDate();
        if (!today.equals(attemptsDate)) {
            attemptsDate = today;
            attempts = 0;
            nextAttempt = Instant.MIN;
        }
        if (now.toLocalTime().isBefore(schedule.time())
                || attempts >= schedule.maxAttempts()
                || now.toInstant().isBefore(nextAttempt)
                || service.isComplete(today)) {
            return;
        }

        attempts++;
        nextAttempt = now.toInstant().plus(schedule.retryDelay());
        try {
            BriefService.Result result = service.run(false);
            if (!result.failed().isEmpty()) {
                log.warn("Attempt {} of {}: not delivered to {}", attempts, schedule.maxAttempts(), result.failed());
            }
        } catch (BriefService.AlreadyRunningException e) {
            attempts--; // A manual run is doing the work.
        } catch (Exception e) {
            log.error("Attempt {} of {} failed", attempts, schedule.maxAttempts(), e);
        }
    }
}
