package dev.lanwen.frmtr.gradle.rewrite;

import dev.lanwen.frmtr.FormatterException;
import dev.lanwen.frmtr.FrmtrSession;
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
        String formatted = session.formatVerified(source);
        if (!formatted.contains("->")) {
            return formatted;
        }

        RewritePragmas pragmas = RewritePragmas.parse(formatted);
        String rewritten = rewrite(file, formatted, switchRules, lambdas, contexts, pragmas);
        if (rewritten.equals(formatted)) {
            return formatted;
        }

        String result = session.formatVerified(rewritten);
        RewritePragmas resultPragmas = RewritePragmas.parse(result);
        pragmas.verify(resultPragmas);
        String repeated = rewrite(file, result, switchRules, lambdas, contexts, resultPragmas);
        if (!result.equals(session.formatVerified(repeated))) {
            throw new FormatterException("Java rewrite did not stabilize after formatting.");
        }
        return result;
    }

    private static String rewrite(
            Path file,
            String source,
            boolean switchRules,
            boolean lambdas,
            List<JavaRewriteContext> contexts,
            RewritePragmas pragmas
    ) {
        if (!lambdas) {
            return MultilineSwitchRules.rewrite(parse(file, source, List.of()), source, pragmas.enabledAt());
        }

        String result = null;
        for (JavaRewriteContext context : contexts) {
            J.CompilationUnit tree = parse(file, source, context.classpath());
            String switched = switchRules ? MultilineSwitchRules.rewrite(tree, source, pragmas.enabledAt()) : source;
            RewritePragmas lambdaPragmas = pragmas;
            if (!switched.equals(source)) {
                lambdaPragmas = RewritePragmas.parse(switched);
                tree = parse(file, switched, context.classpath());
            }
            String candidate = MultilineLambdas.rewrite(
                tree,
                switched,
                lambdaPragmas.enabledAt(),
                file,
                context.classpath(),
                context.sourceDirectories(),
                context.release()
            );
            if (result != null && !result.equals(candidate)) {
                throw new FormatterException("Java lambda rewrite differs across source sets.");
            }
            result = candidate;
        }
        if (result == null) {
            throw new FormatterException("Java lambda rewrite requires a source set for attribution.");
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
