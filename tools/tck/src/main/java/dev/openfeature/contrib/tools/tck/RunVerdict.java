package dev.openfeature.contrib.tools.tck;

import io.cucumber.plugin.event.Status;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The two results of a run, and everything that is printed with them. See "When a run passes" in
 * Appendix F.
 */
final class RunVerdict {

    /** How many failures the thrown error repeats; the printed report lists them all. */
    private static final int LISTED_IN_ERROR = 20;

    enum Result {
        PASSED,
        FAILED,
        NO_RESULT,
        NONE;

        String shown() {
            return this == NONE ? "none configured" : name().replace('_', ' ');
        }
    }

    final Result conformance;
    final Result ownTests;
    final List<String> conformanceFailures;
    final List<String> ownFailures;
    final List<String> noResult;
    /** Whether the results can stand for the run, so that a conformance report may be written. */
    final boolean reportable;
    /** The known deviations that are not outdated. */
    final List<KnownDeviation> deviations;

    private final List<String> report;

    private RunVerdict(
            Result conformance,
            Result ownTests,
            List<String> conformanceFailures,
            List<String> ownFailures,
            List<String> noResult,
            boolean reportable,
            List<KnownDeviation> deviations,
            List<String> report) {
        this.conformance = conformance;
        this.ownTests = ownTests;
        this.conformanceFailures = conformanceFailures;
        this.ownFailures = ownFailures;
        this.noResult = noResult;
        this.reportable = reportable;
        this.deviations = deviations;
        this.report = report;
    }

    boolean passed() {
        return conformance == Result.PASSED && (ownTests == Result.PASSED || ownTests == Result.NONE);
    }

    List<String> report() {
        return Collections.unmodifiableList(report);
    }

    String failureMessage() {
        List<String> all = new ArrayList<>(noResult);
        conformanceFailures.forEach(failure -> all.add("conformance: " + failure));
        ownFailures.forEach(failure -> all.add("own tests: " + failure));
        StringBuilder message = new StringBuilder("Provider TCK run did not pass. Conformance: ")
                .append(conformance.shown())
                .append(", own tests: ")
                .append(ownTests.shown());
        all.stream()
                .limit(LISTED_IN_ERROR)
                .forEach(line -> message.append("\n  ").append(line));
        if (all.size() > LISTED_IN_ERROR) {
            message.append("\n  ... and ").append(all.size() - LISTED_IN_ERROR).append(" more, listed in the report");
        }
        return message.toString();
    }

    static RunVerdict judge(RunRecord record, RunVerdict earlier) {
        List<String> noResult = noResult(record);
        List<String> conformance = new ArrayList<>();
        List<String> own = new ArrayList<>();
        final boolean complete = noResult.isEmpty() && judgeCanonical(record, conformance);
        final boolean hasOwnTests = record.hasOwnTests();
        final OwnTests ownTests = OwnTests.of(record, !noResult.isEmpty(), own);
        record.conformanceRunErrors.forEach(error -> conformance.add(outsideScenarios(error)));
        // without scenarios of the adopter's there is no second result for their code to fail
        record.ownRunErrors.forEach(error -> (hasOwnTests ? own : conformance).add(outsideScenarios(error)));
        if (earlier != null && earlier.conformance != Result.PASSED) {
            conformance.add("an earlier attempt in this JVM did not pass; a rerun does not change a result");
        }
        if (earlier != null && !earlier.ownFailures.isEmpty()) {
            own.add("an earlier attempt in this JVM had a failure; a rerun does not change a result");
        }

        Result ownResult;
        if (!own.isEmpty()) {
            ownResult = Result.FAILED;
        } else if (!hasOwnTests) {
            ownResult = Result.NONE;
        } else {
            ownResult = noResult.isEmpty() ? Result.PASSED : Result.NO_RESULT;
        }

        final Result conformanceResult =
                !noResult.isEmpty() ? Result.NO_RESULT : conformance.isEmpty() ? Result.PASSED : Result.FAILED;
        List<String> report = new ArrayList<>();
        report.add("");
        report.add("OpenFeature Provider TCK: " + record.configuration + " (" + record.suite + ")");
        report.add("  Conformance: " + conformanceResult.shown());
        report.add("  Own tests:   " + ownResult.shown() + ownTests.counts());
        report.add("  Backend control: " + (record.backend() == null ? "unknown, none started" : record.backend()));
        // one of several backends can fail while another serves the run
        if (record.backend() != null && record.backendFailure != null) {
            report.add("  A backend failed to start: " + record.backendFailure);
        }
        noResult.forEach(reason -> report.add("  No result: " + reason));
        capabilities(record, report);
        section(report, "Conformance failures", conformance);
        section(report, "Own test failures", own);
        section(report, "Own scenarios skipped as not claimed", ownTests.gated);
        section(report, "Own scenarios skipped by the suite", ownTests.skippedByReason());
        section(
                report,
                "Known deviations",
                record.deviations.stream().map(RunVerdict::shown).collect(Collectors.toList()));
        // a pass proves a deviation outdated only if this run counts and no earlier attempt failed
        if (noResult.isEmpty() && (earlier == null || earlier.conformance == Result.PASSED)) {
            section(report, "Warnings", outdated(record));
        }
        report.add("");
        // "failed" in a report means that the results show a failed scenario
        boolean reportable = complete
                && (conformance.isEmpty()
                        || record.canonical.stream()
                                .map(scenario -> record.observed.get(scenario.key()))
                                .anyMatch(observed -> observed.failure != null));
        List<KnownDeviation> current = record.deviations.stream()
                .filter(deviation -> !isOutdated(record, deviation))
                .collect(Collectors.toList());
        return new RunVerdict(conformanceResult, ownResult, conformance, own, noResult, reportable, current, report);
    }

