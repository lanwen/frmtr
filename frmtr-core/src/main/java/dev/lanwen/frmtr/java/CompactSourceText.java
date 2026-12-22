package dev.lanwen.frmtr.java;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayAccessExpr;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.CharLiteralExpr;
import com.github.javaparser.ast.expr.ClassExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.InstanceOfExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import java.util.List;
import java.util.function.Function;

/**
 * Builds compact source-equivalent text for syntax nodes.
 *
 * <p>This helper owns the raw and token-derived single-line text used by width gates, fallback expression text, and
 * type-like snippets. The boundary exists so layout printers can request source-equivalent text without also owning
 * raw-token spelling details, comment-stripping clones, or compact method-call reconstruction.
 *
 * <p>Callers still decide when compact text is acceptable, how comments are attached to {@code Doc} values, where line
 * breaks belong, and which structured expression or declaration printer should handle a node.
 */
final class CompactSourceText {

    private final RawSource rawSource;

    private Function<AnnotationExpr, String> annotationFlatText;

    CompactSourceText(RawSource rawSource) {
        this.rawSource = rawSource;
    }

    /**
     * Installs the annotation-expression compacting policy used when type text contains type-use annotations.
     *
     * <p>Annotation layout and compact annotation values belong to {@link AnnotationExpressionPrinter}; this callback
     * lets type compaction reuse that single policy without making this source-text helper reconstruct annotations.
     */
    void useAnnotationFlatText(Function<AnnotationExpr, String> annotationFlatText) {
        this.annotationFlatText = annotationFlatText;
    }

    /**
     * Joins compact node text with the comma spacing expected by caller-owned list layouts.
     */
    String compactJoin(List<? extends Node> nodes) {
        return nodes.stream().map(this::compact).reduce((left, right) -> left + ", " + right).orElse("");
    }

    /**
     * Returns compact source-equivalent text for a node.
     *
     * <p>String and character literals use raw token text so escape spelling and quote-sensitive source details survive
     * the compact path. Field accesses are reconstructed from the compact scope and parsed name so dotted chains keep
     * canonical dot spacing. Comment-free method calls are reconstructed through the same compact policy for scopes, type
     * arguments, and arguments; calls that contain comments stay on normalized token text so the compact path does not
     * silently discard comment content.
     */
    String compact(Node node) {
        if (!isFullyParsed(node)) {
            return compactTokenText(node);
        }
        return switch (node) {
            case StringLiteralExpr stringLiteral -> rawSource.raw(node);
            case CharLiteralExpr charLiteral -> rawSource.raw(node);
            case TextBlockLiteralExpr textBlockLiteral -> rawSource.raw(node);
            case ClassExpr classExpr -> compactTypeLike(classExpr.getType()) + ".class";
            case FieldAccessExpr fieldAccessExpr ->
                compact(fieldAccessExpr.getScope()) + "." + fieldAccessExpr.getNameAsString();
            case EnclosedExpr enclosedExpr when containsRawLiteral(enclosedExpr) ->
                "(" + compact(enclosedExpr.getInner()) + ")";
            case BinaryExpr binaryExpr when containsRawLiteral(binaryExpr) ->
                compact(binaryExpr.getLeft())
                    + " "
                    + binaryExpr.getOperator().asString()
                    + " "
                    + compact(binaryExpr.getRight());
            case ConditionalExpr conditionalExpr when containsRawLiteral(conditionalExpr) ->
                compact(conditionalExpr.getCondition())
                    + " ? "
                    + compact(conditionalExpr.getThenExpr())
                    + " : "
                    + compact(conditionalExpr.getElseExpr());
            case UnaryExpr unaryExpr when containsRawLiteral(unaryExpr) -> {
                String operator = unaryExpr.getOperator().asString();
                String operand = compact(unaryExpr.getExpression());
                if (unaryExpr.getOperator().isPostfix()) {
                    yield operand + operator;
                }
                // Adjacent unary signs must remain separate tokens.
                String separator = (operator.equals("+") || operator.equals("-")) && operand.startsWith(operator)
                    ? " "
                    : "";
                yield operator + separator + operand;
            }
            case ArrayAccessExpr arrayAccessExpr when containsRawLiteral(arrayAccessExpr) ->
                compact(arrayAccessExpr.getName()) + "[" + compact(arrayAccessExpr.getIndex()) + "]";
            case CastExpr castExpr when containsRawLiteral(castExpr) ->
                "(" + compactTypeLike(castExpr.getType()) + ") " + compact(castExpr.getExpression());
            case InstanceOfExpr instanceOfExpr when containsRawLiteral(instanceOfExpr) -> {
                String right = instanceOfExpr.getPattern()
                        .map(this::compact)
                        .orElseGet(() -> compactTypeLike(instanceOfExpr.getType()));
                yield compact(instanceOfExpr.getExpression()) + " instanceof " + right;
            }
            // Containment gate kept as a direct JavaParser scan, not SourceShapePolicy/JavaCommentPlacementPolicy's
            // run index: compact() is reached with comment-stripped clones via compactWithoutOwnComment, and the run
            // index reports an unknown clone as comment-free, which would flip this reconstruction gate and change
            // output. The shared run-indexed containment gate (SourceShapePolicy.hasContainedComments) is the coordination
            // point for original run nodes; clone-reached gates stay local here.
            case AssignExpr assignExpr when assignExpr.getAllContainedComments().isEmpty() ->
                compact(assignExpr.getTarget())
                    + " "
                    + assignExpr.getOperator().asString()
                    + " "
                    + compact(assignExpr.getValue());
            case MethodCallExpr methodCallExpr when methodCallExpr.getAllContainedComments().isEmpty() ->
                compactMethodCall(methodCallExpr);
            case ObjectCreationExpr objectCreationExpr when objectCreationExpr.getAnonymousClassBody().isEmpty()
                && objectCreationExpr.getAllContainedComments().isEmpty() ->
                compactObjectCreation(objectCreationExpr);
            case MethodReferenceExpr methodReferenceExpr when methodReferenceExpr.getAllContainedComments().isEmpty() ->
                compactMethodReference(methodReferenceExpr);
            default -> compactTokenText(node);
        };
    }

