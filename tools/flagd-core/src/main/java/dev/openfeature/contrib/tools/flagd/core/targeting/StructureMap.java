package dev.openfeature.contrib.tools.flagd.core.targeting;

import dev.openfeature.sdk.Value;
import java.util.AbstractList;
import java.util.AbstractMap;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A read-only view of OpenFeature values that converts a value only when JSON Logic reads it.
 */
class StructureMap extends AbstractMap<String, Object> {

    private final Map<String, Value> values;

    StructureMap(Map<String, Value> values) {
        this.values = values;
    }

    @Override
    public boolean containsKey(Object key) {
        return values.containsKey(key);
    }

    @Override
    public Object get(Object key) {
        return convertValue(values.get(key));
    }

    @Override
    public int size() {
        return values.size();
    }

    @Override
    public Set<Entry<String, Object>> entrySet() {
        Map<String, Object> converted = new LinkedHashMap<>();
        values.forEach((key, value) -> converted.put(key, convertValue(value)));
        return Collections.unmodifiableMap(converted).entrySet();
    }

    static Object convertValue(Value value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isStructure()) {
            // asUnmodifiableMap() does not clone, unlike Structure.getValue().
            return new StructureMap(value.asStructure().asUnmodifiableMap());
        }
        if (value.isList()) {
            // An indexed read converts only the element that it reads.
            List<Value> list = value.asList();
            return new AbstractList<Object>() {
                @Override
                public Object get(int index) {
                    return convertValue(list.get(index));
                }

                @Override
                public int size() {
                    return list.size();
                }
            };
        }
        return value.asObject();
    }
}
