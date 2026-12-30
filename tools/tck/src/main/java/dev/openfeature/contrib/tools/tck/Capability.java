package dev.openfeature.contrib.tools.tck;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.opentest4j.TestAbortedException;

/**
 * An optional part of the provider contract, gated by one Gherkin tag and claimed through
 * {@link ProviderTckHarness#capabilities()}. Nothing is claimed by default, and a scenario runs only
 * when every capability it is tagged with is claimed.
 *
 * <p>Tag semantics are defined by
 * <a href="https://github.com/open-feature/spec/blob/main/specification/appendix-f-provider-conformance.md">Appendix
 * F</a>. List each claim, as in {@code EnumSet.of(EVENTS, CONFIGURATION_CHANGE)}. There is
 * deliberately no "all of them" or "all but these": a capability added later would be claimed without
 * anybody having looked.
 */
public enum Capability {

    /** Provider performs an initialisation that reaches its backend, with an observable outcome. */
    LIFECYCLE("@lifecycle"),

    /** Provider can be initialised again after {@code shutdown} and serves flags afterwards. */
    REINITIALIZATION("@reinitialization"),

    /** Provider emits lifecycle events at all ({@code PROVIDER_READY}, {@code PROVIDER_ERROR}). */
    EVENTS("@events"),

    /** Provider enters {@code STALE} and emits {@code PROVIDER_STALE} when the backend is lost. */
    STALE("@stale"),

    /** Provider detects flag configuration changes and emits {@code PROVIDER_CONFIGURATION_CHANGED}. */
    CONFIGURATION_CHANGE("@configuration-change"),

    /** Provider supports structured (object) flag values. */
    OBJECT("@object"),

    /** Provider names the variant it resolved. */
    VARIANTS("@variants"),

    /**
     * Provider resolves a flag disabled in the management system to the caller's default value.
     * Withhold it if the backend response cannot distinguish disabled from absent.
     */
    DISABLED_FLAGS("@disabled-flags"),

    /** Provider reports an error state rather than hanging when initialised against a dead backend. */
    UNAVAILABLE_INIT("@unavailable"),

    /**
     * Provider coerces between integer and float only when lossless; lossy coercion is a
     * {@code TYPE_MISMATCH}.
     */
    NUMERIC_COERCION("@numeric-coercion"),

    /**
     * Provider reports {@code TYPE_MISMATCH} for a boolean or integer flag requested as a string.
     */
    STRING_TYPING("@string-typing"),

    /**
     * Backend records native types for float and structured values too; always declared alongside
     * {@link #STRING_TYPING}.
     */
    FULLY_TYPED_VALUES("@fully-typed-values"),

    /** Provider resolves integers up to 2^53 - 1 exactly; inexpressible in Java. */
    LARGE_INTEGERS("@large-integers", "Client.getIntegerDetails is 32-bit, so 9007199254740991 cannot be requested"),

    /** Provider resolves a flag differently for a matching evaluation context. */
    TARGETING("@targeting"),

    /** Provider reports the standard resolution reasons, with the meanings Appendix F gives them. */
    STANDARD_REASONS("@standard-reasons"),

    /** Provider caches results and invalidates them on change; reserved, no scenario uses it yet. */
    CACHING("@caching", true);

    private final String tag;
    private final boolean reserved;
    private final String inexpressibleBecause;

    Capability(String tag) {
        this.tag = tag;
        this.reserved = false;
        this.inexpressibleBecause = null;
    }

    Capability(String tag, boolean reserved) {
        this.tag = tag;
        this.reserved = reserved;
        this.inexpressibleBecause = null;
    }

    Capability(String tag, String inexpressibleBecause) {
        this.tag = tag;
        this.reserved = false;
        this.inexpressibleBecause = inexpressibleBecause;
    }

    /**
     * Returns the Gherkin tag, including the leading {@code @}, that gates this capability.
     *
     * @return the Gherkin tag for this capability
     */
    String tag() {
        return tag;
    }

