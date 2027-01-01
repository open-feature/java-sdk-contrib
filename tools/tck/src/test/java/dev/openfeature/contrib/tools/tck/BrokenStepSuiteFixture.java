package dev.openfeature.contrib.tools.tck;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;

/** A suite whose extra glue cannot be loaded, run by {@link RunVerdictTest}. */
@ConfigurationParameter(
        key = Constants.GLUE_PROPERTY_NAME,
        value = ProviderTck.ALL_GLUE + ",dev.openfeature.contrib.tools.tck.brokenglue")
public class BrokenStepSuiteFixture extends ScriptedSuiteFixture {}
