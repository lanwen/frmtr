package dev.lanwen.frmtr.gradle.rewrite;

import dev.lanwen.frmtr.FormatterException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.openrewrite.PrintOutputCapture;
import org.openrewrite.Tree;
import org.openrewrite.java.JavaPrinter;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.Space;

/** Measures edit boundaries against the same source OpenRewrite parses and prints. */
final class RewritePositions extends JavaPrinter<Void> {

    private final Map<UUID, Range> positions = new HashMap<>();

    static Map<UUID, Range> measure(J.CompilationUnit tree, String source) {
        RewritePositions printer = new RewritePositions();
        PrintOutputCapture<Void> output = new PrintOutputCapture<>(null);
        printer.visit(tree, output);
        if (!output.out.toString().equals(source)) {
            throw new FormatterException("OpenRewrite could not reproduce the formatted Java source.");
        }
        return printer.positions;
    }

    @Override
    public J visit(Tree tree, PrintOutputCapture<Void> output) {
        int start = output.out.length();
        J result = super.visit(tree, output);
        if (tree instanceof J java) {
            var prefix = new PrintOutputCapture<Void>(null);
            visitSpace(java.getPrefix(), Space.Location.ANY, prefix);
            positions.put(java.getId(), new Range(start, start + prefix.out.length(), output.out.length()));
        }
        return result;
    }

    record Range(int prefixStart, int start, int end) {}
}
