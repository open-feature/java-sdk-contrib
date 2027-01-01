package dev.openfeature.contrib.providers.ofrep;

import dev.openfeature.contrib.providers.ofrep.internal.Resolver;
import dev.openfeature.sdk.EvaluationContext;
import dev.openfeature.sdk.FeatureProvider;
import dev.openfeature.sdk.Metadata;
import dev.openfeature.sdk.ProviderEvaluation;
import dev.openfeature.sdk.Value;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;

/**
 * OpenFeature provider for OFREP.
 */
@Slf4j
public final class OfrepProvider implements FeatureProvider {

    private static final String OFREP_PROVIDER = "ofrep";
    private static final long DEFAULT_EXECUTOR_SHUTDOWN_TIMEOUT = 1000;

    private final Resolver ofrepResolver;
    private Executor executor;

    public static OfrepProvider constructProvider() {
        return new OfrepProvider();
    }

    /**
     * Constructs an OfrepProvider with the specified options.
     *
     * @param options The options for configuring the provider.
     * @return An instance of OfrepProvider configured with the provided options.
     * @throws IllegalArgumentException if any of the options are invalid.
     */
    public static OfrepProvider constructProvider(OfrepProviderOptions options) {
        if (!isValidUrl(options.getBaseUrl())) {
            throw new IllegalArgumentException("Invalid base URL: " + options.getBaseUrl());
        }

        if (options.getHeaders() == null) {
            throw new IllegalArgumentException("Headers cannot be null");
        }

        if (options.getRequestTimeout() == null
                || options.getRequestTimeout().isNegative()
                || options.getRequestTimeout().isZero()) {
            throw new IllegalArgumentException("Request timeout must be a positive duration");
        }

        if (options.getConnectTimeout() == null
                || options.getConnectTimeout().isNegative()
                || options.getConnectTimeout().isZero()) {
            throw new IllegalArgumentException("Connect timeout must be a positive duration");
        }

        if (options.getProxySelector() == null) {
            throw new IllegalArgumentException("ProxySelector cannot be null");
        }

        if (options.getExecutor() == null) {
            throw new IllegalArgumentException("Executor cannot be null");
        }

        return new OfrepProvider(options);
    }

    private OfrepProvider() {
        this(new OfrepProviderOptions.Builder().build());
    }

    private OfrepProvider(OfrepProviderOptions options) {
        this.executor = options.getExecutor();
        this.ofrepResolver = new Resolver(
                options.getBaseUrl(),
                options.getHeaders(),
                options.getRequestTimeout(),
                options.getConnectTimeout(),
                options.getProxySelector(),
                options.getExecutor());
    }

    @Override
    public Metadata getMetadata() {
        return () -> OFREP_PROVIDER;
    }

    @Override
    public void shutdown() {
        if (executor instanceof ExecutorService) {
            ExecutorService executorService = (ExecutorService) executor;
            try {
                executorService.shutdown();

                if (!executorService.awaitTermination(DEFAULT_EXECUTOR_SHUTDOWN_TIMEOUT, TimeUnit.MILLISECONDS)) {
                    executorService.shutdownNow();
                    if (!executorService.awaitTermination(DEFAULT_EXECUTOR_SHUTDOWN_TIMEOUT, TimeUnit.MILLISECONDS)) {
                        log.error("Provider couldn't shutdown gracefully.");
                    }
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public ProviderEvaluation<Boolean> getBooleanEvaluation(String key, Boolean defaultValue, EvaluationContext ctx) {
        return ofrepResolver.resolveBoolean(key, defaultValue, ctx);
    }

    @Override
    public ProviderEvaluation<String> getStringEvaluation(String key, String defaultValue, EvaluationContext ctx) {
        return ofrepResolver.resolveString(key, defaultValue, ctx);
    }

    @Override
    public ProviderEvaluation<Integer> getIntegerEvaluation(String key, Integer defaultValue, EvaluationContext ctx) {
        return ofrepResolver.resolveInteger(key, defaultValue, ctx);
    }

    @Override
    public ProviderEvaluation<Double> getDoubleEvaluation(String key, Double defaultValue, EvaluationContext ctx) {
        return ofrepResolver.resolveDouble(key, defaultValue, ctx);
    }

    @Override
    public ProviderEvaluation<Value> getObjectEvaluation(String key, Value defaultValue, EvaluationContext ctx) {
        return ofrepResolver.resolveObject(key, defaultValue, ctx);
    }

    /**
     * Checks that the URL is an absolute http(s) URL with a host. The host is not checked against
     * the list of public top-level domains, so names such as {@code flagd.default.svc} or
     * {@code flagd.default.svc.cluster.local} are accepted.
     */
    private static boolean isValidUrl(String url) {
        if (url == null) {
            return false;
        }
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            return false;
        }
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            return false;
        }
        // getHost() is null when the authority is missing or is not a valid host and port.
        return uri.getHost() != null && uri.getPort() <= 65535;
    }
}
