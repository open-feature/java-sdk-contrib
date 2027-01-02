package dev.openfeature.contrib.tools.flagd.testcontainer;

import dev.openfeature.contrib.providers.flagd.Config;
import dev.openfeature.contrib.providers.flagd.FlagdOptions;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Where a flagd container can be reached from a particular vantage point: either the test host
 * ({@link FlagdContainer#getConnection()}) or another container on the same Docker network
 * ({@link FlagdContainer#getNetworkConnection()}).
 */
public final class FlagdConnection {

    /** Environment variable the flagd provider reads its resolver from. */
    public static final String RESOLVER_ENV_VAR = "FLAGD_RESOLVER";

    /** Environment variable the flagd provider reads its host from. */
    public static final String HOST_ENV_VAR = "FLAGD_HOST";

    /** Environment variable the flagd provider reads its port from. */
    public static final String PORT_ENV_VAR = "FLAGD_PORT";

    /** Environment variable an in-process flagd provider prefers over {@code FLAGD_PORT}. */
    public static final String SYNC_PORT_ENV_VAR = "FLAGD_SYNC_PORT";

    /** Environment variable the flagd provider reads whether to use TLS from. */
    public static final String TLS_ENV_VAR = "FLAGD_TLS";

    /** Environment variable the flagd provider reads the trusted certificate path from. */
    public static final String SERVER_CERT_PATH_ENV_VAR = "FLAGD_SERVER_CERT_PATH";

    /** Environment variable the flagd provider reads the flag source selector from. */
    public static final String SOURCE_SELECTOR_ENV_VAR = "FLAGD_SOURCE_SELECTOR";

    /**
     * Environment variable the flagd provider reads an offline flag file from, which turns an
     * in-process provider into a file provider unless it is empty.
     */
    public static final String OFFLINE_FLAG_SOURCE_PATH_ENV_VAR = "FLAGD_OFFLINE_FLAG_SOURCE_PATH";

    private final String host;
    private final int evaluationPort;
    private final int managementPort;
    private final int syncPort;
    private final int ofrepPort;
    private final boolean tls;
    private final String serverCertPath;
    private final String sourceSelector;

    FlagdConnection(
            String host,
            int evaluationPort,
            int managementPort,
            int syncPort,
            int ofrepPort,
            boolean tls,
            String serverCertPath,
            String sourceSelector) {
        this.host = host;
        this.evaluationPort = evaluationPort;
        this.managementPort = managementPort;
        this.syncPort = syncPort;
        this.ofrepPort = ofrepPort;
        this.tls = tls;
        this.serverCertPath = serverCertPath;
        this.sourceSelector = sourceSelector;
    }

    /**
     * Returns the host flagd is reachable on.
     *
     * @return the host name or network alias
     */
    public String getHost() {
        return host;
    }

    /**
     * Returns the port of the flag evaluation service, for RPC providers.
     *
     * @return the evaluation port
     */
    public int getEvaluationPort() {
        return evaluationPort;
    }

    /**
     * Returns the port of the management service (health, readiness and metrics).
     *
     * @return the management port
     */
    public int getManagementPort() {
        return managementPort;
    }

    /**
     * Returns the port of the flag sync service, for in-process providers.
     *
     * @return the sync port
     */
    public int getSyncPort() {
        return syncPort;
    }

    /**
     * Returns the port of the OFREP service.
     *
     * @return the OFREP port
     */
    public int getOfrepPort() {
        return ofrepPort;
    }

    /**
     * Returns whether the evaluation and sync services are served over TLS. The management and OFREP
     * services are always plain HTTP.
     *
     * @return true if TLS is enabled
     */
    public boolean isTls() {
        return tls;
    }

    /**
     * Returns the path of the certificate a client should trust, as seen from this connection's
     * vantage point.
     *
     * @return the certificate path, or null if TLS is disabled or the path is unknown
     */
    public String getServerCertPath() {
        return serverCertPath;
    }

    /**
     * Returns a copy of this connection with the given trusted certificate path, e.g. where an
     * application container has the certificate mounted.
     *
     * @param path the certificate path
     * @return a new connection
     */
    public FlagdConnection withServerCertPath(String path) {
        return new FlagdConnection(
                host, evaluationPort, managementPort, syncPort, ofrepPort, tls, path, sourceSelector);
    }

    /**
     * Returns the selector that restricts which flag source a provider receives.
     *
     * @return the selector, or null to receive every source
     */
    public String getSourceSelector() {
        return sourceSelector;
    }

    /**
     * Returns a copy of this connection that selects the given flag source, typically one of {@link
     * FlagdContainer#getSourceSelectors()}.
     *
     * @param selector the source selector
     * @return a new connection
     */
    public FlagdConnection withSourceSelector(String selector) {
        return new FlagdConnection(
                host, evaluationPort, managementPort, syncPort, ofrepPort, tls, serverCertPath, selector);
    }

    /**
     * Returns the port a provider using the given resolver connects to.
     *
     * @param resolver the provider's resolver
     * @return the evaluation port for {@link Config.Resolver#RPC}, the sync port for {@link
     *     Config.Resolver#IN_PROCESS}
     * @throws IllegalArgumentException for {@link Config.Resolver#FILE}, which reads a local file
     *     instead of connecting to flagd
     */
    public int getPort(Config.Resolver resolver) {
        switch (resolver) {
            case RPC:
                return evaluationPort;
            case IN_PROCESS:
                return syncPort;
            default:
                throw new IllegalArgumentException("the " + resolver + " resolver does not connect to flagd");
        }
    }

    /**
     * Returns the base URL of the flag evaluation service, which also accepts Connect requests over
     * HTTP, e.g. {@code https://localhost:32768}.
     *
     * @return the evaluation base URL
     */
    public String getEvaluationEndpoint() {
        return (tls ? "https://" : "http://") + authority(evaluationPort);
    }

    /**
     * Returns the base URL of the OFREP service, e.g. {@code http://localhost:32768}.
     *
     * @return the OFREP base URL
     */
    public String getOfrepEndpoint() {
        return "http://" + authority(ofrepPort);
    }

    /**
     * Returns the environment variables that point a flagd provider at this connection, for
     * example to pass to an application container with {@code withEnv(...)}.
     *
     * @param resolver the resolver the provider should use, {@link Config.Resolver#RPC} or {@link
     *     Config.Resolver#IN_PROCESS}
     * @return {@code FLAGD_RESOLVER}, {@code FLAGD_HOST}, {@code FLAGD_PORT} and {@code FLAGD_TLS};
     *     {@code FLAGD_SYNC_PORT} and an empty {@code FLAGD_OFFLINE_FLAG_SOURCE_PATH} for {@link
     *     Config.Resolver#IN_PROCESS}; {@code FLAGD_SERVER_CERT_PATH} when TLS is enabled and the
     *     path is known; {@code FLAGD_SOURCE_SELECTOR} when a selector is set. {@code FLAGD_TLS} and
     *     the empty offline path are set so they override values already in the application's
     *     environment.
     * @throws IllegalArgumentException for {@link Config.Resolver#FILE}
     */
    public Map<String, String> toEnv(Config.Resolver resolver) {
        Map<String, String> env = new LinkedHashMap<>();
        env.put(RESOLVER_ENV_VAR, resolver.asString());
        env.put(HOST_ENV_VAR, host);
        env.put(PORT_ENV_VAR, String.valueOf(getPort(resolver)));
        if (resolver == Config.Resolver.IN_PROCESS) {
            env.put(SYNC_PORT_ENV_VAR, String.valueOf(syncPort));
            env.put(OFFLINE_FLAG_SOURCE_PATH_ENV_VAR, "");
        }
        env.put(TLS_ENV_VAR, String.valueOf(tls));
        if (tls && serverCertPath != null) {
            env.put(SERVER_CERT_PATH_ENV_VAR, serverCertPath);
        }
        if (sourceSelector != null) {
            env.put(SOURCE_SELECTOR_ENV_VAR, sourceSelector);
        }
        return Collections.unmodifiableMap(env);
    }

    /**
     * Returns a {@link FlagdOptions} builder that points a flagd provider at this connection, for a
     * provider created in the test JVM. Further options can be set before building.
     *
     * <pre>{@code
     * FlagdProvider provider = new FlagdProvider(
     *         flagd.getConnection().toFlagdOptions(Config.Resolver.RPC).build());
     * }</pre>
     *
     * <p>The resolver, host, port, TLS, certificate path and selector are always set, and the target
     * URI and socket path cleared, so values in the test JVM's {@code FLAGD_*} environment variables
     * do not override them. The provider still reads {@code FLAGD_OFFLINE_FLAG_SOURCE_PATH}, which
     * would silently turn an in-process provider into a file provider, so for {@link
     * Config.Resolver#IN_PROCESS} it must be unset or empty in the test JVM.
     *
     * @param resolver the resolver the provider should use, {@link Config.Resolver#RPC} or {@link
     *     Config.Resolver#IN_PROCESS}
     * @return a builder with the connection options set
     * @throws IllegalArgumentException for {@link Config.Resolver#FILE}
     * @throws IllegalStateException for {@link Config.Resolver#IN_PROCESS} when {@code
     *     FLAGD_OFFLINE_FLAG_SOURCE_PATH} is set in the test JVM's environment
     */
    public FlagdOptions.FlagdOptionsBuilder toFlagdOptions(Config.Resolver resolver) {
        // the provider's builder reads this whenever no offline path is set, so it can't be cleared here
        String offlinePath = System.getenv(OFFLINE_FLAG_SOURCE_PATH_ENV_VAR);
        if (resolver == Config.Resolver.IN_PROCESS && offlinePath != null && !offlinePath.isEmpty()) {
            throw new IllegalStateException(OFFLINE_FLAG_SOURCE_PATH_ENV_VAR
                    + " is set, which would turn the in-process provider into a file provider: " + offlinePath);
        }
        return FlagdOptions.builder()
                .port(getPort(resolver))
                .resolverType(resolver)
                .host(host)
                .tls(tls)
                .certPath(tls ? serverCertPath : null)
                .selector(sourceSelector)
                // either would take priority over host and port
                .targetUri(null)
                .socketPath(null);
    }

    // an IPv6 literal must be bracketed to be a valid URL authority
    private String authority(int port) {
        boolean ipv6 = host.indexOf(':') >= 0 && !host.startsWith("[");
        return (ipv6 ? "[" + host + "]" : host) + ":" + port;
    }

    @Override
    public String toString() {
        return "FlagdConnection{host=" + host + ", evaluationPort=" + evaluationPort + ", managementPort="
                + managementPort + ", syncPort=" + syncPort + ", ofrepPort=" + ofrepPort + ", tls=" + tls
                + ", serverCertPath=" + serverCertPath + ", sourceSelector=" + sourceSelector + "}";
    }
}
