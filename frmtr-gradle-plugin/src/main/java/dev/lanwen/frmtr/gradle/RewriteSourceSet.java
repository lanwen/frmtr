package dev.lanwen.frmtr.gradle;

import java.io.File;
import java.util.List;
import java.util.Set;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;

public record RewriteSourceSet(
    String name,
    Set<File> sources,
    List<File> classpath,
    List<File> sourceDirectories,
    List<File> dependencySources,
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

    @Input
    public List<File> getSourceDirectories() {
        return sourceDirectories;
    }

    @Input
    @Optional
    public Integer getRelease() {
        return release;
    }

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public List<File> getDependencySources() {
        return dependencySources;
    }
}
