package dev.lanwen.frmtr.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

public final class RewriteFixtures {

    private static final Set<String> RESOURCES = new HashSet<>();

    public static final Rewrite SWITCH_RULES = source("switch-rules/input.java").rewritesTo("expected.java");

    public static final Rewrite COMBINED_MAIN = source("combined-rewrites/input.java").rewritesTo("expected.java");

    public static final Rewrite COMBINED_TEST = source("combined-rewrites/input-test.java")
            .rewritesTo("expected-test.java");

    public static final Rewrite LAMBDA_OVERLOADS = source("lambda-overloads/input.java").rewritesTo("expected.java");

    public static final Source LAMBDA_OVERLOADS_DELIVERY = source("lambda-overloads/Delivery.java");

    public static final Source LAMBDA_MISSING_TYPE = source("lambda-missing-type/input.java");

    public static final Source LAMBDA_SOURCE_RELEASE = source("lambda-source-release/input.java");

    public static final Source LAMBDA_CALLBACK = source("lambda-project-dependency/Callback.java");

    public static final Source LAMBDA_VOID_CALLBACK = source("lambda-project-dependency/VoidCallback.java");

    private static final Source LAMBDA_DEPENDENCY_INPUT = source("lambda-project-dependency/input.java");

    public static final Rewrite LAMBDA_DEPENDENCY = LAMBDA_DEPENDENCY_INPUT.rewritesTo("expected.java");

    public static final Rewrite LAMBDA_VOID_DEPENDENCY = LAMBDA_DEPENDENCY_INPUT.rewritesTo("expected-void.java");

    public static final Source LAMBDA_LOCAL_DELIVERY = source("lambda-secondary-type/Delivery.java");

    public static final Source LAMBDA_LOCAL_SHIPPING = source("lambda-secondary-type/Shipping.java");

    public static final Rewrite LAMBDA_LOCAL = LAMBDA_LOCAL_DELIVERY.rewritesTo("expected.java");

    private RewriteFixtures() {}

    static Set<String> declaredPaths() {
        return Set.copyOf(RESOURCES);
    }

    private static Source source(String path) {
        return new Source(declare(path));
    }

    private static String declare(String path) {
        if (!path.matches("[^/\\\\]+/[^/\\\\]+\\.java") || path.startsWith("./") || path.startsWith("../")) {
            throw new IllegalArgumentException("Java rewrite fixture must use scenario/file.java: " + path);
        }
        if (!RESOURCES.add(path)) {
            throw new IllegalArgumentException("Java rewrite fixture already declared: " + path);
        }
        return path;
    }

    private static byte[] read(String path) throws IOException {
        try (var input = RewriteFixtures.class.getResourceAsStream("/rewrites/" + path)) {
            if (input == null) {
                throw new IOException("Missing Java rewrite fixture: " + path);
            }
            return input.readAllBytes();
        }
    }

    public static final class Source {

        private final String path;

        private Source(String path) {
            this.path = path;
        }

        public void copyTo(Path target) throws IOException {
            Files.createDirectories(target.getParent());
            Files.write(target, read(path));
        }

        public void assertUnchanged(Path target) throws IOException {
            assertThat(target).hasBinaryContent(read(path));
        }

        private Rewrite rewritesTo(String expectedFile) {
            String scenario = path.substring(0, path.indexOf('/') + 1);
            return new Rewrite(this, declare(scenario + expectedFile));
        }
    }

    public static final class Rewrite {

        private final Source source;

        private final String expected;

        private Rewrite(Source source, String expected) {
            this.source = source;
            this.expected = expected;
        }

        public void copyTo(Path target) throws IOException {
            source.copyTo(target);
        }

        public void assertRewritten(Path target) throws IOException {
            assertThat(target).hasBinaryContent(read(expected));
        }

        public void assertUnchanged(Path target) throws IOException {
            source.assertUnchanged(target);
        }
    }
}
