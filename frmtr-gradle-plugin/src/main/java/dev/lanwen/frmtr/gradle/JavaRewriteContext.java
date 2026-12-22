package dev.lanwen.frmtr.gradle;

import java.nio.file.Path;
import java.util.List;

public record JavaRewriteContext(
    String sourceSet,
    List<Path> classpath,
    List<Path> sourceDirectories,
    Integer release
) {}
