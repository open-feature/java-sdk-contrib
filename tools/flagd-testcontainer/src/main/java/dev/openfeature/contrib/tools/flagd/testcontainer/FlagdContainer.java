package dev.openfeature.contrib.tools.flagd.testcontainer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Testcontainers implementation for <a href="https://flagd.dev">flagd</a>.
 *
 * <p>Flag definitions are copied into the container and served by flagd's file sync, so they can
 * be replaced at runtime with {@link #updateFlags(String)}. Remote sources (http, grpc, etc.) can
 * be added with {@link #withFlagSource(String)}.
 *
 * <pre>{@code
 * try (FlagdContainer flagd = new FlagdContainer().withFlagsFromClasspath("flags.json")) {
 *     flagd.start();
 *     FlagdProvider provider = new FlagdProvider(
 *             flagd.getConnection().toFlagdOptions(Config.Resolver.RPC).build());
 * }
 * }</pre>
 */
public class FlagdContainer extends GenericContainer<FlagdContainer> {

    /** The default flagd image name used in the no-arg constructor. This module is tested against this container. */
    public static final DockerImageName DEFAULT_IMAGE_NAME = DockerImageName.parse("ghcr.io/open-feature/flagd");

    /** The flagd image version tag used in the no-arg constructor. This module is tested against this version. */
    public static final String DEFAULT_TAG = "v0.18.1";

    /** Port of the flag evaluation service (gRPC and Connect/HTTP). */
    public static final int EVALUATION_PORT = 8013;

    /** Port of the management service (health, readiness and metrics). */
    public static final int MANAGEMENT_PORT = 8014;

    /** Port of the flag sync service used by in-process providers. */
    public static final int SYNC_PORT = 8015;

    /** Port of the OFREP service. */
    public static final int OFREP_PORT = 8016;

    // Fixed, non-configurable path inside the container that files are copied into if withFlags*,
    // updateFlags and withTls are used.
    private static final String FLAGS_DIR = "/etc/flagd/";
    // Fixed, non-configurable path inside the container that withTls copies the caller's certificate
    // to. It is not a default: no certificate is provided, and the path is only used when TLS is
    // enabled through withTls.
    private static final String TLS_CERT_PATH = FLAGS_DIR + "tls/server-cert.pem";
    // Fixed, non-configurable path inside the container that withTls copies the caller's private key
    // to. It is not a default: no key is provided, and the path is only used when TLS is enabled
    // through withTls.
    private static final String TLS_KEY_PATH = FLAGS_DIR + "tls/server-key.pem";
    // rw-r--r--: flagd runs as a non-root user and must be able to read every file copied in,
    // whatever the host file's own mode
    private static final int READABLE_FILE_MODE = 0b110_100_100;

    private final List<String> sources = new ArrayList<>();
    private final Map<String, String> contextValues = new LinkedHashMap<>();
    private final Map<String, String> contextFromHeaders = new LinkedHashMap<>();
    private final List<String> extraArgs = new ArrayList<>();
    private int flagFileCount = 0;
    private Path tlsCertPath;

    /** Creates a container from the default flagd image. */
    public FlagdContainer() {
        this(DEFAULT_IMAGE_NAME.withTag(DEFAULT_TAG));
    }

    /**
     * Creates a container from the given flagd image.
     *
     * @param dockerImageName the full image name, e.g. {@code ghcr.io/open-feature/flagd:v0.18.1}
     */
    public FlagdContainer(String dockerImageName) {
        this(DockerImageName.parse(dockerImageName));
    }

    /**
     * Creates a container from the given flagd image.
     *
     * @param dockerImageName the image; must be compatible with {@code ghcr.io/open-feature/flagd}
     */
    public FlagdContainer(DockerImageName dockerImageName) {
        super(dockerImageName);
        dockerImageName.assertCompatibleWith(DEFAULT_IMAGE_NAME);
        withExposedPorts(EVALUATION_PORT, MANAGEMENT_PORT, SYNC_PORT, OFREP_PORT);
        waitingFor(Wait.forHttp("/readyz").forPort(MANAGEMENT_PORT).forStatusCode(200));
    }

    /**
     * Serves the given flag definition JSON.
     *
     * @param flagsJson a flagd flag definition document
     * @return this container
     */
    public FlagdContainer withFlags(String flagsJson) {
        return withFlagFile(Transferable.of(flagsJson.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Serves the flag definition from the given classpath resource.
     *
     * @param resourcePath the classpath resource path
     * @return this container
     */
    public FlagdContainer withFlagsFromClasspath(String resourcePath) {
        return withFlagFile(MountableFile.forClasspathResource(resourcePath, READABLE_FILE_MODE));
    }

    /**
     * Serves the flag definition from the given host file.
     *
     * @param path the host file path
     * @return this container
     */
    public FlagdContainer withFlagsFromFile(Path path) {
        return withFlagFile(MountableFile.forHostPath(path, READABLE_FILE_MODE));
    }

    /**
     * Adds a flag source URI, passed to flagd as {@code --uri}. Use this for sources that are not
     * files in the container, such as {@code https://...} or {@code grpc://...}.
     *
     * @param uri the flag source URI
     * @return this container
     */
    public FlagdContainer withFlagSource(String uri) {
        sources.add(uri);
        return this;
    }

    /**
     * Serves the evaluation and sync services over TLS. The management and OFREP services stay on
     * plain HTTP; this is flagd's behaviour, not this module's.
     *
     * <p>The certificate must be valid for the host clients connect to, typically {@code localhost}
     * from the test host and the network alias from other containers. For a self-signed
     * certificate, clients trust the certificate itself.
     *
     * @param certPath the host path of the PEM server certificate
     * @param keyPath the host path of the PEM private key
     * @return this container
     */
    public FlagdContainer withTls(Path certPath, Path keyPath) {
        this.tlsCertPath = certPath.toAbsolutePath();
        withCopyFileToContainer(MountableFile.forHostPath(certPath, READABLE_FILE_MODE), TLS_CERT_PATH);
        return withCopyFileToContainer(MountableFile.forHostPath(keyPath, READABLE_FILE_MODE), TLS_KEY_PATH);
    }

    /**
     * Adds a static value to the evaluation context of every evaluation, passed to flagd as {@code
     * --context-value}.
     *
     * @param key the context key
     * @param value the context value
     * @return this container
     * @throws IllegalArgumentException if flagd cannot receive the pair intact, see {@link
     *     #withContextFromHeader(String, String)}
     */
    public FlagdContainer withContextValue(String key, String value) {
        checkMapEntry(key, value);
        contextValues.put(key, value);
        return this;
    }

    /**
     * Maps a request header into the evaluation context, passed to flagd as {@code
     * --context-from-header}.
     *
     * @param header the request header name
     * @param contextKey the context key its value is stored under
     * @return this container
     * @throws IllegalArgumentException if flagd cannot receive the pair intact: the first argument
     *     contains {@code =} or starts with {@code [} or {@code ]}, the second ends with whitespace,
     *     {@code [} or {@code ]}, either contains a CRLF, or the second contains no {@code =} and the
     *     first starts or the second ends with {@code "}
     */
    public FlagdContainer withContextFromHeader(String header, String contextKey) {
        checkMapEntry(header, contextKey);
        contextFromHeaders.put(header, contextKey);
        return this;
    }

    /**
     * Appends raw arguments to the {@code flagd start} command, for options without a dedicated
     * method, e.g. {@code withFlagdArgs("--stream-deadline", "30s")}. Do not use it to change the
     * service ports; the accessors assume flagd's defaults.
     *
     * @param args the arguments
     * @return this container
     */
    public FlagdContainer withFlagdArgs(String... args) {
        Collections.addAll(extraArgs, args);
        return this;
    }

    /**
     * Returns whether the evaluation and sync services are served over TLS.
     *
     * @return true if {@link #withTls(Path, Path)} was used
     */
    public boolean isTlsEnabled() {
        return tlsCertPath != null;
    }

    /**
     * Returns the static evaluation context values flagd is started with.
     *
     * @return the {@code --context-value} entries
     */
    public Map<String, String> getContextValues() {
        return Collections.unmodifiableMap(contextValues);
    }

    /**
     * Returns the header-to-context mappings flagd is started with.
     *
     * @return the {@code --context-from-header} entries, keyed by header name
     */
    public Map<String, String> getContextFromHeaders() {
        return Collections.unmodifiableMap(contextFromHeaders);
    }

    /**
     * Replaces the flags of a running container. flagd picks the change up through its file watcher,
     * so the new definition is served shortly after this returns, not immediately.
     *
     * <p>Only applies to containers configured with exactly one file source.
     *
     * @param flagsJson a flagd flag definition document
     */
    public void updateFlags(String flagsJson) {
        if (flagFileCount != 1) {
            throw new IllegalStateException(
                    "updateFlags requires exactly one file flag source, found " + flagFileCount);
        }
        copyFileToContainer(Transferable.of(flagsJson.getBytes(StandardCharsets.UTF_8)), flagFilePath(0));
    }

    /**
     * Returns the mapped host port of the flag evaluation service, for RPC providers.
     *
     * @return the mapped evaluation port
     */
    public int getEvaluationPort() {
        return getMappedPort(EVALUATION_PORT);
    }

    /**
     * Returns the mapped host port of the management service.
     *
     * @return the mapped management port
     */
    public int getManagementPort() {
        return getMappedPort(MANAGEMENT_PORT);
    }

    /**
     * Returns the mapped host port of the flag sync service, for in-process providers.
     *
     * @return the mapped sync port
     */
    public int getSyncPort() {
        return getMappedPort(SYNC_PORT);
    }

    /**
     * Returns the mapped host port of the OFREP service.
     *
     * @return the mapped OFREP port
     */
    public int getOfrepPort() {
        return getMappedPort(OFREP_PORT);
    }

    /**
     * Returns the base URL of the OFREP service, e.g. {@code http://localhost:32768}.
     *
     * @return the OFREP base URL
     */
    public String getOfrepEndpoint() {
        return getConnection().getOfrepEndpoint();
    }

    /**
     * Returns where flagd is reachable from the test host, using the mapped ports. Use this to
     * configure a provider running in the test JVM.
     *
     * @return the host-side connection
     */
    public FlagdConnection getConnection() {
        return new FlagdConnection(
                getHost(),
                getMappedPort(EVALUATION_PORT),
                getMappedPort(MANAGEMENT_PORT),
                getMappedPort(SYNC_PORT),
                getMappedPort(OFREP_PORT),
                isTlsEnabled(),
                isTlsEnabled() ? tlsCertPath.toString() : null,
                null);
    }

    /**
     * Returns where flagd is reachable from another container on the same Docker network, using the
     * most recently added network alias and the container-internal ports. Use this to configure an
     * application container, e.g. {@code app.withEnv(flagd.getNetworkConnection().toEnv(...))}.
     *
     * <p>Does not require the container to be started. With TLS, the certificate path is not set,
     * since only the caller knows where the application container has the certificate; add it with
     * {@link FlagdConnection#withServerCertPath(String)}.
     *
     * @return the in-network connection
     * @throws IllegalStateException if the container has no network
     */
    public FlagdConnection getNetworkConnection() {
        List<String> aliases = getNetworkAliases();
        if (getNetwork() == null || aliases.isEmpty()) {
            throw new IllegalStateException("flagd has no network; use withNetwork and withNetworkAliases");
        }
        return new FlagdConnection(
                aliases.get(aliases.size() - 1),
                EVALUATION_PORT,
                MANAGEMENT_PORT,
                SYNC_PORT,
                OFREP_PORT,
                isTlsEnabled(),
                null,
                null);
    }

    /**
     * Returns the flag source URIs flagd is started with, in the order they were added.
     *
     * @return the {@code --uri} values
     */
    public List<String> getFlagSources() {
        return Collections.unmodifiableList(sources);
    }

    /**
     * Returns the selector that picks each flag source, in the order they were added, for
     * in-process providers ({@code FLAGD_SOURCE_SELECTOR}) or the {@code Flagd-Selector} header.
     * flagd names a file source by its path without the {@code file:} prefix and any other source
     * by its URI.
     *
     * @return the selector of each source
     */
    public List<String> getSourceSelectors() {
        List<String> selectors = new ArrayList<>(sources.size());
        for (String source : sources) {
            selectors.add(source.startsWith("file:") ? source.substring("file:".length()) : source);
        }
        return Collections.unmodifiableList(selectors);
    }

    @Override
    protected void configure() {
        if (sources.isEmpty()) {
            throw new IllegalStateException("flagd needs at least one flag source; use withFlags* or withFlagSource");
        }
        List<String> command = new ArrayList<>();
        command.add("start");
        for (String source : sources) {
            command.add("--uri");
            command.add(csvField(source));
        }
        if (isTlsEnabled()) {
            Collections.addAll(command, "--server-cert-path", TLS_CERT_PATH, "--server-key-path", TLS_KEY_PATH);
        }
        contextValues.forEach((key, value) -> Collections.addAll(command, "--context-value", mapEntry(key, value)));
        contextFromHeaders.forEach(
                (header, key) -> Collections.addAll(command, "--context-from-header", mapEntry(header, key)));
        command.addAll(extraArgs);
        setCommand(command.toArray(new String[0]));
    }

    private FlagdContainer withFlagFile(Transferable file) {
        String path = flagFilePath(flagFileCount++);
        withCopyToContainer(file, path);
        return withFlagSource("file:" + path);
    }

    private FlagdContainer withFlagFile(MountableFile file) {
        String path = flagFilePath(flagFileCount++);
        withCopyFileToContainer(file, path);
        return withFlagSource("file:" + path);
    }

    private static String flagFilePath(int index) {
        return FLAGS_DIR + "flags-" + index + ".json";
    }

    // flagd parses --uri as CSV, so a value containing a comma, quote or line break is quoted to stay
    // a single entry; other values are passed through unchanged
    private static String csvField(String value) {
        if (value.chars().noneMatch(c -> c == ',' || c == '"' || c == '\n' || c == '\r')) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    // flagd's map flags take an entry with exactly one '=' as is, apart from trimming quotes at either
    // end, and parse an entry with more than one '=' as CSV
    private static String mapEntry(String key, String value) {
        String entry = key + "=" + value;
        return value.indexOf('=') < 0 ? entry : csvField(entry);
    }

    // flagd re-reads its map flags from their serialized form, [k1=v1,k2=v2], which drops whitespace
    // and brackets at either end, and Go's CSV reader turns CRLF into LF; entries are serialized in
    // random order, so any key may come first and any value last
    private static void checkMapEntry(String key, String value) {
        if (key.indexOf('=') >= 0) {
            throw new IllegalArgumentException("flagd splits a context entry at its first '=': " + key);
        }
        if (value.indexOf('=') < 0 && (key.startsWith("\"") || value.endsWith("\""))) {
            throw new IllegalArgumentException(
                    "flagd trims a leading or trailing '\"' from a context entry: " + key + "=" + value);
        }
        if (startsWithBracket(key) || endsWithBracket(value) || endsWithWhitespace(value)) {
            throw new IllegalArgumentException(
                    "flagd trims brackets at either end, and trailing whitespace, from a context entry: " + key + "="
                            + value);
        }
        if (key.contains("\r\n") || value.contains("\r\n")) {
            throw new IllegalArgumentException("flagd turns CRLF into LF in a context entry: " + key + "=" + value);
        }
    }

    // flagd trims every '[' and ']' at either end, not just the pair it serialized
    private static boolean startsWithBracket(String key) {
        return key.startsWith("[") || key.startsWith("]");
    }

    private static boolean endsWithBracket(String value) {
        return value.endsWith("[") || value.endsWith("]");
    }

    // matches Go's unicode.IsSpace, which flagd trims with
    private static boolean endsWithWhitespace(String value) {
        if (value.isEmpty()) {
            return false;
        }
        char last = value.charAt(value.length() - 1);
        return Character.isWhitespace(last) || Character.isSpaceChar(last) || last == '\u0085';
    }
}
