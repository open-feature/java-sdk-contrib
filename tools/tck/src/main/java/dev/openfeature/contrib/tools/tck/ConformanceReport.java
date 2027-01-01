package dev.openfeature.contrib.tools.tck;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.cucumber.core.plugin.MessageFormatter;
import io.cucumber.messages.ProtocolVersion;
import io.cucumber.messages.types.Envelope;
import io.cucumber.messages.types.TestRunFinished;
import io.cucumber.plugin.event.EventHandler;
import io.cucumber.plugin.event.EventPublisher;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The conformance report of one run, in the form of the specification's report schema:
 * {@code <configuration>.json} and, beside it, {@code <configuration>.ndjson}, the Cucumber Messages
 * of the canonical scenarios. Written only when {@code TCK_REPORT_DIR} or {@code -Dtck.report.dir}
 * names a directory, and only for a run whose results can stand for it.
 */
final class ConformanceReport {

    /** The open-feature/spec commit the packaged assets come from. */
    static final String SPEC_REVISION = "10b1a610ed0afe6bf0e38b441d7362f5a76cb47d";

    static final String DIRECTORY_PROPERTY = "tck.report.dir";

    private static final Logger log = LoggerFactory.getLogger(ConformanceReport.class);

    private final Path directory;
    private final ByteArrayOutputStream results = new ByteArrayOutputStream();

    private ConformanceReport(Path directory) {
        this.directory = directory;
    }

    /** The report this run is to write, or {@code null} when no directory is configured. */
    static ConformanceReport requested() {
        String directory = System.getProperty(DIRECTORY_PROPERTY, System.getenv("TCK_REPORT_DIR"));
        return directory == null || directory.trim().isEmpty()
                ? null
                : new ConformanceReport(Paths.get(directory.trim()));
    }

    /** Collects the results of the run; {@code passed} says, at its end, whether conformance did. */
    void collect(EventPublisher publisher, BooleanSupplier passed) {
        new MessageFormatter(results).setEventPublisher(canonicalOnly(publisher, passed));
    }

    /** Removes what an earlier run left, so that a run that writes no report leaves none behind. */
    void remove(String configuration) {
        try {
            Files.deleteIfExists(directory.resolve(fileName(configuration) + ".json"));
            Files.deleteIfExists(directory.resolve(fileName(configuration) + ".ndjson"));
        } catch (IOException e) {
            throw new UncheckedIOException("could not remove the earlier conformance report in " + directory, e);
        }
    }

    void write(RunRecord record, RunVerdict verdict) {
        if (!verdict.reportable) {
            log.warn("No conformance report for {}: the run is partial or has no result", record.configuration);
            return;
        }
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode report = mapper.createObjectNode().put("schemaVersion", "1");
        report.putObject("provider")
                .put("name", record.provider == null ? record.configuration : record.provider)
                .put("language", "java")
                .put("configuration", record.configuration);
        report.putObject("sdk")
                .put("name", "dev.openfeature:sdk")
                .put("version", version("/META-INF/maven/dev.openfeature/sdk/pom.properties", "version"));
        report.putObject("tck")
                .put("implementation", "java-sdk-contrib/tools/tck")
                .put("version", version("tck-build.properties", "tck.version"))
                .put("specRevision", SPEC_REVISION);
        report.putObject("backend")
                .put("backendType", record.backendType.wireValue())
                .put("description", String.valueOf(record.backendDescription));
        ArrayNode declared = report.putObject("declaration").putArray("declared");
        record.claimed.forEach(capability -> declared.add(capability.tag()));
        report.put("conformance", verdict.conformance == RunVerdict.Result.PASSED ? "passed" : "failed");
        if (!verdict.deviations.isEmpty()) {
            report.set("knownDeviations", mapper.valueToTree(verdict.deviations));
        }
        byte[] stream = results.toByteArray();
        String location = fileName(record.configuration) + ".ndjson";
        report.putObject("results")
                .put("format", "cucumber-messages")
                .put("formatVersion", ProtocolVersion.getVersion())
                .put("location", location)
                .put("digest", digest(stream));
        Path envelope = directory.resolve(fileName(record.configuration) + ".json");
        try {
            Files.createDirectories(directory);
            Files.write(directory.resolve(location), stream);
            // last: the envelope is what says that there is a report
            Files.write(envelope, mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(report));
        } catch (IOException e) {
            throw new UncheckedIOException("could not write the conformance report to " + directory, e);
        }
        log.info("Conformance report written to {}", envelope);
    }

