package dev.openfeature.contrib.tools.tck;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.net.URI;
import java.net.URISyntaxException;

/**
 * A known defect: either one that keeps a capability unclaimed, so that a reader can tell it from a
 * design choice, or one that makes a basic scenario fail. Declared via
 * {@link ProviderTckHarness#knownDeviations()}.
 *
 * <p>It is shown with the result as an explanation and never changes one: a run with a failing basic
 * scenario still fails. A deviation naming a claimed capability, or a scenario that is unknown or not
 * a basic one, is refused before the run, and one whose scenario passed is reported as outdated. See
 * <a href="https://github.com/open-feature/spec/blob/main/specification/appendix-f-provider-conformance.md">Appendix
 * F</a>.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class KnownDeviation {

    /** The tag of the unclaimed capability, or {@code null} when the deviation names a scenario. */
    public final String capability;

    /** The name of the failing basic scenario, or {@code null} when it names a capability. */
    public final String scenario;

    /** Where the gap is tracked, or {@code null} when it is not tracked anywhere. */
    public final String issue;

    /** What the gap is; never {@code null}. */
    public final String summary;

    private KnownDeviation(Capability capability, String scenario, String issue, String summary) {
        requireSummary(summary);
        requireUri(issue);
        this.capability = capability == null ? null : capability.tag();
        this.scenario = scenario;
        this.issue = issue;
        this.summary = summary;
    }

    /**
     * Refuses a deviation without a summary.
     *
     * @param summary the summary the adopter supplied
     * @throws IllegalArgumentException if it is null or blank
     */
    private static void requireSummary(String summary) {
        if (summary == null || summary.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "knownDeviations() records a deviation with no summary; describe what the provider gets wrong.");
        }
    }

    // the report schema has the issue as a URI
    private static void requireUri(String issue) {
        boolean valid;
        try {
            valid = issue == null || new URI(issue).isAbsolute();
        } catch (URISyntaxException e) {
            valid = false;
        }
        if (!valid) {
            throw new IllegalArgumentException("knownDeviations() records the issue \"" + issue
                    + "\", which is not a URI; give a link, or use untracked(..) or untrackedBasic(..).");
        }
    }

    /**
     * Refuses a capability deviation that names none, or a reserved or inexpressible one.
     *
     * @param capability the capability the deviation names
     * @return the capability
     * @throws IllegalArgumentException if it is null, reserved or inexpressible
     */
    private static Capability requireDeviable(Capability capability) {
        if (capability == null) {
            throw new IllegalArgumentException("knownDeviations() names no capability; for a failing basic "
                    + "scenario, name it with trackedBasic(..) or untrackedBasic(..).");
        }
        if (capability.reserved()) {
            throw new IllegalArgumentException("knownDeviations() records a deviation against reserved "
                    + capability.name() + " (" + capability.tag() + "), which no scenario in the suite "
                    + "carries; remove it.");
        }
        if (capability.inexpressible()) {
            throw new IllegalArgumentException("knownDeviations() records a deviation against "
                    + capability.name() + " (" + capability.tag() + "), which the Java SDK cannot "
                    + "express: " + capability.inexpressibleBecause() + "; its scenarios are never run "
                    + "against Java providers, so remove this deviation.");
        }
        return capability;
    }

    private static String requireScenario(String scenario) {
        if (scenario == null || scenario.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "knownDeviations() names no scenario; give the name as the feature file spells it.");
        }
        return scenario;
    }

    /**
     * Records the defect that keeps a capability unclaimed, tracked in an issue; the preferred form.
     * An issue that is not a URI, such as {@code #12}, is refused.
     *
     * @param capability the unclaimed capability
     * @param issue a URI where the gap is tracked
     * @param summary what the gap is; required
     * @return the deviation, ready to declare
     * @throws IllegalArgumentException if the capability is missing, reserved or inexpressible, or
     *     the issue is not a URI
     */
    public static KnownDeviation tracked(Capability capability, String issue, String summary) {
        return new KnownDeviation(requireDeviable(capability), null, issue, summary);
    }

    /**
     * As {@link #tracked}, for a gap not yet tracked anywhere.
     *
     * @param capability the unclaimed capability
     * @param summary what the gap is; required
     * @return the deviation, ready to declare
     * @throws IllegalArgumentException if the capability is missing, reserved or inexpressible
     */
    public static KnownDeviation untracked(Capability capability, String summary) {
        return new KnownDeviation(requireDeviable(capability), null, null, summary);
    }

    /**
     * Records the defect that makes a basic scenario fail, tracked in an issue. The run still fails.
     * An issue that is not a URI, such as {@code #12}, is refused.
     *
     * @param scenario the basic scenario's name, as the feature file spells it
     * @param issue a URI where the gap is tracked
     * @param summary what the gap is; required
     * @return the deviation, ready to declare
     * @throws IllegalArgumentException if the scenario name is missing or the issue is not a URI
     */
    public static KnownDeviation trackedBasic(String scenario, String issue, String summary) {
        return new KnownDeviation(null, requireScenario(scenario), issue, summary);
    }

    /**
     * As {@link #trackedBasic}, for a gap not yet tracked anywhere.
     *
     * @param scenario the basic scenario's name, as the feature file spells it
     * @param summary what the gap is; required
     * @return the deviation, ready to declare
     * @throws IllegalArgumentException if the scenario name is missing
     */
    public static KnownDeviation untrackedBasic(String scenario, String summary) {
        return new KnownDeviation(null, requireScenario(scenario), null, summary);
    }
}