    /**
     * Returns the flat compact text a caller should <em>emit</em> once a width gate (measuring {@link #compact(Node)})
     * has already committed to the flat shape. Identical to {@link #compact(Node)} except a stray space a source-broken
     * chain leaves before a member dot ({@code x .foo()}) is dropped, so the emitted line keeps canonical dot spacing
     * without shifting the gate's verdict — the cleaned text is never wider than the measured text.
     */
    String compactFlat(Node node) {
        return rawSource.dropSpaceBeforeChainDot(compact(node));
    }

    private boolean containsRawLiteral(Node node) {
        return node.findFirst(StringLiteralExpr.class).isPresent()
            || node.findFirst(CharLiteralExpr.class).isPresent()
            || node.findFirst(TextBlockLiteralExpr.class).isPresent();
    }

    /**
     * Reconstructs a method call that is already known to have no contained comments.
     *
     * <p>The reconstruction keeps compact field-access and raw string-literal behavior consistent inside scopes,
     * arguments, and type arguments. Type arguments are joined by this helper's type-like compact path rather than by
     * {@link TypePrinter}, which keeps compact source text independent from type-layout policy.
     */
    private String compactMethodCall(MethodCallExpr expression) {
        String prefix = expression.getScope().map(scope -> compact(scope) + ".").orElse("")
            + expression.getTypeArguments()
                    .map(typeArguments -> "<" + compactJoinTypeLike(typeArguments) + ">")
                    .orElse("")
            + expression.getNameAsString();
        return prefix + "(" + compactJoin(expression.getArguments()) + ")";
    }

