# Flagsmith OpenFeature Java Provider
![Experimental](https://img.shields.io/badge/experimental-breaking%20changes%20allowed-yellow)
[![Download](https://img.shields.io/maven-central/v/com.flagsmith/flagsmith-java-client)](https://mvnrepository.com/artifact/com.flagsmith/flagsmith-java-client)

Flagsmith provides an all-in-one platform for developing, implementing, and managing your feature flags.

## Installation

<!-- x-release-please-start-version -->

```xml
<dependency>
    <groupId>dev.openfeature.contrib.providers</groupId>
    <artifactId>flagsmith</artifactId>
    <version>0.0.13</version>
</dependency>
```

<!-- x-release-please-end-version -->

## Usage

The `FlagsmithProvider` communicates with Flagsmith using the [Flagsmith Java SDK](https://docs.flagsmith.com/clients/server-side?language=java).
This example shows how to initialize and use the Flagsmith OpenFeature provider:

```java
import dev.openfeature.contrib.providers.flagsmith.FlagsmithProvider;
import dev.openfeature.contrib.providers.flagsmith.FlagsmithProviderOptions;
import dev.openfeature.sdk.Client;
import dev.openfeature.sdk.MutableContext;
import dev.openfeature.sdk.OpenFeatureAPI;

public class FlagsmithExample {
    public static void main(String[] args) {
        FlagsmithProviderOptions options = FlagsmithProviderOptions.builder()
                .apiKey("API_KEY")
                .build();

        FlagsmithProvider provider = new FlagsmithProvider(options);
        OpenFeatureAPI api = OpenFeatureAPI.getInstance();
        api.setProvider(provider);

        // Optional: set a targeting key and traits to use segment and/or identity overrides
        MutableContext evaluationContext = new MutableContext();
        evaluationContext.setTargetingKey("my-identity-id");

        Client client = api.getClient();
        boolean flag = client.getBooleanValue("my-boolean-flag", false, evaluationContext);
        System.out.println(flag);
    }
}
```

Options can be defined using the FlagsmithProviderOptions builder. Below are all the options:

| Option name | Type    | Default   | Description
| ----------- | ------- | --------- | ---------
| apiKey      | String  |  | Your API Token. Note that this is either the `Environment API` key or the `Server Side SDK Token`
| baseUri      | String  | https://edge.api.flagsmith.com/api/v1/ | Override the default Flagsmith API URL if you are self-hosting.
| localEvaluation      | boolean  | false | Controls which mode to run in; [local or remote evaluation](https://docs.flagsmith.com/clients/overview#server-side-sdks).
| environmentRefreshIntervalSeconds      | int  | 60 | Set environment refresh rate when using local evaluation mode
| enableAnalytics      | boolean  | false | Controls whether [Flag Analytics](https://docs.flagsmith.com/advanced-use/flag-analytics) data is sent to the Flagsmith API
| headers      | HashMap<String, String>  |  | Add custom headers which will be sent with each network request to the Flagsmith API.
| envFlagsCacheKey      | String  |  | Enable in-memory caching for the Flagsmith API.
| expireCacheAfterWriteTimeUnit      | TimeUnit  | TimeUnit.MINUTES | The time unit used for cache expiry after write.
| expireCacheAfterWrite      | int  | -1 | The integer time for cache expiry after write.
| expireCacheAfterAccessTimeUnit      | TimeUnit  | TimeUnit.MINUTES | The time unit used for cache expiry after reading.
| expireCacheAfterAccess      | int  | -1 | The integer time for cache expiry after reading.
| maxCacheSize      | int  | -1 | The maximum size of the cache in MB.
| recordCacheStats      | boolean  | false | Whether cache statistics should be recorded.
| connectTimeout      | int  | 2000 | The network timeout in milliseconds.
| writeTimeout      | int  | 5000 | The network timeout in milliseconds when writing.
| readTimeout      | int  | 5000 | The network timeout in milliseconds when reading.
| sslSocketFactory      | SSLSocketFactory  |  | Override the sslSocketFactory.
| trustManager      | X509TrustManager  |  | X509TrustManager used when overriding the sslSocketFactory.
| httpInterceptor      | Interceptor  |  | Add a custom HTTP interceptor in the form of an okhttp3.Interceptor object.
| retries      | int  | 3 | Add a custom com.flagsmith.config.Retry object to configure the backoff / retry configuration.
| usingBooleanConfigValue      | boolean  | false | Determines whether to resolve a feature value as a boolean or use the isFeatureEnabled as the flag itself. These values will be false and true respectively.

## Provider conformance (TCK)

This provider adopts the [OpenFeature Provider TCK](../../tools/tck/README.md) in two suites, one per
evaluation mode: `RemoteEvaluationTckTest` (against the Edge Proxy) and `LocalEvaluationTckTest`
(the SDK's own engine over the environment document), in `src/test/java/.../flagsmith/tck/`.
`AbstractFlagsmithTckTest` records which capabilities are claimed, and why the others are not. The
backend is the [Flagsmith TCK testbed](https://github.com/Flagsmith/flagsmith-tck-testbed); the
provider is never pointed at Flagsmith's hosted API.

Both suites test one configuration, `usingBooleanConfigValue(true)`: a boolean flag is the flag's
value. The default, where it is whether the flag is enabled, is not tested.

Local evaluation fails 22 of the testbed's scenarios: the Java client's local engine evaluates them
differently from the backend. 13 of them are rows that the testbed tags
`@engine-reference-debated`; they stay red until the client and the testbed agree on these cases.

```bash
mvn -Ptck -pl providers/flagsmith -am test
```

The suite is Docker-gated. The root pom excludes every provider's `tck` package from the default
build and its `tck` profile runs only that package, so `-am` adds no other module's tests.

### Flagsmith features (extensions)

The testbed's own Gherkin features (bucketing, override priority, operators, refresh) run inside
the same suites through the TCK's extension hook: each suite selects the scenarios tagged `@remote`
or `@local`, excludes `@disabled-value` (a disabled flag's configured value, which no OpenFeature
API exposes), and the steps are `openfeature.tck.extensions.FlagsmithSteps`.

The testbed is the `test-harness` submodule, pinned to a release tag. Its `features/` is a test
resource under `extensions/`, and its `docker-compose.yaml` is the stack the suites start, so the
image tag follows the submodule: tag `vX.Y.Z` runs `ghcr.io/flagsmith/flagsmith-tck-testbed:X.Y.Z`.
The build runs `git submodule update --init test-harness` at `initialize`. To move to a new release,
check out its tag in the submodule and update `branch` in `.gitmodules`.

`FLAGSMITH_TESTBED_IMAGE=<repository>[:<tag>]` runs another image, e.g. a local build carrying
configurations the release does not have yet:

```bash
FLAGSMITH_TESTBED_IMAGE=localhost/flagsmith-tck-testbed:dev mvn -Ptck -pl providers/flagsmith -am test
```

**CI runs it** as this provider's own TCK check, apart from the main matrix. The folder has no
`.tck-blocking` file, so a failure shows on a pull request and does not block merging.
