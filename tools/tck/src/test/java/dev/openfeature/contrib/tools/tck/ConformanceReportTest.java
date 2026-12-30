package dev.openfeature.contrib.tools.tck;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import io.cucumber.junit.platform.engine.Constants;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The conformance report of whole suites, checked against a copy of the specification's schema. */
class ConformanceReportTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path directory;

    @BeforeEach
    void askForReports() {
        Scripted.reset();
        TckVerdict.forgetEarlierAttempts();
        System.setProperty(ConformanceReport.DIRECTORY_PROPERTY, directory.toString());
    }

    @AfterEach
    void stopAsking() {
        System.clearProperty(ConformanceReport.DIRECTORY_PROPERTY);
        Scripted.reset();
        TckVerdict.forgetEarlierAttempts();
    }

    @Test
    @DisplayName("a report says what was claimed and that conformance passed, with canonical results only")
    void aPassingRun(@TempDir Path own) throws Exception {
        Scripted.capabilities = EnumSet.of(Capability.OBJECT);
        Scripted.deviations = List.of(
                KnownDeviation.tracked(Capability.TARGETING, "https://example.invalid/1", "no targeting"),
                KnownDeviation.untrackedBasic("Resolve values", "fixed since"));
        // fail the own tests and so the command, but say nothing about conformance
        Scripted.failingAfterAll = true;
        Files.createDirectories(own.resolve("extensions"));
        Files.write(
                own.resolve("extensions/undefined.feature"),
                "Feature: own\n  Scenario: own\n    Given a step nothing defines\n".getBytes(StandardCharsets.UTF_8));

        assertThat(RunVerdictTest.runWith(own).passed()).isFalse();

        JsonNode report = validReport();
        assertThat(report.path("conformance").asText()).isEqualTo("passed");
        assertThat(report.path("provider").path("name").asText()).isEqualTo("InMemoryProvider");
        assertThat(report.path("backend").path("backendType").asText()).isEqualTo("in-process");
        assertThat(report.path("declaration").path("declared").toString()).isEqualTo("[\"@object\"]");
        assertThat(report.path("knownDeviations").findValuesAsText("summary")).containsExactly("no targeting");

        String results = results(report);
        assertThat(results).doesNotContain("classpath:extensions");
        List<String> finished = new ArrayList<>();
        for (String line : results.split("\n")) {
            JsonNode message = MAPPER.readTree(line);
            if (message.has("testCaseFinished")) {
                finished.add(line);
            }
        }
        assertThat(finished).hasSize(ScenarioCatalogue.canonical().size());
        assertThat(results).contains("Skipped: not claimed");
        // the provider's own suite hook failed: the results must not say so, or how
        assertThat(results)
                .contains("\"testRunFinished\":{\"success\":true")
                .doesNotContain("\"suggestion\"", "an adopter's suite hook failed");
    }

    @Test
    @DisplayName("a failing basic scenario is reported as failed, with the deviation that explains it")
    void aFailingRun() throws Exception {
        Scripted.deviations = List.of(KnownDeviation.untrackedBasic("Resolve values", "booleans are off"));
        RunVerdictTest.breakBooleanFlag();

        assertThat(RunVerdictTest.run().passed()).isFalse();

        JsonNode report = validReport();
        assertThat(report.path("conformance").asText()).isEqualTo("failed");
        assertThat(report.path("knownDeviations").findValuesAsText("scenario")).containsExactly("Resolve values");
        assertThat(results(report)).contains("\"status\":\"FAILED\"");
    }

    @Test
    @DisplayName("a partial run and a run with no result write none, and remove an earlier one")
    void noReportWithoutAResult() {
        RunVerdictTest.run();
        assertThat(directory.resolve("scripted.json")).exists();

        TckVerdict.forgetEarlierAttempts();
        RunVerdictTest.run(Constants.FILTER_NAME_PROPERTY_NAME, "^Resolve values$");
        assertThat(directory).isEmptyDirectory();

        TckVerdict.forgetEarlierAttempts();
        RunVerdictTest.run();
        Scripted.startSuite = () -> {
            throw new IllegalStateException("no backend");
        };
        TckVerdict.forgetEarlierAttempts();
        RunVerdictTest.run();
        assertThat(directory).isEmptyDirectory();
    }

    private JsonNode validReport() throws IOException {
        JsonNode report = MAPPER.readTree(Files.readAllBytes(directory.resolve("scripted.json")));
        try (InputStream schema = getClass().getResourceAsStream("/report-schema/conformance-report.schema.json")) {
            assertThat(JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                            .getSchema(schema)
                            .validate(report))
                    .isEmpty();
        }
        return report;
    }

    private String results(JsonNode report) throws IOException, NoSuchAlgorithmException {
        byte[] results = Files.readAllBytes(
                directory.resolve(report.path("results").path("location").asText()));
        assertThat(report.path("results").path("digest").asText())
                .isEqualTo(String.format(
                        "sha256:%064x",
                        new BigInteger(1, MessageDigest.getInstance("SHA-256").digest(results))));
        return new String(results, StandardCharsets.UTF_8);
    }
}
