package dev.lanwen.frmtr.gradle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class RewriteFixtures {

    private RewriteFixtures() {}

    public static byte[] read(String fixture) throws IOException {
        try (var input = RewriteFixtures.class.getResourceAsStream("/rewrites/" + fixture)) {
            if (input == null) {
                throw new IOException("Missing Java rewrite fixture: " + fixture);
            }
            return input.readAllBytes();
        }
    }

    public static void copy(String fixture, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        Files.write(target, read(fixture));
    }
}
