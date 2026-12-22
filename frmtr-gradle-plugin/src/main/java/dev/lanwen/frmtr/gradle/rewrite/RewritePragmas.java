package dev.lanwen.frmtr.gradle.rewrite;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.Position;
import com.github.javaparser.Range;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.comments.Comment;
import dev.lanwen.frmtr.FormatterException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntPredicate;

/** Keeps source edits outside the ranges marked by formatter pragmas. */
record RewritePragmas(List<String> comments, List<String> protectedText, IntPredicate enabledAt) {
    static RewritePragmas parse(String source) {
        var parser = new JavaParser(
            new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.BLEEDING_EDGE)
        );
        var parsed = parser.parse(source);
        if (!parsed.isSuccessful()) {
            throw new FormatterException("Cannot verify comments and formatter pragmas in Java rewrite.");
        }
        CompilationUnit unit = parsed.getResult().orElseThrow();
        List<Comment> comments = unit.getAllContainedComments()
                .stream()
                .sorted(Comparator.comparing(comment -> comment.getBegin().orElseThrow()))
                .toList();
        List<Integer> lines = lineStarts(source);
        List<Span> protectedSpans = new ArrayList<>();
        int off = -1;
        for (Comment comment : comments) {
            String content = comment.getContent();
            Range range = comment.getRange().orElseThrow();
            int start = offset(lines, range.begin);
            int after = offset(lines, range.end) + 1;
            if (content.contains("@formatter:off") || content.contains("frmtr-ignore-start")) {
                if (off < 0) {
                    off = start;
                }
            } else if (content.contains("@formatter:on") || content.contains("frmtr-ignore-end")) {
                if (off >= 0) {
                    protectedSpans.add(new Span(off, after));
                    off = -1;
                }
            } else if (content.contains("frmtr-ignore")) {
                Range ignored = comment.getCommentedNode().flatMap(Node::getRange).orElse(null);
                Span span = ignored == null
                    ? new Span(start, source.length())
                    : new Span(
                        Math.min(start, offset(lines, ignored.begin)),
                        Math.max(after, offset(lines, ignored.end) + 1)
                    );
                protectedSpans.add(span);
            }
        }
        if (off >= 0) {
            protectedSpans.add(new Span(off, source.length()));
        }
        return new RewritePragmas(
            comments.stream().map(comment -> comment.getClass().getName() + ":" + comment.getContent()).toList(),
            protectedSpans.stream().map(span -> source.substring(span.start(), span.end())).toList(),
            position -> protectedSpans.stream().noneMatch(
                span -> position >= span.start() && position < span.end()
            )
        );
    }

    void verify(RewritePragmas after) {
        if (!comments.equals(after.comments) || !protectedText.equals(after.protectedText)) {
            throw new FormatterException("Java rewrite changed comments or formatter-disabled source.");
        }
    }

    private static List<Integer> lineStarts(String source) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < source.length(); i++) {
            if (
                source.charAt(i) == '\n'
                || (source.charAt(i) == '\r' && (i + 1 == source.length() || source.charAt(i + 1) != '\n'))
            ) {
                starts.add(i + 1);
            }
        }
        return starts;
    }

    private static int offset(List<Integer> lines, Position position) {
        return lines.get(position.line - 1) + position.column - 1;
    }

    private record Span(int start, int end) {}
}
