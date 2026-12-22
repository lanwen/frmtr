package dev.lanwen.frmtr.gradle.rewrite;

import dev.lanwen.frmtr.FormatterException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.IntPredicate;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;

final class MultilineLambdas {

    private MultilineLambdas() {}

    static String rewrite(
            J.CompilationUnit before,
            String source,
            IntPredicate enabledAt,
            Path file,
            List<Path> classpath,
            List<Path> sourceDirectories,
            Integer release
    ) {
        List<J.Lambda> lambdas = new ArrayList<>();
        new JavaIsoVisitor<List<J.Lambda>>() {
            @Override
            public J.Lambda visitLambda(J.Lambda lambda, List<J.Lambda> candidates) {
                if (!(lambda.getBody() instanceof J.Block)) {
                    candidates.add(lambda);
                }
                return super.visitLambda(lambda, candidates);
            }
        }.visit(before, lambdas);
        if (lambdas.isEmpty()) {
            return source;
        }

        var positions = RewritePositions.measure(before, source);
        List<Candidate> candidates = new ArrayList<>();
        for (J.Lambda lambda : lambdas) {
            var range = positions.get(lambda.getId());
            var body = positions.get(lambda.getBody().getId());
            if (
                source.substring(body.prefixStart(), body.end()).lines().count() > 1
                && enabledThroughout(enabledAt, range.start(), range.end())
            ) {
                candidates.add(new Candidate(range.start(), body.start(), body.end()));
            }
        }
        if (candidates.isEmpty()) {
            return source;
        }

        Candidate first = candidates.getFirst();
        try (var attribution = new LambdaAttribution(classpath, sourceDirectories, release)) {
            var original = attribution.inspect(file, source);
            List<Insertion> insertions = new ArrayList<>();
            for (Candidate candidate : candidates) {
                var binding = original.lambdas().get(candidate.start());
                if (
                    binding == null
                    || candidate.bodyStart() != binding.bodyStart()
                    || candidate.bodyEnd() != binding.bodyEnd()
                ) {
                    throw refusal(file, source, candidate.start(), "the parsers disagree on the lambda body", null);
                }
                insertions.add(new Insertion(candidate.bodyStart(), binding.returnsVoid() ? "{ " : "{ return "));
                insertions.add(new Insertion(candidate.bodyEnd(), "; }"));
            }
            var output = new StringBuilder(source);
            insertions.sort(Comparator.comparingInt(Insertion::offset).reversed());
            for (Insertion insertion : insertions) {
                output.insert(insertion.offset(), insertion.text());
            }
            String rewritten = output.toString();
            var result = attribution.inspect(file, rewritten);
            if (!original.targets().equals(result.targets()) || !original.calls().equals(result.calls())) {
                throw refusal(
                    file,
                    source,
                    first.start(),
                    "the lambda target type or a selected overload changes",
                    null
                );
            }
            return rewritten;
        } catch (IOException | IllegalArgumentException ex) {
            throw refusal(file, source, first.start(), ex.getMessage(), ex);
        }
    }

    private static boolean enabledThroughout(IntPredicate enabledAt, int start, int end) {
        for (int offset = start; offset < end; offset++) {
            if (!enabledAt.test(offset)) {
                return false;
            }
        }
        return true;
    }

    private static FormatterException refusal(Path file, String source, int offset, String detail, Throwable cause) {
        String[] preceding = source.substring(0, offset).split("\r\n|\r|\n", -1);
        int line = preceding.length;
        int column = preceding[line - 1].length() + 1;
        var problem = new FormatterException.SourceProblem(
            detail,
            Optional.of(new FormatterException.SourceLocation(line, column)),
            Optional.empty(),
            List.of(
                new FormatterException.SourceLine(
                    line,
                    1,
                    source.lines()
                            .skip(line - 1)
                            .findFirst()
                            .orElseThrow()
                )
            )
        );
        return new FormatterException(
            "Cannot brace multiline lambda at line " + line + " of formatted " + file.getFileName(),
            cause,
            List.of(problem)
        );
    }

    private record Candidate(int start, int bodyStart, int bodyEnd) {}

    private record Insertion(int offset, String text) {}
}
