package dev.openfeature.contrib.tools.flagd.testcontainer;

/** How a flagd provider connects to flagd; mirrors the provider's {@code FLAGD_RESOLVER} values. */
public enum FlagdResolver {
    /** Evaluate each flag remotely against the evaluation service. */
    RPC("rpc"),
    /** Stream flag definitions from the sync service and evaluate them locally. */
    IN_PROCESS("in-process");

    private final String value;

    FlagdResolver(String value) {
        this.value = value;
    }

    /**
     * Returns the value the flagd provider expects in {@code FLAGD_RESOLVER}.
     *
     * @return the resolver name
     */
    public String getValue() {
        return value;
    }
}
