package dev.openfeature.contrib.providers.flagsmith.tck;

import dev.openfeature.contrib.providers.flagsmith.FlagsmithProviderOptions;
import dev.openfeature.contrib.tools.tck.TckExcludeTags;
import dev.openfeature.contrib.tools.tck.TckIncludeTags;

/** Runs the OpenFeature Provider TCK against the Flagsmith provider evaluating remotely. */
@TckIncludeTags("@remote")
// @disabled-value reads the value a disabled flag is configured with, which an OpenFeature
// provider must not return; the feature itself says to exclude it.
@TckExcludeTags("@disabled-value")
public class RemoteEvaluationTckTest extends AbstractFlagsmithTckTest {

    /**
     * {@inheritDoc}
     *
     * <p>Stated rather than derived from the class name, so a report read away from this repository
     * still says whose provider, and which mode, it was.
     */
    @Override
    public String configuration() {
        return "flagsmith-remote";
    }

    /** Remote evaluation is the provider's default; stated so the two suites differ in one place. */
    @Override
    protected FlagsmithProviderOptions.FlagsmithProviderOptionsBuilder mode(
            FlagsmithProviderOptions.FlagsmithProviderOptionsBuilder options) {
        return options.localEvaluation(false);
    }
}
