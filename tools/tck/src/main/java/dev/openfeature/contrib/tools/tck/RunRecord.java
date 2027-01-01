package dev.openfeature.contrib.tools.tck;

import io.cucumber.plugin.event.Status;
import io.cucumber.plugin.event.TestCase;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** What one run of a suite claimed, had to run and did. */
final class RunRecord {

    /** What the runner did with one scenario. */
    static final class Observed {

        final String uri;
        final int line;
        final String name;
        Status status;
        /** The first failure of any step or hook. */
        String failure;
        /** Why the capability gate skipped it. */
        String gate;
        /** Why anything else skipped it. */
        String skip;
        /** Whether a step ran a definition other than the TCK's. */
        boolean foreignStep;

        Observed(String uri, int line, String name) {
            this.uri = uri;
            this.line = line;
            this.name = name;
        }

        void fail(String why) {
            if (failure == null) {
                failure = why;
            }
        }

        boolean ran() {
            return failure != null || status == Status.PASSED;
        }

        @Override
        public String toString() {
            return uri.replaceFirst("^classpath:", "") + ":" + line + " \"" + name + "\"";
        }
    }

    String suite = "(no suite)";
    String configuration = "(unknown)";
    final Set<Capability> claimed = EnumSet.noneOf(Capability.class);
    final List<ScenarioCatalogue.Entry> canonical = new ArrayList<>();
    ScenarioCatalogue.Extensions extensions = new ScenarioCatalogue.Extensions();
    final Map<String, Observed> observed = new ConcurrentHashMap<>();

    List<KnownDeviation> deviations = new ArrayList<>();
    /** Whether the suite selects extension scenarios by tag, and so expects there to be some. */
    boolean selectsExtensions;

    BackendType backendType;
    String backendDescription;
    String provider;
    String backendFailure;
    String refusal;
    /** What failed around the scenarios, by whose code it was; the same message once. */
    final Set<String> conformanceRunErrors = new LinkedHashSet<>();

    final Set<String> ownRunErrors = new LinkedHashSet<>();

    void claim(Set<Capability> capabilities) {
        claimed.clear();
        claimed.addAll(capabilities);
    }

    void refused(String why) {
        if (refusal == null) {
            refusal = why;
        }
    }

    void runFailed(boolean adopters, String why) {
        (adopters ? ownRunErrors : conformanceRunErrors).add(why);
    }

    /** The kind of backend that started and its description, or {@code null} when none did. */
    String backend() {
        return backendType == null ? null : backendType.wireValue() + " (" + backendDescription + ")";
    }

    Observed observed(TestCase testCase) {
        return observed.computeIfAbsent(
                TckVerdict.key(testCase),
                key -> new Observed(
                        testCase.getUri().toString(), testCase.getLocation().getLine(), testCase.getName()));
    }

    /**
     * Whether the provider configures scenarios of its own, without which there is no own-tests
     * result: there is a feature file, a scenario that is not canonical ran, or the suite selects
     * extension scenarios by tag.
     */
    boolean hasOwnTests() {
        return selectsExtensions
                || !extensions.scenarios.isEmpty()
                || !extensions.withoutScenario.isEmpty()
                || !notCanonical().isEmpty();
    }

    boolean isCanonical(TestCase testCase) {
        String key = TckVerdict.key(testCase);
        return canonical.stream().anyMatch(entry -> entry.key().equals(key));
    }

    /** What ran that is not canonical, in a stable order. */
    Map<String, Observed> notCanonical() {
        Map<String, Observed> others = new LinkedHashMap<>();
        observed.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            if (canonical.stream().noneMatch(scenario -> scenario.key().equals(entry.getKey()))) {
                others.put(entry.getKey(), entry.getValue());
            }
        });
        return others;
    }
}
