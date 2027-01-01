package dev.openfeature.contrib.tools.tck;

import dev.openfeature.sdk.FeatureProvider;
import dev.openfeature.sdk.providers.memory.InMemoryProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What the next run of a {@link ScriptedSuiteFixture} does, and what the hooks in the extension glue
 * do to it. Every field is inert after {@link #reset()}, which is also the state the other self-tests
 * see.
 */
public final class Scripted {

    public static volatile Set<Capability> capabilities = EnumSet.noneOf(Capability.class);

    public static volatile List<KnownDeviation> deviations = Collections.emptyList();

    /** Changes the in-memory provider before it is registered. */
    public static volatile Consumer<InMemoryProvider> tweak = provider -> {};

    /** Replaces the provider of a stable registration when it returns one. */
    public static volatile Supplier<FeatureProvider> replacement = () -> null;

    public static volatile Supplier<FeatureProvider> unavailable;

    public static volatile Duration readyTimeout = Duration.ofSeconds(5);

    public static volatile Duration eventTimeout = Duration.ofSeconds(3);

    /** Names of scenarios a hook of the adopter's aborts. */
    public static final List<String> aborted = new ArrayList<>();

    /** Names of scenarios a hook of the adopter's fails, after the gate has run. */
    public static final List<String> failingHook = new ArrayList<>();

    /** Run by {@code startSuite()}. */
    public static volatile Runnable startSuite = () -> {};

    public static volatile boolean failingAfterAll;

    public static volatile boolean failingSecondAfterAll;

    private Scripted() {}

    static void reset() {
        capabilities = EnumSet.noneOf(Capability.class);
        deviations = Collections.emptyList();
        tweak = provider -> {};
        replacement = () -> null;
        unavailable = null;
        readyTimeout = Duration.ofSeconds(5);
        eventTimeout = Duration.ofSeconds(3);
        aborted.clear();
        failingHook.clear();
        startSuite = () -> {};
        failingAfterAll = false;
        failingSecondAfterAll = false;
    }
}
