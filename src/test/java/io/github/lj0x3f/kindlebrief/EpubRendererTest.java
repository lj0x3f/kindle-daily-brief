package io.github.lj0x3f.kindlebrief;

import static org.assertj.core.api.Assertions.assertThat;

import com.adobe.epubcheck.api.EpubCheck;
import io.github.lj0x3f.kindlebrief.BriefContent.Source;
import io.github.lj0x3f.kindlebrief.BriefContent.Story;
import io.github.lj0x3f.kindlebrief.BriefContent.Word;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EpubRendererTest {

    private final EpubRenderer renderer = new EpubRenderer(new BriefProperties(
            null, null, new BriefProperties.Content("Tom & Jo's <Brief>", 8, 8, 7), null, null));

    private static final Story STORY = new Story("Markets & <rates>", "Business", "Up \"5%\"\u0000\u000b today.",
            "The Hill — 'too late'.",
            List.of(new Source("BBC", "t", "https://example.com/a?x=1&y=2"),
                    new Source("Odd", "t", "https://example.com/a b")));
    private static final Word WORD = new Word("hawkish", "/ˈhɔːkɪʃ/", "adjective", "鹰派的", "Favouring high rates",
            "She sounded hawkish.", "In finance talk.");

    @Test
    void isValidEpubEvenWithAwkwardText() throws Exception {
        check(new BriefContent(List.of(STORY, STORY), List.of(WORD)));
    }

    @Test
    void isValidWithoutWordsOrCommentary() throws Exception {
        check(new BriefContent(List.of(new Story("A", "World", "B", "", List.of())), List.of()));
    }

    private void check(BriefContent content) throws Exception {
        byte[] epub = renderer.render(
                new Brief(LocalDate.of(2026, 12, 28), 2, UUID.randomUUID(), "m", Instant.now(), content));
        Path file = Files.write(Path.of("target", "sample-" + content.words().size() + ".epub"), epub);
        StringWriter report = new StringWriter();
        // 0 means no errors and no warnings.
        int problems = new EpubCheck(file.toFile(), new PrintWriter(report, true)).doValidate();
        assertThat(problems).as(report.toString()).isZero();
    }
}
