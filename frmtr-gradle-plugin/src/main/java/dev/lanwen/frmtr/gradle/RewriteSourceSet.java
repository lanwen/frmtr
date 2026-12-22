package dev.lanwen.frmtr.gradle;

import java.io.File;
import java.util.List;
import java.util.Set;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;

public record RewriteSourceSet(
    String name,
    Set<File> sources,
    List<File> classpath,
    List<SourceRoot> sourceRoots,
    Set<File> compilationSources,
    Integer release
) {
    @Input
    public String getName() {
        return name;
    }

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public Set<File> getSources() {
        return sources;
    }

    @Classpath
    public List<File> getClasspath() {
        return classpath;
    }

    @Nested
    public List<SourceRoot> getSourceRoots() {
        return sourceRoots;
    }

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public Set<File> getCompilationSources() {
        return compilationSources;
    }

    @Input
    @Optional
    public Integer getRelease() {
        return release;
    }

    public record SourceRoot(File directory) {

        @InputFiles
        @PathSensitive(PathSensitivity.RELATIVE)
        public File getDirectory() {
            return directory;
        }
    }
}
