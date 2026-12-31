package dev.openfeature.contrib.providers.flagsmith.tck;

import dev.openfeature.contrib.providers.flagsmith.FlagsmithProvider;
import dev.openfeature.contrib.providers.flagsmith.FlagsmithProviderOptions;
import dev.openfeature.contrib.tools.tck.BackendEndpoint;
import dev.openfeature.contrib.tools.tck.Capability;
import dev.openfeature.contrib.tools.tck.ContainerizedProviderTckTest;
import dev.openfeature.sdk.FeatureProvider;
import java.io.File;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The OpenFeature Provider Conformance Suite against the Flagsmith <b>Java</b> provider.
 *
 * <p>The provider evaluates either remotely, against the Edge Proxy, or locally, with its own
 * engine over the environment document; {@link RemoteEvaluationTckTest} and
 * {@link LocalEvaluationTckTest} run the suite once in each mode against the same stack. Both also
 * run the testbed's own Flagsmith features (bucketing, override priority, operators, refresh) when
 * they are on the classpath under {@code extensions/}; each selects the scenarios tagged for its
 * mode, and {@link FlagsmithTckHarness} is what their steps need from it.
 *
 * <p>The backend, and how the four language adoptions compare against it, are documented once in
 * <a href="https://github.com/Flagsmith/flagsmith-tck-testbed">Flagsmith/flagsmith-tck-testbed</a> rather
 * than restated in each adoption.
 */
abstract class AbstractFlagsmithTckTest extends ContainerizedProviderTckTest implements FlagsmithTckHarness {

    /** Fixed by the testbed, because the control API cannot hand connection parameters to a provider. */
    static final String SERVER_SIDE_KEY = "ser.provider-tck-server-key";

    /**
     * Names another testbed image for the Compose stack, e.g. a local build carrying configurations
     * the release does not have yet, as {@code repository[:tag]}. Unset, the stack runs the image of
     * the {@code test-harness} submodule's release.
     */
    static final String IMAGE_VARIABLE = "FLAGSMITH_TESTBED_IMAGE";

    private static final int PROXY_PORT = 8000;

    /** Per-scenario option changes recorded by the extension steps; see {@link FlagsmithTckHarness}. */
    private final List<Consumer<FlagsmithProviderOptions.FlagsmithProviderOptionsBuilder>> customizations =
            new CopyOnWriteArrayList<>();

    /**
     * Sets the mode's options on top of the shared ones.
     *
     * @param options the options builder, with the API key, base URI and boolean handling set
     * @return the same builder
     */
    protected abstract FlagsmithProviderOptions.FlagsmithProviderOptionsBuilder mode(
            FlagsmithProviderOptions.FlagsmithProviderOptionsBuilder options);

    /**
     * {@inheritDoc}
     *
     * <p>The testbed's own stack, from the {@code test-harness} submodule, so the image tag follows
     * the submodule: a checkout of tag {@code vX.Y.Z} runs image {@code X.Y.Z}.
     */
    @Override
    public File composeFile() {
        return new File("test-harness/docker-compose.yaml");
    }

    /** The testbed's compose file names its service {@code flagsmith}. */
    @Override
    public String backendService() {
        return "flagsmith";
    }