    /**
     * Returns whether this capability is reserved and so must not be declared.
     *
     * @return {@code true} if no scenario carries this capability's tag
     */
    boolean reserved() {
        return reserved;
    }

    /**
     * Returns whether the Java SDK cannot express this capability, and so no provider may declare it.
     *
     * @return {@code true} if this SDK cannot express this capability
     */
    boolean inexpressible() {
        return inexpressibleBecause != null;
    }

    /**
     * Returns why this SDK cannot express this capability.
     *
     * @return the reason, or {@code null} if this capability is expressible
     */
    String inexpressibleBecause() {
        return inexpressibleBecause;
    }

    /**
     * Looks up the capability gated by a Gherkin tag.
     *
     * @param tag a Gherkin tag including the leading {@code @}
     * @return the matching capability, or empty if the tag does not gate a capability
     */
    static Optional<Capability> fromTag(String tag) {
        return Arrays.stream(values()).filter(c -> c.tag.equals(tag)).findFirst();
    }

    /**
     * Every capability some Java provider could claim. For the TCK's own checks; adopters list their
     * claims.
     */
    static EnumSet<Capability> declarable() {
        EnumSet<Capability> declarable = EnumSet.allOf(Capability.class);
        declarable.removeIf(capability -> capability.reserved() || capability.inexpressible());
        return declarable;
    }

    /**
     * Rejects a declaration containing reserved or inexpressible capabilities.
     *
     * @param declared the capabilities a harness declares
     * @throws IllegalArgumentException if any of them is reserved or inexpressible
     */
    public static void requireDeclarable(Collection<Capability> declared) {
        List<String> reservedTags = new ArrayList<>();
        List<String> inexpressibleTags = new ArrayList<>();
        for (Capability capability : declared) {
            if (capability.reserved()) {
                reservedTags.add(capability.name() + " (" + capability.tag() + ")");
            } else if (capability.inexpressible()) {
                inexpressibleTags.add(
                        capability.name() + " (" + capability.tag() + "): " + capability.inexpressibleBecause());
            }
        }
        if (!reservedTags.isEmpty()) {
            throw new IllegalArgumentException("capabilities() declares reserved " + reservedTags
                    + ", which no scenario in the suite carries; remove it.");
        }
        if (!inexpressibleTags.isEmpty()) {
            throw new IllegalArgumentException("capabilities() declares " + inexpressibleTags
                    + ", which the Java SDK cannot express. This is not a reserved capability; "
                    + "the scenarios exist and are asked in languages whose API is wide enough.");
        }
    }

    // scenario gate; static so harnesses cannot override it

    /**
     * Applies the gate rules to a scenario of unknown source; the vocabulary check is skipped.
     *
     * @param tags the scenario's Gherkin tags, including the leading at-sign
     * @param declared the capabilities the provider declares
     * @throws IllegalStateException if a tag names a reserved capability
     * @throws TestAbortedException if a tag gates an inexpressible or an undeclared capability
     */
    static void requireDeclared(Collection<String> tags, Set<Capability> declared) {
        requireDeclared(null, tags, declared);
    }

    /**
     * Applies all gate rules to a scenario.
     *
     * @param source the scenario's feature file, as Cucumber reports it, or {@code null} if unknown
     * @param tags the scenario's Gherkin tags, including the leading at-sign
     * @param declared the capabilities the provider claims
     * @throws IllegalStateException if a tag is reserved, or a canonical scenario has an unknown tag
     * @throws TestAbortedException if a tag gates a capability that is inexpressible or not claimed
     */
    public static void requireDeclared(URI source, Collection<String> tags, Set<Capability> declared) {
        requireValidVocabulary(source, tags);
        List<String> unclaimed = new ArrayList<>();
        for (String tag : tags) {
            Optional<Capability> found = fromTag(tag);
            if (!found.isPresent()) {
                // adopter tag; gated by AdopterTags
                continue;
            }
            Capability capability = found.get();
            if (capability.inexpressible()) {
                throw new CapabilityGateSkip("Skipped: the Java SDK cannot express capability " + capability.name()
                        + " (tag " + tag + "); " + capability.inexpressibleBecause()
                        + "; not the provider under test declining.");
            }
            if (!declared.contains(capability)) {
                unclaimed.add(capability.name() + " (" + tag + ")");
            }
        }
        if (!unclaimed.isEmpty()) {
            throw new CapabilityGateSkip("Skipped: not claimed: " + String.join(", ", unclaimed) + ".");
        }
    }