    private static String outsideScenarios(String error) {
        return "a hook or the runner failed outside a scenario: " + error;
    }

    private static String shown(KnownDeviation deviation) {
        return (deviation.capability != null ? deviation.capability : "\"" + deviation.scenario + "\"") + ": "
                + deviation.summary
                + (deviation.issue == null ? "" : " (" + deviation.issue + ")");
    }

    /** Warnings for the outdated deviations. */
    private static List<String> outdated(RunRecord record) {
        return record.deviations.stream()
                .filter(deviation -> isOutdated(record, deviation))
                .map(deviation -> "the known deviation for \"" + deviation.scenario
                        + "\" is outdated, the scenario passed; remove it")
                .collect(Collectors.toList());
    }

    /** Whether it names a basic scenario that ran and passed. One that did not run proves nothing. */
    private static boolean isOutdated(RunRecord record, KnownDeviation deviation) {
        List<ScenarioCatalogue.Entry> named = record.canonical.stream()
                .filter(scenario -> scenario.name.equals(deviation.scenario))
                .collect(Collectors.toList());
        return !named.isEmpty()
                && named.stream()
                        .map(scenario -> record.observed.get(scenario.key()))
                        .allMatch(observed ->
                                observed != null && observed.failure == null && observed.status == Status.PASSED);
    }

    private static void section(List<String> report, String title, List<String> lines) {
        if (!lines.isEmpty()) {
            report.add("  " + title + ":");
            lines.forEach(line -> report.add("    " + line));
        }
    }

    private static List<String> noResult(RunRecord record) {
        List<String> reasons = new ArrayList<>();
        if (record.refusal != null) {
            reasons.add(record.refusal);
        } else if (record.canonical.isEmpty()) {
            reasons.add("the TCK's own steps did not run; leave cucumber.glue as the suite sets it");
        }
        if (record.backend() == null && record.backendFailure != null) {
            reasons.add("the backend did not start: " + record.backendFailure);
        }
        if (reasons.isEmpty() && record.observed.values().stream().allMatch(scenario -> scenario.status == null)) {
            boolean failed = !record.conformanceRunErrors.isEmpty()
                    || !record.ownRunErrors.isEmpty()
                    || record.backendFailure != null;
            // a filter is only a guess, for when nothing else says why
            reasons.add(
                    failed
                            ? "no scenario was run; see the failures below"
                            : "no scenario was run; a filter that leaves nothing to run is not a pass");
        }
        return reasons;
    }

    /** Returns whether every canonical scenario ran as the TCK has it, or was not asked. */
    private static boolean judgeCanonical(RunRecord record, List<String> failures) {
        boolean complete = true;
        for (ScenarioCatalogue.Entry scenario : record.canonical) {
            RunRecord.Observed observed = record.observed.get(scenario.key());
            if (observed != null && observed.failure != null) {
                complete &= !observed.foreignStep;
                failures.add(scenario + " failed: " + observed.failure);
            } else if (observed == null || observed.status == null) {
                complete = false;
                failures.add(scenario + " did not run: it was not selected, or filtered out");
            } else if (observed.status != Status.PASSED
                    && (observed.gate == null || record.claimed.containsAll(scenario.capabilities()))) {
                complete = false;
                failures.add(scenario + " did not run: skipped by something other than the capability gate"
                        + (observed.skip == null ? "" : ": " + observed.skip));
            }
        }
        for (Capability capability : record.claimed) {
            boolean tested = record.canonical.stream()
                    .filter(scenario -> scenario.capabilities().contains(capability))
                    .map(scenario -> record.observed.get(scenario.key()))
                    .anyMatch(observed -> observed != null && observed.ran());
            if (!tested) {
                failures.add("claimed " + capability.tag() + ", but no canonical scenario of it ran");
            }
        }
        return complete;
    }

