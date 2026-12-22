package dev.lanwen.frmtr.gradle.rewrite;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class MultilineLambdasTest {

    @TempDir
    private Path project;

    private Path javaFile;

    @BeforeEach
    void configureJavaProject() throws IOException {
        Files.writeString(project.resolve("settings.gradle.kts"), "rootProject.name = \"lambda-rewrites\"");
        Files.writeString(
            project.resolve("build.gradle.kts"),
            """
            plugins {
                java
                id("dev.lanwen.frmtr")
            }
            repositories {
                mavenCentral()
            }
            frmtr {
                java {
                    rewrites {
                        braceMultilineLambdas()
                    }
                }
            }
            """
        );
        javaFile = project.resolve("src/main/java/LambdaExample.java");
        Files.createDirectories(javaFile.getParent());
    }

    @Test
    void preservesReturnValuesAndOverloadsAndLeavesShortBodiesAlone() throws IOException {
        Files.writeString(
            javaFile.resolveSibling("Delivery.java"),
            """
            import java.util.concurrent.Callable;

            class Delivery {

                Delivery(Runnable action) {}

                Delivery(Callable<Boolean> action) {}
            }
            """
        );
        Files.writeString(
            javaFile,
            """
            import java.util.Queue;
            import java.util.concurrent.ExecutorService;
            import java.util.function.Consumer;
            import java.util.function.Predicate;

            class LambdaExample {
                void process(Queue<String> queue, ExecutorService executor) {
                    Consumer<String> record = value -> queue.offer("Recorded for customers who requested automatic delivery of their monthly transaction summary: " + value);
                    Predicate<String> accept = value -> value.contains(/* exact wording */ "automatic delivery of the monthly transaction summary for their current checking account");
                    executor.submit(() -> queue.add("Recorded for customers who requested automatic delivery of their monthly transaction summary"));
                    new Delivery(() -> queue.add("Queued for customers who requested automatic delivery of their monthly transaction summary"));
                    Predicate<String> shortCheck = value -> value.isBlank();
                    // @formatter:off
                    Predicate<String> manualCheck = value -> value
                        .isBlank();
                    // @formatter:on
                }
            }
            """
        );

        gradle("frmtrFormat", "compileJava").build();

        assertThat(Files.readString(javaFile))
                .contains("record = value -> {\n            queue.offer(")
                .contains("accept = value -> {\n            return value.contains(")
                .contains("/* exact wording */")
                .contains("executor.submit(() -> {\n            return queue.add(")
                .contains("new Delivery(() -> {\n            return queue.add(")
                .contains("shortCheck = value -> value.isBlank();")
                .contains("manualCheck = value -> value\n            .isBlank();");
        gradle("frmtrCheck").build();
    }

    @Test
    void reportsMissingAttributionWithoutChangingTheFile() throws IOException {
        String source = """
            class LambdaExample {
                void process() {
                    MissingCallback callback = value -> value.contains("automatic delivery of the monthly transaction summary for their current checking account");
                }
            }
            """;
        Files.writeString(javaFile, source);

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("LambdaExample.java")
                .contains("multiline lambda at line 4")
                .contains("MissingCallback");
        assertThat(Files.readString(javaFile)).isEqualTo(source);
    }

    @Test
    void attributesLambdaAgainstTheSourceSetRelease() throws IOException {
        Path buildFile = project.resolve("build.gradle.kts");
        Files.writeString(
            buildFile,
            Files.readString(buildFile)
                + """
            tasks.compileJava {
                options.release = 17
            }
            """
        );
        String source = """
            import java.util.List;
            import java.util.function.Predicate;

            class LambdaExample {
                void process(List<String> labels) {
                    Predicate<String> accept = value -> labels.getFirst().contains("automatic delivery of the monthly transaction summary for their current checking account");
                }
            }
            """;
        Files.writeString(javaFile, source);

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("Cannot brace multiline lambda")
                .contains("getFirst()");
        assertThat(Files.readString(javaFile)).isEqualTo(source);
    }

    private GradleRunner gradle(String... arguments) {
        return GradleRunner.create()
                .withProjectDir(project.toFile())
                .withPluginClasspath()
                .withArguments(arguments);
    }
}
