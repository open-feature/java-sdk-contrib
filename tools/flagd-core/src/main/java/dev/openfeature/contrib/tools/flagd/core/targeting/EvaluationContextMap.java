package dev.openfeature.contrib.tools.flagd.core.targeting;

import dev.openfeature.sdk.EvaluationContext;
import dev.openfeature.sdk.Value;
import java.util.AbstractMap;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * A read-only view of an {@link EvaluationContext} for JSON Logic evaluation.
 *
 * <p>JSON Logic rules normally read only a small part of an evaluation context. Converting the
 * complete context with {@link EvaluationContext#asObjectMap()} copies every map and list on every
 * flag evaluation. This view converts only the values that the rule reads. The synthetic
 * {@code targetingKey} and {@code $flagd} properties keep their precedence over context attributes.
 */
final class EvaluationContextMap extends AbstractMap<String, Object> {

    private final EvaluationContext context;
    private final String flagKey;
    private final long timestamp;
    private Map<String, Object> flagdProperties;
    private Set<String> contextKeys;
    // The context clones a value on each getValue call. JSON Logic calls containsKey and then get for
    // the same key, so keep the last read. Keep earlier reads in a map, which the view creates only
    // when a rule reads a second key.
    private String lastKey;
    private Value lastValue;
    private Map<String, Value> earlierReads;

    EvaluationContextMap(EvaluationContext context, String flagKey, long timestamp) {
        this.context = context;
        this.flagKey = flagKey;
        this.timestamp = timestamp;
    }

    @Override
    public boolean containsKey(Object key) {
        return Operator.TARGET_KEY.equals(key)
                || Operator.FLAGD_PROPS_KEY.equals(key)
                || (key instanceof String
                        && (read((String) key) != null || contextKeys().contains(key)));
    }

    @Override
    public Object get(Object key) {
        if (Operator.TARGET_KEY.equals(key)) {
            return context.getTargetingKey();
        }
        if (Operator.FLAGD_PROPS_KEY.equals(key)) {
            return flagdProperties();
        }
        return key instanceof String ? StructureMap.convertValue(read((String) key)) : null;
    }

    @Override
    public int size() {
        Set<String> keys = context.keySet();
        int size = keys.size();
        if (!keys.contains(Operator.TARGET_KEY)) {
            size++;
        }
        if (!keys.contains(Operator.FLAGD_PROPS_KEY)) {
            size++;
        }
        return size;
    }

    @Override
    public Set<Entry<String, Object>> entrySet() {
        Map<String, Object> converted = new LinkedHashMap<>();
        for (String key : context.keySet()) {
            converted.put(key, StructureMap.convertValue(context.getValue(key)));
        }
        converted.put(Operator.TARGET_KEY, context.getTargetingKey());
        converted.put(Operator.FLAGD_PROPS_KEY, flagdProperties());
        return Collections.unmodifiableMap(converted).entrySet();
    }

    private Value read(String key) {
        if (key.equals(lastKey)) {
            return lastValue;
        }
        if (lastKey != null) {
            if (earlierReads == null) {
                earlierReads = new HashMap<>();
            }
            earlierReads.put(lastKey, lastValue);
        }
        lastValue =
                earlierReads != null && earlierReads.containsKey(key) ? earlierReads.get(key) : context.getValue(key);
        lastKey = key;
        return lastValue;
    }

    // A key can map to a raw null value. keySet() copies the keys, so read it only for null values.
    private Set<String> contextKeys() {
        if (contextKeys == null) {
            contextKeys = context.keySet();
        }
        return contextKeys;
    }

    private Map<String, Object> flagdProperties() {
        if (flagdProperties == null) {
            flagdProperties = new FlagdPropertiesMap(flagKey, timestamp);
        }
        return flagdProperties;
    }

    private static final class FlagdPropertiesMap extends AbstractMap<String, Object> {

        private final String flagKey;
        private final Long timestamp;

        private FlagdPropertiesMap(String flagKey, long timestamp) {
            this.flagKey = flagKey;
            this.timestamp = timestamp;
        }

        @Override
        public boolean containsKey(Object key) {
            return Operator.FLAG_KEY.equals(key) || Operator.TIME_STAMP.equals(key);
        }

        @Override
        public Object get(Object key) {
            if (Operator.FLAG_KEY.equals(key)) {
                return flagKey;
            }
            if (Operator.TIME_STAMP.equals(key)) {
                return timestamp;
            }
            return null;
        }

        @Override
        public int size() {
            return 2;
        }

        @Override
        public Set<Entry<String, Object>> entrySet() {
            Set<Entry<String, Object>> entries = new LinkedHashSet<>();
            entries.add(new SimpleImmutableEntry<>(Operator.FLAG_KEY, flagKey));
            entries.add(new SimpleImmutableEntry<>(Operator.TIME_STAMP, timestamp));
            return Collections.unmodifiableSet(entries);
        }
    }
}
