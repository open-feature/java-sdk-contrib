# flagd Testcontainer

A [Testcontainers](https://java.testcontainers.org/) module that runs [flagd](https://flagd.dev) in Docker for integration tests.

## Installation

```xml
<dependency>
    <groupId>dev.openfeature.contrib.tools</groupId>
    <artifactId>flagd-testcontainer</artifactId>
    <version>0.0.1</version> <!--x-release-please-version -->
    <scope>test</scope>
</dependency>
```

The module depends on the flagd provider (`dev.openfeature.contrib.providers:flagd`), whose `Config.Resolver` and `FlagdOptions` it uses to describe connections.

## Usage

Give the container at least one flag source, start it, and point your provider at it.

```java
try (FlagdContainer flagd = new FlagdContainer().withFlagsFromClasspath("flags.json")) {
    flagd.start();

    FlagdProvider provider = new FlagdProvider(
            flagd.getConnection().toFlagdOptions(Config.Resolver.RPC).build());
}
```

With JUnit 5 and `org.testcontainers:testcontainers-junit-jupiter`:

```java
@Testcontainers
class MyTest {
    @Container
    static FlagdContainer flagd = new FlagdContainer().withFlagsFromClasspath("flags.json");
}
```

### Flag sources

| Method | Source |
| --- | --- |
| `withFlagsFromClasspath(String)` | a classpath resource |
| `withFlagsFromFile(Path)` | a file on the host |
| `withFlags(String)` | a flag definition JSON string |
| `withFlagSource(String)` | any flagd `--uri`, e.g. `https://...` or `grpc://...` |

Sources can be combined. File-based sources are copied into the container, not bind-mounted.

### Changing flags at runtime

With exactly one file-based source, `updateFlags(String)` replaces the flag definition in the running container.
flagd picks the change up through its file watcher, so wait for it (for example with Awaitility) rather than asserting immediately.

```java
flagd.updateFlags(newFlagsJson);
```

### Ports

| Service | Container port | Accessor |
| --- | --- | --- |
| Evaluation (gRPC / Connect), for RPC providers | 8013 | `getEvaluationPort()` |
| Management (health, metrics) | 8014 | `getManagementPort()` |
| Sync, for in-process providers | 8015 | `getSyncPort()` |
| OFREP | 8016 | `getOfrepPort()`, `getOfrepEndpoint()` |

The container is ready once flagd's `/readyz` endpoint answers on the management port.

### Connecting an application

`FlagdConnection` describes where flagd is reachable from, and how, so an application can be configured from it rather than from hard-coded ports.

| Accessor | Vantage point | Host and ports |
| --- | --- | --- |
| `getConnection()` | the test host (the test JVM, a process it launches) | `getHost()` and mapped ports |
| `getNetworkConnection()` | another container on the same Docker network | the last network alias and container ports |

For a provider created in the test JVM, `toFlagdOptions(Config.Resolver)` returns a `FlagdOptions` builder with the resolver, host, port, TLS, certificate path and selector set.
They are always set, and the target URI and socket path cleared, so `FLAGD_*` variables in the test JVM's environment don't override them, and further options can be added before `build()`.
The provider still reads `FLAGD_OFFLINE_FLAG_SOURCE_PATH`, which would silently turn an in-process provider into a file provider, so `toFlagdOptions(Config.Resolver.IN_PROCESS)` throws an `IllegalStateException` when it is set in the test JVM.

For an application in another container, `toEnv(Config.Resolver)` returns the environment variables the flagd provider reads:

- `FLAGD_RESOLVER`, `FLAGD_HOST` and `FLAGD_PORT`: the evaluation port for `RPC`, the sync port for `IN_PROCESS`
- `FLAGD_SYNC_PORT` for `IN_PROCESS`, which the provider prefers over `FLAGD_PORT`
- `FLAGD_OFFLINE_FLAG_SOURCE_PATH` for `IN_PROCESS`, set empty so that an inherited value can't turn the provider into a file provider
- `FLAGD_TLS`, set to `true` or `false` so that it overrides any value already in the application's environment
- `FLAGD_SERVER_CERT_PATH` when TLS is enabled and the path is known
- `FLAGD_SOURCE_SELECTOR` when a selector is set

`FLAGD_TARGET_URI` and `FLAGD_SOCKET_PATH` take priority over host and port, and can't be cleared with an empty value, so don't set them in the application container.

```java
Network network = Network.newNetwork();
FlagdContainer flagd = new FlagdContainer()
        .withFlagsFromClasspath("flags.json")
        .withNetwork(network)
        .withNetworkAliases("flagd");

GenericContainer<?> app = new GenericContainer<>("my-app:latest")
        .withNetwork(network)
        .withEnv(flagd.getNetworkConnection().toEnv(Config.Resolver.IN_PROCESS))
        .dependsOn(flagd);
```

`getEvaluationEndpoint()` and `getOfrepEndpoint()` return base URLs with the right scheme, and `getFlagSources()`, `isTlsEnabled()`, `getContextValues()` and `getContextFromHeaders()` report how the container was configured.

### Selecting a flag source

With several sources, an in-process provider can sync just one of them.
`getSourceSelectors()` returns the selector of each source, in the order they were added. flagd names a file source by its path without `file:`, so these differ from `getFlagSources()`.

```java
String selector = flagd.getSourceSelectors().get(1);
flagd.getConnection().withSourceSelector(selector).toFlagdOptions(Config.Resolver.IN_PROCESS); // sets the selector
```

### TLS

```java
new FlagdContainer()
        .withFlagsFromClasspath("flags.json")
        .withTls(Paths.get("server-cert.pem"), Paths.get("server-key.pem"));
```

flagd serves the evaluation and sync services over TLS; the management and OFREP services stay on plain HTTP.
The certificate must be valid for the name clients use: `getHost()` from the test host, the network alias from other containers.
`getHost()` is usually `localhost`, but with a remote Docker host, as in some CI environments, it is that host's name or IP address.

From the test host, `getConnection()` sets `FLAGD_SERVER_CERT_PATH` to the certificate you passed in.
From another container, only you know where that container has the certificate, so add it:

```java
flagd.getNetworkConnection().withServerCertPath("/certs/ca.pem").toEnv(Config.Resolver.RPC);
```

#### Creating a test certificate and key

A self-signed certificate is enough for tests. The client trusts the certificate itself, so no separate CA is needed.
List every name clients connect with as a subject alternative name. Hostname verification checks these, not the common name.

```bash
mkdir -p src/test/resources/tls
openssl req -x509 -newkey rsa:2048 -nodes -days 36500 \
  -keyout src/test/resources/tls/server-key.pem \
  -out src/test/resources/tls/server-cert.pem \
  -subj "/CN=flagd-test" \
  -addext "subjectAltName=DNS:localhost,DNS:flagd,IP:127.0.0.1"
```

- `-nodes` leaves the key unencrypted, which flagd requires.
- `DNS:flagd` must match the alias given to `withNetworkAliases`; add one entry per alias.
- If `getHost()` is not `localhost` in your environment, add its value too, as `DNS:` for a name or `IP:` for an address.
- Requires OpenSSL 1.1.1 or later for `-addext`. Run `openssl x509 -in src/test/resources/tls/server-cert.pem -noout -ext subjectAltName` to check the names.
- The long validity keeps committed test fixtures from expiring. Use this key for tests only.

Then point flagd and the provider at the files:

```java
Path cert = Paths.get("src/test/resources/tls/server-cert.pem");
Path key = Paths.get("src/test/resources/tls/server-key.pem");

FlagdContainer flagd = new FlagdContainer()
        .withFlagsFromClasspath("flags.json")
        .withTls(cert, key);
flagd.start();

// TLS and the certificate path come from the container
FlagdProvider provider = new FlagdProvider(
        flagd.getConnection().toFlagdOptions(Config.Resolver.RPC).build());
```

### Evaluation context

```java
new FlagdContainer()
        .withFlagsFromClasspath("flags.json")
        .withContextValue("env", "test")           // --context-value, added to every evaluation
        .withContextFromHeader("X-Tier", "tier");  // --context-from-header, request header to context key
```

Values are encoded so that flagd receives them unchanged, including commas, quotes and line breaks.
flagd cannot take some entries, so these are rejected with an `IllegalArgumentException`:

- a key or header that contains `=` or starts with `[` or `]`
- a value that ends with whitespace, `[` or `]`
- a value with no `=` in it whose key starts with `"`, or which itself ends with `"`
- an entry containing a CRLF line break

### Other flagd options

`withFlagdArgs(String...)` appends raw arguments to `flagd start`, for options without a dedicated method:

```java
new FlagdContainer().withFlagsFromClasspath("flags.json").withFlagdArgs("--stream-deadline", "30s");
```

Don't use it to change the service ports, because the accessors assume flagd's defaults.

### Image

The default image is `ghcr.io/open-feature/flagd` at the tag in `FlagdContainer.DEFAULT_TAG`.
Pass another tag, or a compatible image, to the constructor:

```java
new FlagdContainer("ghcr.io/open-feature/flagd:v0.18.1");
new FlagdContainer(DockerImageName.parse("my-registry/flagd:dev").asCompatibleSubstituteFor("ghcr.io/open-feature/flagd"));
```

## Development

Tests start real containers, so a running Docker daemon is required.

```bash
mvn --projects tools/flagd-testcontainer clean verify
```
