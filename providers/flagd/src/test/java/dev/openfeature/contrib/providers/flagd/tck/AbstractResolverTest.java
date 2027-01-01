package dev.openfeature.contrib.providers.flagd.tck;

import dev.openfeature.contrib.providers.flagd.Config;
import dev.openfeature.contrib.providers.flagd.FlagdOptions;
import dev.openfeature.contrib.providers.flagd.FlagdProvider;
import dev.openfeature.contrib.tools.tck.BackendEndpoint;
import dev.openfeature.contrib.tools.tck.Capability;
import dev.openfeature.contrib.tools.tck.ContainerizedProviderTckTest;
import dev.openfeature.sdk.FeatureProvider;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.apache.commons.io.FileUtils;

/**
 * Shared configuration for running the OpenFeature Provider TCK against the flagd provider.
 *
 * <p>flagd resolves flags in three quite different ways, and all three are worth conforming: RPC
 * evaluates remotely over gRPC, in-process syncs the ruleset and evaluates locally, and file reads
 * the ruleset off the disk. All three share a backend stack; the two gRPC modes differ only in
 * resolver and port, and {@link FileTest} says what the third needs instead.
 */
abstract class AbstractResolverTest extends ContainerizedProviderTckTest implements FlagdTckHarness {

    /** A port nothing listens on; an outage on the Compose stack belongs to the control API. */
    private static final int UNAVAILABLE_PORT = 9999;

    /**
     * gRPC deadline for a provider that is expected to connect.
     *
     * <p>flagd <em>doubles</em> it, and in-process must sync the entire ruleset before it reports
     * ready; 5000 was not enough for that.
     */
    private static final int CONNECTED_DEADLINE_MS = 15000;

    /** gRPC deadline for a dead port; these scenarios assert that the failure is reported promptly. */
    private static final int UNAVAILABLE_DEADLINE_MS = 1000;

    /**
     * Holds every stack's flag directory. Under the module's gitignored {@code tmp/}, cleared once per
     * JVM, so runs do not pile up.
     */
    private static final Path FLAGS_ROOT = emptied(Paths.get("tmp", "tck-flags"));

    private static final AtomicInteger STACKS = new AtomicInteger();

    /** This stack's flag directory; see {@link #flagsDir()}. */
    private Path flagsDir;

    /** Per-scenario option changes recorded by the extension steps; see {@link FlagdTckHarness}. */
    private final List<Consumer<FlagdOptions.FlagdOptionsBuilder>> customizations = new CopyOnWriteArrayList<>();

    /** The resolver under test. */
    protected abstract Config.Resolver resolver();

    /**
     * The container-internal port this mode waits on before the first scenario.
     *
     * <p>The two gRPC resolvers dial it. {@link FileTest} does not, and names flagd's sync listener
     * only because a flagd that is listening is a flagd that has written its flag file.
     */
    protected abstract int backendPort();

    /**
     * {@inheritDoc}
     *
     * <p>The flagd-testbed's own stack, from the {@code test-harness} submodule, so the image tag
     * follows the submodule. It adds an envoy sidecar, which the
     * {@code @targetURI} and {@code @forbidden} extension scenarios connect through; no canonical
     * scenario reaches it.
     */
    @Override
    public File composeFile() {
        return new File("test-harness/docker-compose.yaml");
    }

    /** {@inheritDoc} */
    @Override
    public Map<String, String> composeEnvironment() {
        return Collections.singletonMap("FLAGS_DIR", flagsDir().toString());
    }

    /**
     * The host directory the testbed's Compose file mounts at {@code /flags}, where its launchpad
     * writes the flag file flagd watches.
     *
     * <p>One per harness instance, and so one per stack. Stacks that run side by side would otherwise
     * serve each other's flag changes: the launchpad does not rewrite a file that already has the
     * content it wants, so one stack's {@code /change} stays in force for the other.
     *
     * @return the absolute path, created on first use
     */
    protected synchronized Path flagsDir() {
        if (flagsDir == null) {
            flagsDir = created(FLAGS_ROOT.resolve("stack-" + STACKS.incrementAndGet()));
        }
        return flagsDir;
    }

    /** The testbed's compose file names the flagd service {@code flagd}. */
    @Override
    public String backendService() {
        return "flagd";
    }

