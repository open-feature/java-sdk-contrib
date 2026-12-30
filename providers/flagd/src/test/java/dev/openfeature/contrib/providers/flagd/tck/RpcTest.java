package dev.openfeature.contrib.providers.flagd.tck;

import dev.openfeature.contrib.providers.flagd.Config;
import dev.openfeature.contrib.tools.tck.TckExcludeTags;
import dev.openfeature.contrib.tools.tck.TckIncludeTags;

/** Runs the OpenFeature Provider TCK against the flagd provider in RPC mode. */
@TckIncludeTags("@rpc")
// @ext-config builds options and asserts on them, with no provider; ConfigCucumberTest
// runs that feature directly.
// @resolve: flagd does the evaluating here, so it needs flagd v0.20.0 in the testbed image, which
// flagd-testbed v4.0.0-beta.4 has.
@TckExcludeTags({"@fractional-v2", "@ext-config", "@resolve"})
public class RpcTest extends AbstractResolverTest {

    /**
     * {@inheritDoc}
     *
     * <p>Stated rather than derived from the class name, which says only which resolver this is: a
     * report is read away from this repository, where {@code rpc} on its own would not say whose RPC
     * resolver it was.
     */
    @Override
    public String configuration() {
        return "flagd-rpc";
    }

    @Override
    protected Config.Resolver resolver() {
        return Config.Resolver.RPC;
    }

    @Override
    protected int backendPort() {
        return 8013;
    }
}
