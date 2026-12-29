package io.github.lj0x3f.kindlebrief;

import io.github.lj0x3f.kindlebrief.BriefContent.Source;
import io.github.lj0x3f.kindlebrief.BriefContent.Story;
import io.github.lj0x3f.kindlebrief.BriefContent.Word;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Component;

/** Builds an EPUB 3 file: one chapter of news and one of words. */
@Component
public class EpubRenderer {

    private static final DateTimeFormatter LONG_DATE = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US);

    private static final String CSS = """
            body { margin: 0 3%; line-height: 1.4; }
            h1 { font-size: 1.5em; margin: 0.5em 0 0.2em; }
            h2 { font-size: 1.15em; margin: 0 0 0.3em; }
            p { margin: 0.3em 0; }
            .date, .topic, .sources { font-size: 0.8em; color: #555; }
            .item { margin: 1.4em 0; page-break-inside: avoid; }
            .example { font-style: italic; }
            """;

    private final String title;

    public EpubRenderer(BriefProperties properties) {
        this.title = properties.content().title();
    }

    public byte[] render(Brief brief) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            // The EPUB standard wants this entry first and uncompressed.
            byte[] type = "application/epub+zip".getBytes(StandardCharsets.US_ASCII);
            CRC32 crc = new CRC32();
            crc.update(type);
            ZipEntry mimetype = new ZipEntry("mimetype");
            mimetype.setMethod(ZipEntry.STORED);
            mimetype.setSize(type.length);
            mimetype.setCrc(crc.getValue());
            zip.putNextEntry(mimetype);
            zip.write(type);
            zip.closeEntry();

            boolean hasWords = !brief.content().words().isEmpty();
            add(zip, "META-INF/container.xml", """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                      </rootfiles>
                    </container>
                    """);
            add(zip, "OEBPS/content.opf", packageFile(brief, hasWords));
            add(zip, "OEBPS/nav.xhtml", navigation(brief, hasWords));
            add(zip, "OEBPS/style.css", CSS);
            add(zip, "OEBPS/news.xhtml", news(brief));
            if (hasWords) {
                add(zip, "OEBPS/words.xhtml", words(brief));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private String packageFile(Brief brief, boolean hasWords) {
        String fullTitle = title + " " + brief.date() + (brief.version() > 1 ? " v" + brief.version() : "");
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id" xml:lang="en">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:identifier id="id">urn:uuid:%s</dc:identifier>
                    <dc:title>%s</dc:title>
                    <dc:creator>%s</dc:creator>
                    <dc:language>en</dc:language>
                    <dc:date>%s</dc:date>
                    <meta property="dcterms:modified">%s</meta>
                  </metadata>
                  <manifest>
                    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    <item id="css" href="style.css" media-type="text/css"/>
                    <item id="news" href="news.xhtml" media-type="application/xhtml+xml"/>
                %s  </manifest>
                  <spine>
                    <itemref idref="news"/>
                %s  </spine>
                </package>
                """.formatted(brief.id(), escape(fullTitle), escape(title), brief.date(),
                brief.createdAt().truncatedTo(ChronoUnit.SECONDS),
                hasWords ? "    <item id=\"words\" href=\"words.xhtml\" media-type=\"application/xhtml+xml\"/>\n" : "",
                hasWords ? "    <itemref idref=\"words\"/>\n" : "");
    }

    private String navigation(Brief brief, boolean hasWords) {
        List<Story> stories = brief.content().stories();
        StringBuilder links = new StringBuilder();
        for (int i = 0; i < stories.size(); i++) {
            links.append("<li><a href=\"news.xhtml#s%d\">%s</a></li>\n"
                    .formatted(i + 1, escape(stories.get(i).headline())));
        }
        return page("Contents", """
                <nav epub:type="toc"><h1>Contents</h1><ol>
                <li><a href="news.xhtml">News</a><ol>
                %s</ol></li>
                %s</ol></nav>
                """.formatted(links, hasWords ? "<li><a href=\"words.xhtml\">Words</a></li>\n" : ""));
    }

    private String news(Brief brief) {
        StringBuilder body = new StringBuilder("<h1>%s</h1>\n<p class=\"date\">%s</p>\n"
                .formatted(escape(title), brief.date().format(LONG_DATE)));
        int number = 0;
        for (Story s : brief.content().stories()) {
            number++;
            body.append("""
                    <div class="item" id="s%d">
                    <p class="topic">%s</p>
                    <h2>%d. %s</h2>
                    <p>%s</p>
                    %s<p class="sources">%s</p>
                    </div>
                    """.formatted(number, escape(s.topic()), number, escape(s.headline()), escape(s.summary()),
                    s.commentary().isBlank() ? "" : "<p><b>Commentary:</b> " + escape(s.commentary()) + "</p>\n",
                    s.sources().stream().map(EpubRenderer::link).collect(Collectors.joining(" · "))));
        }
        return page(title, body.toString());
    }

    private String words(Brief brief) {
        StringBuilder body = new StringBuilder("<h1>Words</h1>\n");
        for (Word w : brief.content().words()) {
            body.append("""
                    <div class="item">
                    <h2>%s</h2>
                    <p class="topic">%s %s</p>
                    <p><span lang="zh-CN" xml:lang="zh-CN">%s</span></p>
                    <p>%s</p>
                    <p class="example">%s</p>
                    <p><b>When to use it:</b> %s</p>
                    </div>
                    """.formatted(escape(w.word()), escape(w.pronunciation()), escape(w.partOfSpeech()),
                    escape(w.chinese()), escape(w.meaning()), escape(w.example()), escape(w.usageScenario())));
        }
        return page("Words", body.toString());
    }

    private static String link(Source source) {
        return "<a href=\"%s\">%s</a>".formatted(escape(source.url().replace(" ", "%20")), escape(source.name()));
    }

    private static String page(String title, String body) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE html>
                <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="en" xml:lang="en">
                <head><title>%s</title><link rel="stylesheet" type="text/css" href="style.css"/></head>
                <body>
                %s</body>
                </html>
                """.formatted(escape(title), body);
    }

    private static void add(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    /** Escapes XML and drops characters that XML 1.0 forbids. One bad character makes Kindle reject the file. */
    static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length() + 16);
        text.codePoints().forEach(c -> {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                default -> {
                    boolean allowed = c == '\t' || c == '\n' || c == '\r' || (c >= 0x20 && c <= 0xD7FF)
                            || (c >= 0xE000 && c <= 0xFFFD) || c >= 0x10000;
                    if (allowed) {
                        out.appendCodePoint(c);
                    }
                }
            }
        });
        return out.toString();
    }
}
