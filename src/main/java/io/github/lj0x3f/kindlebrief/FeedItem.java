package io.github.lj0x3f.kindlebrief;

/** One article from an RSS or Atom feed. The id is how the model refers back to it. */
public record FeedItem(int id, Kind kind, String source, String title, String description, String url) {

    public enum Kind { NEWS, COMMENTARY }
}
