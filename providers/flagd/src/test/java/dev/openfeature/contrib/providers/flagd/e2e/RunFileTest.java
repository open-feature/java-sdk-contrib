package dev.openfeature.contrib.providers.flagd.e2e;

import static io.cucumber.junit.platform.engine.Constants.FILTER_NAME_PROPERTY_NAME;
import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;
import static io.cucumber.junit.platform.engine.Constants.OBJECT_FACTORY_PROPERTY_NAME;
import static io.cucumber.junit.platform.engine.Constants.PLUGIN_PROPERTY_NAME;

import dev.openfeature.contrib.providers.flagd.Config;
import org.apache.logging.log4j.core.config.Order;
import org.junit.platform.suite.api.BeforeSuite;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.ExcludeTags;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.IncludeTags;
import org.junit.platform.suite.api.SelectDirectories;
import org.junit.platform.suite.api.Suite;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Class for running the reconnection tests for the RPC provider
 */
@Order(value = Integer.MAX_VALUE)
@Suite
@IncludeEngines("cucumber")
@SelectDirectories("test-harness/gherkin")
// if you want to run just one feature file, use the following line instead of @SelectDirectories
// @SelectFile("test-harness/gherkin/connection.feature")
@ConfigurationParameter(key = PLUGIN_PROPERTY_NAME, value = "summary")
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = "dev.openfeature.contrib.providers.flagd.e2e.steps")
@ConfigurationParameter(key = OBJECT_FACTORY_PROPERTY_NAME, value = "io.cucumber.picocontainer.PicoFactory")
// empty targeting key fractional fix: open-feature/java-sdk-contrib#2001
@ConfigurationParameter(
        key = FILTER_NAME_PROPERTY_NAME,
        value = "^(?!fractional shorthand with an empty targeting key falls back to default variant$).*")
@IncludeTags("file")
@ExcludeTags({
    "unixsocket",
    "targetURI",
    "reconnect",
    "customCert",
    "events",
    "contextEnrichment",
    "fractional-v1",
    "fractional-v2",
    "deprecated",
    // reads 2^53-1 via 32-bit getInteger; Long scenarios: open-feature/flagd-testbed#379
    "large-integers",
    // event-payload steps for these are not bound yet
    "metadata-change",
    "change-event-excludes-unchanged"
})
@Testcontainers
public class RunFileTest {

    @BeforeSuite
    public static void before() {
        State.resolverType = Config.Resolver.FILE;
    }
}
