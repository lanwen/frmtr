package dev.lanwen.frmtr.gradle.rewrite;

import dev.lanwen.frmtr.FormatterException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;
import org.openrewrite.Cursor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;

final class MultilineSwitchRules {

    private MultilineSwitchRules() {}

    static String rewrite(J.CompilationUnit tree, String source, IntPredicate enabledAt) {
        var positions = RewritePositions.measure(tree, source);
        List<Insertion> insertions = new ArrayList<>();
        new JavaIsoVisitor<Void>() {
            @Override
            public J.Case visitCase(J.Case rule, Void unused) {
                if (
                    rule.getType() == J.Case.Type.Rule
                    && rule.getBody() != null
                    && !(rule.getBody() instanceof J.Block)
                ) {
                    var ruleRange = positions.get(rule.getId());
                    var bodyRange = positions.get(rule.getBody().getId());
                    Object owner = getCursor()
                            .dropParentUntil(node -> node instanceof J.SwitchExpression
                                    || node instanceof J.Switch
                                    || node == Cursor.ROOT_VALUE
                            )
                            .getValue();
                    if (needsBraces(source, ruleRange, enabledAt)) {
                        if (
                            !source.startsWith("->", bodyRange.prefixStart() - 2)
                            || source.charAt(ruleRange.end() - 1) != ';'
                        ) {
                            long line = source.substring(0, bodyRange.start())
                                    .chars()
                                    .filter(character -> character == '\n')
                                    .count() + 1;
                            throw new FormatterException("Cannot locate switch rule body near line " + line + ".");
                        }
                        boolean yield = owner instanceof J.SwitchExpression && !(rule.getBody() instanceof J.Throw);
                        boolean hasPrefix = bodyRange.prefixStart() != bodyRange.start();
                        insertions.add(
                            new Insertion(bodyRange.prefixStart(), yield && !hasPrefix ? " { yield " : " { ")
                        );
                        if (yield && hasPrefix) {
                            insertions.add(new Insertion(bodyRange.start(), "yield "));
                        }
                        insertions.add(new Insertion(ruleRange.end(), " }"));
                    }
                }
                return super.visitCase(rule, unused);
            }
        }.visit(tree, null);
        StringBuilder rewritten = new StringBuilder(source);
        insertions.sort(Comparator.comparingInt(Insertion::offset).reversed());
        for (Insertion insertion : insertions) {
            rewritten.insert(insertion.offset(), insertion.text());
        }
        return rewritten.toString();
    }

    private static boolean needsBraces(String source, RewritePositions.Range rule, IntPredicate enabledAt) {
        return source.substring(rule.start(), rule.end()).indexOf('\n') >= 0
            && IntStream.range(rule.start(), rule.end()).allMatch(enabledAt);
    }

    private record Insertion(int offset, String text) {}
}
