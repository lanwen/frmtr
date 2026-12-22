package dev.lanwen.frmtr.gradle.rewrite;

import static org.assertj.core.api.Assertions.assertThat;

import dev.lanwen.frmtr.gradle.RewriteFixtures;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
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

    @Test
    void buildsCallbackDependencyOnCleanAndChangedBuilds() throws IOException {
        configureModelDependency();
        Path callback = modelCallback();
        String fixture = "lambda-project-dependency/";
        RewriteFixtures.copy(fixture + "Callback.java", callback);
        RewriteFixtures.copy(fixture + "input.java", javaFile);

        var clean = gradle("frmtrFormat").build();

        assertThat(clean.task(":model:compileJava").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(clean.task(":compileJava")).isNull();
        assertThat(javaFile).hasBinaryContent(RewriteFixtures.read(fixture + "expected.java"));

        RewriteFixtures.copy(fixture + "VoidCallback.java", callback);
        RewriteFixtures.copy(fixture + "input.java", javaFile);

        var changed = gradle("frmtrFormat").build();

        assertThat(changed.task(":model:compileJava").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(javaFile).hasBinaryContent(RewriteFixtures.read(fixture + "expected-void.java"));
    }

    @Test
    void rejectsPreviewCompilerContextWithoutChangingTheFile() throws IOException {
        Path buildFile = project.resolve("build.gradle.kts");
        Files.writeString(buildFile, Files.readString(buildFile)
                + "\ntasks.compileJava { options.compilerArgs.add(\"--enable-preview\") }\n");
        RewriteFixtures.copy("lambda-source-release/input.java", javaFile);

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("Java lambda rewrites for :compileJava")
                .contains("--enable-preview");
        assertThat(javaFile).hasBinaryContent(RewriteFixtures.read("lambda-source-release/input.java"));
    }

    @Test
    void doesNotInferAPlatformReleaseFromSourceCompatibility() throws IOException {
        Path buildFile = project.resolve("build.gradle.kts");
        Files.writeString(buildFile, Files.readString(buildFile)
                + "\ntasks.compileJava { sourceCompatibility = \"17\" }\n");
        RewriteFixtures.copy("lambda-source-release/input.java", javaFile);

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("source compatibility that differs from the Java toolchain without options.release");
        assertThat(javaFile).hasBinaryContent(RewriteFixtures.read("lambda-source-release/input.java"));
    }

    @Test
    void prefersSecondaryLocalSourceTypesOverMatchingDependencyClasses() throws IOException {
        configureModelDependency();
        RewriteFixtures.copy("lambda-project-dependency/VoidCallback.java", modelCallback());
        String fixture = "lambda-secondary-type/";
        Path caller = javaFile.getParent().resolve("model/Delivery.java");
        RewriteFixtures.copy(fixture + "Delivery.java", caller);
        RewriteFixtures.copy(fixture + "Shipping.java", caller.resolveSibling("Shipping.java"));

        gradle("frmtrFormat", "compileJava").build();

        assertThat(caller).hasBinaryContent(RewriteFixtures.read(fixture + "expected.java"));
    }

    @Test
    void prefersLocalSourceTypesOverMatchingDependencyClasses() throws IOException {
        configureModelDependency();
        RewriteFixtures.copy("lambda-project-dependency/VoidCallback.java", modelCallback());
        String fixture = "lambda-secondary-type/";
        Path caller = javaFile.getParent().resolve("model/Delivery.java");
        RewriteFixtures.copy(fixture + "Delivery.java", caller);
        RewriteFixtures.copy("lambda-project-dependency/Callback.java", caller.resolveSibling("Callback.java"));

        gradle("frmtrFormat", "compileJava").build();

        assertThat(caller).hasBinaryContent(RewriteFixtures.read(fixture + "expected.java"));
    }

    @Test
    void refusesDuplicatePeerTypesAcrossLocalSourceSets() throws IOException {
        String fixture = "lambda-secondary-type/";
        Path testModel = project.resolve("src/test/java/model");
        Path caller = testModel.resolve("Delivery.java");
        RewriteFixtures.copy(fixture + "Delivery.java", caller);
        RewriteFixtures.copy(fixture + "Shipping.java", project.resolve("src/main/java/model/Shipping.java"));
        RewriteFixtures.copy("lambda-project-dependency/VoidCallback.java", testModel.resolve("Callback.java"));

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("Duplicate top-level Java type model.Callback")
                .contains("Shipping.java", "Callback.java");
        assertThat(caller).hasBinaryContent(RewriteFixtures.read(fixture + "Delivery.java"));
    }

    @Test
    void buildsGeneratedSourcesForAttributionWithoutCompilingTheProject() throws IOException {
        Path buildFile = project.resolve("build.gradle.kts");
        Files.writeString(buildFile, Files.readString(buildFile) + """
            val generateCallback by tasks.registering(Copy::class) {
                from(layout.projectDirectory.dir("templates"))
                into(layout.buildDirectory.dir("generated/callback"))
            }
            sourceSets.main {
                java.srcDir(generateCallback)
            }
            """);
        String fixture = "lambda-project-dependency/";
        RewriteFixtures.copy(fixture + "Callback.java", project.resolve("templates/model/Callback.java"));
        RewriteFixtures.copy(fixture + "input.java", javaFile);

        var result = gradle("frmtrFormat").build();

        assertThat(result.task(":generateCallback").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(result.task(":compileJava")).isNull();
        assertThat(javaFile).hasBinaryContent(RewriteFixtures.read(fixture + "expected.java"));
        assertThat(project.resolve("build/generated/callback/model/Callback.java"))
                .hasBinaryContent(RewriteFixtures.read(fixture + "Callback.java"));
    }

    private GradleRunner gradle(String... arguments) {
        return GradleRunner.create()
                .withProjectDir(project.toFile())
                .withPluginClasspath()
                .withArguments(arguments);
    }

    private void configureModelDependency() throws IOException {
        Files.writeString(project.resolve("settings.gradle.kts"), "include(\"model\")");
        Path buildFile = project.resolve("build.gradle.kts");
        Files.writeString(buildFile, Files.readString(buildFile)
                + "\ndependencies { implementation(project(\":model\")) }\n");
        Files.createDirectory(project.resolve("model"));
        Files.writeString(project.resolve("model/build.gradle.kts"), "plugins { `java-library` }");
    }

    private Path modelCallback() {
        return project.resolve("model/src/main/java/model/Callback.java");
    }
}