    private static void capabilities(RunRecord record, List<String> report) {
        if (record.canonical.isEmpty()) {
            report.add(
                    "  Claimed: " + record.claimed.stream().map(Capability::tag).collect(Collectors.joining(" ")));
            return;
        }
        List<String> claimed = new ArrayList<>();
        List<String> notClaimed = new ArrayList<>();
        List<String> inexpressible = new ArrayList<>();
        for (Capability capability : Capability.values()) {
            if (capability.reserved()) {
                continue;
            }
            List<ScenarioCatalogue.Entry> scenarios = record.canonical.stream()
                    .filter(scenario -> scenario.capabilities().contains(capability))
                    .collect(Collectors.toList());
            if (capability.inexpressible()) {
                inexpressible.add(capability.tag() + ": " + count(scenarios.size()) + " not run; "
                        + capability.inexpressibleBecause());
            } else if (record.claimed.contains(capability)) {
                claimed.add(capability.tag() + ": " + tally(record, scenarios));
            } else {
                notClaimed.add(capability.tag() + ": " + count(scenarios.size()) + " not run"
                        + (capability.mustBehind() == null ? "" : "; MUST behind it: " + capability.mustBehind()));
            }
        }
        List<ScenarioCatalogue.Entry> basics = record.canonical.stream()
                .filter(scenario -> scenario.capabilities().isEmpty())
                .collect(Collectors.toList());
        report.add("  Basics: " + tally(record, basics));
        section(report, "Claimed", claimed.isEmpty() ? Collections.singletonList("nothing") : claimed);
        section(report, "Not claimed", notClaimed);
        section(report, "Not expressible in Java", inexpressible);
    }

    private static String count(int scenarios) {
        return scenarios + (scenarios == 1 ? " scenario" : " scenarios");
    }

    private static String tally(RunRecord record, List<ScenarioCatalogue.Entry> scenarios) {
        int passed = 0;
        int failed = 0;
        int notRun = 0;
        for (ScenarioCatalogue.Entry scenario : scenarios) {
            RunRecord.Observed observed = record.observed.get(scenario.key());
            if (observed == null || !observed.ran()) {
                notRun++;
            } else if (observed.failure == null) {
                passed++;
            } else {
                failed++;
            }
        }
        return passed + " passed, " + failed + " failed, " + notRun + " not run";
    }

    /** The most scenarios one reason for skipping names one by one, before they are only counted. */
    private static final int NAMED_PER_REASON = 5;

    /** The adopter's side of a run. */
    private static final class OwnTests {

        private int passed;
        private int failed;
        private final List<String> gated = new ArrayList<>();
        private final Map<String, List<String>> skipped = new LinkedHashMap<>();

        private static OwnTests of(RunRecord record, boolean noResult, List<String> failures) {
            OwnTests own = new OwnTests();
            for (RunRecord.Observed scenario : record.notCanonical().values()) {
                if (scenario.failure != null) {
                    own.failed++;
                    failures.add(scenario + " failed: " + scenario.failure);
                } else if (scenario.status == Status.PASSED) {
                    own.passed++;
                } else if (scenario.gate != null) {
                    own.gated.add(scenario + ": " + scenario.gate);
                } else {
                    own.skipped
                            .computeIfAbsent(
                                    scenario.skip == null ? "skipped, no reason given" : scenario.skip,
                                    reason -> new ArrayList<>())
                            .add(scenario.toString());
                }
            }
            // a filter leaves no trace in what the runner did, so the files say what it removed
            if (!noResult) {
                record.extensions.scenarios.stream()
                        .filter(scenario -> !record.observed.containsKey(scenario.key()))
                        .forEach(scenario -> own.skipped
                                .computeIfAbsent("removed by a filter or selection", reason -> new ArrayList<>())
                                .add(scenario.toString()));
            }
            record.extensions.withoutScenario.forEach(file -> failures.add(file + " has no scenario"));
            if (!noResult
                    && record.selectsExtensions
                    && record.extensions.scenarios.isEmpty()
                    && record.extensions.withoutScenario.isEmpty()
                    && record.notCanonical().isEmpty()) {
                failures.add("no feature file is found under " + ProviderTck.EXTENSIONS
                        + "/, though the suite selects extension scenarios by tag");
            }
            // a suite that has scenarios of its own and ran none of them has tested nothing, unless the
            // capability gate is why: then the claims say what was not asked
            if (!noResult
                    && !record.extensions.scenarios.isEmpty()
                    && own.passed + own.failed == 0
                    && own.gated.isEmpty()) {
                failures.add("none of the " + count(record.extensions.scenarios.size()) + " under "
                        + ProviderTck.EXTENSIONS + "/ ran");
            }
            return own;
        }

        /** A few scenarios are named; a tag that leaves out many is one line with their number. */
        private List<String> skippedByReason() {
            List<String> lines = new ArrayList<>();
            skipped.forEach((reason, scenarios) -> {
                if (scenarios.size() > NAMED_PER_REASON) {
                    lines.add(count(scenarios.size()) + ": " + reason);
                } else {
                    scenarios.forEach(scenario -> lines.add(scenario + ": " + reason));
                }
            });
            return lines;
        }

        private String counts() {
            return passed + failed == 0 ? "" : " (" + passed + " passed, " + failed + " failed)";
        }
    }
}
