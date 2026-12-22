package dev.lanwen.frmtr;

import java.util.List;

/** Verified output with raw-passed source spans and comments in lexical order. */
public record VerifiedLayout(String text, List<Span> protectedSpans, List<String> comments) {
    public VerifiedLayout {
        protectedSpans = List.copyOf(protectedSpans);
        comments = List.copyOf(comments);
    }

    /** Half-open UTF-16 offsets into the formatted source. */
    public record Span(int start, int end) {}
}