    // a configuration name is not a path: "flagd/rpc" stays inside the directory
    private static String fileName(String configuration) {
        return configuration.replaceAll("[^A-Za-z0-9._-]", "-");
    }

    /**
     * Keeps the provider's own tests out of the results: their scenarios, what is said about those,
     * suggestions for steps nothing defines, and their part in how the run ended.
     */
    private static EventPublisher canonicalOnly(EventPublisher publisher, BooleanSupplier passed) {
        Set<String> own = ConcurrentHashMap.newKeySet();
        return new EventPublisher() {
            @Override
            public <T> void registerHandlerFor(Class<T> type, EventHandler<T> handler) {
                publisher.registerHandlerFor(type, event -> {
                    if (!(event instanceof Envelope)) {
                        handler.receive(event);
                        return;
                    }
                    Envelope envelope = (Envelope) event;
                    if (!envelope.getSuggestion().isPresent() && !isOwn(envelope, own)) {
                        handler.receive(type.cast(envelope.getTestRunFinished()
                                .map(end -> ofConformance(end, passed.getAsBoolean()))
                                .orElse(envelope)));
                    }
                });
            }

            @Override
            public <T> void removeHandlerFor(Class<T> type, EventHandler<T> handler) {
                publisher.removeHandlerFor(type, handler);
            }
        };
    }

    // the runner's own end speaks for the provider's tests too, down to the trace of a failing hook
    private static Envelope ofConformance(TestRunFinished end, boolean passed) {
        return Envelope.of(new TestRunFinished(
                null,
                passed,
                end.getTimestamp(),
                null,
                end.getTestRunStartedId().orElse(null)));
    }

    // by the URI first, then by the ids that follow from it
    private static boolean isOwn(Envelope envelope, Set<String> own) {
        return Stream.of(
                        envelope.getSource().map(source -> isOwn(source.getUri())),
                        envelope.getGherkinDocument()
                                .map(document -> isOwn(document.getUri().orElse(""))),
                        envelope.getPickle().map(pickle -> isOwn(pickle.getUri()) && own.add(pickle.getId())),
                        envelope.getTestCase().map(test -> own.contains(test.getPickleId()) && own.add(test.getId())),
                        envelope.getTestCaseStarted()
                                .map(start -> own.contains(start.getTestCaseId()) && own.add(start.getId())),
                        envelope.getTestStepStarted().map(step -> own.contains(step.getTestCaseStartedId())),
                        envelope.getTestStepFinished().map(step -> own.contains(step.getTestCaseStartedId())),
                        envelope.getAttachment()
                                .map(attachment -> own.contains(
                                        attachment.getTestCaseStartedId().orElse(""))),
                        envelope.getTestCaseFinished().map(end -> own.contains(end.getTestCaseStartedId())))
                .anyMatch(answer -> answer.orElse(false));
    }

    private static boolean isOwn(String uri) {
        return !uri.startsWith("classpath:" + ProviderTck.FEATURES + "/");
    }

    private static String version(String resource, String key) {
        Properties properties = new Properties();
        try (InputStream in = ConformanceReport.class.getResourceAsStream(resource)) {
            if (in != null) {
                properties.load(in);
            }
        } catch (IOException e) {
            log.warn("Could not read {}", resource, e);
        }
        return properties.getProperty(key, "unknown");
    }

    private static String digest(byte[] stream) {
        try {
            StringBuilder hex = new StringBuilder("sha256:");
            for (byte b : MessageDigest.getInstance("SHA-256").digest(stream)) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("This JVM does not provide SHA-256", e);
        }
    }
}
