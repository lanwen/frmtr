package dev.lanwen.frmtr.gradle.rewrite;

import dev.lanwen.frmtr.FormatterException;
import dev.lanwen.frmtr.FrmtrSession;
import dev.lanwen.frmtr.VerifiedLayout;
import dev.lanwen.frmtr.gradle.JavaRewriteContext;
import dev.lanwen.frmtr.gradle.RewriteRuntime;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Parser;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.tree.J;

public final class JavaRewriteEngine implements RewriteRuntime.Engine {

    @Override
    public String format(
            FrmtrSession session,
            Path file,
            String source,
            boolean switchRules,
            boolean lambdas,
            List<JavaRewriteContext> contexts
    ) {
        VerifiedLayout formatted = session.formatVerifiedLayout(source);
        String rewritten = rewrite(file, formatted, switchRules, lambdas, contexts);
        if (rewritten.equals(formatted.text())) {
            return rewritten;
        }

        VerifiedLayout result = session.formatVerifiedLayout(rewritten);
        if (
            !formatted.comments().equals(result.comments())
            || !protectedText(formatted).equals(protectedText(result))
        ) {
            throw new FormatterException("Java rewrite changed comments or formatter-disabled source.");
        }
        String repeated = rewrite(file, result, switchRules, lambdas, contexts);
        if (!result.text().equals(session.formatVerified(repeated))) {
            throw new FormatterException("Java rewrite did not stabilize after formatting.");
        }
        return result.text();
    }

    private static List<String> protectedText(VerifiedLayout layout) {
        return layout.protectedSpans()
                .stream()
                .map(span -> layout.text().substring(span.start(), span.end()))
                .toList();
    }

    private static String rewrite(
            Path file,
            VerifiedLayout layout,
            boolean switchRules,
            boolean lambdas,
            List<JavaRewriteContext> contexts
    ) {
        String source = layout.text();
        if (!source.contains("->") || file.endsWith("module-info.java")) {
            return source;
        }
        List<Path> classpath = contexts.isEmpty() ? List.of() : contexts.getFirst().classpath();
        var plan = new BraceRewritePlan(parse(file, source, classpath), layout, switchRules, lambdas);
        if (!plan.hasLambdas()) {
            return plan.apply(ignored -> false);
        }
        if (contexts.isEmpty()) {
            throw new FormatterException("Java lambda rewrite requires a source set for attribution.");
        }

        String result = null;
        for (JavaRewriteContext context : contexts) {
            String candidate = MultilineLambdas.rewrite(plan, source, file, context);
            if (result != null && !result.equals(candidate)) {
                throw new FormatterException("Java lambda rewrite differs across source sets.");
            }
            result = candidate;
        }
        return result;
    }

    private static J.CompilationUnit parse(Path file, String source, List<Path> classpath) {
        JavaParser parser = JavaParser.fromJavaVersion()
                .classpath(classpath)
                .build();
        var input = new Parser.Input(
            file,
            null,
            () -> new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
            true
        );
        try (var parsed = parser.parseInputs(List.of(input), null, new InMemoryExecutionContext())) {
            if (parsed.findFirst().orElse(null) instanceof J.CompilationUnit tree) {
                return tree;
            }
        }
        throw new FormatterException("OpenRewrite could not parse the formatted Java source.");
    }
}
