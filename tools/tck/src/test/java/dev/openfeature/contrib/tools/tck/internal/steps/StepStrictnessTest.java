package dev.openfeature.contrib.tools.tck.internal.steps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openfeature.contrib.tools.tck.BackendControl;
import dev.openfeature.contrib.tools.tck.FlagUnderTest;
import dev.openfeature.contrib.tools.tck.InProcessControl;
import dev.openfeature.contrib.tools.tck.ProviderTckHarness;
import dev.openfeature.contrib.tools.tck.TckState;
import dev.openfeature.sdk.EvaluationContext;
import dev.openfeature.sdk.EventProvider;
import dev.openfeature.sdk.FeatureProvider;
import dev.openfeature.sdk.FlagEvaluationDetails;
import dev.openfeature.sdk.ImmutableMetadata;
import dev.openfeature.sdk.NoOpProvider;
import dev.openfeature.sdk.ProviderEvaluation;
import dev.openfeature.sdk.Value;
import io.cucumber.datatable.DataTable;
import io.cucumber.datatable.DataTableTypeRegistry;
import io.cucumber.datatable.DataTableTypeRegistryTableConverter;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Steps that could pass without having asked anything, or wait without a bound. */
class StepStrictnessTest {

    private static final class StubHarness implements ProviderTckHarness {

        private final InProcessControl control = BackendControl.inProcess();
        private FeatureProvider provider;
        private Duration readyTimeout = Duration.ofMillis(500);

        @Override
        public FeatureProvider createProvider() {
            return provider;
        }

        @Override
        public BackendControl backendControl() {
            return control;
        }

        @Override
        public Duration readyTimeout() {
            return readyTimeout;
        }
    }

    /** A provider whose initialisation does not return until the test lets it. */
    private static final class StuckProvider extends EventProvider {

        private final CountDownLatch release = new CountDownLatch(1);
        private String failure = "gave up, long after the step did";

        @Override
        public dev.openfeature.sdk.Metadata getMetadata() {
            return () -> "stuck";
        }

        @Override
        public void initialize(EvaluationContext context) throws Exception {
            release.await();
            throw new IllegalStateException(failure);
        }

        @Override
        public ProviderEvaluation<Boolean> getBooleanEvaluation(String key, Boolean fallback, EvaluationContext ctx) {
            return null;
        }

        @Override
        public ProviderEvaluation<String> getStringEvaluation(String key, String fallback, EvaluationContext ctx) {
            return null;
        }

        @Override
        public ProviderEvaluation<Integer> getIntegerEvaluation(String key, Integer fallback, EvaluationContext ctx) {
            return null;
        }

        @Override
        public ProviderEvaluation<Double> getDoubleEvaluation(String key, Double fallback, EvaluationContext ctx) {
            return null;
        }

        @Override
        public ProviderEvaluation<Value> getObjectEvaluation(String key, Value fallback, EvaluationContext ctx) {
            return null;
        }
    }

    private final StubHarness harness = new StubHarness();

    private FlagSteps flagSteps(TckState state) {
        return new FlagSteps(state, harness, harness.backendControl());
    }

    private ProviderSteps providerSteps(TckState state) {
        return new ProviderSteps(state, harness, harness.backendControl());
    }

    @Test
    @Timeout(30)
    @DisplayName("registration is bounded by readyTimeout, and the next registration is unaffected")
    void registrationIsBounded() {
        StuckProvider stuck = new StuckProvider();
        harness.provider = stuck;
        TckState first = new TckState();
        try {
            assertThatThrownBy(() -> providerSteps(first).createProvider("stable"))
                    .isInstanceOf(AssertionError.class)
                    .hasMessageContaining("did not become ready within PT0.5S");
            assertThat(first.domain)
                    .as("recorded before registering, so the teardown replaces the stuck provider")
                    .isNotNull();
            providerSteps(first).tearDown();

            harness.provider = new NoOpProvider();
            TckState second = new TckState();
            assertThatCode(() -> providerSteps(second).createProvider("stable")).doesNotThrowAnyException();
            stuck.release.countDown();
            assertThat(second.client.getProviderState().name()).isEqualTo("READY");
            providerSteps(second).tearDown();
        } finally {
            stuck.release.countDown();
        }
    }

