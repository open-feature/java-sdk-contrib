package openfeature.tck.extensions;

import dev.openfeature.contrib.tools.tck.Scripted;
import io.cucumber.java.AfterAll;
import io.cucumber.java.Before;
import io.cucumber.java.Scenario;
import org.opentest4j.TestAbortedException;

/** Adopter hooks that misbehave on request; inert unless {@link Scripted} asks. */
public class ScriptedHooks {

    @Before(order = 1)
    public void misbehave(Scenario scenario) {
        if (Scripted.failingHook.contains(scenario.getName())) {
            throw new AssertionError("an adopter's hook failed");
        }
        if (Scripted.aborted.contains(scenario.getName())) {
            throw new TestAbortedException("an adopter's hook gave up");
        }
    }

    @AfterAll
    public static void afterAll() {
        if (Scripted.failingAfterAll) {
            throw new IllegalStateException("an adopter's suite hook failed");
        }
    }

    @AfterAll
    public static void anotherAfterAll() {
        if (Scripted.failingSecondAfterAll) {
            throw new IllegalStateException("another suite hook failed");
        }
    }
}
