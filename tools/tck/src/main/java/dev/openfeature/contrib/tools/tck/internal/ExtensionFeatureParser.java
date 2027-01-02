package dev.openfeature.contrib.tools.tck.internal;

import io.cucumber.core.gherkin.Feature;
import io.cucumber.core.gherkin.FeatureParser;
import java.net.URI;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Keeps an adopter's broken feature file from stopping the canonical scenarios.
 *
 * <p>Cucumber fails the discovery of its whole engine on the first file it cannot parse. This parser
 * hands every file to Cucumber's own, and replaces one under {@code extensions/} that does not parse
 * with a scenario that fails with the parser's message. The own tests fail for it; the canonical
 * scenarios run.
 *
 * <p>Registered via {@code META-INF/services}; Cucumber picks the parser with the highest
 * {@link #version()}. Any other file is left entirely to Cucumber's parser.
 */
public final class ExtensionFeatureParser implements FeatureParser {

    /** Marks the replacement scenario, which no tag selection may leave out. */
    public static final String LOAD_FAILURE_TAG = "@tck-load-failure";

    /** The replacement scenario's only step, defined in the TCK's own glue. */
    public static final String LOAD_FAILURE_STEP = "the extension file could not be loaded";

    private static final String EXTENSIONS = "extensions/";

    @Override
    public Optional<Feature> parse(URI path, String source, Supplier<UUID> idGenerator) {
        try {
            return cucumbers().parse(path, source, idGenerator);
        } catch (RuntimeException e) {
            if (!"classpath".equals(path.getScheme())
                    || !path.getSchemeSpecificPart().startsWith(EXTENSIONS)) {
                throw e;
            }
            return cucumbers().parse(path, loadFailure(path, e), idGenerator);
        }
    }

    @Override
    public String version() {
        // sorts after every version number Cucumber's parser reports
        return "z-openfeature-tck";
    }

    private static String loadFailure(URI path, RuntimeException why) {
        String message = String.valueOf(why.getMessage()).replace("\"\"\"", "'''");
        return LOAD_FAILURE_TAG + "\n"
                + "Feature: an extension file that does not load\n"
                + "  Scenario: " + path.getSchemeSpecificPart() + " does not load\n"
                + "    Given " + LOAD_FAILURE_STEP + "\n"
                + "      \"\"\"\n"
                + "      " + message.replace("\n", "\n      ") + "\n"
                + "      \"\"\"\n";
    }

    private static FeatureParser cucumbers() {
        for (FeatureParser parser :
                ServiceLoader.load(FeatureParser.class, ExtensionFeatureParser.class.getClassLoader())) {
            if (!(parser instanceof ExtensionFeatureParser)) {
                return parser;
            }
        }
        throw new IllegalStateException("Cucumber's own feature parser is not on the classpath.");
    }
}
