package dev.openfeature.contrib.providers.flagd.tck;

import dev.openfeature.contrib.providers.flagd.Config;
import dev.openfeature.contrib.tools.tck.TckExcludeTags;
import dev.openfeature.contrib.tools.tck.TckIncludeTags;

/** Runs the OpenFeature Provider TCK against the flagd provider in in-process mode. */
@TckIncludeTags("@in-process")
// @ext-config builds options and asserts on them, with no provider; ConfigCucumberTest
// runs that feature directly.
// @resolve needs the resolve operator, which #1979 adds.
@TckExcludeTags({"@fractional-v2", "@ext-config", "@resolve"})
public class InProcessTest extends AbstractResolverTest {

    /**
     * {@inheritDoc}
     *
     * <p>Stated rather than derived, for the reason {@link RpcTest#configuration()} gives.
     */
    @Override
    public String configuration() {
        return "flagd-in-process";
    }

    @Override
    protected Config.Resolver resolver() {
        return Config.Resolver.IN_PROCESS;
    }

    @Override
    protected int backendPort() {
        return 8015;
    }
}
