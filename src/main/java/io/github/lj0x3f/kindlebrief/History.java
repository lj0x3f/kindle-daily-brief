package io.github.lj0x3f.kindlebrief;

import java.util.List;

/** Headlines and words from recent days, so that a new brief does not repeat them. */
public record History(List<String> headlines, List<String> words) {}
