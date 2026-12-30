package dev.openfeature.contrib.tools.tck;

import dev.openfeature.sdk.FeatureProvider;
import dev.openfeature.sdk.providers.memory.InMemoryProvider;
import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * A full TCK suite over the in-memory provider, scripted through {@link Scripted} and run by
 * {@link RunVerdictTest}. Not named {@code *Test} so Surefire skips it.
 */
public class ScriptedSuiteFixture extends ProviderTckTest {

    private final InProcessBackendControl control = new InProcessBackendControl();

    @Override
    public void startSuite() {
        Scripted.startSuite.run();
    }

    @Override
    public BackendControl backendControl() {
        return control;
    }

    @Override
    public FeatureProvider createProvider() {
        InMemoryProvider provider = (InMemoryProvider) control.createProvider();
        Scripted.tweak.accept(provider);
        FeatureProvider replacement = Scripted.replacement.get();
        return replacement == null ? provider : replacement;
    }

    @Override
    public FeatureProvider createUnavailableProvider() {
        return Scripted.unavailable.get();
    }

    @Override
    public Set<Capability> capabilities() {
        return Scripted.capabilities;
    }

    @Override
    public List<KnownDeviation> knownDeviations() {
        return Scripted.deviations;
    }

    @Override
    public Duration readyTimeout() {
        return Scripted.readyTimeout;
    }

    @Override
    public Duration eventTimeout() {
        return Scripted.eventTimeout;
    }

    @Override
    public String configuration() {
        return "scripted";
    }
}
