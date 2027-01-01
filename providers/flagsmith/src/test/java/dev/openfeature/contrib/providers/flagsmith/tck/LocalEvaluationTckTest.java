package dev.openfeature.contrib.providers.flagsmith.tck;

import dev.openfeature.contrib.providers.flagsmith.FlagsmithProviderOptions;
import dev.openfeature.contrib.tools.tck.TckExcludeTags;
import dev.openfeature.contrib.tools.tck.TckIncludeTags;

/**
 * Runs the OpenFeature Provider TCK against the Flagsmith provider evaluating locally: the SDK
 * fetches the environment document from the Edge Proxy with the server-side key and runs its own
 * engine.
 *
 * <p>The provider has no {@code initialize()}, but the client fetches its first document while it is
 * constructed, so there is nothing to wait for. If that fetch fails, the provider is {@code READY}
 * all the same.
 */
@TckIncludeTags("@local")
// @disabled-value reads the value a disabled flag is configured with, which an OpenFeature
// provider must not return; the feature itself says to exclude it.
@TckExcludeTags("@disabled-value")
public class LocalEvaluationTckTest extends AbstractFlagsmithTckTest {

    /**
     * {@inheritDoc}
     *
     * <p>Stated rather than derived, for the reason {@link RemoteEvaluationTckTest#configuration()}
     * gives.
     */
    @Override
    public String configuration() {
        return "flagsmith-local";
    }

    /**
     * Local evaluation, with the default refresh interval: every scenario that serves a document
     * creates a fresh provider, so nothing waits on a refresh.
     */
    @Override
    protected FlagsmithProviderOptions.FlagsmithProviderOptionsBuilder mode(
            FlagsmithProviderOptions.FlagsmithProviderOptionsBuilder options) {
        return options.localEvaluation(true);
    }
}
