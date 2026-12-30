package dev.openfeature.contrib.tools.tck;

import dev.openfeature.contrib.tools.tck.internal.TckSuiteListener;
import io.cucumber.messages.types.Envelope;
import io.cucumber.plugin.ConcurrentEventListener;
import io.cucumber.plugin.event.EventPublisher;
import io.cucumber.plugin.event.PickleStepTestStep;
import io.cucumber.plugin.event.Result;
import io.cucumber.plugin.event.Status;
import io.cucumber.plugin.event.TestCase;
import io.cucumber.plugin.event.TestCaseFinished;
import io.cucumber.plugin.event.TestRunFinished;
import io.cucumber.plugin.event.TestRunStarted;
import io.cucumber.plugin.event.TestStepFinished;
import java.io.PrintStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides when a run passes, as Appendix F says, from what the runner did; then prints the result and
 * fails the run.
 *
 * <p>The suite registers this as a Cucumber plugin. It is public because Cucumber creates it by name;
 * nothing in it is for adopters to call.
 *
 * <p>The verdict is reached when the run has finished, after every hook, so that a failing hook is
 * part of it. A conformance report, if one is asked for, is written from that verdict.
 */
public final class TckVerdict implements ConcurrentEventListener {

    private static final String GLUE_PREFIX = ProviderTck.GLUE + ".";

    /** What earlier attempts of a suite in this JVM left behind: a rerun does not undo a failure. */
    private static final Map<String, RunVerdict> EARLIER = new ConcurrentHashMap<>();

    private static volatile TckVerdict current;

    private final RunRecord record = new RunRecord();

    private final ConformanceReport report = ConformanceReport.requested();

    private RunVerdict result;

    /** Created by Cucumber, once per run. */
    public TckVerdict() {
        // nothing to set up
    }

    @Override
    public void setEventPublisher(EventPublisher publisher) {
        publisher.registerHandlerFor(TestRunStarted.class, event -> {
            current = this;
            record.suite = TckSuiteListener.currentSuite().map(Class::getName).orElse(record.suite);
        });
        publisher.registerHandlerFor(TestStepFinished.class, this::stepFinished);
        publisher.registerHandlerFor(TestCaseFinished.class, this::caseFinished);
        publisher.registerHandlerFor(TestRunFinished.class, this::runFinished);
        if (report != null) {
            report.collect(publisher, () -> result.conformance == RunVerdict.Result.PASSED);
            // the runner sends this after the event above; registered after the collector, so the
            // results are complete when it arrives
            publisher.registerHandlerFor(Envelope.class, envelope -> {
                if (envelope.getTestRunFinished().isPresent()) {
                    report.write(record, result);
                    failUnlessPassed();
                }
            });
        }
    }

    /**
     * Records what the suite claims, and refuses a setup whose run could not have a result.
     *
     * @param harness the suite's harness
     * @throws IllegalStateException if the run cannot be judged
     */
    public static void begin(ProviderTckHarness harness) {
        TckVerdict verdict = current;
        if (verdict == null) {
            throw new IllegalStateException("The TCK's verdict plugin is not registered, so this run could not have a "
                    + "result. Extend ProviderTckTest or ContainerizedProviderTckTest and leave cucumber.plugin as "
                    + "it is.");
        }
        RunRecord record = verdict.record;
        record.suite = harness.getClass().getName();
        record.configuration = harness.configuration();
        // before anything that can refuse the run
        if (verdict.report != null) {
            verdict.report.remove(record.configuration);
        }
        Capability.requireDeclarable(harness.capabilities());
        AdopterTags.requireValid(harness.getClass());
        record.claim(harness.capabilities());
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        ScenarioCatalogue.requireIntact(loader);
        List<ScenarioCatalogue.Entry> canonical = ScenarioCatalogue.canonical();
        DeclarationChecks.requireTestable(record.claimed, canonical);
        List<KnownDeviation> deviations = harness.knownDeviations();
        DeclarationChecks.requireExplainable(deviations, record.claimed, canonical);
        record.deviations = deviations;
        record.canonical.addAll(canonical);
        record.selectsExtensions = !AdopterTags.included(harness.getClass()).isEmpty()
                || !AdopterTags.excluded(harness.getClass()).isEmpty();
        record.extensions = ScenarioCatalogue.extensions(loader);
        // a reservation that has expired makes the whole run untrustworthy, whoever's scenario it is
        record.extensions.scenarios.forEach(
                scenario -> Capability.requireValidVocabulary(URI.create(scenario.uri), scenario.tags));
    }

    /**
     * Records that the run was refused before it began, so it has no result.
     *
     * @param reason why
     */
    public static void refused(Throwable reason) {
        TckVerdict verdict = current;
        if (verdict != null) {
            verdict.record.refused(describe(reason));
        }
    }

