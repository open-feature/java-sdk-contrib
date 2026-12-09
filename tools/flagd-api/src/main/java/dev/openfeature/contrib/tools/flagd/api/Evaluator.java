package dev.openfeature.contrib.tools.flagd.api;

import dev.openfeature.sdk.EvaluationContext;
import dev.openfeature.sdk.ProviderEvaluation;
import dev.openfeature.sdk.Value;
import java.util.List;
import java.util.Map;

/**
 * Interface for in-process flag evaluation in flagd.
 * Combines flag storage and evaluation into a single abstraction.
 *
 * <p>A successful resolution reports one of these reasons:
 * <ul>
 *   <li>{@code STATIC}: the flag has no targeting; its default variant is used.</li>
 *   <li>{@code TARGETING_MATCH} or {@code SPLIT}: targeting selected a variant.</li>
 *   <li>{@code DEFAULT}: targeting returned no variant; the flag's default variant is used.</li>
 *   <li>{@code DISABLED}: the flag is disabled; the returned value is the caller's default.</li>
 *   <li>{@link #REASON_FALLBACK}: no variant could be determined, because the flag has no default variant and
 *       either has no targeting or targeting returned no variant. There is no value; the returned value is the
 *       caller's default and the variant is {@code null}.</li>
 * </ul>
 *
 * <p>{@code FALLBACK} is not an OpenFeature reason. A provider built on an evaluator reports it to its callers as
 * {@code DEFAULT}. Errors, such as a missing flag, a variant that is not defined or a type mismatch, are reported
 * as errors and never as {@code FALLBACK}.
 */
public interface Evaluator {

    /**
     * Reason reported when no variant could be determined: there is no value, and the returned value is the
     * caller's default.
     */
    String REASON_FALLBACK = "FALLBACK";

    /**
     * Set flag configurations from a JSON string.
     *
     * @param flagConfigurationJson the flag configuration JSON string
     * @throws FlagStoreException if parsing or setting fails
     */
    void setFlags(String flagConfigurationJson) throws FlagStoreException;

    /**
     * Set flag configurations and return the list of changed flag keys.
     * This is useful for emitting configuration change events.
     *
     * @param flagConfigurationJson the flag configuration JSON string
     * @return the list of flag keys that were changed (added, modified, or removed)
     * @throws FlagStoreException if parsing or setting fails
     */
    List<String> setFlagsAndGetChangedKeys(String flagConfigurationJson) throws FlagStoreException;

    /**
     * Get the current flag set metadata.
     * Flag set metadata is defined at the top level of the flag configuration.
     *
     * @return the flag set metadata (unmodifiable view)
     */
    Map<String, Object> getFlagSetMetadata();

    /**
     * Resolve a boolean flag value.
     *
     * @param flagKey the flag key
     * @param defaultValue the caller's default, returned for the {@code DISABLED} and {@link #REASON_FALLBACK}
     *     reasons
     * @param ctx      the evaluation context
     * @return the resolution result
     */
    ProviderEvaluation<Boolean> resolveBooleanValue(String flagKey, Boolean defaultValue, EvaluationContext ctx);

    /**
     * Resolve a string flag value.
     *
     * @param flagKey the flag key
     * @param defaultValue the caller's default, returned for the {@code DISABLED} and {@link #REASON_FALLBACK}
     *     reasons
     * @param ctx      the evaluation context
     * @return the resolution result
     */
    ProviderEvaluation<String> resolveStringValue(String flagKey, String defaultValue, EvaluationContext ctx);

    /**
     * Resolve an integer flag value.
     *
     * @param flagKey the flag key
     * @param defaultValue the caller's default, returned for the {@code DISABLED} and {@link #REASON_FALLBACK}
     *     reasons
     * @param ctx      the evaluation context
     * @return the resolution result
     */
    ProviderEvaluation<Integer> resolveIntegerValue(String flagKey, Integer defaultValue, EvaluationContext ctx);

    /**
     * Resolve a double/float flag value.
     *
     * @param flagKey the flag key
     * @param defaultValue the caller's default, returned for the {@code DISABLED} and {@link #REASON_FALLBACK}
     *     reasons
     * @param ctx      the evaluation context
     * @return the resolution result
     */
    ProviderEvaluation<Double> resolveDoubleValue(String flagKey, Double defaultValue, EvaluationContext ctx);

    /**
     * Resolve an object flag value.
     *
     * @param flagKey the flag key
     * @param defaultValue the caller's default, returned for the {@code DISABLED} and {@link #REASON_FALLBACK}
     *     reasons
     * @param ctx      the evaluation context
     * @return the resolution result
     */
    ProviderEvaluation<Value> resolveObjectValue(String flagKey, Value defaultValue, EvaluationContext ctx);
}
