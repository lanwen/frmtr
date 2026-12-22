package dev.lanwen.frmtr.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class FrmtrGradlePluginFunctionalTest {

    @TempDir
    private Path projectDir;

    @Test
    void registersProjectLocalTasksInNonJavaProjects() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    id("dev.lanwen.frmtr")
                }
                """
        );

        BuildResult tasks = gradle("tasks", "--all").build();
        BuildResult check = gradle("frmtrCheck").build();

        assertThat(tasks.getOutput())
                .contains("frmtrFormat")
                .contains("frmtrCheck")
                .doesNotContain("frmtrJavaFormat")
                .doesNotContain("frmtrJavaCheck");
        assertThat(check.task(":frmtrCheck").getOutcome()).isEqualTo(TaskOutcome.UP_TO_DATE);
    }

    @Test
    void checksAndFormatsJavaSourceSetsWithZeroConfiguration() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write("src/main/java/demo/Main.java", "package demo; class Main{int value;}");

        BuildResult failedCheck = gradle("frmtrCheck").buildAndFail();

        assertThat(failedCheck.getOutput())
                .contains("✗ src/main/java/demo/Main.java")
                .contains("diff --git origin frmtr")
                .contains("--- origin\n+++ frmtr")
                .doesNotContain("a/src/main/java/demo/Main.java")
                .doesNotContain("b/src/main/java/demo/Main.java")
                .contains("-package demo; class Main{int value;}")
                .doesNotContain("✓ src/main/java/demo/Main.java");

        BuildResult format = gradle("frmtrFormat").build();

        assertThat(format.task(":frmtrJavaFormat").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(read("src/main/java/demo/Main.java")).isEqualTo(
            """
                package demo;

                class Main {

                    int value;
                }
                """
        );

        BuildResult passedCheck = gradle("frmtrCheck").build();

        assertThat(passedCheck.task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(passedCheck.getOutput()).doesNotContain("✓ src/main/java/demo/Main.java");
    }

    @Test
    void javaCheckReportsRunnerProgressAtInfoLevel() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write("src/main/java/demo/CheckProgress.java", "package demo; class CheckProgress{int value;}");

        BuildResult result = gradle("frmtrJavaCheck", "--info").buildAndFail();

        assertProgressLifecycle(result, "check", Path.of("src/main/java/demo/CheckProgress.java"));
    }

    @Test
    void javaFormatReportsRunnerProgressAtInfoLevel() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write("src/main/java/demo/FormatProgress.java", "package demo; class FormatProgress{int value;}");

        BuildResult result = gradle("frmtrJavaFormat", "--info").build();

        assertProgressLifecycle(result, "format", Path.of("src/main/java/demo/FormatProgress.java"));
    }

    @Test
    void successfulJavaCheckIsUpToDateOnWarmRerun() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write("src/main/java/demo/Main.java", formattedSource("Main"));

        BuildResult first = gradle("frmtrJavaCheck").build();
        BuildResult second = gradle("frmtrJavaCheck").build();

        assertThat(first.task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(second.task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.UP_TO_DATE);
    }

    @Test
    void successfulJavaCheckCanBeRestoredFromBuildCache() {
        writeSettingsWithLocalBuildCache();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write("src/main/java/demo/Main.java", formattedSource("Main"));

        BuildResult first = gradle("frmtrJavaCheck", "--build-cache").build();
        BuildResult restored = gradle("clean", "frmtrJavaCheck", "--build-cache").build();

        assertThat(first.task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(restored.task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.FROM_CACHE);
    }

    @Test
    void incrementalJavaCheckProcessesOnlyChangedSourceFiles() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write("src/main/java/demo/Changed.java", formattedSource("Changed"));
        write("src/main/java/demo/Unchanged.java", formattedSource("Unchanged"));
        gradle("frmtrJavaCheck").build();

        write("src/main/java/demo/Changed.java", formattedSourceWithField("Changed"));

        BuildResult incremental = gradle("frmtrJavaCheck", "--info").build();

        assertThat(incremental.task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(incremental.getOutput())
                .contains("frmtr check incremental run selected 1 Java file(s): [src/main/java/demo/Changed.java]")
                .doesNotContain(
                    "frmtr check incremental run selected 1 Java file(s): [src/main/java/demo/Unchanged.java]"
                );
    }

    @Test
    void incrementalJavaCheckIgnoresRemovedSourceFiles() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write("src/main/java/demo/Deleted.java", formattedSource("Deleted"));
        write("src/main/java/demo/Kept.java", formattedSource("Kept"));
        gradle("frmtrJavaCheck").build();

        delete("src/main/java/demo/Deleted.java");

        BuildResult removed = gradle("frmtrJavaCheck", "--info").build();
        BuildResult warm = gradle("frmtrJavaCheck").build();

        assertThat(removed.task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(removed.getOutput()).contains("frmtr check incremental run selected 0 Java file(s): []");
        assertThat(warm.task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.UP_TO_DATE);
    }

    @Test
    void javaCheckOptionChangeInvalidatesUpToDateStateAndChecksAllSources() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write("src/main/java/demo/First.java", formattedSource("First"));
        write("src/main/java/demo/Second.java", formattedSource("Second"));
        gradle("frmtrJavaCheck").build();
        assertThat(gradle("frmtrJavaCheck").build().task(":frmtrJavaCheck").getOutcome()).isEqualTo(
            TaskOutcome.UP_TO_DATE
        );

        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                frmtr {
                    java {
                        lineWidth.set(100)
                    }
                }
                """
        );

        BuildResult invalidated = gradle("frmtrJavaCheck", "--info").build();

        assertThat(invalidated.task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(invalidated.getOutput()).contains(
            "frmtr check full run selected 2 Java file(s): "
                + "[src/main/java/demo/First.java, src/main/java/demo/Second.java]"
        );
    }

    @Test
    void javaFormatRemainsNonCacheableForInPlaceSourceRewrites() {
        writeSettingsWithLocalBuildCache();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write("src/main/java/demo/Main.java", "package demo; class Main{int value;}");

        BuildResult first = gradle("frmtrJavaFormat", "--build-cache").build();
        BuildResult second = gradle("frmtrJavaFormat", "--build-cache").build();

        assertThat(first.task(":frmtrJavaFormat").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(read("src/main/java/demo/Main.java")).isEqualTo(formattedSourceWithField("Main"));
        assertThat(second.task(":frmtrJavaFormat").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
    }

    @Test
    void zeroConfigurationLeavesLineWidthUnsetOnFormatterTasks() {
        writeSettings();
        writeBuildFile(
            """
                import dev.lanwen.frmtr.gradle.FrmtrJavaCheckTask
                import dev.lanwen.frmtr.gradle.FrmtrJavaFormatTask

                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                tasks.register("printFrmtrLineWidthState") {
                    doLast {
                        val check = tasks.named<FrmtrJavaCheckTask>("frmtrJavaCheck").get()
                        val format = tasks.named<FrmtrJavaFormatTask>("frmtrJavaFormat").get()
                        println("checkLineWidthPresent=${check.lineWidth.isPresent}")
                        println("formatLineWidthPresent=${format.lineWidth.isPresent}")
                    }
                }
                """
        );

        BuildResult result = gradle("printFrmtrLineWidthState").build();

        assertThat(result.getOutput())
                .contains("checkLineWidthPresent=false")
                .contains("formatLineWidthPresent=false");
    }

    @Test
    void explicitDefaultLineWidthRemainsExplicitOnFormatterTasks() {
        writeSettings();
        writeBuildFile(
            """
                import dev.lanwen.frmtr.gradle.FrmtrJavaCheckTask
                import dev.lanwen.frmtr.gradle.FrmtrJavaFormatTask

                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                frmtr {
                    java {
                        lineWidth = 120
                    }
                }

                tasks.register("printFrmtrLineWidthState") {
                    doLast {
                        val check = tasks.named<FrmtrJavaCheckTask>("frmtrJavaCheck").get()
                        val format = tasks.named<FrmtrJavaFormatTask>("frmtrJavaFormat").get()
                        println("checkLineWidth=${check.lineWidth.orNull}")
                        println("formatLineWidth=${format.lineWidth.orNull}")
                    }
                }
                """
        );

        BuildResult result = gradle("printFrmtrLineWidthState").build();

        assertThat(result.getOutput())
                .contains("checkLineWidth=120")
                .contains("formatLineWidth=120");
    }

    @Test
    void wiresFrmtrCheckIntoGradleCheckLifecycle() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write("src/main/java/demo/Main.java", "package demo; class Main{int value;}");

        BuildResult result = gradle("check").buildAndFail();

        assertThat(result.task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.FAILED);
        assertThat(result.getOutput()).contains("frmtr found 1 unformatted Java file(s)");
    }

    @Test
    void rootPluginDoesNotAutoApplyFrmtrTasksToJavaSubprojects() {
        writeSettings("api", "docs");
        writeBuildFile(
            """
                plugins {
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write(
            "api/build.gradle.kts",
            """
                plugins {
                    java
                }
                """
        );
        write("docs/build.gradle.kts", "");
        write("api/src/main/java/demo/Api.java", "package demo; class Api{int value;}");

        BuildResult apiTasks = gradle(":api:tasks", "--all").build();
        BuildResult rootCheck = gradle("frmtrCheck").build();

        assertThat(apiTasks.getOutput())
                .doesNotContain("frmtrFormat")
                .doesNotContain("frmtrCheck")
                .doesNotContain("frmtrJavaFormat")
                .doesNotContain("frmtrJavaCheck");
        assertThat(rootCheck.task(":frmtrCheck").getOutcome()).isEqualTo(TaskOutcome.UP_TO_DATE);
    }

    @Test
    void explicitlyAppliedSubprojectFrmtrPluginInheritsRootConventions() {
        writeSettings("api");
        writeBuildFile(
            """
                plugins {
                    id("dev.lanwen.frmtr")
                }

                frmtr {
                    check {
                        print {
                            diffs = false
                        }
                    }
                }
                """
        );
        write(
            "api/build.gradle.kts",
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write("api/src/main/java/demo/Api.java", "package demo; class Api{int value;}");

        BuildResult inheritedRootConfig = gradle(":api:frmtrCheck").buildAndFail();

        assertThat(inheritedRootConfig.getOutput())
                .contains("✗ src/main/java/demo/Api.java")
                .doesNotContain("diff --git");
    }

    @Test
    void explicitlyAppliedSubprojectFrmtrBlockOverridesRootConventions() {
        writeSettings("service");
        writeBuildFile(
            """
                plugins {
                    id("dev.lanwen.frmtr")
                }

                frmtr {
                    check {
                        print {
                            diffs = false
                        }
                    }
                }
                """
        );
        write(
            "service/build.gradle.kts",
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                frmtr {
                    check {
                        print {
                            diffs = true
                        }
                    }
                }
                """
        );
        write("service/src/main/java/demo/Service.java", "package demo; class Service{int value;}");

        BuildResult overriddenModuleConfig = gradle(":service:frmtrCheck").buildAndFail();

        assertThat(overriddenModuleConfig.getOutput())
                .contains("✗ src/main/java/demo/Service.java")
                .contains("diff --git origin frmtr");
    }

    @Test
    void subprojectJavaFiltersReplaceInheritedRootConventionsPerProperty() {
        writeSettings("service");
        writeBuildFile(
            """
                plugins {
                    id("dev.lanwen.frmtr")
                }

                frmtr {
                    java {
                        include("**/RootIncluded.java")
                        exclude("**/RootExcluded.java")
                    }
                }
                """
        );
        write(
            "service/build.gradle.kts",
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                frmtr {
                    java {
                        include("**/ModuleIncluded.java", "**/RootExcluded.java")
                        exclude("**/ModuleExcluded.java")
                    }
                }
                """
        );
        write("service/src/main/java/demo/RootIncluded.java", "package demo; class RootIncluded{int value;}");
        write("service/src/main/java/demo/ModuleIncluded.java", "package demo; class ModuleIncluded{int value;}");
        write("service/src/main/java/demo/RootExcluded.java", "package demo; class RootExcluded{int value;}");
        write("service/src/main/java/demo/ModuleExcluded.java", "package demo; class ModuleExcluded{int value;}");
        write("service/src/main/java/demo/Skipped.java", "package demo; class Skipped{int value;}");

        BuildResult result = gradle(":service:frmtrFormat").build();

        assertThat(result.task(":service:frmtrJavaFormat").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(read("service/src/main/java/demo/RootIncluded.java"))
                .isEqualTo("package demo; class RootIncluded{int value;}");
        assertThat(read("service/src/main/java/demo/ModuleIncluded.java")).isEqualTo(
            """
                package demo;

                class ModuleIncluded {

                    int value;
                }
                """
        );
        assertThat(read("service/src/main/java/demo/RootExcluded.java")).isEqualTo(
            """
                package demo;

                class RootExcluded {

                    int value;
                }
                """
        );
        assertThat(read("service/src/main/java/demo/ModuleExcluded.java"))
                .isEqualTo("package demo; class ModuleExcluded{int value;}");
        assertThat(read("service/src/main/java/demo/Skipped.java")).isEqualTo("package demo; class Skipped{int value;}");
    }

    @Test
    void explicitlyAppliedSubprojectCanDisableInheritedRootConventions() {
        writeSettings("api");
        writeBuildFile(
            """
                plugins {
                    id("dev.lanwen.frmtr")
                }
                """
        );
        write(
            "api/build.gradle.kts",
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                frmtr {
                    enabled = false
                }
                """
        );
        write("api/src/main/java/demo/Api.java", "package demo; class Api{int value;}");

        BuildResult result = gradle(":api:frmtrCheck").build();

        assertThat(result.task(":api:frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.SKIPPED);
    }

    @Test
    void javaFiltersUseSourceRootRelativeGradlePatterns() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                frmtr {
                    java {
                        include("**/Included.java", "**/AlsoIncluded.java")
                        exclude("**/Excluded.java", "**/AlsoExcluded.java")
                    }
                }
                """
        );
        write("src/main/java/demo/Included.java", "package demo; class Included{int value;}");
        write("src/main/java/demo/AlsoIncluded.java", "package demo; class AlsoIncluded{int value;}");
        write("src/main/java/demo/Excluded.java", "package demo; class Excluded{int value;}");
        write("src/main/java/demo/AlsoExcluded.java", "package demo; class AlsoExcluded{int value;}");
        write("src/main/java/demo/Skipped.java", "package demo; class Skipped{int value;}");

        BuildResult result = gradle("frmtrFormat").build();

        assertThat(result.task(":frmtrJavaFormat").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(read("src/main/java/demo/Included.java")).isEqualTo(
            """
                package demo;

                class Included {

                    int value;
                }
                """
        );
        assertThat(read("src/main/java/demo/AlsoIncluded.java")).isEqualTo(
            """
                package demo;

                class AlsoIncluded {

                    int value;
                }
                """
        );
        assertThat(read("src/main/java/demo/Excluded.java")).isEqualTo("package demo; class Excluded{int value;}");
        assertThat(read("src/main/java/demo/AlsoExcluded.java"))
                .isEqualTo("package demo; class AlsoExcluded{int value;}");
        assertThat(read("src/main/java/demo/Skipped.java")).isEqualTo("package demo; class Skipped{int value;}");
    }

    @Test
    void honorsJavaSourceSetExcludes() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                sourceSets {
                    main {
                        java {
                            exclude("**/ExcludedBySourceSet.java")
                        }
                    }
                }
                """
        );
        write("src/main/java/demo/IncludedBySourceSet.java", "package demo; class IncludedBySourceSet{int value;}");
        write("src/main/java/demo/ExcludedBySourceSet.java", "package demo; class ExcludedBySourceSet{int value;}");

        BuildResult result = gradle("frmtrFormat").build();

        assertThat(result.task(":frmtrJavaFormat").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(read("src/main/java/demo/IncludedBySourceSet.java")).isEqualTo(
            """
                package demo;

                class IncludedBySourceSet {

                    int value;
                }
                """
        );
        assertThat(read("src/main/java/demo/ExcludedBySourceSet.java")).isEqualTo(
            "package demo; class ExcludedBySourceSet{int value;}"
        );
    }

    @Test
    void excludesBuildDirectorySourcesByDefault() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                sourceSets {
                    main {
                        java.srcDir(layout.buildDirectory.dir("generated/sources/demo"))
                    }
                }
                """
        );
        write("build/generated/sources/demo/demo/Generated.java", "package demo; class Generated{int value;}");

        BuildResult result = gradle("frmtrCheck").build();

        assertThat(result.getOutput()).doesNotContain("Generated.java");
        assertThat(result.task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.NO_SOURCE);
    }

    @Test
    void canDisableCheckDiffPrinting() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                frmtr {
                    check {
                        print {
                            diffs = false
                        }
                    }
                }
                """
        );
        write("src/main/java/demo/Main.java", "package demo; class Main{int value;}");

        BuildResult result = gradle("frmtrCheck").buildAndFail();

        assertThat(result.getOutput())
                .contains("✗ src/main/java/demo/Main.java")
                .doesNotContain("diff --git");
    }

    @Test
    void infersJavaLanguageLevelFromSourceCompatibility() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                java {
                    sourceCompatibility = JavaVersion.VERSION_1_8
                }
                """
        );
        write("src/main/java/demo/TextBlockDemo.java", textBlockSource());

        BuildResult result = gradle("frmtrCheck").buildAndFail();

        assertThat(result.getOutput())
                .contains("┌─ Unable to parse Java source:")
                .contains("\"\"\"")
                .contains("│ 2  class TextBlockDemo {")
                .contains("│    │")
                .contains("^")
                .contains("Text Block Literals are not supported");
    }

    @Test
    void explicitLatestAvailableLanguageLevelOverridesSourceCompatibility() {
        writeSettings();
        writeBuildFile(
            """
                import dev.lanwen.frmtr.gradle.FrmtrJavaLanguageLevel

                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                java {
                    sourceCompatibility = JavaVersion.VERSION_1_8
                }

                frmtr {
                    java {
                        languageLevel = FrmtrJavaLanguageLevel.LATEST_AVAILABLE
                    }
                }
                """
        );
        write("src/main/java/demo/SwitchDemo.java", switchExpressionYieldSource());

        BuildResult result = gradle("frmtrFormat").build();

        assertThat(result.task(":frmtrJavaFormat").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(read("src/main/java/demo/SwitchDemo.java")).contains("yield new Created(cmd.id());");
    }

    @Test
    void checksAndFormatsMultilineSwitchRulesWhenEnabled() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }

                repositories { mavenCentral() }

                frmtr {
                    java {
                        lineWidth.set(70)
                        rewrites { braceMultilineSwitchRules() }
                    }
                }
                """
        );
        String path = "src/main/java/demo/OrderStatus.java";
        String original = """
            package demo;
            class OrderStatus {
                String description(int priority) {
                    return switch (priority) {
                        case 0 -> "pending";
                        /* order details */
                        default -> describe("awaiting confirmation", "customer notification", "warehouse pickup");
                    };
                }
                void notifyCustomer(int priority) {
                    switch (priority) {
                        default -> describe("awaiting confirmation", "customer notification", "warehouse pickup");
                    }
                }
                int statusCode(DeliveryStage stage) {
                    return switch (stage) {
                        case AWAITING_CUSTOMER_CONFIRMATION, PREPARING_FOR_WAREHOUSE_PICKUP -> 0;
                        default -> throw new IllegalStateException(describe("unexpected delivery", "dispatch failure", "warehouse pickup"));
                    };
                }
                enum DeliveryStage {
                    AWAITING_CUSTOMER_CONFIRMATION,
                    PREPARING_FOR_WAREHOUSE_PICKUP,
                    READY_FOR_DISPATCH
                }
                String describe(String a, String b, String c) { return a + b + c; }
            }
            """;
        write(path, original);

        BuildResult check = gradle("frmtrCheck").buildAndFail();
        assertThat(check.getOutput()).contains("default -> {", "yield describe(");
        assertThat(read(path)).isEqualTo(original);

        BuildResult format = gradle("frmtrFormat").build();
        assertThat(format.task(":frmtrJavaFormat").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        String formatted = read(path);
        assertThat(formatted)
                .contains("case 0 -> \"pending\";", "yield describe(")
                .contains("PREPARING_FOR_WAREHOUSE_PICKUP -> {", "yield 0;", "throw new IllegalStateException(")
                .containsOnlyOnce("yield describe(")
                .containsOnlyOnce("/* order details */")
                .doesNotContain("yield throw");
        assertThat(gradle("frmtrCheck").build().task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        gradle("frmtrFormat").build();
        assertThat(read(path)).isEqualTo(formatted);
    }

    @Test
    void appliesBothRewritesAndPreservesFormatterDisabledSource() {
        writeSettings();
        writeBuildFile(
            """
                plugins {
                    java
                    id("dev.lanwen.frmtr")
                }
                repositories { mavenCentral() }
                tasks.test { failOnNoDiscoveredTests.set(false) }
                frmtr {
                    java {
                        lineWidth.set(70)
                        rewrites {
                            braceMultilineSwitchRules()
                            braceMultilineLambdas()
                        }
                    }
                }
                """
        );
        String path = "src/main/java/demo/OrderStatus.java";
        write(
            path,
            """
                package demo;

                import java.util.function.Supplier;

                class OrderStatus {
                    Supplier<String> description(int priority) {
                        return switch (priority) {
                            case 0 -> () -> "pending";
                            default -> () -> describe("awaiting confirmation", "customer notification", "warehouse pickup");
                        };
                    }

                    // @formatter:off
                    Supplier<String> raw() {
                        return () -> describe(
                            "ready for dispatch", "customer notification",
                            "store pickup");
                    }
                    // @formatter:on

                    String describe(String first, String second, String third) { return first + second + third; }
                }
                """
        );

        write(
            "src/test/java/demo/OrderStatusTest.java",
            """
                package demo;

                class OrderStatusTest {
                    int statusCode(OrderStatus status) {
                        return status.description(0).get().length();
                    }
                }
                """
        );

        BuildResult formatted = gradle("frmtrFormat").build();
        assertThat(formatted.task(":compileJava")).isNull();
        assertThat(formatted.task(":compileTestJava")).isNull();

        assertThat(read(path)).contains(
            "case 0 -> () -> \"pending\";",
            "default -> {",
            "yield () -> {",
            "return describe(",
            """
                return () -> describe(
                            "ready for dispatch", "customer notification",
                            "store pickup");"""
        );
        assertThat(gradle("check").build().task(":frmtrJavaCheck").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
    }

    private GradleRunner gradle(String... arguments) {
        return GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments(arguments);
    }

    private static void assertProgressLifecycle(BuildResult result, String action, Path activePath) {
        assertThat(result.getOutput()).contains(
            "frmtr %s progress started: processed=0/1, changed=0, failed=0, workers=1".formatted(action),
            "frmtr %s progress running: processed=0/1, changed=0, failed=0, workers=1, active=[%s]".formatted(
                action,
                activePath
            ),
            "frmtr %s progress finished: processed=1/1, changed=1, failed=0, workers=1".formatted(action)
        );
    }

    private void writeSettings() {
        writeSettings(new String[0]);
    }

    private void writeSettingsWithLocalBuildCache() {
        write(
            "settings.gradle.kts",
            """
                rootProject.name = "fixture"

                buildCache {
                    local {
                        directory = file("local-build-cache")
                    }
                }
                """
        );
    }

    private void writeSettings(String... projects) {
        StringBuilder settings = new StringBuilder("rootProject.name = \"fixture\"\n");
        for (String project : projects) {
            settings.append("include(\"").append(project).append("\")\n");
        }
        write("settings.gradle.kts", settings.toString());
    }

    private void writeBuildFile(String content) {
        write("build.gradle.kts", content);
    }

    private String read(String path) {
        try {
            return Files.readString(projectDir.resolve(path), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private void write(String path, String content) {
        try {
            Path file = projectDir.resolve(path);
            Files.createDirectories(file.getParent());
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private void delete(String path) {
        try {
            Files.delete(projectDir.resolve(path));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static String formattedSource(String className) {
        return """
                package demo;

                class %s {}
                """.formatted(className);
    }

    private static String formattedSourceWithField(String className) {
        return """
                package demo;

                class %s {

                    int value;
                }
                """.formatted(className);
    }

    private static String switchExpressionYieldSource() {
        return """
                package demo;
                class SwitchDemo {
                    Object map(Command command) {
                        return switch (command) {
                            case CreateCommand cmd -> {
                                yield new Created(cmd.id());
                            }
                            case DeleteCommand cmd -> new Deleted(cmd.id());
                        };
                    }
                }""";
    }

    private static String textBlockSource() {
        return """
                package demo;
                class TextBlockDemo {
                    String value = \"""
                            text
                            \""";
                }""";
    }
}
