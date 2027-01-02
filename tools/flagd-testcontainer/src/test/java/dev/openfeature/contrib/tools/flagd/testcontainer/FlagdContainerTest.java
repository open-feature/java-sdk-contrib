package dev.openfeature.contrib.tools.flagd.testcontainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.openfeature.contrib.providers.flagd.Config;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.images.builder.Transferable;

class FlagdContainerTest {

    private static final String STRING_FLAG = "{\"flags\":{\"string-flag\":{\"state\":\"ENABLED\","
            + "\"variants\":{\"greeting\":\"hi\",\"parting\":\"bye\"},\"defaultVariant\":\"%s\"}}}";

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void servesFlagsFromClasspath() throws Exception {
        try (FlagdContainer flagd = new FlagdContainer().withFlagsFromClasspath("flags.json")) {
            flagd.start();

            assertThat(evaluate(flagd, "boolean-flag")).contains("\"value\":true");
        }
    }

    @Test
    void servesFlagsFromString() throws Exception {
        try (FlagdContainer flagd = new FlagdContainer().withFlags(String.format(STRING_FLAG, "greeting"))) {
            flagd.start();

            assertThat(evaluate(flagd, "string-flag")).contains("\"value\":\"hi\"");
        }
    }

    @Test
    void servesFlagsFromHostFile(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("flags.json"), String.format(STRING_FLAG, "parting"));
        try (FlagdContainer flagd = new FlagdContainer().withFlagsFromFile(file)) {
            flagd.start();

            assertThat(evaluate(flagd, "string-flag")).contains("\"value\":\"bye\"");
        }
    }

    @Test
    void servesFlagsFromOwnerOnlyHostFile(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("flags.json"), String.format(STRING_FLAG, "parting"));
        assumeTrue(Files.getFileAttributeView(file, PosixFileAttributeView.class) != null);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        try (FlagdContainer flagd = new FlagdContainer().withFlagsFromFile(file)) {
            flagd.start();

            assertThat(evaluate(flagd, "string-flag")).contains("\"value\":\"bye\"");
        }
        assertThat(Files.getPosixFilePermissions(file)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
    }

    @Test
    void servesFlagSourceWithCommaInUri() throws Exception {
        try (FlagdContainer flagd = new FlagdContainer()
                .withCopyToContainer(Transferable.of(String.format(STRING_FLAG, "greeting")), "/etc/flagd/a,b.json")
                .withFlagSource("file:/etc/flagd/a,b.json")) {
            flagd.start();

            assertThat(evaluate(flagd, "string-flag")).contains("\"value\":\"hi\"");
        }
    }

    @Test
    void servesFlagsFromMultipleSources() throws Exception {
        try (FlagdContainer flagd = new FlagdContainer()
                .withFlagsFromClasspath("flags.json")
                .withFlags(String.format(STRING_FLAG, "greeting"))) {
            flagd.start();

            assertThat(evaluate(flagd, "boolean-flag")).contains("\"value\":true");
            assertThat(evaluate(flagd, "string-flag")).contains("\"value\":\"hi\"");
        }
    }

    @Test
    void updatesFlagsAtRuntime() throws Exception {
        try (FlagdContainer flagd = new FlagdContainer().withFlags(String.format(STRING_FLAG, "greeting"))) {
            flagd.start();
            assertThat(evaluate(flagd, "string-flag")).contains("\"value\":\"hi\"");

            flagd.updateFlags(String.format(STRING_FLAG, "parting"));

            await().atMost(Duration.ofSeconds(10))
                    .untilAsserted(
                            () -> assertThat(evaluate(flagd, "string-flag")).contains("\"value\":\"bye\""));
        }
    }

    @Test
    void exposesAllServicePorts() throws Exception {
        try (FlagdContainer flagd = new FlagdContainer().withFlagsFromClasspath("flags.json")) {
            flagd.start();

            assertThat(flagd.getEvaluationPort()).isPositive();
            assertThat(flagd.getManagementPort()).isPositive();
            assertThat(flagd.getSyncPort()).isPositive();
            assertThat(flagd.getOfrepPort()).isPositive();
            assertThat(flagd.getOfrepEndpoint())
                    .isEqualTo(
                            new URI("http", null, flagd.getHost(), flagd.getOfrepPort(), null, null, null).toString());
        }
    }

    @Test
    void exposesHostConnection() {
        try (FlagdContainer flagd = new FlagdContainer().withFlagsFromClasspath("flags.json")) {
            flagd.start();

            FlagdConnection connection = flagd.getConnection();
            assertThat(connection.getHost()).isEqualTo(flagd.getHost());
            assertThat(connection.getEvaluationPort()).isEqualTo(flagd.getEvaluationPort());
            assertThat(connection.getManagementPort()).isEqualTo(flagd.getManagementPort());
            assertThat(connection.getSyncPort()).isEqualTo(flagd.getSyncPort());
            assertThat(connection.getOfrepPort()).isEqualTo(flagd.getOfrepPort());
            assertThat(connection.toEnv(Config.Resolver.RPC))
                    .isEqualTo(Map.of(
                            "FLAGD_RESOLVER",
                            "rpc",
                            "FLAGD_HOST",
                            flagd.getHost(),
                            "FLAGD_PORT",
                            String.valueOf(flagd.getEvaluationPort()),
                            "FLAGD_TLS",
                            "false"));
            assertThat(connection.toEnv(Config.Resolver.IN_PROCESS))
                    .containsEntry("FLAGD_RESOLVER", "in-process")
                    .containsEntry("FLAGD_PORT", String.valueOf(flagd.getSyncPort()))
                    .containsEntry("FLAGD_SYNC_PORT", String.valueOf(flagd.getSyncPort()));
        }
    }

    @Test
    void isReachableFromContainerOnSameNetwork() {
        try (Network network = Network.newNetwork();
                FlagdContainer flagd = new FlagdContainer()
                        .withFlagsFromClasspath("flags.json")
                        .withNetwork(network)
                        .withNetworkAliases("flagd")) {
            flagd.start();
            FlagdConnection connection = flagd.getNetworkConnection();
            assertThat(connection.toEnv(Config.Resolver.IN_PROCESS))
                    .containsEntry("FLAGD_HOST", "flagd")
                    .containsEntry("FLAGD_PORT", "8015");

            try (GenericContainer<?> app = new GenericContainer<>("curlimages/curl:8.11.1")
                    .withNetwork(network)
                    .withEnv(connection.toEnv(Config.Resolver.RPC))
                    .withCommand(
                            "-s",
                            "-X",
                            "POST",
                            "-H",
                            "Content-Type: application/json",
                            "-d",
                            "{\"context\":{}}",
                            connection.getOfrepEndpoint() + "/ofrep/v1/evaluate/flags/boolean-flag")
                    .withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(Duration.ofSeconds(30)))) {
                app.start();

                assertThat(app.getLogs().replace(" ", "")).contains("\"value\":true");
            }
        }
    }

    @Test
    void rejectsNetworkConnectionWithoutNetwork() {
        FlagdContainer flagd = new FlagdContainer().withFlagsFromClasspath("flags.json");

        assertThatThrownBy(flagd::getNetworkConnection).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void listsFlagSources() {
        FlagdContainer flagd = new FlagdContainer()
                .withFlagsFromClasspath("flags.json")
                .withFlagSource("https://example.com/flags.json");

        assertThat(flagd.getFlagSources())
                .containsExactly("file:/etc/flagd/flags-0.json", "https://example.com/flags.json");
    }

    @Test
    void failsToStartWithoutFlagSource() {
        try (FlagdContainer flagd = new FlagdContainer()) {
            assertThatThrownBy(flagd::start).hasStackTraceContaining("at least one flag source");
        }
    }

    @Test
    void rejectsUpdateWithoutSingleFileSource() {
        FlagdContainer flagd = new FlagdContainer().withFlagSource("https://example.com/flags.json");

        assertThatThrownBy(() -> flagd.updateFlags("{}")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsIncompatibleImage() {
        assertThatThrownBy(() -> new FlagdContainer("nginx:latest")).isInstanceOf(IllegalStateException.class);
    }

    private String evaluate(FlagdContainer flagd, String flagKey) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(flagd.getOfrepEndpoint() + "/ofrep/v1/evaluate/flags/" + flagKey))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"context\":{}}"))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body().replace(" ", "");
    }
}
