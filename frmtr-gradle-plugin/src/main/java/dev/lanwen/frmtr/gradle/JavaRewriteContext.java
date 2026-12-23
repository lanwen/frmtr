package dev.lanwen.frmtr.gradle;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public record JavaRewriteContext(
    String sourceSet,
    List<Path> classpath,
    List<Path> sourceDirectories,
    Map<Path, String> explicitPeers,
    Integer release
) {}
