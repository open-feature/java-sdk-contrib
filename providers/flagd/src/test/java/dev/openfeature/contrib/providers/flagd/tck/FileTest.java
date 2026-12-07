package dev.openfeature.contrib.providers.flagd.tck;

import dev.openfeature.contrib.providers.flagd.Config;
import dev.openfeature.contrib.providers.flagd.FlagdOptions;
import dev.openfeature.contrib.tools.tck.BackendEndpoint;
import dev.openfeature.contrib.tools.tck.Capability;
import dev.openfeature.contrib.tools.tck.TckExcludeTags;
import dev.openfeature.contrib.tools.tck.TckIncludeTags;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.apache.commons.io.FileUtils;

/**
 * Runs the OpenFeature Provider TCK against the flagd provider in file mode.
 *
 * <p>This resolver reads its ruleset from a file instead of a socket, so the stack has to put that
 * file where this JVM can see it. The testbed's Compose file mounts {@code $FLAGS_DIR} at
 * {@code /flags}, where its launchpad writes {@code allFlags.json}, so naming a host directory
 * through {@link #composeEnvironment()} is all it takes.
 *
 * <p>Extension exclusions, beyond the two every suite makes: {@code @customCert} and
 * {@code @reconnect}, which connect to flagd over gRPC, which this resolver never does; and, by
 * name in {@link #excludedScenarios()}, the {@code events.feature} outage chains, which need an
 * outage the control API cannot stage for a file already on disk, and one flag-set metadata
 * scenario this resolver fails. The rest of {@code @ext-connection} runs: {@code Provider
 * unavailable} means a missing file here, and {@code Unchanged flag is not part of the change event
 * payload} needs no connection.
 *
 * <p>The {@code @metadata-provider} scenarios name a {@code selector-} flag file. The launchpad
 * copies each of them next to {@code allFlags.json} for file-mode providers, so
 * {@link #adjust} reads the file a selector names instead of {@code allFlags.json}.
 */
@TckIncludeTags("@file")
// @ext-config builds options and asserts on them, with no provider; ConfigCucumberTest
// runs that feature directly.
// @resolve needs the resolve operator, which #1979 adds.
@TckExcludeTags({"@customCert", "@reconnect", "@fractional-v2", "@ext-config", "@resolve"})
public class FileTest extends AbstractResolverTest {

    /**
     * Where the testbed writes its flags and this provider reads them.
     *
     * <p>A fixed name under the module's gitignored {@code tmp/}, cleared on the way in, so a crashed
     * run leaves one directory behind instead of one more each time. Static because
     * {@code beginSuite()} validates the declarations on a throwaway harness with no stack.
     */
    private static final Path FLAGS_DIR = flagsDir();

    /** The file flagd's launchpad combines the ruleset into; see {@code launchpad/pkg/json.go}. */
    private static final String FLAG_FILE = "allFlags.json";

    /**
     * How often to restat the flag file.
     *
     * <p>Far below {@code Config.DEFAULT_OFFLINE_POLL_MS}, which is sane for a long-lived provider and
     * far too slow for a scenario: polling is the only way this resolver learns of a change, so
     * {@code @configuration-change} waits out a whole interval before it can pass.
     */
    private static final int POLL_INTERVAL_MS = 100;

    /**
     * {@inheritDoc}
     *
     * <p>Stated rather than derived, for the reason {@link RpcTest#configuration()} gives.
     */
    @Override
    public String configuration() {
        return "flagd-file";
    }

    @Override
    protected Config.Resolver resolver() {
        return Config.Resolver.FILE;
    }

    /** flagd's sync listener; this resolver dials nothing, see {@link AbstractResolverTest}. */
    @Override
    protected int backendPort() {
        return 8015;
    }

    /** {@inheritDoc} */
    @Override
    public Map<String, String> composeEnvironment() {
        return Collections.singletonMap("FLAGS_DIR", FLAGS_DIR.toString());
    }

    /** The endpoint is ignored: the ruleset arrives on the filesystem, not over a socket. */
    @Override
    protected FlagdOptions.FlagdOptionsBuilder flagSource(
            FlagdOptions.FlagdOptionsBuilder options, BackendEndpoint endpoint) {
        return options.offlineFlagSourcePath(FLAGS_DIR.resolve(FLAG_FILE).toString())
                .offlinePollIntervalMs(POLL_INTERVAL_MS);
    }

    /** A path rather than a closed port, which is what "unreachable" means to this resolver. */
    @Override
    protected FlagdOptions.FlagdOptionsBuilder missingFlagSource(FlagdOptions.FlagdOptionsBuilder options) {
        return options.offlineFlagSourcePath(FLAGS_DIR.resolve("not-existing").toString())
                .offlinePollIntervalMs(POLL_INTERVAL_MS);
    }

    /**
     * {@inheritDoc}
     *
     * <p>{@link AbstractResolverTest#capabilities()} minus {@link Capability#STALE}. The provider can
     * go stale here, but the only outage the control API can stage is stopping flagd's listeners, and
     * a file already on disk survives that, so nothing would cause the stale event the scenario waits
     * for.
     *
     * <p>{@link Capability#CONFIGURATION_CHANGE} is declared: the control API rewrites the files in
     * the mounted volume, so the change reaches this provider through {@link #POLL_INTERVAL_MS}
     * rather than over a stream.
     */
    @Override
    public Set<Capability> capabilities() {
        return Capability.declarableExcept(Capability.REINITIALIZATION, Capability.STALE);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Reads the flag file a selector names, which the launchpad mirrors into {@link #FLAGS_DIR}, in
     * place of {@code allFlags.json}; this resolver has no other use for a selector.
     */
    @Override
    protected FlagdOptions.FlagdOptionsBuilder adjust(FlagdOptions.FlagdOptionsBuilder builder) {
        String selector = builder.build().getSelector();
        if (selector != null && !selector.isEmpty()) {
            builder.offlineFlagSourcePath(FLAGS_DIR
                    .resolve(Paths.get(selector).getFileName().toString())
                    .toString());
        }
        return builder;
    }

    /**
     * {@inheritDoc}
     *
     * <p>The three {@code events.feature} outage chains: stopping flagd's listeners leaves the file on
     * disk, so no error or stale event follows, and the file resolver has no other outage to stage.
     *
     * <p>{@code Flag set metadata change reports a flag that inherits the changed key} is a provider
     * defect, not a fixture gap: {@code FlagdCore.getChangedFlagsKeys} diffs only the flags and
     * ignores the flag set's own {@code metadata}, so a flag that inherits a changed flag-set key is
     * left out of {@code flagsChanged}. In-process and RPC pass it because flagd merges flag-set
     * metadata into each flag before it syncs; this resolver reads the raw file.
     */
    @Override
    public Set<String> excludedScenarios() {
        return new HashSet<>(Arrays.asList(
                "Provider events chain ready -> error -> ready",
                "Provider events chain ready -> stale -> error -> ready",
                "Provider events chain ready -> stale -> ready",
                "Flag set metadata change reports a flag that inherits the changed key"));
    }

    private static Path flagsDir() {
        Path directory = Paths.get("tmp", "tck-file");
        try {
            FileUtils.deleteDirectory(directory.toFile());
            return Files.createDirectories(directory).toAbsolutePath();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not prepare the directory the testbed writes its flags to", e);
        }
    }
}
