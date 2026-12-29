package io.github.lj0x3f.kindlebrief;

import java.util.List;

/** What the reader sees. Stored as JSON in daily_brief.content. */
public record BriefContent(List<Story> stories, List<Word> words) {

    public record Story(String headline, String topic, String summary, String commentary, List<Source> sources) {}

    public record Source(String name, String title, String url) {}

    public record Word(
            String word,
            String pronunciation,
            String partOfSpeech,
            String chinese,
            String meaning,
            String example,
            String usageScenario) {}
}
