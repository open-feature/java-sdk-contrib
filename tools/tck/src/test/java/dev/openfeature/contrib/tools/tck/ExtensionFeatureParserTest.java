package dev.openfeature.contrib.tools.tck;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The stand-in applies to the adopter's feature files and to nothing else. */
class ExtensionFeatureParserTest {

    private static final byte[] BROKEN =
            "Feature: f\n  Scenario: s\n    Given a step\n  nonsense \"\"\"\n".getBytes(StandardCharsets.UTF_8);

    @Test
    @DisplayName("a broken extension file becomes one scenario that says why")
    void aBrokenExtensionFileIsReplaced() {
        assertThat(ScenarioCatalogue.compile("classpath:extensions/broken.feature", BROKEN))
                .singleElement()
                .satisfies(scenario -> {
                    assertThat(scenario.name).isEqualTo("extensions/broken.feature does not load");
                    assertThat(scenario.tags).containsExactly("@tck-load-failure");
                });
    }

    @Test
    @DisplayName("any other broken file still fails to parse")
    void otherFilesAreLeftToCucumber() {
        assertThatThrownBy(() -> ScenarioCatalogue.compile("classpath:gherkin/broken.feature", BROKEN))
                .hasMessageContaining("Failed to parse");
    }
}
