package dev.openfeature.contrib.tools.tck.internal.steps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openfeature.contrib.tools.tck.BackendControl;
import dev.openfeature.contrib.tools.tck.FlagUnderTest;
import dev.openfeature.contrib.tools.tck.InProcessControl;
import dev.openfeature.contrib.tools.tck.ProviderTckHarness;
import dev.openfeature.contrib.tools.tck.TckState;
import dev.openfeature.sdk.FeatureProvider;
import dev.openfeature.sdk.FlagEvaluationDetails;
import dev.openfeature.sdk.ImmutableMetadata;
import dev.openfeature.sdk.NoOpProvider;
import io.cucumber.datatable.DataTable;
import io.cucumber.datatable.DataTableTypeRegistry;
import io.cucumber.datatable.DataTableTypeRegistryTableConverter;
import java.util.Arrays;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Steps that could pass without having asked anything, or wait without a bound. */
class StepStrictnessTest {

    private static final class StubHarness implements ProviderTckHarness {

        private final InProcessControl control = BackendControl.inProcess();
        private FeatureProvider provider;

        @Override
        public FeatureProvider createProvider() {
            return provider;
        }

        @Override
        public BackendControl backendControl() {
            return control;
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
