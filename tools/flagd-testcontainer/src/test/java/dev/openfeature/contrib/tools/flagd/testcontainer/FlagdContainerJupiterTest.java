package dev.openfeature.contrib.tools.flagd.testcontainer;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openfeature.contrib.providers.flagd.Config;
import dev.openfeature.contrib.providers.flagd.FlagdProvider;
import dev.openfeature.sdk.ImmutableContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

// the JUnit 5 setup adopters typically use: testcontainers-junit-jupiter manages the container,
// alongside the flagd provider and its jackson-databind on the same classpath
@Testcontainers
class FlagdContainerJupiterTest {

    @Container
    static FlagdContainer flagd = new FlagdContainer().withFlagsFromClasspath("flags.json");

    @ParameterizedTest
    @EnumSource(
            value = Config.Resolver.class,
            names = {"RPC", "IN_PROCESS"})
    void evaluatesThroughFlagdProvider(Config.Resolver resolver) throws Exception {
        FlagdProvider provider =
                new FlagdProvider(flagd.getConnection().toFlagdOptions(resolver).build());
        try {
            provider.initialize(new ImmutableContext());

            assertThat(provider.getBooleanEvaluation("boolean-flag", false, new ImmutableContext())
                            .getValue())
                    .isTrue();
        } finally {
            provider.shutdown();
        }
    }
}