    /**
     * The requirements the specification makes a {@code MUST} of that are only tested behind this
     * capability.
     *
     * @return the requirements, or {@code null} when there are none
     */
    String mustBehind() {
        switch (this) {
            case LIFECYCLE:
                return "requirements 2.8.2 and 2.8.3";
            case UNAVAILABLE_INIT:
                return "requirement 2.8.3";
            case OBJECT:
                return "requirement 2.2.2.1";
            default:
                return null;
        }
    }

    /**
     * Fails on a tag the vocabulary refuses, before anything decides to skip the scenario.
     *
     * <p>Run ahead of {@link AdopterTags#requireSelected} as well, so deselecting a scenario cannot
     * mask a reserved tag on it: a reservation that has expired is a maintenance signal about the
     * suite, not a property of the run, and an adopter excluding some other tag on the same scenario
     * should not silence it.
     *
     * @param source the scenario's feature file, as Cucumber reports it, or {@code null} if unknown
     * @param tags the scenario's Gherkin tags, including the leading at-sign
     * @throws IllegalStateException if a tag is reserved, or unknown on a canonical scenario
     */
    static void requireValidVocabulary(URI source, Collection<String> tags) {
        requireNoExpiredReservation(tags);
        requireKnownVocabulary(source, tags);
    }

    /**
     * Fails if a canonical (non-extension) scenario carries a tag unknown to {@link Capability}.
     *
     * @param source the scenario's feature file, as Cucumber reports it, or {@code null} if unknown
     * @param tags the scenario's Gherkin tags, including the leading at-sign
     * @throws IllegalStateException if the scenario is canonical and carries an unknown tag
     */
    private static void requireKnownVocabulary(URI source, Collection<String> tags) {
        if (!isCanonical(source)) {
            return;
        }
        List<String> unknown = new ArrayList<>();
        for (String tag : tags) {
            if (!fromTag(tag).isPresent()) {
                unknown.add(tag);
            }
        }
        if (unknown.isEmpty()) {
            return;
        }
        throw new IllegalStateException("Canonical scenario " + source + " carries unknown tags " + unknown
                + "; add them to Capability or move the feature under " + ProviderTck.EXTENSIONS + "/.");
    }

    // canonical if the parent directory is FEATURES; null is not canonical
    static boolean isCanonical(URI source) {
        if (source == null) {
            return false;
        }
        String path = source.toString().replace('\\', '/');
        int lastSeparator = path.lastIndexOf('/');
        if (lastSeparator < 0) {
            return false;
        }
        String parent = path.substring(0, lastSeparator);
        int start = Math.max(parent.lastIndexOf('/'), parent.lastIndexOf(':')) + 1;
        return ProviderTck.FEATURES.equals(parent.substring(start));
    }

    /**
     * Fails if a scenario carries a reserved capability's tag, rather than silently skipping it.
     *
     * @param tags the scenario's Gherkin tags, including the leading at-sign
     * @throws IllegalStateException if a tag names a reserved capability
     */
    private static void requireNoExpiredReservation(Collection<String> tags) {
        List<String> expired = new ArrayList<>();
        for (String tag : tags) {
            Optional<Capability> capability = fromTag(tag);
            if (capability.isPresent() && capability.get().reserved()) {
                expired.add(capability.get().name() + " (" + capability.get().tag() + ")");
            }
        }
        if (expired.isEmpty()) {
            return;
        }
        throw new IllegalStateException("Scenario carries reserved " + expired
                + "; unreserve it in Capability or use your own tag in extensions/.");
    }
}
