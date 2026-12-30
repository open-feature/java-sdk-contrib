package dev.openfeature.contrib.tools.tck;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** What is refused before a run: a claim nothing can test, and a deviation that explains nothing. */
final class DeclarationChecks {

    private DeclarationChecks() {}

    /**
     * Refuses a claim no canonical scenario can test with the other claims, naming what to add.
     *
     * @param claimed the claimed capabilities, each of them declarable
     * @param canonical the canonical scenarios
     * @throws IllegalArgumentException if some claim has no scenario that would run
     */
    static void requireTestable(Set<Capability> claimed, List<ScenarioCatalogue.Entry> canonical) {
        List<String> untestable = new ArrayList<>();
        for (Capability capability : claimed) {
            Set<Set<Capability>> missing = new LinkedHashSet<>();
            boolean testable = false;
            for (ScenarioCatalogue.Entry scenario : canonical) {
                Set<Capability> needed = scenario.capabilities();
                if (!needed.contains(capability) || needed.stream().anyMatch(Capability::inexpressible)) {
                    continue;
                }
                needed.removeAll(claimed);
                testable |= needed.isEmpty();
                missing.add(needed);
            }
            if (!testable) {
                String options = missing.stream()
                        // an option that contains another one asks for more than is needed
                        .filter(option ->
                                missing.stream().noneMatch(other -> !other.equals(option) && option.containsAll(other)))
                        .map(option -> option.stream().map(Capability::tag).collect(Collectors.joining(" and ")))
                        .collect(Collectors.joining(", or "));
                untestable.add(capability.tag() + " (every scenario tagged with it needs another capability: add "
                        + options + ")");
            }
        }
        if (!untestable.isEmpty()) {
            throw new IllegalArgumentException("capabilities() claims what no scenario can test: "
                    + String.join("; ", untestable) + ". Or remove the claim.");
        }
    }

    /**
     * Refuses a deviation that names a claimed capability, or a scenario that is unknown or not a
     * basic one.
     *
     * @param deviations the declared deviations
     * @param claimed the claimed capabilities
     * @param canonical the canonical scenarios
     * @throws IllegalArgumentException if a deviation is refused
     */
    static void requireExplainable(
            List<KnownDeviation> deviations, Set<Capability> claimed, List<ScenarioCatalogue.Entry> canonical) {
        Set<String> claimedTags = claimed.stream().map(Capability::tag).collect(Collectors.toSet());
        for (KnownDeviation deviation : deviations) {
            if (deviation.capability != null && claimedTags.contains(deviation.capability)) {
                throw new IllegalArgumentException("knownDeviations() names " + deviation.capability
                        + ", which capabilities() claims. A deviation never excuses a claim; remove one of them.");
            }
            if (deviation.scenario != null) {
                List<ScenarioCatalogue.Entry> named = canonical.stream()
                        .filter(scenario -> scenario.name.equals(deviation.scenario))
                        .collect(Collectors.toList());
                if (named.isEmpty()) {
                    throw new IllegalArgumentException("knownDeviations() names the scenario \"" + deviation.scenario
                            + "\", and there is no canonical scenario of that name.");
                }
                Set<Capability> gates = EnumSet.noneOf(Capability.class);
                named.forEach(scenario -> gates.addAll(scenario.capabilities()));
                if (!gates.isEmpty()) {
                    throw new IllegalArgumentException("knownDeviations() names the scenario \""
                            + deviation.scenario + "\", which is not a basic one: it is gated by "
                            + gates.stream().map(Capability::tag).collect(Collectors.joining(" "))
                            + ". Leave the capability unclaimed and name that instead.");
                }
            }
        }
    }
}
