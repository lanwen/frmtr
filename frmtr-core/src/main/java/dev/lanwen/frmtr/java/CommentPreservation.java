package dev.lanwen.frmtr.java;

import com.github.javaparser.JavaToken;
import com.github.javaparser.ast.CompilationUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Compares lexer tokens so comment attachment to AST nodes cannot affect verification. */
final class CommentPreservation {

    private CommentPreservation() {}

    static Optional<JavaToken> firstMissing(CompilationUnit input, CompilationUnit output) {
        Map<String, Integer> remaining = new HashMap<>();
        for (JavaToken token : output.getTokenRange().orElseThrow()) {
            if (token.getCategory().isComment()) {
                remaining.merge(normalize(token.getText()), 1, Integer::sum);
            }
        }
        for (JavaToken token : input.getTokenRange().orElseThrow()) {
            if (token.getCategory().isComment() && remaining.merge(normalize(token.getText()), -1, Integer::sum) < 0) {
                return Optional.of(token);
            }
        }
        return Optional.empty();
    }

    static List<String> orderedText(CompilationUnit unit) {
        List<String> comments = new ArrayList<>();
        for (JavaToken token : unit.getTokenRange().orElseThrow()) {
            if (token.getCategory().isComment()) {
                comments.add(token.getText());
            }
        }
        return comments;
    }

    private static String normalize(String text) {
        if (text.startsWith("//")) {
            return text.lines().map(String::strip).collect(Collectors.joining("\n"));
        }
        String delimiter = text.startsWith("/**") ? "/**" : "/*";
        String body = text.substring(Math.min(delimiter.length(), text.length() - 2), text.length() - 2);
        return delimiter
            + body.lines()
                    .map(String::strip)
                    .map(line -> line.startsWith("*") ? line.substring(1).strip() : line)
                    .filter(line -> !line.isEmpty())
                    .collect(Collectors.joining("\n"));
    }
}