    @Override
    public List<Integer> backendPorts() {
        return Collections.singletonList(PROXY_PORT);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Translates {@value #IMAGE_VARIABLE} into the testbed compose file's {@code IMAGE} and
     * {@code VERSION} when it is set; the Compose invocation does not inherit this JVM's environment,
     * so an override has to be handed over explicitly. A reference without a tag runs
     * {@code latest}.
     */
    @Override
    public Map<String, String> composeEnvironment() {
        String image = System.getenv(IMAGE_VARIABLE);
        if (image == null || image.isEmpty()) {
            return Collections.emptyMap();
        }
        int colon = image.lastIndexOf(':');
        boolean tagged = colon > image.lastIndexOf('/');
        Map<String, String> environment = new HashMap<>();
        environment.put("IMAGE", tagged ? image.substring(0, colon) : image);
        environment.put("VERSION", tagged ? image.substring(colon + 1) : "latest");
        return environment;
    }

    @Override
    public FeatureProvider createProvider(BackendEndpoint endpoint) {
        // The Flagsmith SDK appends its own path segments, so baseUri is the API root with a
        // trailing slash: remote evaluation requests "flags/" beneath it, local evaluation
        // "environment-document/".
        String baseUri = String.format("http://%s:%d/api/v1/", endpoint.host(), endpoint.port(PROXY_PORT));
        return new FlagsmithProvider(build(baseUri));
    }

    @Override
    public FeatureProvider createUnavailableProvider() {
        // Pointed at a closed port on localhost, never at the backend under test -- that has to
        // stay up, and simulated outages belong to the control API.
        return new FlagsmithProvider(build("http://localhost:9999/api/v1/"));
    }

    @Override
    public void customize(Consumer<FlagsmithProviderOptions.FlagsmithProviderOptionsBuilder> customization) {
        customizations.add(customization);
    }

    @Override
    public void resetCustomizations() {
        customizations.clear();
    }

    @Override
    public String controlUrl() {
        return "http://" + endpoint().host() + ":" + endpoint().port(controlPort());
    }

    /**
     * {@inheritDoc}
     *
     * <p>A capability is claimed only if all of its scenarios pass and the provider's own code does
     * what it names. The claims hold for the tested configuration, {@code usingBooleanConfigValue}
     * set; the default, where a boolean is whether the flag is enabled, is not tested. Not claimed:
     *
     * <ul>
     *   <li>{@code @lifecycle}, {@code @reinitialization}, {@code @unavailable}: the provider has no
     *       {@code initialize()} of its own, so it never reports that it cannot reach its backend.
     *   <li>{@code @events}, {@code @stale}, {@code @configuration-change}: the provider emits no
     *       events.
     *   <li>{@code @variants}: the provider drops the variant. Flagsmith names the variants of a
     *       multivariate flag and the client returns the name; the testbed's canonical flags are not
     *       multivariate.
     *   <li>{@code @object}: Flagsmith stores a JSON document as text, and the provider returns that
     *       text; the providers in other languages parse it.
     *   <li>{@code @numeric-coercion}: the provider does not convert between integer and float.
     *   <li>{@code @fully-typed-values}: Flagsmith has no float or structure type, so both are
     *       strings.
     *   <li>{@code @standard-reasons}: the provider sets no reason on a successful evaluation.
     *   <li>{@code @large-integers} cannot be expressed in Java.
     * </ul>
     */
    @Override
    public Set<Capability> capabilities() {
        return EnumSet.of(Capability.TARGETING, Capability.DISABLED_FLAGS, Capability.STRING_TYPING);
    }

    private FlagsmithProviderOptions build(String baseUri) {
        FlagsmithProviderOptions.FlagsmithProviderOptionsBuilder options = mode(baseOptions(baseUri));
        customizations.forEach(customization -> customization.accept(options));
        // reapplied after the customizations, so nothing a scenario records can point the provider
        // away from the testbed
        return options.apiKey(SERVER_SIDE_KEY).baseUri(baseUri).build();
    }

    private static FlagsmithProviderOptions.FlagsmithProviderOptionsBuilder baseOptions(String baseUri) {
        // The provider's default baseUri is Flagsmith's hosted API; test traffic must never reach it.
        if (baseUri == null || baseUri.contains("flagsmith.com")) {
            throw new IllegalArgumentException("The TCK must point the provider at the testbed, not " + baseUri);
        }
        return FlagsmithProviderOptions.builder()
                .apiKey(SERVER_SIDE_KEY)
                .baseUri(baseUri)
                // Set explicitly, not left to the default: every canonical flag is seeded enabled,
                // so reading `enabled` instead of feature_state_value would resolve
                // boolean-zero-flag to true -- exactly what the falsy-value scenario catches.
                .usingBooleanConfigValue(true);
    }
}
