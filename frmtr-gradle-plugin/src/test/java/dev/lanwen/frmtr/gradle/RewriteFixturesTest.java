package dev.lanwen.frmtr.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

final class RewriteFixturesTest {

    @Test
    void allRewriteSourcesAreDeclaredAndPresent() throws IOException {
        Set<String> declared = RewriteFixtures.declaredPaths();
        Set<String> actual = fixturePaths(Path.of("src/test/resources/rewrites"));
        var problems = new TreeMap<String, String>();
        for (String path : declared) {
            if (!actual.contains(path)) {
                problems.put(path, "missing");
            }
        }
        for (String path : actual) {
            if (!declared.contains(path)) {
                problems.put(path, "undeclared");
            }
        }

        assertThat(problems).as("Java rewrite fixture problems by path").isEmpty();
    }

    private static Set<String> fixturePaths(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return Set.of();
        }
        try (var files = Files.walk(root)) {
            return files.filter(Files::isRegularFile)
                    .map(root::relativize)
                    .map(path -> path.toString().replace(path.getFileSystem().getSeparator(), "/"))
                    .collect(Collectors.toSet());
        }
    }
}
