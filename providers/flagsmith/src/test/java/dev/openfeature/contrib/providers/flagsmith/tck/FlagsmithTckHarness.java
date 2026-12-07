package dev.openfeature.contrib.providers.flagsmith.tck;

import dev.openfeature.contrib.providers.flagsmith.FlagsmithProviderOptions;
import java.util.function.Consumer;

/**
 * What the Flagsmith extension scenarios, the testbed's {@code features/} on the classpath, need
 * from the adoption beyond the TCK's own harness.
 *
 * <p>The TCK builds every provider through {@code createProvider()} with no arguments, and the mode
 * (local or remote) is the suite's. A few scenarios configure the provider further, such as a short
 * refresh interval. Rather than a second way of creating a provider, a scenario records its option
 * here, and the TCK's own provider step applies it when the scenario's configuration step creates
 * the provider.
 *
 * <p>Step classes receive the harness by injection and cast it to this interface.
 */
public interface FlagsmithTckHarness {

    /**
     * Records a change to the options of the next provider this scenario creates.
     *
     * <p>Applied after the adoption's own options, in the order recorded, so a scenario can override
     * any of them except the API key and base URI, which are reapplied last so a scenario can never
     * point the provider away from the testbed. Cleared after every scenario.
     *
     * @param customization a change to the options builder
     */
    void customize(Consumer<FlagsmithProviderOptions.FlagsmithProviderOptionsBuilder> customization);

    /** Discards every recorded customization. */
    void resetCustomizations();

    /**
     * Base URL of the testbed's control API, without a trailing slash, for the control calls the
     * TCK's {@code BackendControl} does not make (setting one flag's value).
     *
     * @return the control API base URL
     */
    String controlUrl();
}
