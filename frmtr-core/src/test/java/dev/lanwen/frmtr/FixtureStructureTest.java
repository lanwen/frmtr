package dev.lanwen.frmtr;

import static dev.lanwen.frmtr.ResourceFixtureSource.Provider.ERROR_FILE;
import static dev.lanwen.frmtr.ResourceFixtureSource.Provider.optionsFile;
import static dev.lanwen.frmtr.ResourceFixtureSource.Provider.optionsVariant;
import static dev.lanwen.frmtr.ResourceFixtureSource.Provider.outputVariant;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

final class FixtureStructureTest {

    private static final String INPUT_FILE = "input.java";

    private static final Path MODULE_RESOURCES = Path.of("src", "test", "resources");

    @Test
    void fixtureResourcesFollowTheLoaderConventions() throws IOException {
        List<String> problems = new ArrayList<>();
        Path resources = Files.isDirectory(MODULE_RESOURCES)
            ? MODULE_RESOURCES
            : Path.of("frmtr-core").resolve(MODULE_RESOURCES);
        checkTree(resources.resolve("format"), true, problems);
        checkTree(resources.resolve("unsupported"), false, problems);
        problems.sort(String::compareTo);
        assertThat(problems).withFailMessage("Fixture structure problems%n%s", String.join("\n", problems)).isEmpty();
    }

    private static void checkTree(Path root, boolean format, List<String> problems) throws IOException {
        Path widthAllowlist = root.resolve("suspicious-line-width-allowlist.tsv");
        try (var paths = Files.walk(root)) {
            var filesByDirectory = paths.filter(path -> !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> !format || !path.equals(widthAllowlist) || !Files.isRegularFile(path))
                    .collect(Collectors.groupingBy(Path::getParent));
            filesByDirectory.forEach((directory, files) -> {
                if (directory.equals(root)) {
                    files.forEach(file -> addProblem(problems, file, "put fixture files in a subdirectory"));
                    return;
                }
                requireFile(directory.resolve(INPUT_FILE), problems);
                if (format) {
                    checkFormat(directory, files, problems);
                } else {
                    checkUnsupported(directory, files, problems);
                }
            });
        }
    }

    private static void checkFormat(Path directory, List<Path> files, List<String> problems) {
        var variants = new HashSet<String>();
        var sidecars = new ArrayList<Path>();
        for (Path file : files) {
            if (file.equals(directory.resolve(INPUT_FILE)) && Files.isRegularFile(file)) {
                continue;
            }
            String variant = outputVariant(file);
            if (variant != null && Files.isRegularFile(file)) {
                variants.add(variant);
                checkOptions(variant, optionsFile(directory, variant), problems);
            } else if (optionsVariant(file) != null && Files.isRegularFile(file)) {
                sidecars.add(file);
            } else {
                addProblem(problems, file, "unrecognized formatter fixture file");
            }
        }
        if (variants.isEmpty()) {
            addProblem(problems, directory, "missing frmtr-<variant>.output.java");
        }
        for (Path sidecar : sidecars) {
            if (!variants.contains(optionsVariant(sidecar))) {
                addProblem(problems, sidecar, "missing matching formatter output");
            }
        }
    }

    private static void checkOptions(String variant, Path file, List<String> problems) {
        try {
            FixtureOptionsProperties.forVariant(variant, file);
        } catch (IllegalStateException | IllegalArgumentException exception) {
            addProblem(problems, file, exception.getMessage());
        }
    }

    private static void checkUnsupported(Path directory, List<Path> files, List<String> problems) {
        Path input = directory.resolve(INPUT_FILE);
        Path error = directory.resolve(ERROR_FILE);
        requireFile(error, problems);
        for (Path file : files) {
            if (!(file.equals(input) || file.equals(error)) || !Files.isRegularFile(file)) {
                addProblem(problems, file, "unrecognized unsupported fixture file");
            }
        }
    }

    private static void requireFile(Path file, List<String> problems) {
        if (!Files.isRegularFile(file)) {
            addProblem(problems, file, "missing required file");
        }
    }

    private static void addProblem(List<String> problems, Path file, String message) {
        problems.add(file + " - " + message);
    }
}
