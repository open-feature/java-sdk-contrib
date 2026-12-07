package openfeature.tck.extensions;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openfeature.contrib.providers.flagsmith.tck.FlagsmithTckHarness;
import dev.openfeature.contrib.tools.tck.BackendControl;
import dev.openfeature.contrib.tools.tck.ProviderTckHarness;
import dev.openfeature.contrib.tools.tck.TckState;
import dev.openfeature.contrib.tools.tck.internal.steps.ProviderSteps;
import dev.openfeature.sdk.FlagEvaluationDetails;
import dev.openfeature.sdk.MutableContext;
import dev.openfeature.sdk.Reason;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Steps for the Flagsmith testbed's own features ({@code features/} in aepfli/flagsmith-tck-testbed),
 * as {@code features/STEPS.md} defines them.
 *
 * <p>The vocabulary is neutral, written for a plain Flagsmith SDK harness as much as for an
 * OpenFeature one, so it maps onto the TCK rather than reusing its wording:
 *
 * <ul>
 *   <li>A Flagsmith identity is the OpenFeature targeting key, and its traits are the other context
 *       attributes, passed through unchanged.
 *   <li>{@code a Flagsmith environment with "<config>" configuration} is the TCK's own
 *       {@code a stable provider with "<config>" configuration}: the control API serves the named
 *       document, then the suite's harness builds the provider in its mode and the TCK registers it.
 *       There is one way to build a provider, and the mode is the suite's, not the scenario's.
 *   <li>The flag under test is the TCK's {@code a String-flag with key ... and a default value ...},
 *       which the features use verbatim.
 * </ul>
 */
public class FlagsmithSteps {

    /** How often {@code within <n> seconds} repeats the evaluation, as STEPS.md asks. */
    private static final long POLL_INTERVAL_MS = 250;

    private static final Duration CONTROL_TIMEOUT = Duration.ofSeconds(30);

    private final TckState state;

    private final ProviderSteps provider;

    private final BackendControl backend;

    private final FlagsmithTckHarness flagsmith;

    private final HttpClient http = HttpClient.newHttpClient();

    public FlagsmithSteps(TckState state, ProviderSteps provider, BackendControl backend, ProviderTckHarness harness) {
        this.state = state;
        this.provider = provider;
        this.backend = backend;
        this.flagsmith = (FlagsmithTckHarness) harness;
    }

    /** Leaves no recorded option behind for the scenario that follows. */
    @After
    public void restoreDefaults() {
        flagsmith.resetCustomizations();
    }

    /**
     * Sets the environment refresh interval of the next provider this scenario creates; it comes
     * before the configuration step. Only local evaluation polls, so remote ignores it.
     *
     * @param seconds the interval, a whole number of seconds
     */
    @Given("the Flagsmith client refreshes its environment every {int} second(s)")
    public void refreshesEvery(int seconds) {
        flagsmith.customize(options -> options.environmentRefreshIntervalSeconds(seconds));
    }

    /**
     * Serves the named environment document and replaces the provider with a fresh one, so nothing
     * the previous provider cached survives. May appear more than once in a scenario.
     *
     * @param configuration the testbed's configuration name, {@code launchpad/configs/<name>.json}
     */
    @Given("a Flagsmith environment with {string} configuration")
    public void aFlagsmithEnvironment(String configuration) {
        if (state.domain != null) {
            // the TCK's own teardown: swaps the scenario's provider for a no-op, which shuts it down
            provider.tearDown();
        }
        state.context = new MutableContext();
        state.evaluation = null;
        state.thrown = null;
        provider.createProviderWithConfiguration("stable", configuration);
    }

