package dev.openfeature.contrib.providers.flagd.tck;

import dev.openfeature.contrib.providers.flagd.FlagdOptions;
import dev.openfeature.contrib.tools.tck.BackendEndpoint;
import java.util.Collections;
import java.util.Set;
import java.util.function.Consumer;

/**
 * What the flagd extension scenarios, flagd-testbed's {@code tck-extensions/} on the classpath,
 * need from the adoption beyond the TCK's own harness.
 *
 * <p>The TCK builds every provider through {@code createProvider()} with no arguments, which suits
 * the canonical scenarios: they ask the same question of every provider. The extensions port the
 * flagd-testbed scenarios, which configure the provider per scenario (a cache, a selector, a grace
 * period). Rather than a second way of creating a provider, a scenario records its configuration
 * here and the TCK's own {@code Given a stable provider} applies it.
 *
 * <p>Step classes receive the harness by injection and cast it to this interface.
 */
public interface FlagdTckHarness {

    /** The envoy sidecar's Compose service, exposed through {@link #backendEndpoint()}. */
    String ENVOY_SERVICE = "envoy";

    /** envoy's listener that routes {@code rpc.service} and {@code sync.service} to flagd. */
    int ENVOY_ROUTING_PORT = 9211;

    /** envoy's listener that answers every call with HTTP 403, gRPC {@code PERMISSION_DENIED}. */
    int ENVOY_FORBIDDEN_PORT = 9212;

    /**
     * Records a change to the options of the next provider this scenario creates.
     *
     * <p>Applied after the adoption's defaults, in the order recorded, so a scenario can override
     * any of them. Cleared after every scenario.
     *
     * @param customization a change to the options builder
     */
    void customize(Consumer<FlagdOptions.FlagdOptionsBuilder> customization);

    /** Discards every recorded customization. */
    void resetCustomizations();

    /**
     * Extension scenarios this suite skips by exact name, for a gap no tag isolates.
     *
     * <p>Prefer a tag in {@code @TckExcludeTags}. A name here is for a single scenario whose tags it
     * shares with scenarios that pass; say why next to it. Canonical scenarios are not skipped.
     *
     * @return scenario names, as the feature files spell them; empty by default
     */
    default Set<String> excludedScenarios() {
        return Collections.emptySet();
    }

    /** The running Compose stack, for steps that need a port the adoption does not use itself. */
    BackendEndpoint backendEndpoint();
}
