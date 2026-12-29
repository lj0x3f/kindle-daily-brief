package io.github.lj0x3f.kindlebrief;

import java.time.LocalDate;
import java.util.List;

/** Turns feed items into a brief. Implement this to use another LLM provider. */
public interface BriefWriter {

    BriefContent write(LocalDate date, List<FeedItem> items, History history);
}
