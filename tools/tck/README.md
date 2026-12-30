# OpenFeature Provider TCK (Java)

A conformance suite any OpenFeature Java provider can adopt to verify it implements the provider
contract of the [specification](https://openfeature.dev/specification/). It is the Java implementation
of [Appendix F][appendix-f], which defines the shared scenarios, canonical flag set, control API and
capability vocabulary; read it for anything true of the suite rather than this artifact (what is
tested, rules for declaring capabilities, known deviations, CI guidance). Tracking issue:
[open-feature/spec#417][tracking].

> **Status: proof of concept.** Scenarios cover each mechanism once rather than exhaustively. Expect
> breaking changes.

## Installation

<!-- x-release-please-start-version -->
```xml
<dependency>
  <groupId>dev.openfeature.contrib.tools</groupId>
  <artifactId>tck</artifactId>
  <version>0.1.1</version>
  <scope>test</scope>
</dependency>
```
<!-- x-release-please-end-version -->

- Java 11+ and JUnit 5; Docker only for providers with an external backend.
- Testcontainers is `provided`/`optional`; containerized adopters add `org.testcontainers:testcontainers` themselves.
- The SDK is a `provided` version range (`[1.21.0,1.99999)`), never pinned.

## Upgrading from 0.1.1

0.2.0 changes what a passing run means, so a run that was green can now fail.

- **Nothing is claimed by default.** A harness that does not override `capabilities()` now asks the
  basic scenarios only, and still passes. List what your provider supports.
- `Capability.declarable()` and `declarableExcept(..)` are gone; write the claims out. A claim no
  scenario can test, such as `@events` alone, is refused.
- `KnownDeviation.tracked(null, ..)` and `untracked(null, ..)` become `trackedBasic(scenario, ..)` and
  `untrackedBasic(scenario, ..)`. A deviation can no longer name a claimed capability.
- A deviation's `issue` has to be a URI; anything else, such as `#12`, is refused.
- **Filtered or skipped canonical scenarios fail the run**, as do feature files of your own under
  `gherkin/`.
- `tck.testFailureIgnore` is gone; remove it from your build.
- An extension step that calls the provider itself sets `TckState.providerCalled`, or `no exception
  should have been thrown` fails because nothing was called.
- `the .. event handler should have been executed with no .. event before it` needs a handler for the
  second kind too.

## Quick start

| | Extend | Backend control |
| --- | --- | --- |
| External backend | `ContainerizedProviderTckTest` | built in, over the HTTP control API |
| No backend (in-memory, env vars, local file) | `ProviderTckTest` | an in-process `BackendControl` |

### A provider with a backend

Write a Compose file exposing your backend and its [control API][control-api], seed it with the
[canonical flag set][flags] (see the [assets README][assets]; several properties are easy to break
while seeding), then:

```java
public class MyProviderTest extends ContainerizedProviderTckTest {

    @Override
    public File composeFile() {
        return new File("src/test/resources/tck/docker-compose.yaml");
    }

    @Override
    public List<Integer> backendPorts() {
        return Collections.singletonList(5000);
    }

    @Override
    public FeatureProvider createProvider(BackendEndpoint endpoint) {
        return new MyProvider(endpoint.host(), endpoint.port(5000));
    }

    @Override
    public FeatureProvider createUnavailableProvider() {
        return new MyProvider("localhost", 9999);
    }
}
```

Note `endpoint.port(5000)` rather than `5000`: declared ports are container-internal, the
stack must not pin host ports, and Compose maps each to an arbitrary one.

That's the whole adoption. The TCK owns the Compose lifecycle, port discovery, control calls, provider
registration, event awaiting and teardown, and the assets are packaged in the JAR (no submodule
needed). If you find yourself adding test infrastructure here, please open an issue.

`createUnavailableProvider()` should target a closed local port, not your stack (the stack stays up;
outages are simulated through the control API), with a short connection deadline since failure
scenarios assert promptness.

### A provider with no backend

`BackendControl.inProcess()` supports the SDK's `InMemoryProvider`. Copy the shape; for your own provider,
`createProvider()` returns yours and the `BackendControl` reaches its live flag store (it must reach the
live provider instance so `changeFlag()` can emit events).

```java
public class InMemoryProviderTckTest extends ProviderTckTest {

    private final InProcessControl control = BackendControl.inProcess();

    @Override
    public BackendControl backendControl() {
        return control;
    }

    @Override
    public FeatureProvider createProvider() {
        return control.createProvider();
    }

    @Override
    public Set<Capability> capabilities() {
        return EnumSet.of(Capability.EVENTS, Capability.CONFIGURATION_CHANGE, Capability.OBJECT);
    }
}
```

This path is for providers with nothing to contract with (see Appendix F, "Providers with no
backend"). In-process control cannot `disconnect()`/`reconnect()`, so withhold `STALE` and
`UNAVAILABLE_INIT`; declaring them fails with `UnsupportedOperationException` (a configuration bug,
never a skip).

### Several provider modes

Write one class per mode; nothing else is needed. Each class is its own suite with its own Compose
stack, and abstract classes are not run, so a shared intermediate base is safe. Modes may differ in
timing too (e.g. flagd in-process needs a longer init deadline than RPC).

## Options

Overridable on `ContainerizedProviderTckTest`; names and defaults match every language's TCK.

| Option | Default | Notes |
| --- | --- | --- |
| `composeFile()` | required | relative to the Maven module directory |
| `backendPorts()` | required | container-internal ports the provider connects to; don't list the control port. Resolve each with `endpoint.port(..)` |
| `backendService()` | `backend` | service hosting both the backend and control API |
| `controlPort()` | `8080` | |
| `additionalPorts()` | none | `Map<String, List<Integer>>` of extra service to ports, resolved via `BackendEndpoint` by service name |
| `composeEnvironment()` | none | environment for the Compose invocation, for a stack that takes a host path -- a bind-mounted directory the test JVM also reads |
| `backendConfiguration()` | `default` | name passed to the control API's `POST /start` |
| `startupTimeout()` | 60s | stack and control API becoming reachable |
| `controlTimeout()` | 30s | one control API call; raise it for a backend that takes long to serve a change |
| `eventTimeout()` | 12s | waiting for a provider event; exceed your worst-case detection latency |
| `readyTimeout()` | 30s | waiting for a provider lifecycle state |

- Never pin host ports; they're mapped dynamically and discovered after startup.
- Timeouts are bounds on awaits, never pauses; nothing sleeps after a control call.
- `backendConfiguration()` names a **backend** configuration; `configuration()` names the **provider**
  mode. `configuration()` defaults to the hyphenated class name minus the JUnit suffix (`InProcessTest`
  becomes `in-process`), so set it explicitly when the class name doesn't identify the provider
  (flagd uses `flagd-rpc` and `flagd-in-process`).
- `BackendControl.backendType()` states what drove the run: `BackendType.HTTP`, `IN_PROCESS`, or
  `CUSTOM`, which is the default for a control the TCK does not ship.

## When a run passes

A run tests one configuration of a provider, one suite class, and gives two results, the second only
if the provider configures scenarios of its own: there is a feature file under `extensions/`, or the
suite selects extension scenarios by tag. The command fails when either one does:

| Result | Fails when |
| --- | --- |
| **Conformance** | a basic scenario (one without a capability tag) failed or did not run; a scenario of claimed capabilities failed or did not run; or a claimed capability had no canonical scenario that ran |
| **Own tests** | a scenario under `extensions/` failed or has an undefined step, a feature file does not load or has no scenario, no extension scenario ran and none was skipped as not claimed, or the suite selects some by tag and no feature file is found |

Both are printed after every run, passed or not, with the backend control and the capabilities in
three groups: claimed, not claimed (marking those with a `MUST` behind them) and not expressible in
Java:

```
OpenFeature Provider TCK: multi-provider (dev.openfeature.contrib.tools.tck.MultiProviderTckTest)
  Conformance: PASSED
  Own tests:   PASSED (1 passed, 0 failed)
  Backend control: in-process (in-process control of InMemoryProvider)
  Basics: 21 passed, 0 failed, 0 not run
  Claimed:
    @object: 5 passed, 0 failed, 0 not run
  Not claimed:
    @lifecycle: 6 scenarios not run; MUST behind it: requirements 2.8.2 and 2.8.3
```

- Only the capability gate may skip a canonical scenario. One removed by `cucumber.filter.*`, a
  selector or a hook of yours did not run, so a partial run never passes. That includes running a
  single canonical scenario from an IDE: it runs, and the suite then fails.
- A failure stays a failure: a failing hook counts, and a rerun in the same JVM (Surefire's
  `rerunFailingTestsCount`) does not undo an earlier attempt.
- `NO RESULT` also fails the command: the setup was refused, the backend did not start, nothing ran,
  or a file of yours under `gherkin/` adds to or replaces the canonical set.
- A step definition Cucumber cannot load, such as the same pattern twice, is a configuration error:
  `NO RESULT`.
- Canonical steps are bound to the TCK's own definitions. A step of yours that also matches one makes
  the scenario fail as ambiguous.

**What the TCK cannot detect.** The verdict is reached inside a suite that runs. A build that does not
run your suite at all, for instance `-Dtest` naming something else, `-DskipTests` or an excluded
directory, prints nothing and fails nothing. Have CI require the `Conformance:` line it expects, or
check the executed counts. The same holds for `-Dgroups` and `excludedGroups`, which JUnit applies
before the TCK sees anything: a value that leaves a suite nothing fails it as having discovered no
tests, and no verdict is printed.

## Capabilities

Nothing is claimed by default. A provider claims the capabilities it supports, one by one, and each
claim is what the run tests: one failing scenario of a claimed capability fails the run. A scenario
runs only when **all** its capability tags are claimed; otherwise it is reported as not claimed, with
the capability named. When to claim is [Appendix F's][appendix-f] ("Capabilities", "Rules for
declaring").

| Capability | Tag | | Capability | Tag |
| --- | --- | --- | --- | --- |
| `LIFECYCLE` | `@lifecycle` | | `UNAVAILABLE_INIT` | `@unavailable` |
| `REINITIALIZATION` | `@reinitialization` | | `NUMERIC_COERCION` | `@numeric-coercion` |
| `EVENTS` | `@events` | | `TARGETING` | `@targeting` |
| `STALE` | `@stale` | | `STANDARD_REASONS` | `@standard-reasons` |
| `CONFIGURATION_CHANGE` | `@configuration-change` | | `STRING_TYPING` | `@string-typing` |
| `OBJECT` | `@object` | | `LARGE_INTEGERS` | `@large-integers` (1) |
| `VARIANTS` | `@variants` | | `CACHING` | `@caching` (2) |
| `DISABLED_FLAGS` | `@disabled-flags` | | `FULLY_TYPED_VALUES` | `@fully-typed-values` |

(1) not expressible in Java: `Client.getIntegerDetails` is 32-bit (2) reserved, no scenario carries it

```java
@Override
public Set<Capability> capabilities() {
    return EnumSet.of(Capability.EVENTS, Capability.CONFIGURATION_CHANGE, Capability.OBJECT);
}
```

- There is no "claim all" and no "all but these": a capability added to the suite later would be
  claimed without anybody having looked. Don't build one from `EnumSet.allOf` or `complementOf`; they
  also contain the two entries above that the run refuses.
- Claiming a reserved capability, or one Java cannot express, is refused before the run.
- `FULLY_TYPED_VALUES` (floats and structures requested as strings) goes with `STRING_TYPING`
  (booleans and integers). A store may legitimately support only the latter.

### Untestable claims

Some capabilities are only tested together with another. Claiming `@events` alone is refused before
the run, because every `@events` scenario also needs `@configuration-change` or `@stale`; the message
names what to add.

### Known deviations

A `knownDeviations()` entry records a **defect**, something the provider is required to do and does
not. It explains; it never changes a result. It names either a capability you leave unclaimed because
of the defect, or a basic scenario the defect makes fail, and the run still fails for that one. If
the specification permits the choice, leaving the capability unclaimed is the whole report.

```java
@Override
public List<KnownDeviation> knownDeviations() {
    return List.of(
            KnownDeviation.tracked(
                    Capability.NUMERIC_COERCION,
                    "https://github.com/open-feature/java-sdk-contrib/issues/1234",
                    "float-flag through the integer API returns 0 with no error code"),
            KnownDeviation.untrackedBasic("An unknown flag key returns the code default", "reports GENERAL"));
}
```

- `summary` is required, and an `issue` is a URI; use `untracked(..)` / `untrackedBasic(..)` without one.
- Naming a claimed capability, or a scenario that is unknown or not a basic one, is refused before the
  run.
- A deviation whose basic scenario passed is reported as outdated, with a warning to remove it.
- Empty (the default) is silence, not a claim of having none.

## Running it

```bash
mvn -Ptck test                                     # every adopting provider
mvn -Ptck -pl providers/<your-provider> -am test   # one
```

The `tck` profile runs only `providers/*/tck` classes, so `-am` adds no other module's tests to the
result.

Scenarios on the same backend run one after another, and a stack starts once and is never restarted.
By default the whole suite runs that way. Parallel runs are allowed when each has a backend of its
own: set `cucumber.execution.parallel.enabled=true` and each thread gets its own harness and its own
stack -- but set
`cucumber.execution.parallel.config.strategy=fixed` with a matching `fixed.parallelism` and
`fixed.max-pool-size` as well. The parallelism setting is a ForkJoinPool target, not a cap, and these
steps block: left uncapped against flagd the pool grew to 18 threads and started 18 stacks. Capped at
four it ran the two suites in 53s against 83s serial, for eight stacks.

Claims, the failures of a run and the capabilities it did not ask are all in the block printed at the
end of each suite (see "When a run passes").

Put the adoption in its own `tck` test package (e.g. `.../providers/flagd/tck/`, a sibling of `e2e`)
and keep the `*Test` suffix for Surefire. The root pom does the rest: it excludes
`**/providers/*/tck/*.java` from every other build, and its `tck` profile runs only that package. A
provider needs no profile of its own.

A run that does not pass fails the `tck` build, and there is no property to turn that off. A provider
with a defect leaves the capability unclaimed and records a known deviation; a failing basic scenario
stays failing. Whether a red check blocks a merge is your repository's decision.

## Conformance report

Set `TCK_REPORT_DIR` (or `-Dtck.report.dir=...`) and each suite writes two files, in the form of the
specification's [report schema](https://github.com/open-feature/spec/pull/425):

- `<configuration>.json`: provider, SDK, TCK and spec revision, how the backend was driven, the
  claimed capabilities, `conformance` (`passed` or `failed`) and the known deviations;
- `<configuration>.ndjson`: the results as [Cucumber Messages](https://github.com/cucumber/messages),
  for the canonical scenarios only.

A report is about conformance. Your own scenarios are not in it, so the command can fail while the
report says `passed`. A partial run or one with no result writes none, and removes an earlier one.
Two suites writing into one directory need different `configuration()` names.

## Extensions

Provider-specific scenarios (e.g. flagd's `fractional`) run inside the same suite:

```
src/test/resources/extensions/fractional.feature
src/test/java/openfeature/tck/extensions/FractionalSteps.java   // package openfeature.tck.extensions
```

- Same backend lifecycle and `BackendControl`; canonical steps are on the glue path, so an extension
  can open with `Given a stable provider`.
- Step classes take what they need as constructor arguments (`TckState`, `ProviderTckHarness`,
  `BackendControl`). Don't build your own client; it would resolve against a provider the suite never
  registered.
- Step classes and step methods must be `public`; otherwise Cucumber reports scenarios as undefined.
- Don't put files under `gherkin/`; one that adds to or replaces the canonical set gives no result.
- A file under `extensions/` that does not parse fails the own tests, naming the file and the parser's
  message; the canonical scenarios still run. (The TCK registers a Cucumber `FeatureParser` for this;
  every other file is left to Cucumber's own.)
- A feature file without a scenario, or a suite whose extension scenarios were all deselected, fails
  the own tests.
- Unknown tags are tolerated in `extensions/` (select by them with the annotations below) but fail
  the run in `gherkin/`.
- `ProviderTck` exposes `EXTENSIONS`, `EXTENSION_GLUE` and `ALL_GLUE` for custom
  `@ConfigurationParameter`s; always use `ALL_GLUE` or canonical steps go undefined.
- Portable scenarios belong in the TCK, not in an extension.

### Selecting extension scenarios by tag

When one extension set serves several configurations, annotate each harness with the tags it runs
and the tags it doesn't:

```java
@TckIncludeTags("@rpc")
@TckExcludeTags({"@fractional-v1", "@fractional-v2"})
public class RpcTest extends AbstractResolverTest { ... }

@TckIncludeTags("@in-process")
@TckExcludeTags("@fractional-v1")
public class InProcessTest extends AbstractResolverTest { ... }
```

- With `@TckIncludeTags`, an extension scenario runs only if it carries one of those tags; tag it
  `@rpc @in-process` to run it in both.
- `@TckExcludeTags` skips an extension scenario carrying any of its tags, even an included one.
- A skipped scenario is reported with the tag that skipped it. Declarations on a harness and its
  superclasses add up.
- Canonical scenarios are exempt. Capability tags are refused, at suite start and per scenario;
  they are claimed through `capabilities()`.
- `-Dcucumber.filter.tags` still works alongside them, but a canonical scenario it removes did not
  run, and fails the run.

## Java notes

- **Suite discovery** relies on the JUnit Platform auto-registering the TCK's `TestExecutionListener`
  (Surefire, Gradle and IDEs do by default). If disabled, register your harness in
  `src/test/resources/META-INF/services/dev.openfeature.contrib.tools.tck.ProviderTckHarness` and pick
  between several with `-Dopenfeature.tck.harness=RpcTest`.
- **Reference adoptions** (Docker-free, under a second): `InMemoryProviderTckTest`,
  `ControllableProviderTckTest` (real initialization; covers `@lifecycle`) and `MultiProviderTckTest`
  (can't claim `CONFIGURATION_CHANGE`; see
  [java-sdk#1882](https://github.com/open-feature/java-sdk/issues/1882)).
- **Packaged assets are generated** from the `spec` submodule (`specification/assets/provider-tck/`):
  the submodule is updated at `initialize` (skip with `-Dtck.spec.checkout.skip=true`) and copied into
  `src/main/resources/` at `generate-resources`. Don't edit `gherkin/`, `flags/` or `openapi/` there;
  they're git-ignored and changes belong in [open-feature/spec][spec]. `CanonicalAssetDigestTest`
  fails on a stale checkout, and `CanonicalTagCoverageTest` fails on a pin carrying a capability tag
  this module doesn't know.
- **Step vocabulary** is inherited from the [flagd test harness](https://github.com/open-feature/test-harness)
  where provider-neutral; only `Given a stable/unavailable flagd provider` were renamed to drop the
  vendor. Read the javadoc on the step classes before writing an extension step.
- **Object factory**: TCK suites use their own Cucumber `ObjectFactory` (PicoContainer-based), registered
  via `META-INF/services`. If the same module has other Cucumber suites, set `cucumber.object-factory`
  on them explicitly (e.g. `io.cucumber.picocontainer.PicoFactory`) or Cucumber fails on multiple
  factories.

## Known gaps

- See [Appendix F][appendix-f] for suite-wide gaps (context passthrough beyond the targeting key,
  per-flag control, caching, `@stale` without containers, hooks, flag metadata).

## Contributing

See [CONTRIBUTING.md](../../CONTRIBUTING.md). New scenarios must be portable across providers; vendor
specific behavior belongs in that provider's own suite or an extension.

[appendix-f]: https://github.com/open-feature/spec/blob/main/specification/appendix-f-provider-conformance.md
[assets]: https://github.com/open-feature/spec/blob/main/specification/assets/provider-tck/README.md
[control-api]: https://github.com/open-feature/spec/blob/main/specification/assets/provider-tck/openapi/control-api.yaml
[flags]: https://github.com/open-feature/spec/blob/main/specification/assets/provider-tck/flags/canonical-flags.json
[spec]: https://github.com/open-feature/spec
[tracking]: https://github.com/open-feature/spec/issues/417
