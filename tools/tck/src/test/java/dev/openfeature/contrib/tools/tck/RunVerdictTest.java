package dev.openfeature.contrib.tools.tck;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openfeature.sdk.EvaluationContext;
import dev.openfeature.sdk.EventProvider;
import dev.openfeature.sdk.Metadata;
import dev.openfeature.sdk.ProviderEvaluation;
import dev.openfeature.sdk.Value;
import dev.openfeature.sdk.providers.memory.Flag;
import io.cucumber.junit.platform.engine.Constants;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

/** When a run passes, shown by running whole suites and reading both the verdict and the outcome. */
class RunVerdictTest {

    private static final String RESOLVE_VALUES = "Resolve values";

    private static final String[] PARALLEL = {
        Constants.PARALLEL_EXECUTION_ENABLED_PROPERTY_NAME, "true",
        Constants.PARALLEL_CONFIG_STRATEGY_PROPERTY_NAME, "fixed",
        Constants.PARALLEL_CONFIG_FIXED_PARALLELISM_PROPERTY_NAME, "4",
        Constants.PARALLEL_CONFIG_FIXED_MAX_POOL_SIZE_PROPERTY_NAME, "4"
    };

    @BeforeEach
    @AfterEach
    void reset() {
        Scripted.reset();
        TckVerdict.forgetEarlierAttempts();
    }

