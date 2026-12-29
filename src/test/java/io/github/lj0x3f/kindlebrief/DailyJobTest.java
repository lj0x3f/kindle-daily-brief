package io.github.lj0x3f.kindlebrief;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DailyJobTest {

    private final BriefService service = mock(BriefService.class);
    private final Clock clock = mock(Clock.class);
    private DailyJob job;

    @BeforeEach
    void setUp() {
        when(clock.withZone(any())).thenAnswer(i -> Clock.fixed(clock.instant(), i.getArgument(0)));
        job = new DailyJob(new BriefProperties(new BriefProperties.Schedule(true, LocalTime.of(7, 0),
                ZoneId.of("America/New_York"), 3, Duration.ofMinutes(15)), null, null, null, null), service, clock);
    }

    private void tickAt(String newYorkTime) {
        when(clock.instant()).thenReturn(Instant.parse(newYorkTime + "-05:00"));
        job.tick();
    }

    @Test
    void waitsForTheScheduledTime() {
        tickAt("2026-12-28T06:59:00");
        verify(service, never()).run(false);
    }

    @Test
    void catchesUpLaterInTheDay() {
        when(service.run(false)).thenThrow(new IllegalStateException("only the call matters here"));
        tickAt("2026-12-28T15:20:00");
        verify(service).run(false);
    }

    @Test
    void doesNothingWhenComplete() {
        when(service.isComplete(any())).thenReturn(true);
        tickAt("2026-12-28T07:00:00");
        verify(service, never()).run(false);
    }

    @Test
    void retriesAfterADelayThenStopsUntilTomorrow() {
        when(service.run(false)).thenThrow(new IllegalStateException("boom"));
        tickAt("2026-12-28T07:00:00");
        tickAt("2026-12-28T07:01:00");
        verify(service, times(1)).run(false);
        tickAt("2026-12-28T07:15:00");
        tickAt("2026-12-28T07:30:00");
        tickAt("2026-12-28T07:45:00");
        verify(service, times(3)).run(false);
        tickAt("2026-12-29T07:00:00");
        verify(service, times(4)).run(false);
    }
}
