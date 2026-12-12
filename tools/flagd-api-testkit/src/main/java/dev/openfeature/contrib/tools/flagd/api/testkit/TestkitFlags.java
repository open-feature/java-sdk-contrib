package dev.openfeature.contrib.tools.flagd.api.testkit;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Utility for loading the testkit's bundled flag configurations from the classpath.
 *
 * <p>The flag configurations are copied from the {@code open-feature/test-harness}
 * submodule ({@code evaluator/flags/*.json}) into the JAR at build time. The testkit hands
 * the JSON string of the running scenario's feature file to
 * {@link dev.openfeature.contrib.tools.flagd.api.Evaluator#setFlags(String)} through the
 * consumer's {@link EvaluatorFactory}.
 */
public final class TestkitFlags {

    static final String TESTKIT_FLAGS_RESOURCE = "flags/testkit-flags.json";

    private static final String FEATURE_SUFFIX = ".feature";

    private TestkitFlags() {}

    /**
     * Loads the shared flag configuration JSON from the classpath.
     *
     * @return the flag configuration as a JSON string
     * @throws IOException if the resource cannot be found or read
     */
    public static String loadFlags() throws IOException {
        return read(TESTKIT_FLAGS_RESOURCE);
    }

    /**
     * Loads the flag configuration belonging to one feature file: the harness pairs
     * {@code evaluator/gherkin/<name>.feature} with {@code evaluator/flags/<name>-flags.json}
     * where it ships one, and otherwise serves the feature from the shared
     * {@code testkit-flags.json}.
     *
     * <p>The files cannot be merged into a single configuration, because the harness reuses
     * flag keys across them — {@code errors.feature} asserts FLAG_NOT_FOUND for
     * {@code missing-flag}, which {@code jsonlogic-operators-flags.json} defines to exercise
     * the {@code missing} operator.
     *
     * @param featureUri the URI of the running scenario's feature file
     * @return the flag configuration as a JSON string
     * @throws IOException if the resource cannot be found or read
     */
    public static String loadFlags(String featureUri) throws IOException {
        String resource = flagsResourceFor(featureUri);
        return TestkitFlags.class.getClassLoader().getResource(resource) == null ? loadFlags() : read(resource);
    }

    private static String flagsResourceFor(String featureUri) {
        String name = featureUri.substring(featureUri.lastIndexOf('/') + 1);
        if (name.endsWith(FEATURE_SUFFIX)) {
            name = name.substring(0, name.length() - FEATURE_SUFFIX.length());
        }
        return "flags/" + name + "-flags.json";
    }

    private static String read(String resource) throws IOException {
        try (InputStream is = TestkitFlags.class.getClassLoader().getResourceAsStream(resource)) {
            if (is == null) {
                throw new IOException("Testkit flag resource not found on classpath: " + resource
                        + ". Ensure the flagd-api-testkit JAR was built with 'mvn generate-resources'.");
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