    @Test
    @Timeout(10)
    @DisplayName("an initialisation that fails fails the step at once, not after readyTimeout")
    void aFailedInitialisationFailsAtOnce() {
        StuckProvider failing = new StuckProvider();
        failing.release.countDown();
        harness.provider = failing;
        harness.readyTimeout = Duration.ofMinutes(5);
        TckState state = new TckState();
        try {
            assertThatThrownBy(() -> providerSteps(state).createProvider("stable"))
                    .isInstanceOf(AssertionError.class)
                    .hasMessageContaining("reported an error")
                    .hasMessageContaining("gave up, long after the step did");
        } finally {
            providerSteps(state).tearDown();
        }
    }

    @Test
    @Timeout(10)
    @DisplayName("an error that carries no message still fails the step at once")
    void anErrorWithoutAMessageIsAnError() {
        StuckProvider failing = new StuckProvider();
        failing.failure = null;
        failing.release.countDown();
        harness.provider = failing;
        harness.readyTimeout = Duration.ofMinutes(5);
        TckState state = new TckState();
        try {
            assertThatThrownBy(() -> providerSteps(state).createProvider("stable"))
                    .isInstanceOf(AssertionError.class)
                    .hasMessageContaining("reported an error");
        } finally {
            providerSteps(state).tearDown();
        }
    }

    @Test
    @DisplayName("\"no exception should have been thrown\" fails when nothing was called")
    void noExceptionNeedsACall() {
        assertThatThrownBy(() -> flagSteps(new TckState()).noExceptionShouldHaveBeenThrown())
                .hasMessageContaining("Nothing was called");

        TckState state = new TckState();
        state.provider = new NoOpProvider();
        providerSteps(state).theProviderIsShutDown();
        assertThatCode(() -> flagSteps(state).noExceptionShouldHaveBeenThrown()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("an evaluation that throws is not judged by the one before it")
    void aThrowingEvaluationLeavesNoResult() {
        TckState state = new TckState();
        state.evaluation = FlagEvaluationDetails.<Boolean>builder().value(true).build();
        state.flag = new FlagUnderTest("boolean-flag", "Boolean", false);
        state.client = null;

        flagSteps(state).theFlagWasEvaluatedWithDetails();

        assertThat(state.evaluation).isNull();
        assertThat(state.thrown).isNotNull();
    }

    @Test
    @DisplayName("an integer in flag metadata is compared exactly")
    void integerMetadataIsExact() {
        assertThatCode(() -> assertInteger(
                        ImmutableMetadata.builder().addDouble("n", 1.0).build(), "1"))
                .doesNotThrowAnyException();
        assertThatCode(() -> assertInteger(
                        ImmutableMetadata.builder()
                                .addLong("n", 9007199254740993L)
                                .build(),
                        "9007199254740993"))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> assertInteger(
                        ImmutableMetadata.builder().addDouble("n", 1.5).build(), "1"))
                .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> assertInteger(
                        ImmutableMetadata.builder()
                                .addDouble("n", 9007199254740993d)
                                .build(),
                        "9007199254740993"))
                .isInstanceOf(AssertionError.class);
    }

    private void assertInteger(ImmutableMetadata metadata, String expected) {
        TckState state = new TckState();
        state.evaluation = FlagEvaluationDetails.<Boolean>builder()
                .value(true)
                .flagMetadata(metadata)
                .build();
        DataTableTypeRegistry registry = new DataTableTypeRegistry(Locale.ENGLISH);
        flagSteps(state)
                .theResolvedMetadataShouldContain(DataTable.create(
                        Arrays.asList(
                                Arrays.asList("key", "metadata_type", "value"),
                                Arrays.asList("n", "Integer", expected)),
                        new DataTableTypeRegistryTableConverter(registry)));
    }
}
