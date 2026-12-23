package dev.lanwen.frmtr.gradle.rewrite;

import dev.lanwen.frmtr.FormatterException;
import dev.lanwen.frmtr.gradle.JavaRewriteContext;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

final class MultilineLambdas {

    private MultilineLambdas() {}

    static String rewrite(BraceRewritePlan plan, String source, Path file, JavaRewriteContext context) {
        int firstOffset = plan.firstLambdaOffset();
        try (
            var attribution = new LambdaAttribution(
                context.classpath(), context.sourceDirectories(), context.explicitPeers(), context.release()
            )
        ) {
            var original = attribution.inspect(file, source);
            String rewritten = plan.apply(candidate -> {
                var binding = original.lambdas().get(candidate.start());
                if (
                    binding == null
                    || candidate.bodyStart() != binding.bodyStart()
                    || candidate.bodyEnd() != binding.bodyEnd()
                ) {
                    throw refusal(file, source, candidate.start(), "the parsers disagree on the lambda body", null);
                }
                return binding.returnsVoid();
            });
            var result = attribution.inspect(file, rewritten);
            if (!original.targets().equals(result.targets()) || !original.calls().equals(result.calls())) {
                throw refusal(file, source, firstOffset, "the lambda target type or a selected overload changes", null);
            }
            return rewritten;
        } catch (IOException | IllegalArgumentException ex) {
            throw refusal(file, source, firstOffset, ex.getMessage(), ex);
        }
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
}