    /**
     * Records the kind of backend the run drives.
     *
     * @param control the started backend's control
     */
    public static void backendStarted(BackendControl control) {
        TckVerdict verdict = current;
        if (verdict != null) {
            verdict.record.backendType = control.backendType();
            verdict.record.backendDescription = control.description();
        }
    }

    /**
     * Records what the provider under test calls itself.
     *
     * @param name the provider's metadata name
     */
    public static void providerRegistered(String name) {
        TckVerdict verdict = current;
        if (verdict != null && name != null && !name.trim().isEmpty()) {
            verdict.record.provider = name;
        }
    }

    /**
     * Records that a backend did not start.
     *
     * @param reason why
     */
    public static void backendFailed(Throwable reason) {
        TckVerdict verdict = current;
        if (verdict != null) {
            verdict.record.backendFailure = describe(reason);
        }
    }

    /** For tests that run the same fixture suite more than once. */
    static void forgetEarlierAttempts() {
        EARLIER.clear();
    }

    /** The verdict of the last attempt of a suite, for the TCK's own tests. */
    static RunVerdict lastVerdictOf(Class<?> suite) {
        return EARLIER.get(suite.getName());
    }

    private void stepFinished(TestStepFinished event) {
        RunRecord.Observed observed = record.observed(event.getTestCase());
        Result result = event.getResult();
        if (result.getError() instanceof CapabilityGateSkip) {
            observed.gate = result.getError().getMessage();
        } else if (result.getStatus() == Status.SKIPPED && result.getError() != null) {
            observed.skip = result.getError().getMessage();
        } else if (failed(result.getStatus())) {
            observed.fail(describe(result));
        }
        if (event.getTestStep() instanceof PickleStepTestStep && record.isCanonical(event.getTestCase())) {
            String location = event.getTestStep().getCodeLocation();
            if (location != null && !location.startsWith(GLUE_PREFIX)) {
                observed.foreignStep = true;
                observed.fail("step '"
                        + ((PickleStepTestStep) event.getTestStep()).getStep().getText() + "' ran " + location
                        + " instead of the TCK's own definition");
            }
        }
    }

    private void caseFinished(TestCaseFinished event) {
        RunRecord.Observed observed = record.observed(event.getTestCase());
        Status status = event.getResult().getStatus();
        observed.status = status;
        if (failed(status)) {
            observed.fail(describe(event.getResult()));
        }
    }

    private void runFinished(TestRunFinished event) {
        current = null;
        // the run's own error: set by what happens around the scenarios, never by a scenario failing
        for (Throwable error : errorsOf(event.getResult().getError())) {
            if (isCucumbers(error)) {
                // Cucumber's own complaint about the glue, such as a step defined twice
                record.refused("a step definition could not be loaded: " + describe(error));
            } else {
                boolean adopters = Arrays.stream(error.getStackTrace())
                        .anyMatch(frame -> frame.getClassName().startsWith(ProviderTck.EXTENSION_GLUE + "."));
                record.runFailed(adopters, describe(error));
            }
        }
        result = RunVerdict.judge(record, EARLIER.get(record.suite));
        EARLIER.put(record.suite, result);
        print(result);
        // with a report, the run fails once that is written
        if (report == null) {
            failUnlessPassed();
        }
    }

    private void failUnlessPassed() {
        if (!result.passed()) {
            throw new AssertionError(result.failureMessage());
        }
    }

    // a run collects its failures into one: the first with the others suppressed, or Cucumber's
    // composite, which says nothing by itself
    private static List<Throwable> errorsOf(Throwable error) {
        List<Throwable> errors = new ArrayList<>();
        if (error == null) {
            return errors;
        }
        if (!error.getClass().getSimpleName().equals("CompositeCucumberException")) {
            errors.add(error);
        }
        Arrays.stream(error.getSuppressed()).forEach(each -> errors.addAll(errorsOf(each)));
        return errors;
    }

    private static boolean isCucumbers(Throwable error) {
        return error.getClass().getName().startsWith("io.cucumber.");
    }

    // stdout and not a logger: the result is shown whether or not the adopter has a logging backend
    @SuppressWarnings("PMD.SystemPrintln")
    private static void print(RunVerdict verdict) {
        PrintStream out = System.out;
        verdict.report().forEach(out::println);
        out.flush();
    }

    private static boolean failed(Status status) {
        return status != Status.PASSED && status != Status.SKIPPED && status != Status.UNUSED;
    }

    private static String describe(Result result) {
        Throwable error = result.getError();
        return error == null ? result.getStatus().name().toLowerCase(Locale.ROOT) : describe(error);
    }

    private static String describe(Throwable error) {
        String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        int end = message.indexOf('\n');
        return end < 0 ? message : message.substring(0, end).trim();
    }

    static String key(TestCase testCase) {
        return ScenarioCatalogue.Entry.key(
                testCase.getUri(), testCase.getLocation().getLine());
    }
}
