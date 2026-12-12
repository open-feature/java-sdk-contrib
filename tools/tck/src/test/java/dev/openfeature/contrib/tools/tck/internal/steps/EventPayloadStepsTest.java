package dev.openfeature.contrib.tools.tck.internal.steps;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openfeature.contrib.tools.tck.BackendControl;
import dev.openfeature.contrib.tools.tck.FlagUnderTest;
import dev.openfeature.contrib.tools.tck.InProcessControl;
import dev.openfeature.contrib.tools.tck.ProviderEventRecord;
import dev.openfeature.contrib.tools.tck.ProviderTckHarness;
import dev.openfeature.contrib.tools.tck.TckState;
import dev.openfeature.sdk.EventDetails;
import dev.openfeature.sdk.FeatureProvider;
import java.util.Arrays;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The event-payload assertions, positive and negative.
 *
 * <p>Each case is written so the opposite implementation would fail it: a payload that lists the
 * flag and one that does not, and a payload that says nothing at all.
 */
class EventPayloadStepsTest {

    private static final String FLAG = "unchanging-flag";

    /** A harness that brings nothing up. */
    private static final class StubHarness implements ProviderTckHarness {

        private final InProcessControl control = BackendControl.inProcess();

        @Override
        public FeatureProvider createProvider() {
            return control.createProvider();
        }

        @Override
        public BackendControl backendControl() {
            return control;
        }
    }

    private static FlagSteps stepsFor(TckState state) {
        StubHarness harness = new StubHarness();
        return new FlagSteps(state, harness, harness.backendControl());
    }

    private static TckState stateWithChangeEvent(EventDetails details) {
        TckState state = new TckState();
        state.flag = new FlagUnderTest(FLAG, "String", "false");
        state.lastEvent = Optional.of(new ProviderEventRecord("change", details));
        return state;
    }

    private static EventDetails changed(String... keys) {
        return EventDetails.builder()
                .providerName("stub")
                .flagsChanged(Arrays.asList(keys))
                .build();
    }

    @Test
    @DisplayName("a payload without the flag passes the negative step and fails the positive one")
    void payloadWithoutTheFlag() {
        FlagSteps steps = stepsFor(stateWithChangeEvent(changed("other-flag")));

        assertThatCode(steps::theFlagShouldNotBePartOfTheEventPayload).doesNotThrowAnyException();
        assertThatThrownBy(steps::theFlagShouldBePartOfTheEventPayload).isInstanceOf(AssertionError.class);
    }

    @Test
    @DisplayName("a payload with the flag fails the negative step and passes the positive one")
    void payloadWithTheFlag() {
        FlagSteps steps = stepsFor(stateWithChangeEvent(changed("other-flag", FLAG)));

        assertThatThrownBy(steps::theFlagShouldNotBePartOfTheEventPayload)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining(FLAG);
        assertThatCode(steps::theFlagShouldBePartOfTheEventPayload).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("an event with no flagsChanged fails the negative step and says why")
    void payloadWithoutFlagsChanged() {
        FlagSteps steps = stepsFor(
                stateWithChangeEvent(EventDetails.builder().providerName("stub").build()));

        assertThatThrownBy(steps::theFlagShouldNotBePartOfTheEventPayload)
                .isInstanceOf(AssertionError.class)
                .hasMessage("The change event carried no flagsChanged, so it cannot tell whether '" + FLAG
                        + "' was left out.");
    }

    @Test
    @DisplayName("an event with no details at all fails the negative step and says why")
    void eventWithoutDetails() {
        FlagSteps steps = stepsFor(stateWithChangeEvent(null));

        assertThatThrownBy(steps::theFlagShouldNotBePartOfTheEventPayload)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("carried no flagsChanged");
    }

    @Test
    @DisplayName("no matched event fails the negative step before it reads a payload")
    void noMatchedEvent() {
        TckState state = new TckState();
        state.flag = new FlagUnderTest(FLAG, "String", "false");

        assertThatThrownBy(stepsFor(state)::theFlagShouldNotBePartOfTheEventPayload)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("No event has been matched yet");
    }
}
