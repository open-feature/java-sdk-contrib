package dev.openfeature.contrib.tools.flagd.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openfeature.contrib.tools.flagd.api.Evaluator;
import dev.openfeature.contrib.tools.flagd.api.FlagStoreException;
import dev.openfeature.sdk.ImmutableContext;
import dev.openfeature.sdk.ProviderEvaluation;
import dev.openfeature.sdk.Reason;
import dev.openfeature.sdk.Value;
import dev.openfeature.sdk.exceptions.GeneralError;
import dev.openfeature.sdk.exceptions.TypeMismatchError;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FlagdCoreTest {

    private FlagdCore flagdCore;
    private String flagsConfig;

    @BeforeEach
    void setUp() throws FlagStoreException, IOException {
        flagsConfig = readResource("flags/test-flags.json");
        flagdCore = new FlagdCore();
        flagdCore.setFlags(flagsConfig);
    }

    private String readResource(String path) throws IOException {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(path)) {
            if (is == null) {
                throw new IOException("Resource not found: " + path);
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void resolveBooleanValue_returnsCorrectValue() {
        ProviderEvaluation<Boolean> result = flagdCore.resolveBooleanValue("boolFlag", false, new ImmutableContext());

        assertThat(result.getValue()).isTrue();
        assertThat(result.getVariant()).isEqualTo("on");
        assertThat(result.getReason()).isEqualTo(Reason.STATIC.toString());
    }

    @Test
    void resolveStringValue_returnsCorrectValue() {
        ProviderEvaluation<String> result =
                flagdCore.resolveStringValue("stringFlag", "default", new ImmutableContext());

        assertThat(result.getValue()).isEqualTo("hello");
        assertThat(result.getVariant()).isEqualTo("greeting");
        assertThat(result.getReason()).isEqualTo(Reason.STATIC.toString());
    }

    @Test
    void resolveIntegerValue_returnsCorrectValue() {
        ProviderEvaluation<Integer> result = flagdCore.resolveIntegerValue("intFlag", -1, new ImmutableContext());

        assertThat(result.getValue()).isEqualTo(1);
        assertThat(result.getVariant()).isEqualTo("one");
    }

    @Test
    void resolveDoubleValue_returnsCorrectValue() {
        ProviderEvaluation<Double> result = flagdCore.resolveDoubleValue("doubleFlag", -1.0, new ImmutableContext());

        assertThat(result.getValue()).isEqualTo(3.14);
        assertThat(result.getVariant()).isEqualTo("pi");
    }

    private static final String LONG_FLAGS = "{\"flags\":{"
            + "\"long\":{\"state\":\"ENABLED\",\"variants\":{\"v\":9000000000},\"defaultVariant\":\"v\"},"
            + "\"max-safe\":{\"state\":\"ENABLED\",\"variants\":{\"v\":9007199254740991},\"defaultVariant\":\"v\"},"
            + "\"over-safe\":{\"state\":\"ENABLED\",\"variants\":{\"v\":9007199254740992},\"defaultVariant\":\"v\"}"
            + "}}";

    @ParameterizedTest
    @CsvSource({"long,9000000000", "max-safe,9007199254740991"})
    void resolveDoubleValue_longFlag_widensWithoutLoss(String key, double expected) throws FlagStoreException {
        flagdCore.setFlags(LONG_FLAGS);
        ProviderEvaluation<Double> result = flagdCore.resolveDoubleValue(key, -1.0, new ImmutableContext());

        assertThat(result.getErrorCode()).isNull();
        assertThat(result.getValue()).isEqualTo(expected);
    }

    @Test
    void resolveDoubleValue_outsideSafeRange_reportsTypeMismatch() throws FlagStoreException {
        flagdCore.setFlags(LONG_FLAGS);
        assertThatThrownBy(() -> flagdCore.resolveDoubleValue("over-safe", -1.0, new ImmutableContext()))
                .isInstanceOf(TypeMismatchError.class);
    }

    @Test
    void setFlags_nullFlag_loadsOtherFlags() throws FlagStoreException {
        flagdCore.setFlags("{\"flags\":{\"bad\":null,"
                + "\"ok\":{\"state\":\"ENABLED\",\"variants\":{\"v\":1},\"defaultVariant\":\"v\"}"
                + "}}");
        assertThat(flagdCore
                        .resolveIntegerValue("ok", -1, new ImmutableContext())
                        .getValue())
                .isEqualTo(1);
    }

    @Test
    void setFlags_flagWithoutVariants_loadsOtherFlags() throws FlagStoreException {
        flagdCore.setFlags("{\"flags\":{"
                + "\"no-variants\":{\"state\":\"ENABLED\",\"defaultVariant\":\"v\"},"
                + "\"ok\":{\"state\":\"ENABLED\",\"variants\":{\"v\":1},\"defaultVariant\":\"v\"}"
                + "}}");
        assertThat(flagdCore
                        .resolveIntegerValue("ok", -1, new ImmutableContext())
                        .getValue())
                .isEqualTo(1);
    }

    @Test
    void resolveIntegerValue_longFlag_reportsTypeMismatch() throws FlagStoreException {
        flagdCore.setFlags(LONG_FLAGS);
        assertThatThrownBy(() -> flagdCore.resolveIntegerValue("long", -1, new ImmutableContext()))
                .isInstanceOf(TypeMismatchError.class);
    }

    @Test
    void resolveDoubleValue_integerFlag_widensWithoutLoss() {
        ProviderEvaluation<Double> result = flagdCore.resolveDoubleValue("intFlag", -1.0, new ImmutableContext());

        assertThat(result.getValue()).isEqualTo(1.0);
        assertThat(result.getVariant()).isEqualTo("one");
    }

    @Test
    void resolveIntegerValue_integralDouble_narrowsWithoutLoss() {
        ProviderEvaluation<Integer> result =
                flagdCore.resolveIntegerValue("integralDoubleFlag", -1, new ImmutableContext());

        assertThat(result.getValue()).isEqualTo(10);
        assertThat(result.getVariant()).isEqualTo("ten");
    }

    @Test
    void resolveIntegerValue_fractionalDouble_reportsTypeMismatch() {
        // 3.14 as 3 would be indistinguishable from a flag that really is 3
        assertThatThrownBy(() -> flagdCore.resolveIntegerValue("doubleFlag", -1, new ImmutableContext()))
                .isInstanceOf(TypeMismatchError.class)
                .hasMessageContaining("not an integer");
    }

    @Test
    void resolveIntegerValue_doubleBeyondIntRange_reportsTypeMismatch() {
        // intValue() would have clamped this to Integer.MAX_VALUE. 1e18 is an integer, so the
        // message has to say which problem it is rather than calling it a fraction.
        assertThatThrownBy(() -> flagdCore.resolveIntegerValue("hugeDoubleFlag", -1, new ImmutableContext()))
                .isInstanceOf(TypeMismatchError.class)
                .hasMessageContaining("outside the range of a 32-bit integer");
    }

    @Test
    void resolveBooleanValue_flagNotFound_returnsError() {
        ProviderEvaluation<Boolean> result =
                flagdCore.resolveBooleanValue("missingFlag", false, new ImmutableContext());

        assertThat(result.getErrorCode()).isNotNull();
        assertThat(result.getErrorMessage()).contains("not found");
    }

    @Test
    void resolveBooleanValue_disabledFlag_returnsDisabledReasonWithDefault() {
        ProviderEvaluation<Boolean> result =
                flagdCore.resolveBooleanValue("disabledFlag", false, new ImmutableContext());

        assertThat(result.getErrorCode()).isNull();
        assertThat(result.getValue()).isFalse();
        assertThat(result.getVariant()).isNull();
        assertThat(result.getReason()).isEqualTo(Reason.DISABLED.toString());
    }

    @Test
    void resolveObjectValue_disabledFlag_returnsDisabledReasonWithDefault() {
        ProviderEvaluation<Value> result = flagdCore.resolveObjectValue("disabledFlag", null, new ImmutableContext());

        assertThat(result.getErrorCode()).isNull();
        assertThat(result.getValue()).isNull();
        assertThat(result.getVariant()).isNull();
        assertThat(result.getReason()).isEqualTo(Reason.DISABLED.toString());
    }

    @Test
    void getFlagSetMetadata_returnsMetadata() {
        assertThat(flagdCore.getFlagSetMetadata()).containsEntry("version", "1.0.0");
    }

    @Test
    void setFlagsAndGetChangedKeys_returnsChangedKeys() throws FlagStoreException {
        var changedKeys = flagdCore.setFlagsAndGetChangedKeys(flagsConfig);
        assertThat(changedKeys).isEmpty(); // No changes, same config

        // Change the config
        String newConfig = flagsConfig.replace("\"on\": true", "\"on\": false");
        changedKeys = flagdCore.setFlagsAndGetChangedKeys(newConfig);
        assertThat(changedKeys).contains("boolFlag");
    }

    @Test
    void setFlagsAndGetChangedKeys_detectsRemovedFlags() throws FlagStoreException {
        // Given: initial config has boolFlag
        assertThat(flagdCore
                        .resolveBooleanValue("boolFlag", false, new ImmutableContext())
                        .getValue())
                .isTrue();

        // When: update with config that removes boolFlag (keeps only stringFlag)
        String configWithoutBoolFlag = "{"
                + "\"$schema\": \"https://flagd.dev/schema/v0/flags.json\","
                + "\"flags\": {"
                + "  \"stringFlag\": {"
                + "    \"state\": \"ENABLED\","
                + "    \"defaultVariant\": \"greeting\","
                + "    \"variants\": { \"greeting\": \"hello\" }"
                + "  }"
                + "},"
                + "\"metadata\": { \"version\": \"1.0.0\" }"
                + "}";
        var changedKeys = flagdCore.setFlagsAndGetChangedKeys(configWithoutBoolFlag);

        // Then: boolFlag should be in the changed keys (it was removed)
        assertThat(changedKeys).contains("boolFlag");
    }

    @Test
    void resolveBooleanValue_flagWithNullMetadata_doesNotThrowNPE() {
        String configWithNullMetadata = "{"
                + "\"$schema\": \"https://flagd.dev/schema/v0/flags.json\","
                + "\"flags\": {"
                + "  \"nullMetadataFlag\": {"
                + "    \"state\": \"ENABLED\","
                + "    \"defaultVariant\": \"on\","
                + "    \"variants\": { \"on\": true }"
                + "  }"
                + "}"
                + "}";

        assertThatNoException().isThrownBy(() -> {
            flagdCore.setFlags(configWithNullMetadata);
            ProviderEvaluation<Boolean> result =
                    flagdCore.resolveBooleanValue("nullMetadataFlag", false, new ImmutableContext());
            assertThat(result.getFlagMetadata()).isNotNull();
        });
    }

    private static final String REASON_FLAGS = "{\"flags\":{"
            + "\"no-default-static\":{\"state\":\"ENABLED\",\"variants\":{\"a\":\"A\"}},"
            + "\"null-default-static\":{\"state\":\"ENABLED\",\"variants\":{\"a\":\"A\"},"
            + "\"defaultVariant\":null},"
            + "\"no-default-targeting\":{\"state\":\"ENABLED\",\"variants\":{\"a\":\"A\"},"
            + "\"targeting\":{\"if\":[{\"==\":[{\"var\":\"email\"},\"x@y.z\"]},\"a\",null]}},"
            + "\"default-targeting\":{\"state\":\"ENABLED\",\"variants\":{\"a\":\"A\",\"b\":\"B\"},"
            + "\"defaultVariant\":\"b\","
            + "\"targeting\":{\"if\":[{\"==\":[{\"var\":\"email\"},\"x@y.z\"]},\"a\",null]}},"
            + "\"unknown-variant\":{\"state\":\"ENABLED\",\"variants\":{\"a\":\"A\"},"
            + "\"targeting\":{\"if\":[true,\"missing\",null]}}"
            + "}}";

    @ParameterizedTest
    @CsvSource({"no-default-static", "null-default-static", "no-default-targeting"})
    void noVariantDetermined_reportsFallbackWithCallerDefault(String key) throws FlagStoreException {
        flagdCore.setFlags(REASON_FLAGS);

        ProviderEvaluation<String> result = flagdCore.resolveStringValue(key, "code-default", new ImmutableContext());

        assertThat(result.getValue()).isEqualTo("code-default");
        assertThat(result.getVariant()).isNull();
        assertThat(result.getReason()).isEqualTo(Evaluator.REASON_FALLBACK).isEqualTo("FALLBACK");
        assertThat(result.getErrorCode()).isNull();
    }

    @Test
    void noDefaultVariant_targetingMatch_reportsTargetingMatch() throws FlagStoreException {
        flagdCore.setFlags(REASON_FLAGS);

        ProviderEvaluation<String> result = flagdCore.resolveStringValue(
                "no-default-targeting", "code-default", new ImmutableContext(Map.of("email", new Value("x@y.z"))));

        assertThat(result.getValue()).isEqualTo("A");
        assertThat(result.getVariant()).isEqualTo("a");
        assertThat(result.getReason()).isEqualTo(Reason.TARGETING_MATCH.toString());
    }

    @Test
    void targetingReturnsNull_withDefaultVariant_reportsDefault() throws FlagStoreException {
        flagdCore.setFlags(REASON_FLAGS);

        ProviderEvaluation<String> result =
                flagdCore.resolveStringValue("default-targeting", "code-default", new ImmutableContext());

        assertThat(result.getValue()).isEqualTo("B");
        assertThat(result.getVariant()).isEqualTo("b");
        assertThat(result.getReason()).isEqualTo(Reason.DEFAULT.toString());
    }

    @Test
    void targetingReturnsUndefinedVariant_isAnError() throws FlagStoreException {
        flagdCore.setFlags(REASON_FLAGS);

        assertThatThrownBy(
                        () -> flagdCore.resolveStringValue("unknown-variant", "code-default", new ImmutableContext()))
                .isInstanceOf(GeneralError.class);
    }
}
