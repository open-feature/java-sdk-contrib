package dev.openfeature.contrib.tools.flagd.testcontainer;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.utility.MountableFile;

class FlagdContainerConnectivityTest {

    private static final String RESOLVE_BOOLEAN = "/flagd.evaluation.v1.Service/ResolveBoolean";

    @Test
    void servesEvaluationAndSyncOverTls() throws Exception {
        try (FlagdContainer flagd =
                new FlagdContainer().withFlagsFromClasspath("flags.json").withTls(cert(), key())) {
            flagd.start();
            FlagdConnection connection = flagd.getConnection();
            HttpClient https =
                    HttpClient.newBuilder().sslContext(trusting(cert())).build();

            assertThat(connection.isTls()).isTrue();
            assertThat(connection.getEvaluationEndpoint()).startsWith("https://");
            assertThat(connection.toEnv(FlagdResolver.RPC))
                    .containsEntry("FLAGD_TLS", "true")
                    .containsEntry(
                            "FLAGD_SERVER_CERT_PATH", cert().toAbsolutePath().toString());

            HttpResponse<String> evaluation = https.send(
                    post(connection.getEvaluationEndpoint() + RESOLVE_BOOLEAN, "{\"flagKey\":\"boolean-flag\"}"),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(evaluation.body().replace(" ", "")).contains("\"value\":true");

            String syncUrl = "https://" + connection.getHost() + ":" + connection.getSyncPort() + "/v1/flags";
            HttpResponse<String> sync = https.send(
                    HttpRequest.newBuilder(URI.create(syncUrl)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(sync.statusCode()).isEqualTo(200);

            // OFREP stays plain HTTP even with TLS enabled
            HttpResponse<String> ofrep = HttpClient.newHttpClient()
                    .send(
                            post(connection.getOfrepEndpoint() + "/ofrep/v1/evaluate/flags/boolean-flag", "{}"),
                            HttpResponse.BodyHandlers.ofString());
            assertThat(ofrep.statusCode()).isEqualTo(200);
        }
    }

    @Test
    void isReachableOverTlsFromContainerOnSameNetwork() throws Exception {
        try (Network network = Network.newNetwork();
                FlagdContainer flagd = new FlagdContainer()
                        .withFlagsFromClasspath("flags.json")
                        .withTls(cert(), key())
                        .withNetwork(network)
                        .withNetworkAliases("flagd")) {
            flagd.start();
            FlagdConnection connection = flagd.getNetworkConnection().withServerCertPath("/certs/ca.pem");
            assertThat(connection.toEnv(FlagdResolver.RPC))
                    .containsEntry("FLAGD_TLS", "true")
                    .containsEntry("FLAGD_SERVER_CERT_PATH", "/certs/ca.pem");

            try (GenericContainer<?> app = new GenericContainer<>("curlimages/curl:8.11.1")
                    .withNetwork(network)
                    .withCopyFileToContainer(MountableFile.forHostPath(cert(), 0644), "/certs/ca.pem")
                    .withCommand(
                            "-s",
                            "--cacert",
                            connection.getServerCertPath(),
                            "-X",
                            "POST",
                            "-H",
                            "Content-Type: application/json",
                            "-d",
                            "{\"flagKey\":\"boolean-flag\"}",
                            connection.getEvaluationEndpoint() + RESOLVE_BOOLEAN)
                    .withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(Duration.ofSeconds(30)))) {
                app.start();

                assertThat(app.getLogs().replace(" ", "")).contains("\"value\":true");
            }
        }
    }

    @Test
    void appliesContextValuesAndHeaders() throws Exception {
        try (FlagdContainer flagd = new FlagdContainer()
                .withFlagsFromClasspath("targeted-flags.json")
                .withContextValue("env", "test")
                .withContextValue("list", "a,b")
                .withContextFromHeader("X-Tier", "tier")) {
            flagd.start();
            HttpClient http = HttpClient.newHttpClient();
            String base = flagd.getConnection().getEvaluationEndpoint() + RESOLVE_BOOLEAN;

            HttpResponse<String> env =
                    http.send(post(base, "{\"flagKey\":\"env-flag\"}"), HttpResponse.BodyHandlers.ofString());
            assertThat(env.body().replace(" ", "")).contains("\"value\":true");

            HttpResponse<String> list =
                    http.send(post(base, "{\"flagKey\":\"list-flag\"}"), HttpResponse.BodyHandlers.ofString());
            assertThat(list.body().replace(" ", "")).contains("\"value\":true");

            HttpResponse<String> tier = http.send(
                    HttpRequest.newBuilder(URI.create(base))
                            .header("Content-Type", "application/json")
                            .header("X-Tier", "gold")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"flagKey\":\"tier-flag\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(tier.body().replace(" ", "")).contains("\"value\":true");
        }
    }

    @Test
    void buildsCommandFromConfiguration() throws Exception {
        FlagdContainer flagd = new FlagdContainer()
                .withFlagsFromClasspath("flags.json")
                .withTls(cert(), key())
                .withContextValue("env", "test")
                .withContextFromHeader("X-Tier", "tier")
                .withFlagdArgs("--stream-deadline", "30s");

        flagd.configure();

        assertThat(flagd.isTlsEnabled()).isTrue();
        assertThat(flagd.getContextValues()).containsEntry("env", "test");
        assertThat(flagd.getContextFromHeaders()).containsEntry("X-Tier", "tier");
        assertThat(flagd.getCommandParts())
                .containsExactly(
                        "start",
                        "--uri",
                        "file:/etc/flagd/flags-0.json",
                        "--server-cert-path",
                        "/etc/flagd/tls/server-cert.pem",
                        "--server-key-path",
                        "/etc/flagd/tls/server-key.pem",
                        "--context-value",
                        "env=test",
                        "--context-from-header",
                        "X-Tier=tier",
                        "--stream-deadline",
                        "30s");
    }

    @Test
    void selectsSingleSourceBySelector() throws Exception {
        try (FlagdContainer flagd = new FlagdContainer()
                .withFlagsFromClasspath("flags.json")
                .withFlagsFromClasspath("targeted-flags.json")
                .withFlagSource("https://example.com/flags.json")) {
            assertThat(flagd.getSourceSelectors())
                    .containsExactly(
                            "/etc/flagd/flags-0.json", "/etc/flagd/flags-1.json", "https://example.com/flags.json");
        }

        try (FlagdContainer flagd = new FlagdContainer()
                .withFlagsFromClasspath("flags.json")
                .withFlagsFromClasspath("targeted-flags.json")) {
            flagd.start();
            String selector = flagd.getSourceSelectors().get(1);
            FlagdConnection connection = flagd.getConnection().withSourceSelector(selector);

            assertThat(connection.toEnv(FlagdResolver.IN_PROCESS)).containsEntry("FLAGD_SOURCE_SELECTOR", selector);

            String syncUrl = "http://" + connection.getHost() + ":" + connection.getSyncPort() + "/v1/flags";
            HttpResponse<String> sync = HttpClient.newHttpClient()
                    .send(
                            HttpRequest.newBuilder(URI.create(syncUrl))
                                    .header("Flagd-Selector", connection.getSourceSelector())
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
            assertThat(sync.body()).contains("env-flag").doesNotContain("boolean-flag");
        }
    }

    @Test
    void quotesArgumentsContainingCommasOrQuotes() {
        FlagdContainer flagd = new FlagdContainer()
                .withFlagSource("https://example.com/flags.json?groups=a,b")
                .withContextValue("say", "\"hi\"");

        flagd.configure();

        assertThat(flagd.getCommandParts())
                .containsExactly(
                        "start",
                        "--uri",
                        "\"https://example.com/flags.json?groups=a,b\"",
                        "--context-value",
                        "\"say=\"\"hi\"\"\"");
        assertThat(flagd.getFlagSources()).containsExactly("https://example.com/flags.json?groups=a,b");
    }

    @Test
    void bracketsIpv6HostsInEndpoints() {
        FlagdConnection ipv6 = new FlagdConnection("::1", 1, 2, 3, 4, true, null, null);
        FlagdConnection bracketed = new FlagdConnection("[::1]", 1, 2, 3, 4, false, null, null);

        assertThat(ipv6.getEvaluationEndpoint()).isEqualTo("https://[::1]:1");
        assertThat(ipv6.getOfrepEndpoint()).isEqualTo("http://[::1]:4");
        assertThat(bracketed.getOfrepEndpoint()).isEqualTo("http://[::1]:4");
        assertThat(ipv6.getHost()).isEqualTo("::1");
    }

    @Test
    void setsSyncPortOnlyForInProcess() {
        FlagdConnection connection = new FlagdConnection("localhost", 1, 2, 3, 4, false, null, null);

        assertThat(connection.toEnv(FlagdResolver.IN_PROCESS))
                .containsEntry("FLAGD_PORT", "3")
                .containsEntry("FLAGD_SYNC_PORT", "3");
        assertThat(connection.toEnv(FlagdResolver.RPC)).doesNotContainKey("FLAGD_SYNC_PORT");
    }

    @Test
    void exportsDisabledTlsExplicitly() {
        FlagdConnection connection = new FlagdConnection("localhost", 1, 2, 3, 4, false, null, null);

        assertThat(connection.toEnv(FlagdResolver.RPC))
                .containsEntry("FLAGD_TLS", "false")
                .doesNotContainKeys("FLAGD_SERVER_CERT_PATH", "FLAGD_SOURCE_SELECTOR");
        assertThat(connection.getEvaluationEndpoint()).isEqualTo("http://localhost:1");
    }

    private static HttpRequest post(String url, String body) {
        return HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private static Path cert() throws Exception {
        return resource("tls/server-cert.pem");
    }

    private static Path key() throws Exception {
        return resource("tls/server-key.pem");
    }

    private static Path resource(String name) throws Exception {
        return Paths.get(FlagdContainerConnectivityTest.class
                .getClassLoader()
                .getResource(name)
                .toURI());
    }

    private static SSLContext trusting(Path certPath) throws Exception {
        KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        trustStore.load(null, null);
        try (InputStream in = Files.newInputStream(certPath)) {
            trustStore.setCertificateEntry(
                    "flagd", CertificateFactory.getInstance("X.509").generateCertificate(in));
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trustStore);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, tmf.getTrustManagers(), null);
        return context;
    }
}
