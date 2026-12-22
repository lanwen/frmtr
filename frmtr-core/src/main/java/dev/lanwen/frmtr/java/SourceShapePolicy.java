package dev.lanwen.frmtr.java;

import com.github.javaparser.Range;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SwitchExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.TryStmt;
import dev.lanwen.frmtr.FormatterOptions;
import java.util.Optional;
import java.util.function.ToIntFunction;

/**
 * Single per-run home for "should the formatter respect the author's source shape here?" decisions.
 *
 * <p>Formatting features such as preserving a deliberately multiline call, keeping a blank line between members, or
 * keeping a constructor compact are all reads of the original token layout. Historically each of those reads was
 * spelled inline at the call site against {@link RawSource}, {@link SourceText}, or raw {@code getRange()} arithmetic,
 * so the same conceptual question ("was this already multiline?", "was there a blank line between these?") had several
 * subtly different definitions. This policy exists so a printer asks one named, intent-revealing question and never
 * reconstructs source-shape logic inline; with a single definition per decision the formatter has exactly one fixed
 * point to reason about for idempotence.
 *
 * <p>The policy is read-only and built once per formatting run from the source helpers it consults: {@link SourceText}
 * for offset/line indexing, {@link RawSource} for raw token extraction, {@link CompactSourceText} for
 * source-equivalent compact text, {@link JavaCommentPlacementPolicy} for comment associations, and
 * {@link FormatterOptions} for option-gated behavior. It deliberately does <em>not</em> absorb those collaborators'
 * own concerns: it does not own offset/slicing math ({@link SourceText}), raw-output comment accounting
 * ({@link RawPreservedSource}), or parse-recovery boundary rules. It calls them; it does not re-own them.
 *
 * <p>The method-call / chain / object-creation / lambda hub reflows by width or by a structural {@link BreakRule}
 * rather than preserving incidental line breaks, so no {@code RETIREMENT_TARGET} "was this multiline?"-family reads
 * remain (see {@link SourceShapeException}). What remains are the {@code FIXPOINT_SAFE} reads the formatter's own
 * output reproduces or normalizes: the width-fit gate ({@link #fitsOnOneLine}), blank-line preservation
 * ({@link #hadBlankLineBetween}), the comment-presence gate ({@link #hasContainedComments}), and the
 * try-with-resources section shape ({@link #tryResources}). Each round-trips to a fixpoint, so a printer can ask this
 * one object for the layout-from-source answers that survive a reprint.
 */
final class SourceShapePolicy {

    private final SourceText sourceText;

    private final RawSource rawSource;

    private final CompactSourceText compactSource;

    private final JavaCommentPlacementPolicy commentPolicy;

    private final FormatterOptions options;

    SourceShapePolicy(
            SourceText sourceText,
            RawSource rawSource,
            CompactSourceText compactSource,
            JavaCommentPlacementPolicy commentPolicy,
            FormatterOptions options
    ) {
        this.sourceText = sourceText;
        this.rawSource = rawSource;
        this.compactSource = compactSource;
        this.commentPolicy = commentPolicy;
        this.options = options;
    }

    Optional<String> singleLineLambdaBody(LambdaExpr lambda) {
        if (
            !options.keepArrowExpressionsOnOneLine()
            || hasContainedComments(lambda)
            || hasTrailingLineComment(lambda)
        ) {
            return Optional.empty();
        }
        return lambda.getExpressionBody().flatMap(this::compactArrowExpression);
    }

    Optional<String> singleLineSwitchRuleBody(ExpressionStmt statement) {
        if (!options.keepArrowExpressionsOnOneLine() || hasContainedComments(statement)) {
            return Optional.empty();
        }
        return compactArrowExpression(statement.getExpression());
    }

    private Optional<String> compactArrowExpression(Expression expression) {
        if (
            expression.stream().anyMatch(node ->
                node.getParsed() != Node.Parsedness.PARSED
                    || node instanceof TextBlockLiteralExpr
                    || node instanceof LambdaExpr
                    || node instanceof SwitchExpr
                    || (node instanceof ObjectCreationExpr creation && creation.getAnonymousClassBody().isPresent())
            )
            || hasContainedComments(expression)
        ) {
            return Optional.empty();
        }
        return Optional.of(compactSource.compactFlat(expression));
    }

    /**
     * Reports whether a node contains comments, whitespace-invariantly for original nodes and via JavaParser for detached
     * clones. Original nodes read the canonical token-span binding so the gate converges where JavaParser's line-sensitive
     * attachment flips; the clone fallback preserves comment-stripping render paths absent from the run snapshot.
     */
    boolean hasContainedComments(Node node) {
        if (!commentPolicy.contains(node)) {
            return !node.getAllContainedComments().isEmpty();
        }
        return commentPolicy.canonicalKnows(node)
            ? commentPolicy.canonicalHasContainedComments(node)
            : commentPolicy.hasContainedComments(node);
    }

    /**
     * Reports whether {@code node} carries a line comment that begins after its last code token — the trailing position
     * the strictly interior {@link #hasContainedComments} scan misses (JavaParser may bind it to the last child). A
     * comment-dropping render path gates on this so a trailing {@code // note} still withholds the drop.
     */
    boolean hasTrailingLineComment(Node node) {
        if (!commentPolicy.contains(node)) {
            return false;
        }
        return commentPolicy.trailingLineComment(node).isPresent()
            || commentPolicy.containedComments(node).stream()
                    .anyMatch(comment -> comment.isLine() && comment.startsAfterEndOf(node));
    }