    @Test
    @DisplayName("with nothing claimed, the basics run and everything else is reported as not claimed")
    void nothingIsClaimedByDefault() {
        RunVerdict verdict = run();

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.PASSED);
        assertThat(verdict.ownTests).isEqualTo(RunVerdict.Result.PASSED);
        assertThat(verdict.report())
                .contains("    nothing")
                .anyMatch(line -> line.matches("  Basics: \\d+ passed, 0 failed, 0 not run"))
                .anyMatch(line -> line.matches("    @object: \\d+ scenarios not run; MUST behind it: .*2\\.2\\.2\\.1"))
                .anyMatch(line -> line.contains("@lifecycle: ") && line.contains("2.8.2"))
                .anyMatch(line -> line.matches("    @events: \\d+ scenarios not run"))
                .anyMatch(line -> line.contains("@large-integers: 1 scenario not run; Client.getIntegerDetails"))
                .anyMatch(
                        line -> line.equals("  Backend control: in-process (in-process control of InMemoryProvider)"));
    }

    @Test
    @DisplayName("a failing basic scenario fails conformance, whatever is claimed")
    void aFailingBasicFails() {
        breakBooleanFlag();

        for (EnumSet<Capability> claims : List.of(EnumSet.noneOf(Capability.class), EnumSet.of(Capability.OBJECT))) {
            TckVerdict.forgetEarlierAttempts();
            Scripted.capabilities = claims;
            RunVerdict verdict = run();

            assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.FAILED);
            assertThat(verdict.conformanceFailures).anyMatch(line -> line.contains(RESOLVE_VALUES));
            assertThat(verdict.ownTests).isEqualTo(RunVerdict.Result.PASSED);
        }
    }

    @Test
    @DisplayName("a claimed capability that fails fails the run; unclaimed, it is not claimed")
    void aClaimIsWhatIsTested() {
        Scripted.capabilities = EnumSet.of(Capability.TARGETING);
        RunVerdict claimed = run();
        assertThat(claimed.conformance).isEqualTo(RunVerdict.Result.FAILED);
        assertThat(claimed.report())
                .anyMatch(line -> line.matches("    @targeting: \\d+ passed, [1-9]\\d* failed, .*"));

        TckVerdict.forgetEarlierAttempts();
        Scripted.capabilities = EnumSet.noneOf(Capability.class);
        RunVerdict unclaimed = run();
        assertThat(unclaimed.conformance).isEqualTo(RunVerdict.Result.PASSED);
        assertThat(unclaimed.report()).anyMatch(line -> line.matches("    @targeting: \\d+ scenarios not run"));
    }

    @Test
    @DisplayName("a basic scenario a name filter removed did not run")
    void aFilteredScenarioDidNotRun() {
        RunVerdict verdict = run(Constants.FILTER_NAME_PROPERTY_NAME, "^(?!" + Pattern.quote(RESOLVE_VALUES) + "$).*$");

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.FAILED);
        assertThat(verdict.conformanceFailures)
                .anyMatch(line -> line.contains(RESOLVE_VALUES) && line.contains("did not run"));
    }

    @Test
    @DisplayName("a basic scenario the adopter's hook skipped did not run")
    void onlyTheGateMaySkip() {
        Scripted.aborted.add(RESOLVE_VALUES);

        RunVerdict verdict = run();

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.FAILED);
        assertThat(verdict.conformanceFailures)
                .anyMatch(line ->
                        line.contains("other than the capability gate") && line.contains("an adopter's hook gave up"));
    }

    @Test
    @DisplayName("a hook that fails on a scenario the gate skipped is still a failure")
    void aSkipDoesNotHideAHookFailure() {
        Scripted.failingHook.add("A provider that successfully initializes becomes ready");

        RunVerdict verdict = run();

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.FAILED);
        assertThat(verdict.conformanceFailures).anyMatch(line -> line.contains("an adopter's hook failed"));
    }

    @Test
    @DisplayName("a failing suite hook of the adopter's fails the own tests and is printed as failed")
    void aSuiteHookFailureIsNotPrintedAsPassed() {
        Scripted.failingAfterAll = true;

        RunVerdict verdict = run();

        assertThat(verdict.passed()).isFalse();
        assertThat(verdict.ownFailures).anyMatch(line -> line.contains("an adopter's suite hook failed"));
        assertThat(verdict.report()).contains("  Own tests:   FAILED (1 passed, 0 failed)");
    }

    @Test
    @DisplayName("a suite hook's failure is reported beside a scenario's, and each of two hooks is")
    void everyFailureOfTheRunIsReported() {
        breakBooleanFlag();
        Scripted.failingAfterAll = true;
        Scripted.failingSecondAfterAll = true;

        RunVerdict verdict = run();

        assertThat(verdict.conformanceFailures).anyMatch(line -> line.contains(RESOLVE_VALUES));
        assertThat(verdict.ownFailures)
                .anyMatch(line -> line.endsWith("an adopter's suite hook failed"))
                .anyMatch(line -> line.endsWith("another suite hook failed"));
    }

    @Test
    @DisplayName("a backend that never starts gives no result and says why, for an Error too")
    void aBackendThatNeverStarts() {
        for (Runnable failure : List.<Runnable>of(
                () -> {
                    throw new IllegalStateException("port already taken");
                },
                () -> {
                    throw new NoClassDefFoundError("port already taken");
                })) {
            TckVerdict.forgetEarlierAttempts();
            Scripted.startSuite = failure;

            RunVerdict verdict = run();

            assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.NO_RESULT);
            assertThat(verdict.noResult)
                    .anyMatch(line -> line.startsWith("the backend did not start: port already taken"))
                    .noneMatch(line -> line.contains("filter"));
        }
    }

    @Test
    @DisplayName("a step defined twice gives no result under parallel execution too")
    void aDuplicateStepInParallelIsNoResult() throws Exception {
        RunVerdict verdict = runWithoutExtensionFiles(BrokenStepSuiteFixture.class, PARALLEL);

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.NO_RESULT);
        assertThat(verdict.noResult).anyMatch(line -> line.contains("Duplicate step definitions"));
    }

    @Test
    @DisplayName("the verdict is the same when the scenarios run in parallel")
    void theVerdictUnderParallelExecution() {
        RunVerdict serial = run();
        TckVerdict.forgetEarlierAttempts();
        RunVerdict parallel = run(PARALLEL);

        assertThat(parallel.passed()).isTrue();
        assertThat(parallel.report())
                .filteredOn(line -> !line.contains("Backend control"))
                .containsExactlyElementsOf(serial.report().stream()
                        .filter(line -> !line.contains("Backend control"))
                        .collect(Collectors.toList()));

        TckVerdict.forgetEarlierAttempts();
        breakBooleanFlag();
        assertThat(run(PARALLEL).conformanceFailures).anyMatch(line -> line.contains(RESOLVE_VALUES));
    }

    @Test
    @DisplayName("a filter that leaves nothing to run gives no result")
    void nothingRunIsNoResult() {
        RunVerdict verdict = run(Constants.FILTER_TAGS_PROPERTY_NAME, "@nothing-carries-this");

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.NO_RESULT);
        assertThat(verdict.ownTests).isEqualTo(RunVerdict.Result.NO_RESULT);
        assertThat(verdict.conformanceFailures).isEmpty();
        assertThat(verdict.ownFailures).isEmpty();
    }

    @Test
    @DisplayName("a passing rerun does not undo a failing attempt")
    void aRetryDoesNotHideAFailure() {
        breakBooleanFlag();
        assertThat(run().passed()).isFalse();

        Scripted.reset();
        RunVerdict rerun = run();

        assertThat(rerun.conformance).isEqualTo(RunVerdict.Result.FAILED);
        assertThat(rerun.conformanceFailures).anyMatch(line -> line.contains("earlier attempt"));
    }

    @Test
    @DisplayName("two suites with one configuration name do not fill each other's gaps")
    void suitesAreToldApartByClass() {
        breakBooleanFlag();
        assertThat(run().passed()).isFalse();

        Scripted.reset();
        LauncherFactory.create()
                .execute(LauncherDiscoveryRequestBuilder.request()
                        .selectors(DiscoverySelectors.selectClass(SameNameSuiteFixture.class))
                        .build());

        assertThat(TckVerdict.lastVerdictOf(SameNameSuiteFixture.class).passed())
                .isTrue();
        assertThat(TckVerdict.lastVerdictOf(ScriptedSuiteFixture.class).passed())
                .isFalse();
    }

    @Test
    @DisplayName("own scenarios that were all deselected tested nothing")
    void ownTestsThatRanNothingFail() {
        LauncherFactory.create()
                .execute(LauncherDiscoveryRequestBuilder.request()
                        .selectors(DiscoverySelectors.selectClass(NothingSelectedSuiteFixture.class))
                        .build());
        RunVerdict verdict = TckVerdict.lastVerdictOf(NothingSelectedSuiteFixture.class);

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.PASSED);
        assertThat(verdict.ownTests).isEqualTo(RunVerdict.Result.FAILED);
        assertThat(verdict.ownFailures).anyMatch(line -> line.matches("none of the .* under extensions/ ran"));
    }

    @Test
    @DisplayName("own scenarios of which the gate skipped one are not a failure, though none ran")
    void oneGatedOwnScenarioIsEnough(@TempDir Path directory) throws Exception {
        feature(
                directory,
                "gated.feature",
                "@no-scenario-carries-this @object\n"
                        + "Feature: gated\n"
                        + "  Scenario: an own scenario behind a capability that is not claimed\n"
                        + "    Given a stable provider\n");

        RunVerdict verdict = runWith(directory, NothingSelectedSuiteFixture.class);

        assertThat(verdict.ownTests).isEqualTo(RunVerdict.Result.PASSED);
        assertThat(verdict.report())
                .anyMatch(line -> line.contains("an own scenario behind a capability") && line.contains("not claimed"));
    }

    @Test
    @DisplayName("an own scenario a filter removed is listed")
    void aFilteredOwnScenarioIsListed() {
        RunVerdict verdict =
                run(Constants.FILTER_NAME_PROPERTY_NAME, "^(?!A step class in the adopter's own glue package).*$");

        assertThat(verdict.report())
                .anyMatch(line -> line.contains("extension-selftest.feature")
                        && line.endsWith("removed by a filter or selection"));
    }

    @Test
    @DisplayName("a reserved tag on an own scenario gives no result, selected or not")
    void aReservedTagOfTheAdoptersIsNoResult(@TempDir Path directory) throws Exception {
        feature(directory, "cache.feature", "Feature: cache\n  @caching\n  Scenario: s\n    Given a stable provider\n");

        for (String[] configuration :
                List.of(new String[0], new String[] {Constants.FILTER_TAGS_PROPERTY_NAME, "not @caching"})) {
            TckVerdict.forgetEarlierAttempts();
            RunVerdict verdict = runWith(directory, ScriptedSuiteFixture.class, configuration);

            assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.NO_RESULT);
            assertThat(verdict.noResult).anyMatch(line -> line.contains("@caching"));
        }
    }

    @Test
    @DisplayName("a failing own scenario and an undefined own step fail the own tests only")
    void ownFailuresStayOwn(@TempDir Path directory) throws Exception {
        feature(
                directory,
                "own.feature",
                "Feature: own\n"
                        + "  Scenario: an own scenario that fails\n"
                        + "    Given a stable provider\n"
                        + "    And a Boolean-flag with key \"boolean-flag\" and a default value \"false\"\n"
                        + "    When the flag was evaluated with details\n"
                        + "    Then the resolved details value should be \"false\"\n"
                        + "  Scenario: an own scenario with an undefined step\n"
                        + "    Given a step nobody wrote\n");

        RunVerdict verdict = runWith(directory);

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.PASSED);
        assertThat(verdict.ownTests).isEqualTo(RunVerdict.Result.FAILED);
        assertThat(verdict.ownFailures)
                .hasSize(2)
                .anyMatch(line -> line.contains("an own scenario that fails"))
                .anyMatch(line -> line.contains("an own scenario with an undefined step"));
    }

    @Test
    @DisplayName("an extension file that does not parse fails the own tests, and the canonical set runs")
    void aBrokenFeatureFileIsAnOwnFailure(@TempDir Path directory) throws Exception {
        feature(directory, "broken.feature", "Feature: broken\n  Scenario: s\n    Given a step\n  nonsense \"\"\"\n");

        RunVerdict verdict = runWith(directory);

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.PASSED);
        assertThat(verdict.ownTests).isEqualTo(RunVerdict.Result.FAILED);
        assertThat(verdict.ownFailures)
                .singleElement()
                .asString()
                .contains("extensions/broken.feature does not load")
                .contains("Failed to parse");
    }

    @Test
    @DisplayName("a feature file of the adopter's without a scenario fails the own tests")
    void aFeatureWithoutScenariosIsNotAPass(@TempDir Path directory) throws Exception {
        feature(directory, "empty.feature", "Feature: nothing yet\n");

        RunVerdict verdict = runWith(directory);

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.PASSED);
        assertThat(verdict.ownFailures).containsExactly("extensions/empty.feature has no scenario");
    }

    @Test
    @DisplayName("a file under gherkin/ that is not the TCK's gives no result")
    void theCanonicalDirectoryCannotBeAddedTo(@TempDir Path directory) throws Exception {
        Files.createDirectories(directory.resolve("gherkin"));
        Files.write(
                directory.resolve("gherkin/mine.feature"),
                "Feature: mine\n  Scenario: easy\n    Given a stable provider\n".getBytes(StandardCharsets.UTF_8));

        RunVerdict verdict = runWith(directory);

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.NO_RESULT);
        assertThat(verdict.noResult).anyMatch(line -> line.contains("adds to or replaces the canonical set"));
    }

    @Test
    @DisplayName("a registration that never becomes ready fails its own scenario and no other")
    void aLateInitialisationFailureDoesNotLeak() {
        AtomicInteger registrations = new AtomicInteger();
        Scripted.readyTimeout = Duration.ofMillis(300);
        Scripted.replacement = () -> registrations.getAndIncrement() == 0 ? new SlowToFail() : null;

        RunVerdict verdict = run();

        assertThat(verdict.conformanceFailures).hasSize(1).allMatch(line -> line.contains("did not become ready"));
    }

    @Test
    @DisplayName("no deadline of the suite stands in for the error an unreachable provider owes")
    void theSuiteProducesNoErrorEvent() {
        Scripted.capabilities = EnumSet.of(Capability.LIFECYCLE, Capability.UNAVAILABLE_INIT);
        CountDownLatch never = new CountDownLatch(1);
        Scripted.unavailable = () -> new Unanswering(never);
        Scripted.readyTimeout = Duration.ofMillis(300);

        try {
            RunVerdict verdict = run();

            assertThat(verdict.conformanceFailures)
                    .anyMatch(line -> line.contains("cannot reach its backend reports an error")
                            && line.contains("provider event error"));
        } finally {
            never.countDown();
        }
    }

    @Test
    @DisplayName("claiming only @events is refused before the run, naming what to add")
    void anUntestableClaimIsRefused() {
        Scripted.capabilities = EnumSet.of(Capability.EVENTS);

        RunVerdict verdict = run();

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.NO_RESULT);
        assertThat(verdict.noResult)
                .anyMatch(line ->
                        line.contains("@events") && line.contains("@configuration-change") && line.contains("@stale"));
    }

    @Test
    @DisplayName("every capability the assets never test on its own is refused on its own")
    void untestableClaimsAreDerivedFromTheAssets() {
        List<ScenarioCatalogue.Entry> canonical = ScenarioCatalogue.canonical();
        int refused = 0;
        for (Capability capability : Capability.declarable()) {
            boolean alone = canonical.stream()
                    .anyMatch(scenario -> scenario.capabilities().equals(EnumSet.of(capability)));
            if (alone) {
                assertThatCode(() -> DeclarationChecks.requireTestable(EnumSet.of(capability), canonical))
                        .as(capability.tag())
                        .doesNotThrowAnyException();
            } else {
                refused++;
                assertThatThrownBy(() -> DeclarationChecks.requireTestable(EnumSet.of(capability), canonical))
                        .as(capability.tag())
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining(capability.tag())
                        .hasMessageContaining("add @");
            }
        }
        assertThat(refused).isPositive();
    }

    @Test
    @DisplayName("a deviation for a claimed capability, or for no basic scenario, is refused")
    void deviationsThatExplainNothingAreRefused() {
        Scripted.capabilities = EnumSet.of(Capability.OBJECT);
        for (KnownDeviation deviation : List.of(
                KnownDeviation.untracked(Capability.OBJECT, "claimed all the same"),
                KnownDeviation.untrackedBasic("No such scenario", "unknown"),
                KnownDeviation.untrackedBasic("Resolve a structured value", "gated, not basic"))) {
            TckVerdict.forgetEarlierAttempts();
            Scripted.deviations = List.of(deviation);

            assertThat(run().conformance).as(deviation.summary).isEqualTo(RunVerdict.Result.NO_RESULT);
        }
    }

    @Test
    @DisplayName("a deviation is shown and changes no result")
    void aDeviationNeverExcuses() {
        breakBooleanFlag();
        Scripted.deviations = List.of(
                KnownDeviation.untracked(Capability.OBJECT, "objects are wrong"),
                KnownDeviation.untrackedBasic(RESOLVE_VALUES, "booleans are wrong"));

        RunVerdict verdict = run();

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.FAILED);
        assertThat(verdict.report())
                .contains("    @object: objects are wrong", "    \"Resolve values\": booleans are wrong")
                .noneMatch(line -> line.contains("outdated"));
    }

    @Test
    @DisplayName("a deviation whose scenario passed is called outdated, and only then")
    void anOutdatedDeviationWarns() {
        Scripted.deviations = List.of(KnownDeviation.untrackedBasic(RESOLVE_VALUES, "fixed since"));

        RunVerdict verdict = run();
        assertThat(verdict.passed()).isTrue();
        assertThat(verdict.report()).anyMatch(line -> line.contains("is outdated, the scenario passed"));

        TckVerdict.forgetEarlierAttempts();
        Scripted.aborted.add(RESOLVE_VALUES);
        assertThat(run().report()).noneMatch(line -> line.contains("outdated"));
    }

    @Test
    @DisplayName("without feature files of the adopter's there is one result only")
    void noExtensionFilesNoSecondResult() throws Exception {
        Scripted.failingAfterAll = true;

        RunVerdict verdict = runWithoutExtensionFiles(ScriptedSuiteFixture.class);

        assertThat(verdict.ownTests).isEqualTo(RunVerdict.Result.NONE);
        assertThat(verdict.report()).contains("  Own tests:   none configured");
        assertThat(verdict.conformanceFailures).singleElement().asString().contains("an adopter's suite hook failed");
    }

    @Test
    @DisplayName("a suite that selects extension scenarios and finds no file fails the own tests")
    void configuredExtensionsThatAreMissingFail() throws Exception {
        RunVerdict verdict = runWithoutExtensionFiles(NothingSelectedSuiteFixture.class);

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.PASSED);
        assertThat(verdict.ownFailures).singleElement().asString().contains("no feature file is found");
    }

    @Test
    @DisplayName("a step definition Cucumber refuses, with no feature file, gives no result")
    void aBrokenStepDefinitionIsAConfigurationError() throws Exception {
        RunVerdict verdict = runWithoutExtensionFiles(BrokenStepSuiteFixture.class);

        assertThat(verdict.conformance).isEqualTo(RunVerdict.Result.NO_RESULT);
        assertThat(verdict.ownTests).isEqualTo(RunVerdict.Result.NONE);
        assertThat(verdict.noResult).anyMatch(line -> line.contains("Duplicate step definitions"));
    }

    /** Runs a suite as if only the TCK's own {@code extensions/} directory were on the classpath. */
    private static RunVerdict runWithoutExtensionFiles(Class<?> suite, String... configuration) throws Exception {
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        ClassLoader hiding = new ClassLoader(original) {
            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                List<URL> resources = Collections.list(super.getResources(name));
                if (name.startsWith(ProviderTck.EXTENSIONS)) {
                    resources.removeIf(url -> url.getPath().contains("test-classes"));
                }
                return Collections.enumeration(resources);
            }
        };
        try {
            Thread.currentThread().setContextClassLoader(hiding);
            LauncherDiscoveryRequestBuilder request =
                    LauncherDiscoveryRequestBuilder.request().selectors(DiscoverySelectors.selectClass(suite));
            for (int i = 0; i < configuration.length; i += 2) {
                request.configurationParameter(configuration[i], configuration[i + 1]);
            }
            LauncherFactory.create().execute(request.build());
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
        return TckVerdict.lastVerdictOf(suite);
    }

    @Test
    @DisplayName("no deviation is called outdated by a rerun of a failed attempt, or by a run with no result")
    void aPassThatDoesNotCountProvesNothing() {
        Scripted.deviations = List.of(KnownDeviation.untrackedBasic(RESOLVE_VALUES, "flaky"));
        breakBooleanFlag();
        assertThat(run().passed()).isFalse();

        Scripted.tweak = provider -> {};
        assertThat(run().report()).noneMatch(line -> line.contains("outdated"));

        TckVerdict.forgetEarlierAttempts();
        Scripted.failingAfterAll = false;
        Scripted.startSuite = () -> {
            throw new IllegalStateException("no backend");
        };
        assertThat(run().report()).noneMatch(line -> line.contains("outdated"));
    }

    private static void breakBooleanFlag() {
        Scripted.tweak = provider -> provider.updateFlag(
                "boolean-flag",
                Flag.<Boolean>builder()
                        .variant("on", true)
                        .variant("off", false)
                        .defaultVariant("off")
                        .build());
    }

    private static void feature(Path root, String name, String content) throws IOException {
        Files.createDirectories(root.resolve("extensions"));
        Files.write(root.resolve("extensions").resolve(name), content.getBytes(StandardCharsets.UTF_8));
    }

    /** Runs the fixture with another classpath root, as an adopter's test resources would be one. */
    private static RunVerdict runWith(Path root) throws IOException {
        return runWith(root, ScriptedSuiteFixture.class);
    }

    private static RunVerdict runWith(Path root, Class<?> suite, String... configuration) throws IOException {
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        try (URLClassLoader loader = new URLClassLoader(new URL[] {root.toUri().toURL()}, original)) {
            Thread.currentThread().setContextClassLoader(loader);
            if (suite == ScriptedSuiteFixture.class) {
                return run(configuration);
            }
            LauncherFactory.create()
                    .execute(LauncherDiscoveryRequestBuilder.request()
                            .selectors(DiscoverySelectors.selectClass(suite))
                            .build());
            return TckVerdict.lastVerdictOf(suite);
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
    }

    private static RunVerdict run(String... configuration) {
        LauncherDiscoveryRequestBuilder request = LauncherDiscoveryRequestBuilder.request()
                .selectors(DiscoverySelectors.selectClass(ScriptedSuiteFixture.class));
        for (int i = 0; i < configuration.length; i += 2) {
            request.configurationParameter(configuration[i], configuration[i + 1]);
        }
        Map<String, Throwable> failures = new LinkedHashMap<>();
        LauncherFactory.create().execute(request.build(), new TestExecutionListener() {
            @Override
            public void executionFinished(TestIdentifier identifier, TestExecutionResult result) {
                if (result.getStatus() == TestExecutionResult.Status.FAILED) {
                    failures.put(
                            identifier.getDisplayName(), result.getThrowable().orElse(null));
                }
            }
        });
        RunVerdict verdict = TckVerdict.lastVerdictOf(ScriptedSuiteFixture.class);
        assertThat(verdict).as("the run was judged").isNotNull();
        // what is printed and what the build sees are the same answer
        assertThat(failures.isEmpty())
                .as("failures the launcher saw: %s", failures.keySet())
                .isEqualTo(verdict.passed());
        return verdict;
    }

    /** A provider whose initialisation takes longer than the step waits, and then fails. */
    private static class SlowToFail extends EventProvider {

        @Override
        public Metadata getMetadata() {
            return () -> "slow-to-fail";
        }

        @Override
        public void initialize(EvaluationContext context) throws Exception {
            Thread.sleep(2_000);
            throw new IllegalStateException("late");
        }

        @Override
        public ProviderEvaluation<Boolean> getBooleanEvaluation(String key, Boolean fallback, EvaluationContext ctx) {
            return answer(fallback);
        }

        @Override
        public ProviderEvaluation<String> getStringEvaluation(String key, String fallback, EvaluationContext ctx) {
            return answer(fallback);
        }

        @Override
        public ProviderEvaluation<Integer> getIntegerEvaluation(String key, Integer fallback, EvaluationContext ctx) {
            return answer(fallback);
        }

        @Override
        public ProviderEvaluation<Double> getDoubleEvaluation(String key, Double fallback, EvaluationContext ctx) {
            return answer(fallback);
        }

        @Override
        public ProviderEvaluation<Value> getObjectEvaluation(String key, Value fallback, EvaluationContext ctx) {
            return answer(fallback);
        }

        private static <T> ProviderEvaluation<T> answer(T value) {
            return ProviderEvaluation.<T>builder().value(value).build();
        }
    }

    /** A provider that says nothing about its unreachable backend for as long as the test runs. */
    private static final class Unanswering extends SlowToFail {

        private final CountDownLatch release;

        private Unanswering(CountDownLatch release) {
            this.release = release;
        }

        @Override
        public void initialize(EvaluationContext context) throws Exception {
            release.await();
        }
    }
}
