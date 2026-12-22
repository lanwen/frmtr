package dev.lanwen.frmtr.gradle.rewrite;

import dev.lanwen.frmtr.FormatterException;
import dev.lanwen.frmtr.VerifiedLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import org.openrewrite.Cursor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;

final class BraceRewritePlan extends JavaIsoVisitor<Void> {

    private final VerifiedLayout layout;

    private final Map<UUID, RewritePositions.Range> positions;

    private final boolean switchRules;

    private final boolean lambdas;

    private final List<Insertion> switchInsertions = new ArrayList<>();

    private final List<LambdaSite> lambdaSites = new ArrayList<>();

    BraceRewritePlan(J.CompilationUnit tree, VerifiedLayout layout, boolean switchRules, boolean lambdas) {
        this.layout = layout;
        this.positions = RewritePositions.measure(tree, layout.text());
        this.switchRules = switchRules;
        this.lambdas = lambdas;
        visit(tree, null);
    }

    boolean hasLambdas() {
        return !lambdaSites.isEmpty();
    }

    int firstLambdaOffset() {
        return lambdaSites.getFirst().start();
    }

    @Override
    public J.Case visitCase(J.Case rule, Void unused) {
        if (
            switchRules
            && rule.getType() == J.Case.Type.Rule
            && rule.getBody() != null
            && !(rule.getBody() instanceof J.Block)
        ) {
            var range = positions.get(rule.getId());
            if (canWrap(range, range.start())) {
                planSwitchRule(rule, range);
            }
        }
        return super.visitCase(rule, unused);
    }

    private void planSwitchRule(J.Case rule, RewritePositions.Range range) {
        var body = positions.get(rule.getBody().getId());
        String source = layout.text();
        if (!source.startsWith("->", body.prefixStart() - 2) || source.charAt(range.end() - 1) != ';') {
            long line = source.substring(0, body.start())
                    .chars()
                    .filter(character -> character == '\n')
                    .count() + 1;
            throw new FormatterException("Cannot locate switch rule body near line " + line + ".");
        }
        Object owner = getCursor()
                .dropParentUntil(node -> node instanceof J.SwitchExpression
                        || node instanceof J.Switch
                        || node == Cursor.ROOT_VALUE
                )
                .getValue();
        boolean yield = owner instanceof J.SwitchExpression && !(rule.getBody() instanceof J.Throw);
        switchInsertions.add(new Insertion(
            body.prefixStart(),
            yield && body.prefixStart() == body.start() ? " { yield " : " { "
        ));
        if (yield && body.prefixStart() != body.start()) {
            switchInsertions.add(new Insertion(body.start(), "yield "));
        }
        switchInsertions.add(new Insertion(range.end(), " }"));
    }

    @Override
    public J.Lambda visitLambda(J.Lambda lambda, Void unused) {
        if (lambdas && !(lambda.getBody() instanceof J.Block)) {
            var range = positions.get(lambda.getId());
            var body = positions.get(lambda.getBody().getId());
            if (canWrap(range, body.prefixStart())) {
                lambdaSites.add(new LambdaSite(range.start(), body.start(), body.end()));
            }
        }
        return super.visitLambda(lambda, unused);
    }

    private boolean canWrap(RewritePositions.Range range, int multilineStart) {
        int newline = layout.text().indexOf('\n', multilineStart);
        return newline >= 0
            && newline < range.end()
            && layout.protectedSpans()
                    .stream()
                    .noneMatch(span -> range.start() < span.end() && span.start() < range.end());
    }

    String apply(Predicate<LambdaSite> returnsVoid) {
        List<Insertion> insertions = new ArrayList<>(switchInsertions);
        for (LambdaSite site : lambdaSites) {
            insertions.add(new Insertion(site.bodyStart(), returnsVoid.test(site) ? "{ " : "{ return "));
            insertions.add(new Insertion(site.bodyEnd(), "; }"));
        }
        if (insertions.isEmpty()) {
            return layout.text();
        }
        // At a shared offset, later insertions go before earlier ones, closing nested lambdas from the inside out.
        insertions.sort(Comparator.comparingInt(Insertion::offset).reversed());
        StringBuilder rewritten = new StringBuilder(layout.text());
        for (Insertion insertion : insertions) {
            rewritten.insert(insertion.offset(), insertion.text());
        }
        return rewritten.toString();
    }

    record LambdaSite(int start, int bodyStart, int bodyEnd) {}

    private record Insertion(int offset, String text) {}
}
