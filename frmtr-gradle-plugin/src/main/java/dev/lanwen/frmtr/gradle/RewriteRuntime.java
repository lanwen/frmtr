package dev.lanwen.frmtr.gradle;

import dev.lanwen.frmtr.FormatterException;
import dev.lanwen.frmtr.FrmtrSession;
import dev.lanwen.frmtr.VerifiedLayout;
import dev.lanwen.frmtr.tooling.FormatterRunner.SourceFormatter;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Semaphore;

public final class RewriteRuntime extends URLClassLoader {

    private static final String ENGINE_PACKAGE = "dev.lanwen.frmtr.gradle.rewrite.";

    private static final Semaphore PARSER_SLOTS = new Semaphore(
        Math.min(2, Runtime.getRuntime().availableProcessors())
    );

    private final Engine engine;

    RewriteRuntime(Set<File> libraries) {
        super(urls(libraries), ClassLoader.getPlatformClassLoader());
        try {
            engine = Class.forName(ENGINE_PACKAGE + "JavaRewriteEngine", true, this)
                    .asSubclass(Engine.class)
                    .getConstructor()
                    .newInstance();
        } catch (ReflectiveOperationException | LinkageError exception) {
            try {
                close();
            } catch (IOException closeFailure) {
                exception.addSuppressed(closeFailure);
            }
            throw new IllegalStateException("Could not load the Java rewrite engine", exception);
        }
    }

    static String parserDependency() {
        Properties properties = new Properties();
        try (var resource = RewriteRuntime.class.getResourceAsStream("/frmtr-rewrite.properties")) {
            properties.load(resource);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        int java = Runtime.version().feature() >= 25 ? 25 : 21;
        return "org.openrewrite:rewrite-java-" + java + ":" + properties.getProperty("version");
    }

    private static URL[] urls(Set<File> libraries) {
        List<URL> urls = new ArrayList<>();
        for (File library : libraries) {
            try {
                urls.add(library.toURI().toURL());
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
        }
        urls.add(RewriteRuntime.class.getProtectionDomain().getCodeSource().getLocation());
        return urls.toArray(URL[]::new);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        // Share the formatter API across the loader boundary and isolate the parser dependencies.
        if (
            name.equals(Engine.class.getName())
            || name.equals(JavaRewriteContext.class.getName())
            || name.equals(FrmtrSession.class.getName())
            || name.startsWith(FormatterException.class.getName())
            || name.startsWith(VerifiedLayout.class.getName())
        ) {
            return RewriteRuntime.class.getClassLoader().loadClass(name);
        }
        return super.loadClass(name, resolve);
    }

    SourceFormatter formatter(boolean switchRules, boolean lambdas, List<RewriteSourceSet> sourceSets) throws IOException {
        PeerSources peerSources = new PeerSources(sourceSets);
        Map<Path, List<JavaRewriteContext>> byFile = new HashMap<>();
        for (RewriteSourceSet sourceSet : sourceSets) {
            List<Path> sourceDirectories = sourceSet.sourceRoots()
                    .stream()
                    .map(RewriteSourceSet.SourceRoot::directory)
                    .map(file -> file.toPath().toAbsolutePath().normalize())
                    .toList();
            JavaRewriteContext context = new JavaRewriteContext(
                sourceSet.name(),
                sourceSet.classpath()
                        .stream()
                        .map(File::toPath)
                        .toList(),
                sourceDirectories,
                peerSources.explicitPeers(sourceSet, sourceDirectories),
                sourceSet.release()
            );
            sourceSet.sources()
                    .forEach(file -> byFile
                            .computeIfAbsent(file.toPath().toAbsolutePath().normalize(), ignored -> new ArrayList<>())
                            .add(context)
                    );
        }
        return (session, file, source) -> {
            try {
                PARSER_SLOTS.acquire();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new FormatterException("Interrupted while rewriting Java source.", exception);
            }
            Thread thread = Thread.currentThread();
            ClassLoader originalLoader = thread.getContextClassLoader();
            try {
                thread.setContextClassLoader(this);
                List<JavaRewriteContext> contexts = byFile.getOrDefault(file, List.of());
                return engine.format(session, file, source, switchRules, lambdas, contexts);
            } catch (FormatterException exception) {
                throw exception;
            } catch (RuntimeException | LinkageError exception) {
                throw new FormatterException("Java rewrite failed: " + exception.getMessage(), exception);
            } finally {
                thread.setContextClassLoader(originalLoader);
                PARSER_SLOTS.release();
            }
        };
    }

    public interface Engine {
        String format(
                FrmtrSession session,
                Path file,
                String source,
                boolean switchRules,
                boolean lambdas,
                List<JavaRewriteContext> contexts
        );
    }
}
