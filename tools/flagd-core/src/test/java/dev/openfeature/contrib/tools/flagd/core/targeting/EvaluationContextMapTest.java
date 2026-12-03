package dev.openfeature.contrib.tools.flagd.core.targeting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openfeature.sdk.ImmutableContext;
import dev.openfeature.sdk.ImmutableStructure;
import dev.openfeature.sdk.Value;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EvaluationContextMapTest {

    @Test
    void exposesNestedStructuresAndListsAsObjectViews() {
        Instant timestamp = Instant.parse("2026-01-02T03:04:05Z");
        ImmutableStructure environment = new ImmutableStructure(Map.of(
                "host", new Value("example"),
                "ports", new Value(List.of(new Value(8080), new Value(8443))),
                "started", new Value(timestamp),
                "nullable", new Value()));
        EvaluationContextMap view = new EvaluationContextMap(
                new ImmutableContext("target", Map.of("env", new Value(environment))), "flag", 123L);

        Map<?, ?> env = (Map<?, ?>) view.get("env");
        List<?> ports = (List<?>) env.get("ports");

        assertEquals("example", env.get("host"));
        assertEquals(8080, ports.get(0));
        assertEquals(8443, ports.get(1));
        assertEquals(timestamp, env.get("started"));
        assertTrue(env.containsKey("nullable"));
        assertNull(env.get("nullable"));
        assertFalse(env.containsKey("missing"));
    }

    @Test
    void syntheticPropertiesOverrideContextAttributes() {
        ImmutableContext context = new ImmutableContext(
                "real-target",
                Map.of(
                        Operator.TARGET_KEY, new Value("spoofed-target"),
                        Operator.FLAGD_PROPS_KEY,
                                new Value(
                                        new ImmutableStructure(Map.of(Operator.FLAG_KEY, new Value("spoofed-flag"))))));
        EvaluationContextMap view = new EvaluationContextMap(context, "real-flag", 123L);

        assertEquals("real-target", view.get(Operator.TARGET_KEY));
        Map<?, ?> flagdProperties = (Map<?, ?>) view.get(Operator.FLAGD_PROPS_KEY);
        assertEquals("real-flag", flagdProperties.get(Operator.FLAG_KEY));
        assertEquals(123L, flagdProperties.get(Operator.TIME_STAMP));
        assertEquals(2, view.size());
    }

    @Test
    void entrySetContainsConvertedContextAndSyntheticProperties() {
        EvaluationContextMap view =
                new EvaluationContextMap(new ImmutableContext(Map.of("enabled", new Value(true))), "flag", 123L);

        Map<String, Object> copied = new HashMap<>(view);

        assertEquals(true, copied.get("enabled"));
        assertNull(copied.get(Operator.TARGET_KEY));
        assertTrue(copied.containsKey(Operator.FLAGD_PROPS_KEY));
    }
}