    /**
     * Reconstructs an object creation that is already known to be comment-free and to carry no anonymous class body.
     *
     * <p>Mirrors {@link #compactMethodCall(MethodCallExpr)}: the optional outer scope of an {@code outer.new Inner(...)}
     * creation, explicit constructor type arguments, the created type, and the constructor arguments are each routed
     * through this helper's compact policy. Without this case object creations fell through to {@link
     * #compactTokenText(Node)}, which only collapses whitespace runs and therefore leaked single interior spaces after
     * {@code (}, before {@code )}, and around argument commas straight from source. The type uses the type-like compact
     * path so generic angle-bracket spacing is normalized the same way the structured creation printers normalize it.
     *
     * <p>The caller's guards keep this path off comment-bearing creations (so contained comments are never dropped) and
     * off anonymous-class-body creations (whose body cannot be meaningfully flattened to one line); both stay on the
     * token-text fallback.
     */
    private String compactObjectCreation(ObjectCreationExpr expression) {
        String prefix = expression.getScope().map(scope -> compact(scope) + ".").orElse("")
            + "new "
            + expression.getTypeArguments()
                    .map(typeArguments -> "<" + compactJoinTypeLike(typeArguments) + ">")
                    .orElse("")
            + compactTypeLike(expression.getType());
        return prefix + "(" + compactJoin(expression.getArguments()) + ")";
    }

    /**
     * Reconstructs a method reference that is already known to have no contained comments.
     *
     * <p>Mirrors the method-reference normalization in {@link #commentFree(Expression)}: the scope is recursed through
     * {@link #compact(Node)} so a call or object-creation scope (for example {@code a.b( c )::d}) also has its interior
     * spacing normalized, and explicit type arguments keep the type-like compact spacing. Without this case method
     * references fell through to {@link #compactTokenText(Node)}, which preserved the source interior spaces inside the
     * scope's parentheses and the {@code ) ::} / {@code ) .} chain spacing.
     *
     * <p>The caller's guard keeps comment-bearing references on the token-text fallback so contained comments survive.
     */
    private String compactMethodReference(MethodReferenceExpr expression) {
        String typeArguments = expression.getTypeArguments()
                .map(arguments -> "<" + compactJoinTypeLike(arguments) + ">")
                .orElse("");
        return compact(expression.getScope()) + "::" + typeArguments + expression.getIdentifier();
    }

    /**
     * Returns compact text for a type-like node with generic angle-bracket spacing cleaned up.
     *
     * <p>Token ranges can preserve spaces immediately inside {@code <...>} even when callers need source-equivalent
     * flat type text for signatures, clauses, casts, and method-call type arguments. This cleanup only normalizes those
     * generic delimiters and leaves the rest of the compact token spelling to {@link #compact(Node)}.
     */
    String compactTypeLike(Node node) {
        return compactTypeLikeRaw(node)
                .replaceAll("<\\s+", "<")
                .replaceAll("\\s+>", ">");
    }

    private String compactTypeLikeRaw(Node node) {
        if (!isFullyParsed(node)) {
            return compactTokenText(node);
        }
        if (node instanceof ClassOrInterfaceType type) {
            return compactClassOrInterfaceType(type);
        }
        return compact(node);
    }

    private String compactClassOrInterfaceType(ClassOrInterfaceType type) {
        String scope = type.getScope()
                .map(scopedType -> compactClassOrInterfaceType(scopedType) + ".")
                .orElse("");
        String typeArguments = type.getTypeArguments()
                .map(arguments -> "<" + compactJoinTypeLike(arguments) + ">")
                .orElse("");
        return scope + compactClassOrInterfaceTypeAnnotations(type) + type.getNameAsString() + typeArguments;
    }

    private String compactClassOrInterfaceTypeAnnotations(ClassOrInterfaceType type) {
        if (type.getAnnotations().isEmpty()) {
            return "";
        }
        return (
            type.getAnnotations()
                    .stream()
                    .map(this::annotationFlatText)
                    .reduce((left, right) -> left + " " + right)
                    .orElse("")
            + " "
        );
    }

    private String annotationFlatText(AnnotationExpr annotation) {
        if (annotationFlatText == null) {
            throw new IllegalStateException("Annotation flat-text policy has not been installed");
        }
        return annotationFlatText.apply(annotation);
    }

    /**
     * Returns type-like compact text after removing only the node's own attached comment.
     *
     * <p>Callers use this after printing that own comment separately, while still preserving the generic spacing cleanup
     * that type-like compact text applies.
     */
    String compactTypeLikeWithoutOwnComment(Node node) {
        return compactWithoutOwnComment(node)
                .replaceAll("<\\s+", "<")
                .replaceAll("\\s+>", ">");
    }

