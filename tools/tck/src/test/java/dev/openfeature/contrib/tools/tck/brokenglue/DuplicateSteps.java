package dev.openfeature.contrib.tools.tck.brokenglue;

import io.cucumber.java.en.Given;

/** Step definitions Cucumber refuses: the same pattern twice. Only on the glue path when asked. */
public class DuplicateSteps {

    @Given("a step defined twice")
    public void once() {
        // never reached
    }

    @Given("a step defined twice")
    public void again() {
        // never reached
    }
}
