package dev.lanwen.frmtr.gradle.rewrite;

import static org.assertj.core.api.Assertions.assertThat;

import dev.lanwen.frmtr.gradle.RewriteFixtures;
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
    }

    @Test
    void preservesReturnValuesAndOverloadsAndLeavesShortBodiesAlone() throws IOException {
        Path delivery = javaFile.resolveSibling("Delivery.java");
        RewriteFixtures.copy("lambda-overloads/Delivery.java", delivery);
        RewriteFixtures.copy("lambda-overloads/input.java", javaFile);

        gradle("frmtrFormat", "compileJava").build();

        assertThat(javaFile).hasBinaryContent(RewriteFixtures.read("lambda-overloads/expected.java"));
        assertThat(delivery).hasBinaryContent(RewriteFixtures.read("lambda-overloads/Delivery.java"));
        gradle("frmtrCheck").build();
    }

    @Test
    void reportsMissingAttributionWithoutChangingTheFile() throws IOException {
        RewriteFixtures.copy("lambda-missing-type/input.java", javaFile);

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("LambdaExample.java")
                .contains("multiline lambda at line 4")
                .contains("MissingCallback");
        assertThat(javaFile).hasBinaryContent(RewriteFixtures.read("lambda-missing-type/input.java"));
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
        RewriteFixtures.copy("lambda-source-release/input.java", javaFile);

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("Cannot brace multiline lambda")
                .contains("getFirst()");
        assertThat(javaFile).hasBinaryContent(RewriteFixtures.read("lambda-source-release/input.java"));
    }

    private GradleRunner gradle(String... arguments) {
        return GradleRunner.create()
                .withProjectDir(project.toFile())
                .withPluginClasspath()
                .withArguments(arguments);
    }
}