    /** The envoy sidecar's two listeners; see {@link #composeFile()}. */
    @Override
    public Map<String, List<Integer>> additionalPorts() {
        return Collections.singletonMap(ENVOY_SERVICE, Arrays.asList(ENVOY_ROUTING_PORT, ENVOY_FORBIDDEN_PORT));
    }

    @Override
    public List<Integer> backendPorts() {
        return Collections.singletonList(backendPort());
    }

    @Override
    public FeatureProvider createProvider(BackendEndpoint endpoint) {
        return new FlagdProvider(adjust(customized(flagSource(baseOptions().deadline(CONNECTED_DEADLINE_MS), endpoint)))
                .build());
    }

    @Override
    public FeatureProvider createUnavailableProvider() {
        return new FlagdProvider(customized(missingFlagSource(baseOptions().deadline(UNAVAILABLE_DEADLINE_MS)))
                .build());
    }

    /**
     * Points the options at the running stack; a resolver that reads no socket overrides this.
     *
     * @param options the options being built, with the connected deadline already set
     * @param endpoint host and mapped ports of the running stack
     * @return the same builder, told where to find the flags
     */
    protected FlagdOptions.FlagdOptionsBuilder flagSource(
            FlagdOptions.FlagdOptionsBuilder options, BackendEndpoint endpoint) {
        return options.host(endpoint.host()).port(endpoint.port(backendPort()));
    }

    /**
     * Points the options at a flag source that is not there, for the {@code @unavailable} scenarios.
     *
     * @param options the options being built, with the short deadline already set
     * @return the same builder, told to look somewhere nothing answers
     */
    protected FlagdOptions.FlagdOptionsBuilder missingFlagSource(FlagdOptions.FlagdOptionsBuilder options) {
        return options.host("localhost").port(UNAVAILABLE_PORT);
    }

    @Override
    public void customize(Consumer<FlagdOptions.FlagdOptionsBuilder> customization) {
        customizations.add(customization);
    }

    @Override
    public void resetCustomizations() {
        customizations.clear();
    }

    @Override
    public BackendEndpoint backendEndpoint() {
        return endpoint();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Each claim is listed, so a capability added to the suite later is not claimed by accident.
     * Two are missing. {@link Capability#REINITIALIZATION}: {@code shutdown()} never clears
     * {@code isInitialized}, so a later {@code initialize()} returns without an error and rebuilds
     * nothing, and the provider answers old or cached flags. Whether it should work again is open in
     * <a href="https://github.com/open-feature/flagd/issues/2048">flagd#2048</a>.
     * {@link Capability#LARGE_INTEGERS} cannot be expressed by the Java SDK. {@link FileTest} claims
     * two fewer, for the reason it gives.
     */
    @Override
    public Set<Capability> capabilities() {
        return EnumSet.of(
                Capability.LIFECYCLE,
                Capability.EVENTS,
                Capability.STALE,
                Capability.CONFIGURATION_CHANGE,
                Capability.UNAVAILABLE_INIT,
                Capability.OBJECT,
                Capability.VARIANTS,
                Capability.DISABLED_FLAGS,
                Capability.NUMERIC_COERCION,
                Capability.STRING_TYPING,
                Capability.FULLY_TYPED_VALUES,
                Capability.TARGETING,
                Capability.STANDARD_REASONS);
    }

    /**
     * Adapts the options once a scenario's customizations are in; a resolver that reads an option
     * differently overrides this.
     *
     * @param builder the options being built, customizations applied
     * @return the same builder
     */
    protected FlagdOptions.FlagdOptionsBuilder adjust(FlagdOptions.FlagdOptionsBuilder builder) {
        return builder;
    }

    private FlagdOptions.FlagdOptionsBuilder customized(FlagdOptions.FlagdOptionsBuilder builder) {
        customizations.forEach(customization -> customization.accept(builder));
        return builder;
    }

    private static Path emptied(Path directory) {
        try {
            FileUtils.deleteDirectory(directory.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not clear the flag directories of an earlier run", e);
        }
        return directory;
    }

    private static Path created(Path directory) {
        try {
            return Files.createDirectories(directory).toAbsolutePath();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not prepare the directory the testbed writes its flags to", e);
        }
    }

    private FlagdOptions.FlagdOptionsBuilder baseOptions() {
        return FlagdOptions.builder()
                .resolverType(resolver())
                .retryGracePeriod(2)
                .retryBackoffMs(500);
    }
}
