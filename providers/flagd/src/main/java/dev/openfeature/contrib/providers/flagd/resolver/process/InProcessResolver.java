package dev.openfeature.contrib.providers.flagd.resolver.process;

import dev.openfeature.contrib.providers.flagd.CompileTargetingMode;
import dev.openfeature.contrib.providers.flagd.FlagdOptions;
import dev.openfeature.contrib.providers.flagd.resolver.Resolver;
import dev.openfeature.contrib.providers.flagd.resolver.process.storage.FlagStore;
import dev.openfeature.contrib.providers.flagd.resolver.process.storage.Storage;
import dev.openfeature.contrib.providers.flagd.resolver.process.storage.StorageStateChange;
import dev.openfeature.contrib.providers.flagd.resolver.process.storage.connector.QueueSource;
import dev.openfeature.contrib.providers.flagd.resolver.process.storage.connector.file.FileQueueSource;
import dev.openfeature.contrib.providers.flagd.resolver.process.storage.connector.sync.SyncStreamQueueSource;
import dev.openfeature.contrib.tools.flagd.api.Evaluator;
import dev.openfeature.contrib.tools.flagd.core.FlagdCore;
import dev.openfeature.sdk.ErrorCode;
import dev.openfeature.sdk.EvaluationContext;
import dev.openfeature.sdk.ProviderEvaluation;
import dev.openfeature.sdk.ProviderEvent;
import dev.openfeature.sdk.ProviderEventDetails;
import dev.openfeature.sdk.Reason;
import dev.openfeature.sdk.Structure;
import dev.openfeature.sdk.Value;
import dev.openfeature.sdk.internal.TriConsumer;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompiler;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;

/**
 * Resolves flag values using
 * https://buf.build/open-feature/flagd/docs/main:flagd.sync.v1.
 * Flags are evaluated locally.
 */
@Slf4j
public class InProcessResolver implements Resolver {

    static final String STATE_WATCHER_THREAD_NAME = "InProcessResolver.stateWatcher";

    // TODO: switch to Evaluator.REASON_FALLBACK once a flagd-api release defines it.
    /** The evaluator's reason when no variant could be determined and the caller's default applies. */
    static final String EVALUATOR_REASON_FALLBACK = "FALLBACK";

    private final Storage flagStore;
    private final TriConsumer<ProviderEvent, ProviderEventDetails, Structure> onConnectionEvent;
    private final Evaluator evaluator;
    private final QueueSource queueSource;
    private final AtomicBoolean shutdown = new AtomicBoolean(false);
    private final AtomicReference<Thread> stateWatcher = new AtomicReference<>();

    /**
     * Resolves flag values using
     * https://buf.build/open-feature/flagd/docs/main:flagd.sync.v1.
     * Flags are evaluated locally.
     *
     * @param options           flagd options
     * @param onConnectionEvent lambda which handles changes in the
     *                          connection/stream
     */
    public InProcessResolver(
            FlagdOptions options, TriConsumer<ProviderEvent, ProviderEventDetails, Structure> onConnectionEvent) {
        Evaluator evaluator = options.getEvaluator();
        if (evaluator == null) {
            boolean compile = resolveCompileTargeting(options.getCompileTargeting());
            evaluator = new FlagdCore(false, compile);
        }
        this.queueSource = getQueueSource(options);
        this.evaluator = evaluator;
        this.flagStore = new FlagStore(queueSource, evaluator);
        this.onConnectionEvent = onConnectionEvent;
    }

    Evaluator getEvaluator() {
        return evaluator;
    }

    /**
     * Initialize in-process resolver.
     */
    public void init() throws Exception {
        flagStore.init();
        final Thread stateWatcher = new Thread(this::stateWatcher, STATE_WATCHER_THREAD_NAME);
        stateWatcher.setDaemon(true);
        this.stateWatcher.set(stateWatcher);
        stateWatcher.start();
    }

    private void stateWatcher() {
        try {
            while (!shutdown.get()) {
                final StorageStateChange storageStateChange =
                        flagStore.getStateQueue().take();
                switch (storageStateChange.getStorageState()) {
                    case OK:
                        log.debug("onConnectionEvent.accept ProviderEvent.PROVIDER_CONFIGURATION_CHANGED");

                        var eventDetails = ProviderEventDetails.builder()
                                .flagsChanged(storageStateChange.getChangedFlagsKeys())
                                .message("configuration changed")
                                .build();

                        onConnectionEvent.accept(
                                ProviderEvent.PROVIDER_CONFIGURATION_CHANGED,
                                eventDetails,
                                storageStateChange.getSyncMetadata());

                        log.debug("post onConnectionEvent.accept ProviderEvent.PROVIDER_CONFIGURATION_CHANGED");
                        break;
                    case STALE:
                        onConnectionEvent.accept(ProviderEvent.PROVIDER_ERROR, null, null);
                        break;
                    case ERROR:
                        onConnectionEvent.accept(
                                ProviderEvent.PROVIDER_ERROR,
                                ProviderEventDetails.builder()
                                        .errorCode(ErrorCode.PROVIDER_FATAL)
                                        .build(),
                                null);
                        break;
                    default:
                        log.warn(String.format(
                                "Storage emitted unhandled status: %s", storageStateChange.getStorageState()));
                }
            }
        } catch (InterruptedException e) {
            log.debug("Storage state watcher interrupted, most likely shutdown was invoked", e);
        }
    }

