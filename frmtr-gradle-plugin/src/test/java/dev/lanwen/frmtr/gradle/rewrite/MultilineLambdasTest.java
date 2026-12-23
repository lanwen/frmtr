package dev.lanwen.frmtr.gradle.rewrite;

import static dev.lanwen.frmtr.gradle.RewriteFixtures.LAMBDA_CALLBACK;
import static dev.lanwen.frmtr.gradle.RewriteFixtures.LAMBDA_DEPENDENCY;
import static dev.lanwen.frmtr.gradle.RewriteFixtures.LAMBDA_LOCAL;
import static dev.lanwen.frmtr.gradle.RewriteFixtures.LAMBDA_LOCAL_DELIVERY;
import static dev.lanwen.frmtr.gradle.RewriteFixtures.LAMBDA_LOCAL_SHIPPING;
import static dev.lanwen.frmtr.gradle.RewriteFixtures.LAMBDA_MISSING_TYPE;
import static dev.lanwen.frmtr.gradle.RewriteFixtures.LAMBDA_OVERLOADS;
import static dev.lanwen.frmtr.gradle.RewriteFixtures.LAMBDA_OVERLOADS_DELIVERY;
import static dev.lanwen.frmtr.gradle.RewriteFixtures.LAMBDA_SOURCE_RELEASE;
import static dev.lanwen.frmtr.gradle.RewriteFixtures.LAMBDA_VOID_CALLBACK;
import static dev.lanwen.frmtr.gradle.RewriteFixtures.LAMBDA_VOID_DEPENDENCY;
import static org.assertj.core.api.Assertions.assertThat;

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
        LAMBDA_OVERLOADS_DELIVERY.copyTo(delivery);
        LAMBDA_OVERLOADS.copyTo(javaFile);

        gradle("frmtrFormat", "compileJava").build();

        LAMBDA_OVERLOADS.assertRewritten(javaFile);
        LAMBDA_OVERLOADS_DELIVERY.assertUnchanged(delivery);
        gradle("frmtrCheck").build();
    }

    @Test
    void reportsMissingAttributionWithoutChangingTheFile() throws IOException {
        LAMBDA_MISSING_TYPE.copyTo(javaFile);

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("LambdaExample.java")
                .contains("multiline lambda at line 4")
                .contains("MissingCallback");
        LAMBDA_MISSING_TYPE.assertUnchanged(javaFile);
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
        LAMBDA_SOURCE_RELEASE.copyTo(javaFile);

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("Cannot brace multiline lambda")
                .contains("getFirst()");
        LAMBDA_SOURCE_RELEASE.assertUnchanged(javaFile);
    }

    @Test
    void buildsCallbackDependencyOnCleanAndChangedBuilds() throws IOException {
        configureModelDependency();
        Path callback = modelCallback();
        LAMBDA_CALLBACK.copyTo(callback);
        LAMBDA_DEPENDENCY.copyTo(javaFile);

        var clean = gradle("frmtrFormat").build();

        assertThat(clean.task(":model:compileJava").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(clean.task(":compileJava")).isNull();
        LAMBDA_DEPENDENCY.assertRewritten(javaFile);

        LAMBDA_VOID_CALLBACK.copyTo(callback);
        LAMBDA_VOID_DEPENDENCY.copyTo(javaFile);

        var changed = gradle("frmtrFormat").build();

        assertThat(changed.task(":model:compileJava").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        LAMBDA_VOID_DEPENDENCY.assertRewritten(javaFile);
    }

    @Test
    void rejectsPreviewCompilerContextWithoutChangingTheFile() throws IOException {
        Path buildFile = project.resolve("build.gradle.kts");
        Files.writeString(buildFile, Files.readString(buildFile)
                + "\ntasks.compileJava { options.compilerArgs.add(\"--enable-preview\") }\n");
        LAMBDA_SOURCE_RELEASE.copyTo(javaFile);

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("Java lambda rewrites for :compileJava")
                .contains("--enable-preview");
        LAMBDA_SOURCE_RELEASE.assertUnchanged(javaFile);
    }

    @Test
    void doesNotInferAPlatformReleaseFromSourceCompatibility() throws IOException {
        Path buildFile = project.resolve("build.gradle.kts");
        Files.writeString(buildFile, Files.readString(buildFile)
                + "\ntasks.compileJava { sourceCompatibility = \"17\" }\n");
        LAMBDA_SOURCE_RELEASE.copyTo(javaFile);

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("source compatibility that differs from the Java toolchain without options.release");
        LAMBDA_SOURCE_RELEASE.assertUnchanged(javaFile);
    }

    @Test
    void prefersSecondaryLocalSourceTypesOverMatchingDependencyClasses() throws IOException {
        configureModelDependency();
        LAMBDA_VOID_CALLBACK.copyTo(modelCallback());
        Path caller = javaFile.getParent().resolve("model/Delivery.java");
        LAMBDA_LOCAL.copyTo(caller);
        LAMBDA_LOCAL_SHIPPING.copyTo(caller.resolveSibling("Shipping.java"));

        gradle("frmtrFormat", "compileJava").build();

        LAMBDA_LOCAL.assertRewritten(caller);
    }

    @Test
    void prefersLocalSourceTypesOverMatchingDependencyClasses() throws IOException {
        configureModelDependency();
        LAMBDA_VOID_CALLBACK.copyTo(modelCallback());
        Path caller = javaFile.getParent().resolve("model/Delivery.java");
        LAMBDA_LOCAL.copyTo(caller);
        LAMBDA_CALLBACK.copyTo(caller.resolveSibling("Callback.java"));

        gradle("frmtrFormat", "compileJava").build();

        LAMBDA_LOCAL.assertRewritten(caller);
    }

    @Test
    void refusesDuplicatePeerTypesAcrossLocalSourceSets() throws IOException {
        Path testModel = project.resolve("src/test/java/model");
        Path caller = testModel.resolve("Delivery.java");
        LAMBDA_LOCAL_DELIVERY.copyTo(caller);
        LAMBDA_LOCAL_SHIPPING.copyTo(project.resolve("src/main/java/model/Shipping.java"));
        LAMBDA_VOID_CALLBACK.copyTo(testModel.resolve("Callback.java"));

        assertThat(gradle("frmtrFormat").buildAndFail().getOutput())
                .contains("Duplicate top-level Java type model.Callback")
                .contains("Shipping.java", "Callback.java");
        LAMBDA_LOCAL_DELIVERY.assertUnchanged(caller);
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
        LAMBDA_CALLBACK.copyTo(project.resolve("templates/model/Callback.java"));
        LAMBDA_DEPENDENCY.copyTo(javaFile);

        var result = gradle("frmtrFormat").build();

        assertThat(result.task(":generateCallback").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(result.task(":compileJava")).isNull();
        LAMBDA_DEPENDENCY.assertRewritten(javaFile);
        LAMBDA_CALLBACK.assertUnchanged(project.resolve("build/generated/callback/model/Callback.java"));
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
