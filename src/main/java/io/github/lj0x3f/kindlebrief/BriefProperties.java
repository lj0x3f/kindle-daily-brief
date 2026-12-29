package io.github.lj0x3f.kindlebrief;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;

/** Everything under "brief:" in application.yml. Bad values stop the app at startup. */
@Validated
@ConfigurationProperties("brief")
public record BriefProperties(
        @Valid @NotNull Schedule schedule,
        @Valid @NotNull Llm llm,
        @Valid @NotNull Content content,
        @Valid @NotNull Delivery delivery,
        @Valid @NotNull Feeds feeds) {

    public record Schedule(
            boolean enabled,
            @NotNull @DateTimeFormat(pattern = "HH:mm") LocalTime time,
            @NotNull ZoneId zone,
            @Min(1) int maxAttempts,
            @NotNull Duration retryDelay) {}

    public record Llm(
            String apiKey,
            String baseUrl,
            @NotBlank String model,
            @Pattern(regexp = "low|medium|high|xhigh|max") @NotNull String effort,
            @Min(1000) long maxTokens,
            boolean fallbacks) {

        /** Keeps the key out of logs. */
        @Override
        public String toString() {
            return "Llm[model=" + model + ", effort=" + effort + "]";
        }
    }

    public record Content(
            @NotBlank String title,
            @Min(1) @Max(30) int stories,
            @Min(0) @Max(30) int words,
            @Min(0) int historyDays) {}

    public record Delivery(@Email String from, List<@NotBlank @Email String> recipients) {

        public Delivery {
            recipients = recipients == null ? List.of() : recipients.stream().distinct().toList();
        }

        @AssertTrue(message = "brief.delivery.from is required when there are recipients")
        public boolean isSenderPresent() {
            return recipients.isEmpty() || (from != null && !from.isBlank());
        }
    }

    public record Feeds(
            @Min(1) int maxItemsPerFeed,
            @NotNull Duration newsMaxAge,
            @NotNull Duration commentaryMaxAge,
            @NotEmpty List<@Valid Feed> news,
            List<@Valid Feed> commentary) {

        public Feeds {
            commentary = commentary == null ? List.of() : commentary;
        }
    }

    public record Feed(@NotBlank String name, @NotBlank String url) {}
}
