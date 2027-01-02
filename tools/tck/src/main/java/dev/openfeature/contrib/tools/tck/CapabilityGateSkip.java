package dev.openfeature.contrib.tools.tck;

import org.opentest4j.TestAbortedException;

/**
 * The one skip a canonical scenario may have. Its type is how the run's verdict tells it from every
 * other way of not running.
 */
final class CapabilityGateSkip extends TestAbortedException {

    private static final long serialVersionUID = 1L;

    CapabilityGateSkip(String message) {
        super(message);
    }
}
