package dev.lanwen.frmtr.gradle;

import com.sun.source.tree.ClassTree;
import com.sun.source.util.JavacTask;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import org.gradle.api.GradleException;

/** Finds peer sources javac cannot discover by package and filename alone. */
final class PeerSources {

    private final Map<Path, List<Path>> declarationPaths = new HashMap<>();

    private final Map<Path, String> snapshots = new HashMap<>();

    PeerSources(List<RewriteSourceSet> sourceSets) throws IOException {
        Set<File> files = sourceSets.stream()
                .flatMap(context -> context.compilationSources().stream())
                .collect(Collectors.toSet());
        if (files.isEmpty()) {
            return;
        }
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new GradleException("Java lambda rewrites require a JDK running Gradle");
        }
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var manager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            var task = (JavacTask) compiler.getTask(
                null,
                manager,
                diagnostics,
                List.of("-proc:none"),
                null,
                manager.getJavaFileObjectsFromFiles(files)
            );
            for (var unit : task.parse()) {
                Path file = Path.of(unit.getSourceFile().toUri())
                        .toAbsolutePath()
                        .normalize();
                Path packageDirectory = unit.getPackageName() == null
                    ? Path.of("")
                    : Path.of(unit.getPackageName().toString().replace('.', '/'));
                List<Path> paths = unit.getTypeDecls()
                        .stream()
                        .filter(ClassTree.class::isInstance)
                        .map(ClassTree.class::cast)
                        .map(declaration -> packageDirectory.resolve(declaration.getSimpleName() + ".java"))
                        .toList();
                declarationPaths.put(file, paths);
            }
            for (var diagnostic : diagnostics.getDiagnostics()) {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                    throw new GradleException("Cannot index Java source for lambda rewrites: " + diagnostic);
                }
            }
        }
    }

    Map<Path, String> explicitPeers(RewriteSourceSet sourceSet, List<Path> roots) throws IOException {
        Map<Path, Path> declarations = new HashMap<>();
        Map<Path, String> peers = new LinkedHashMap<>();
        for (File input : sourceSet.compilationSources()) {
            Path file = input.toPath().toAbsolutePath().normalize();
            boolean needsExplicitPeer = false;
            for (Path declaration : declarationPaths.get(file)) {
                Path previous = declarations.putIfAbsent(declaration, file);
                if (previous != null) {
                    String sourceName = declaration.toString().replace(File.separatorChar, '.');
                    String qualifiedName = sourceName.substring(0, sourceName.length() - ".java".length());
                    throw new GradleException(
                        "Duplicate top-level Java type " + qualifiedName + " in " + previous + " and " + file
                    );
                }
                needsExplicitPeer = needsExplicitPeer
                    || roots.stream().noneMatch(root -> root.resolve(declaration).equals(file));
            }
            if (needsExplicitPeer) {
                if (!snapshots.containsKey(file)) {
                    snapshots.put(file, Files.readString(file));
                }
                peers.put(file, snapshots.get(file));
            }
        }
        return Map.copyOf(peers);
    }
}
