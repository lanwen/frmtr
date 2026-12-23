package dev.lanwen.frmtr.gradle;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.gradle.api.GradleException;
import org.gradle.api.JavaVersion;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.compile.JavaCompile;

final class JavaRewriteInputs {

    private static final Set<String> SUPPORTED_FLAGS = Set.of(
        "-parameters",
        "-deprecation",
        "-nowarn",
        "-Werror",
        "-Xlint",
        "-proc:none"
    );

    private JavaRewriteInputs() {}

    static List<RewriteSourceSet> sourceSets(Project project, JavaPluginExtension java, FrmtrExtension extension) {
        List<RewriteSourceSet> contexts = new ArrayList<>();
        for (SourceSet sourceSet : java.getSourceSets()) {
            Set<File> sources = FrmtrGradlePlugin.selectedJava(
                sourceSet,
                extension.getJava().getIncludes().get(),
                extension.getJava().getExcludes().get()
            ).getFiles();
            if (sources.isEmpty()) {
                continue;
            }

            JavaCompile compile = javaCompile(project, sourceSet);
            int release = attributionRelease(sourceSet, compile);
            Set<File> classpath = new LinkedHashSet<>(compile.getClasspath().getFiles());
            Set<File> sourceDirectories = new LinkedHashSet<>(sourceSet.getAllJava().getSrcDirs());
            Set<File> compilationSources = new LinkedHashSet<>(compile.getSource().getFiles());
            for (SourceSet other : java.getSourceSets()) {
                JavaCompile localCompile = javaCompile(project, other);
                File output = localCompile.getDestinationDirectory().get().getAsFile();
                if (classpath.remove(output) && other != sourceSet) {
                    attributionRelease(other, localCompile);
                    sourceDirectories.addAll(other.getAllJava().getSrcDirs());
                    compilationSources.addAll(localCompile.getSource().getFiles());
                }
            }
            Set<File> discoverableSources = new LinkedHashSet<>();
            for (File root : sourceDirectories) {
                discoverableSources.addAll(project.fileTree(root).matching(spec -> spec.include("**/*.java")).getFiles());
            }
            if (!discoverableSources.equals(compilationSources)) {
                throw new GradleException("Java lambda rewrites for " + compile.getPath()
                        + " require source directories containing only the Java files included in compilation");
            }
            contexts.add(new RewriteSourceSet(
                sourceSet.getName(),
                sources,
                List.copyOf(classpath),
                sourceDirectories.stream().map(RewriteSourceSet.SourceRoot::new).toList(),
                compilationSources,
                release
            ));
        }
        return List.copyOf(contexts);
    }

    static Set<Task> producers(Project project, JavaPluginExtension java) {
        Set<Task> producers = new LinkedHashSet<>();
        Set<Task> localCompilers = new LinkedHashSet<>();
        Set<Task> localClassTasks = new LinkedHashSet<>();
        for (SourceSet sourceSet : java.getSourceSets()) {
            JavaCompile compile = javaCompile(project, sourceSet);
            producers.addAll(compile.getClasspath().getBuildDependencies().getDependencies(compile));
            producers.addAll(sourceSet.getAllJava().getBuildDependencies().getDependencies(compile));
            localCompilers.add(compile);
            localClassTasks.add(project.getTasks().named(sourceSet.getClassesTaskName()).get());
        }
        // Local Java outputs are substituted with live source directories for attribution.
        for (Task classes : localClassTasks) {
            if (producers.remove(classes)) {
                producers.addAll(classes.getTaskDependencies().getDependencies(classes));
            }
        }
        producers.removeAll(localCompilers);
        return producers;
    }

    private static int attributionRelease(SourceSet sourceSet, JavaCompile compile) {
        var options = compile.getOptions();
        List<String> arguments = options.getAllCompilerArgs();
        Set<String> unsupported = new LinkedHashSet<>();
        if (arguments.contains("--enable-preview")) {
            unsupported.add("--enable-preview");
        }
        if (arguments.stream().anyMatch(
                argument -> !SUPPORTED_FLAGS.contains(argument)
                        && !argument.startsWith("-Xlint:")
                        && !argument.equals("--enable-preview")
            )) {
            unsupported.add("custom compiler arguments");
        }
        if (options.getSourcepath() != null || options.getBootstrapClasspath() != null) {
            unsupported.add("custom source path or boot classpath");
        }
        if (options.getEncoding() != null && !options.getEncoding().equalsIgnoreCase("UTF-8")) {
            unsupported.add("source encoding " + options.getEncoding());
        }
        if (options.isFork() && options.getForkOptions().getExecutable() != null) {
            unsupported.add("custom javac executable");
        }
        if (
            !arguments.contains("-proc:none")
            && options.getAnnotationProcessorPath() != null
            && !options.getAnnotationProcessorPath().isEmpty()
        ) {
            unsupported.add("annotation processing");
        }
        Set<File> sources = compile.getSource().getFiles();
        if (sources.stream().anyMatch(file -> file.getName().equals("module-info.java"))) {
            unsupported.add("Java modules");
        }
        if (!sources.equals(sourceSet.getAllJava().getFiles())) {
            unsupported.add("custom JavaCompile sources");
        }
        int compilerRelease = compile.getJavaCompiler()
                .get()
                .getMetadata()
                .getLanguageVersion()
                .asInt();
        if (
            !options.getRelease().isPresent()
            && !JavaVersion.toVersion(compile.getSourceCompatibility()).equals(JavaVersion.toVersion(compilerRelease))
        ) {
            unsupported.add("source compatibility that differs from the Java toolchain without options.release");
        }
        if (
            !options.getRelease().isPresent()
            && !JavaVersion.toVersion(compile.getTargetCompatibility()).equals(JavaVersion.toVersion(compilerRelease))
        ) {
            unsupported.add("target compatibility that differs from the Java toolchain without options.release");
        }
        if (!unsupported.isEmpty()) {
            throw new GradleException(
                "Java lambda rewrites for " + compile.getPath() + " do not support " + String.join(", ", unsupported)
            );
        }
        return options.getRelease().getOrElse(compilerRelease);
    }

    private static JavaCompile javaCompile(Project project, SourceSet sourceSet) {
        return project.getTasks().named(sourceSet.getCompileJavaTaskName(), JavaCompile.class).get();
    }
}
