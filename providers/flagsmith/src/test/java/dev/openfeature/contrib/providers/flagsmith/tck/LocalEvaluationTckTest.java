package dev.openfeature.contrib.providers.flagsmith.tck;

import dev.openfeature.contrib.providers.flagsmith.FlagsmithProviderOptions;
import dev.openfeature.contrib.tools.tck.BackendEndpoint;
import dev.openfeature.contrib.tools.tck.TckExcludeTags;
import dev.openfeature.contrib.tools.tck.TckIncludeTags;
import dev.openfeature.sdk.FeatureProvider;
import dev.openfeature.sdk.ImmutableContext;
import dev.openfeature.sdk.exceptions.FlagNotFoundError;
import dev.openfeature.sdk.exceptions.GeneralError;
import lombok.extern.slf4j.Slf4j;

/**
 * Runs the OpenFeature Provider TCK against the Flagsmith provider evaluating locally: the SDK
 * fetches the environment document from the Edge Proxy with the server-side key and runs its own
 * engine.
 */
@Slf4j
@TckIncludeTags("@local")
// @disabled-value reads the value a disabled flag is configured with, which an OpenFeature
// provider must not return; the feature itself says to exclude it.
@TckExcludeTags("@disabled-value")
public class LocalEvaluationTckTest extends AbstractFlagsmithTckTest {

    /** A key no configuration defines, asked only to learn whether a document has arrived. */
    private static final String PROBE_KEY = "tck-document-probe";

    private static final long PROBE_INTERVAL_MS = 50;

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

    /**
     * {@inheritDoc}
     *
     * <p>Returns only once the provider holds an environment document. The provider has no
     * {@code initialize()}, so the SDK reports it READY at once, while the Flagsmith client fetches
     * its first document on a polling thread; until that lands every evaluation fails with
     * "No environment present". That is a provider defect, not something a scenario should trip
     * over at random, so the wait is here and logged rather than silently absorbed.
     */
    @Override
    public FeatureProvider createProvider(BackendEndpoint endpoint) {
        FeatureProvider provider = super.createProvider(endpoint);
        long start = System.nanoTime();
        long deadline = start + readyTimeout().toNanos();
        int misses = 0;
        while (!holdsDocument(provider)) {
            misses++;
            if (System.nanoTime() > deadline) {
                throw new IllegalStateException("The provider held no environment document after " + readyTimeout());
            }
            try {
                Thread.sleep(PROBE_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted waiting for the environment document", e);
            }
        }
        if (misses > 0) {
            log.warn(
                    "Provider was not ready to evaluate locally: no environment document for {} ms after construction",
                    (System.nanoTime() - start) / 1_000_000);
        }
        return provider;
    }

    private static boolean holdsDocument(FeatureProvider provider) {
        try {
            provider.getBooleanEvaluation(PROBE_KEY, false, new ImmutableContext());
            return true;
        } catch (FlagNotFoundError e) {
            return true;
        } catch (GeneralError e) {
            return false;
        }
    }
}