    /**
     * Called when the provider enters error state after grace period.
     * Attempts to reinitialize the sync connector if enabled.
     */
    @Override
    public void onError() {
        if (queueSource instanceof SyncStreamQueueSource) {
            SyncStreamQueueSource syncConnector = (SyncStreamQueueSource) queueSource;
            // only reinitialize if option is enabled
            syncConnector.reinitializeChannelComponents();
        }
    }

    /**
     * Shutdown in-process resolver.
     */
    public void shutdown() {
        if (!shutdown.compareAndSet(false, true)) {
            log.debug("Shutdown already in progress or completed");
            return;
        }
        flagStore.shutdown();
        stateWatcher.getAndUpdate(existing -> {
            if (existing != null && existing.isAlive()) {
                existing.interrupt();
            }
            return null;
        });
    }

    /**
     * Resolve a boolean flag.
     */
    public ProviderEvaluation<Boolean> booleanEvaluation(String key, Boolean defaultValue, EvaluationContext ctx) {
        return toProviderReason(evaluator.resolveBooleanValue(key, defaultValue, ctx));
    }

    /**
     * Resolve a string flag.
     */
    public ProviderEvaluation<String> stringEvaluation(String key, String defaultValue, EvaluationContext ctx) {
        return toProviderReason(evaluator.resolveStringValue(key, defaultValue, ctx));
    }

    /**
     * Resolve a double flag.
     */
    public ProviderEvaluation<Double> doubleEvaluation(String key, Double defaultValue, EvaluationContext ctx) {
        return toProviderReason(evaluator.resolveDoubleValue(key, defaultValue, ctx));
    }

    /**
     * Resolve an integer flag.
     */
    public ProviderEvaluation<Integer> integerEvaluation(String key, Integer defaultValue, EvaluationContext ctx) {
        return toProviderReason(evaluator.resolveIntegerValue(key, defaultValue, ctx));
    }

    /**
     * Resolve an object flag.
     */
    public ProviderEvaluation<Value> objectEvaluation(String key, Value defaultValue, EvaluationContext ctx) {
        return toProviderReason(evaluator.resolveObjectValue(key, defaultValue, ctx));
    }

    /**
     * Reports the evaluator's {@code FALLBACK} reason as {@code DEFAULT}: no variant was determined and the
     * caller's default applies, which OpenFeature calls {@code DEFAULT}. Every other result is returned as is.
     */
    static <T> ProviderEvaluation<T> toProviderReason(ProviderEvaluation<T> evaluation) {
        if (evaluation == null || !EVALUATOR_REASON_FALLBACK.equals(evaluation.getReason())) {
            return evaluation;
        }
        return ProviderEvaluation.<T>builder()
                .value(evaluation.getValue())
                .variant(evaluation.getVariant())
                .reason(Reason.DEFAULT.toString())
                .errorCode(evaluation.getErrorCode())
                .errorMessage(evaluation.getErrorMessage())
                .flagMetadata(evaluation.getFlagMetadata())
                .build();
    }

    static QueueSource getQueueSource(final FlagdOptions options) {
        if (options.getCustomConnector() != null) {
            return options.getCustomConnector();
        }
        return options.getOfflineFlagSourcePath() != null
                        && !options.getOfflineFlagSourcePath().isEmpty()
                ? new FileQueueSource(options.getOfflineFlagSourcePath(), options.getOfflinePollIntervalMs())
                : new SyncStreamQueueSource(options);
    }

    /**
     * Resolve the compile targeting mode to a boolean, performing auto-detection if needed.
     */
    static boolean resolveCompileTargeting(CompileTargetingMode mode) {
        switch (mode) {
            case ENABLED:
                log.info("Targeting rule compilation enabled; requires Java 24+ or the jdk.compiler module.");
                return true;
            case DISABLED:
                log.info("Targeting rule compilation is disabled.");
                return false;
            case AUTO:
            default:
                boolean compilerAvailable = JsonLogicCompiler.selectProvider(JsonLogicCompiler.discoverProviders())
                        .isPresent();
                if (compilerAvailable) {
                    log.info("JsonLogic compiler detected; targeting rule compilation enabled automatically."
                            + " Set FLAGD_COMPILE_TARGETING=disabled to disable.");
                } else {
                    log.info("No JsonLogic compiler detected; targeting rule compilation disabled."
                            + " Requires Java 24+ or the jdk.compiler module at runtime.");
                }
                return compilerAvailable;
        }
    }
}