    /**
     * Sets one feature's environment-level value through the control API, and keeps the provider.
     * Returns once the Edge Proxy serves the change.
     *
     * @param flag the feature name
     * @param value the new value, a string
     */
    @When("the environment value of flag {string} is changed to {string}")
    public void environmentValueChanged(String flag, String value) throws IOException, InterruptedException {
        String json = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        URI uri = URI.create(flagsmith.controlUrl() + "/change?flag=" + URLEncoder.encode(flag, StandardCharsets.UTF_8)
                + "&value=" + URLEncoder.encode(json, StandardCharsets.UTF_8));
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(uri)
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .timeout(CONTROL_TIMEOUT)
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode())
                .as("POST %s: %s", uri, response.body())
                .isEqualTo(200);
    }

    /**
     * Serves another configuration while the provider keeps running.
     *
     * @param configuration the testbed's configuration name
     */
    @When("the Flagsmith environment is replaced by the {string} configuration")
    public void environmentReplaced(String configuration) {
        backend.serveConfiguration(configuration);
    }

    /**
     * Evaluates for an identity with no traits.
     *
     * @param identifier the identity, passed through unchanged
     */
    @When("the flag is evaluated for identity {string}")
    public void evaluatedForIdentity(String identifier) {
        evaluate(new MutableContext(identifier));
    }

    /**
     * Evaluates for an identity with one string trait.
     *
     * @param identifier the identity
     * @param key the trait key
     * @param value the trait value, as a string
     */
    @When("the flag is evaluated for identity {string} with trait {string} = {string}")
    public void evaluatedForIdentityWithTrait(String identifier, String key, String value) {
        evaluate(new MutableContext(identifier).add(key, value));
    }

    /**
     * Evaluates for an identity with two string traits.
     *
     * @param identifier the identity
     * @param firstKey the first trait key
     * @param firstValue the first trait value
     * @param secondKey the second trait key
     * @param secondValue the second trait value
     */
    @When("the flag is evaluated for identity {string} with traits {string} = {string} and {string} = {string}")
    public void evaluatedForIdentityWithTraits(
            String identifier, String firstKey, String firstValue, String secondKey, String secondValue) {
        evaluate(new MutableContext(identifier).add(firstKey, firstValue).add(secondKey, secondValue));
    }

    /**
     * Evaluates for an identity with one typed trait.
     *
     * @param identifier the identity
     * @param type {@code String}, {@code Boolean}, {@code Integer} or {@code Float}
     * @param key the trait key
     * @param value the trait value, converted to {@code type}
     */
    @When("the flag is evaluated for identity {string} with {word} trait {string} = {string}")
    public void evaluatedForIdentityWithTypedTrait(String identifier, String type, String key, String value) {
        evaluatedForIdentityWithTraitOfType(identifier, key, type, value);
    }

    /**
     * Evaluates for an identity with one typed trait; the spelling {@code operators.feature} uses.
     *
     * @param identifier the identity
     * @param key the trait key
     * @param type {@code String}, {@code Boolean}, {@code Integer} or {@code Float}
     * @param value the trait value, converted to {@code type}
     */
    @When("the flag is evaluated for identity {string} with trait {string} of type {string} = {string}")
    public void evaluatedForIdentityWithTraitOfType(String identifier, String key, String type, String value) {
        MutableContext context = new MutableContext(identifier);
        switch (type) {
            case "String":
                context.add(key, value);
                break;
            case "Boolean":
                context.add(key, Boolean.parseBoolean(value));
                break;
            case "Integer":
                context.add(key, Integer.parseInt(value));
                break;
            case "Float":
                context.add(key, Double.parseDouble(value));
                break;
            default:
                throw new IllegalArgumentException("Unknown trait type '" + type + "'");
        }
        evaluate(context);
    }

    /** Evaluates with an empty context: Flagsmith's environment flags. */
    @When("the flag is evaluated without an identity")
    public void evaluatedWithoutIdentity() {
        evaluate(new MutableContext());
    }

    /**
     * Asserts the evaluated value, as a string.
     *
     * @param value the expected value
     */
    @Then("the flag value should be {string}")
    public void theFlagValueShouldBe(String value) {
        FlagEvaluationDetails<?> evaluation = requireEvaluation();
        assertThat(String.valueOf(evaluation.getValue()))
                .as("value of '%s' (%s)", evaluation.getFlagKey(), describe(evaluation))
                .isEqualTo(value);
    }

    /**
     * Repeats the scenario's last evaluation until it yields the value, or fails after the bound.
     *
     * @param seconds the bound
     * @param value the expected value
     */
    @Then("within {int} seconds the flag value should become {string}")
    public void withinSecondsTheFlagValueShouldBecome(int seconds, String value) throws InterruptedException {
        MutableContext context = state.context;
        long deadline = System.nanoTime() + Duration.ofSeconds(seconds).toNanos();
        while (true) {
            evaluate(context);
            if (value.equals(String.valueOf(state.evaluation.getValue())) || System.nanoTime() > deadline) {
                break;
            }
            Thread.sleep(POLL_INTERVAL_MS);
        }
        theFlagValueShouldBe(value);
    }

    /** Asserts that the flag resolved enabled: neither {@code DISABLED} nor an error. */
    @Then("the flag should be enabled")
    public void theFlagShouldBeEnabled() {
        FlagEvaluationDetails<?> evaluation = requireEvaluation();
        assertThat(evaluation.getErrorCode())
                .as("error code of '%s' (%s)", evaluation.getFlagKey(), describe(evaluation))
                .isNull();
        assertThat(evaluation.getReason())
                .as("reason of '%s' (%s)", evaluation.getFlagKey(), describe(evaluation))
                .isNotEqualTo(Reason.DISABLED.name());
    }

    /**
     * Asserts that the flag resolved disabled: the caller's default, reason {@code DISABLED} and no
     * error code, the TCK's {@code @disabled-flags} contract.
     */
    @Then("the flag should be disabled")
    public void theFlagShouldBeDisabled() {
        FlagEvaluationDetails<?> evaluation = requireEvaluation();
        assertThat(evaluation.getReason())
                .as("reason of '%s' (%s)", evaluation.getFlagKey(), describe(evaluation))
                .isEqualTo(Reason.DISABLED.name());
        assertThat(evaluation.getErrorCode())
                .as("error code of '%s' (%s)", evaluation.getFlagKey(), describe(evaluation))
                .isNull();
        assertThat(evaluation.getValue())
                .as("value of '%s' (%s)", evaluation.getFlagKey(), describe(evaluation))
                .isEqualTo(state.flag.defaultValue());
    }

    /**
     * Not observable through OpenFeature, which returns the caller's default for a disabled flag.
     * The suites exclude {@code @disabled-value}; this exists so a scenario that reaches it says why
     * rather than reporting an undefined step.
     *
     * @param value the configured value
     */
    @Then("the disabled flag's configured value should be {string}")
    public void theDisabledFlagsConfiguredValueShouldBe(String value) {
        throw new UnsupportedOperationException(
                "An OpenFeature provider does not expose a disabled flag's configured value; exclude @disabled-value.");
    }

    private void evaluate(MutableContext context) {
        if (state.client == null) {
            throw new IllegalStateException("No provider: the scenario needs 'a Flagsmith environment' first.");
        }
        if (!"String".equals(state.flag.type())) {
            throw new IllegalArgumentException(
                    "These steps evaluate as a string; the flag is declared " + state.flag.type());
        }
        state.context = context;
        state.thrown = null;
        try {
            state.evaluation =
                    state.client.getStringDetails(state.flag.key(), (String) state.flag.defaultValue(), context);
        } catch (RuntimeException e) {
            state.thrown = e;
            state.thrownBy = "evaluation of '" + state.flag.key() + "'";
            throw e;
        }
    }

    private FlagEvaluationDetails<?> requireEvaluation() {
        assertThat(state.evaluation)
                .as("an evaluation, from a 'When the flag is evaluated' step")
                .isNotNull();
        return state.evaluation;
    }

    private static String describe(FlagEvaluationDetails<?> evaluation) {
        return "reason=" + evaluation.getReason() + ", errorCode=" + evaluation.getErrorCode() + ", errorMessage="
                + evaluation.getErrorMessage();
    }
}