    /**
     * Removes a node's own attached comment from a clone before compacting it.
     *
     * <p>The clone keeps comment stripping local to this compact-text request, so callers and the shared JavaParser tree
     * keep their existing comment attachment state for later layout decisions.
     */
    String compactWithoutOwnComment(Node node) {
        Node clone = node.clone();
        clone.removeComment();
        return compact(clone);
    }

    /**
     * Returns compact expression text after removing all comments from the expression subtree.
     *
     * <p>Anonymous-class constructor headers use this for their argument list before the body opens; those arguments
     * are source-like header text, not normal expression docs. The method keeps name, field access, method call, and
     * method-reference reconstruction consistent with {@link #compact(Node)} while making the comment-stripping policy
     * explicit for callers that already printed the comments elsewhere.
     */
    String commentFree(Expression expression) {
        // Containment gates below stay direct JavaParser scans rather than the run-indexed
        // SourceShapePolicy.hasContainedComments: commentFree strips comments and can be reached with clones, and the
        // run index reports unknown clones as comment-free, which would change which reconstruction branch is taken.
        return switch (expression) {
            case NameExpr nameExpr -> nameExpr.getNameAsString();
            case FieldAccessExpr fieldAccess ->
                commentFree(fieldAccess.getScope()) + "." + fieldAccess.getNameAsString();
            case MethodCallExpr methodCall when methodCall.getAllContainedComments().isEmpty() -> {
                String scope = methodCall.getScope()
                        .map(this::commentFree)
                        .map(text -> text + ".")
                        .orElse("");
                String typeArguments = methodCall.getTypeArguments()
                        .map(arguments -> "<" + compactJoinTypeLike(arguments) + ">")
                        .orElse("");
                String arguments = methodCall.getArguments()
                        .stream()
                        .map(this::commentFree)
                        .reduce((left, right) -> left + ", " + right)
                        .orElse("");
                yield scope + typeArguments + methodCall.getNameAsString() + "(" + arguments + ")";
            }
            case MethodReferenceExpr methodReference when methodReference.getAllContainedComments().isEmpty() -> {
                String typeArguments = methodReference.getTypeArguments()
                        .map(arguments -> "<" + compactJoinTypeLike(arguments) + ">")
                        .orElse("");
                yield commentFree(methodReference.getScope()) + "::" + typeArguments + methodReference.getIdentifier();
            }
            default -> {
                Expression clone = expression.clone();
                clone.removeComment();
                List.copyOf(clone.getOrphanComments()).forEach(clone::removeOrphanComment);
                List.copyOf(clone.getAllContainedComments()).forEach(Node::remove);
                yield clone.toString();
            }
        };
    }

    /**
     * Joins method-call type arguments through this helper's compact type-like policy.
     */
    private String compactJoinTypeLike(List<? extends Node> nodes) {
        return nodes.stream().map(this::compactTypeLike).reduce((left, right) -> left + ", " + right).orElse("");
    }

    private String compactTokenText(Node node) {
        if (node.findFirst(TextBlockLiteralExpr.class).isPresent()) {
            return rawSource.raw(node);
        }
        String normalized = node.getTokenRange()
                .map(Object::toString)
                .map(rawSource::normalizeWhitespace)
                .orElseGet(() -> rawSource.normalizeWhitespace(node.toString()));
        // Cleans a source-broken chain's stray pre-dot space so this fallback's measured length matches what the
        // emit path renders. Withheld for a comment-bearing node: its normalized text can still carry an embedded
        // newline from a preserved `//` comment, and callers rely on that newline (not this cleanup) to keep such
        // text out of flat/width-fits paths.
        return node.getAllContainedComments().isEmpty() ? rawSource.dropSpaceBeforeChainDot(normalized) : normalized;
    }

    private boolean isFullyParsed(Node node) {
        return node.stream().allMatch(descendant -> descendant.getParsed() == Node.Parsedness.PARSED);
    }
}