    /**
     * Reports whether the author left a blank line between two source-adjacent nodes, the single canonical definition of
     * the formatter's deliberate-blank-line preservation rule.
     *
     * <p>A blank line existed iff the next node begins more than one line after the previous node ends, so the printers
     * that separate members, enum constants, module directives, record components, and statements all share one
     * {@code + 1} test instead of re-spelling the arithmetic. When either node lacks a source range the decision is
     * {@code false}: with no positions the formatter cannot claim the author asked for a blank line.
     */
    boolean hadBlankLineBetween(Node previous, Node next) {
        return next.getRange()
                .map(nextRange -> hadBlankLineBefore(previous, nextRange.begin.line))
                .orElse(false);
    }

    /**
     * Reports whether a blank line preceded a node whose effective first source line the caller has already resolved.
     *
     * <p>Some printers do not compare a node's raw begin line: JavaParser can fold a leading comment into a node's range,
     * so {@link BlockPrinter} and {@link EnumDeclarationPrinter} first resolve the line of the real code (or recovered
     * gap) that opens the next entry. This overload still owns the one {@code previous.end.line + 1} comparison so that
     * blank-line arithmetic lives in a single place, while leaving the begin-line adjustment to the caller that knows the
     * syntactic context. Returns {@code false} when the previous node lacks a source range.
     */
    boolean hadBlankLineBefore(Node previous, int nextBeginLine) {
        return previous.getRange()
                .map(previousRange -> nextBeginLine > previousRange.end.line + 1)
                .orElse(false);
    }

    /**
     * Reports whether a node's source-equivalent compact form fits on one line at its call-site indentation, the single
     * canonical "can this stay on one line?" width gate.
     *
     * <p>This method owns the one {@code <= lineWidth()} comparison while leaving the indentation arithmetic to the
     * caller: each printer passes its own {@code indentedWidth} function so the per-site indent (statement, first line,
     * block, continuation, …) is preserved exactly, applied to {@link CompactSourceText}'s compact text so compact-text
     * generation stays in that helper. Sites testing the negation call {@code !fitsOnOneLine(...)}; the two are the same
     * gate.
     */
    boolean fitsOnOneLine(Node node, ToIntFunction<String> indentedWidth) {
        return indentedWidth.applyAsInt(compactSource.compact(node)) <= options.lineWidth();
    }

    /**
     * Reports whether a control-condition expression is a logical binary expression after source parentheses are peeled.
     */
    boolean logicalConditionExpression(Expression condition) {
        Expression expression = condition;
        while (expression instanceof EnclosedExpr enclosedExpr) {
            expression = enclosedExpr.getInner();
        }
        return expression instanceof BinaryExpr binaryExpr
            && (binaryExpr.getOperator() == BinaryExpr.Operator.AND
                || binaryExpr.getOperator() == BinaryExpr.Operator.OR);
    }

    /**
     * Describes source-only try-with-resources section shape after resources have been parsed.
     */
    TryResourcesShape tryResources(TryStmt statement) {
        if (statement.getResources().isEmpty()) {
            return new TryResourcesShape(false, false);
        }
        Optional<Range> statementRange = statement.getRange();
        Optional<Range> firstResourceRange = firstRange(statement.getResources());
        Optional<Range> lastResourceRange = lastRange(statement.getResources());
        Optional<Range> blockRange = statement.getTryBlock().getRange();
        if (
            statementRange.isEmpty()
            || firstResourceRange.isEmpty()
            || lastResourceRange.isEmpty()
            || blockRange.isEmpty()
        ) {
            return new TryResourcesShape(false, false);
        }
        boolean spansMultipleLines =
            firstResourceRange.orElseThrow().begin.line > statementRange.orElseThrow().begin.line
            || nodesSpanMultipleLines(statement.getResources())
            || lastResourceRange.orElseThrow().end.line < blockRange.orElseThrow().begin.line;
        boolean trailingSemicolon = sourceText
                .sliceBetween(lastResourceRange.orElseThrow(), blockRange.orElseThrow())
                .stripLeading()
                .startsWith(";");
        return new TryResourcesShape(spansMultipleLines, trailingSemicolon);
    }

        private boolean nodesSpanMultipleLines(NodeList<? extends Node> nodes) {
        Optional<Range> first = firstRange(nodes);
        Optional<Range> last = lastRange(nodes);
        return first.isPresent() && last.isPresent() && first.orElseThrow().begin.line < last.orElseThrow().end.line;
    }

    private boolean entriesStartOnMultipleLines(NodeList<? extends Node> nodes) {
        Optional<Range> first = firstRange(nodes);
        if (first.isEmpty()) {
            return false;
        }
        int firstLine = first.orElseThrow().begin.line;
        return nodes.stream()
                .skip(1)
                .flatMap(node -> node.getRange().stream())
                .anyMatch(range -> range.begin.line > firstLine);
    }

    private Optional<Range> firstRange(NodeList<? extends Node> nodes) {
        return nodes.isEmpty() ? Optional.empty() : nodes.get(0).getRange();
    }

    private Optional<Range> lastRange(NodeList<? extends Node> nodes) {
        return nodes.isEmpty() ? Optional.empty() : nodes.get(nodes.size() - 1).getRange();
    }

    record TryResourcesShape(boolean spansMultipleLines, boolean trailingSemicolon) {}
}
