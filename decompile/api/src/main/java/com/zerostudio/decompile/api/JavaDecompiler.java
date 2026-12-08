package com.zerostudio.decompile.api;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Runtime engine registry and facade. Engine selection is process-local; persist the selected
 * engine ID in the host application's preferences when required.
 */
public final class JavaDecompiler {
    private final Map<String, DecompilerEngine> engines = new LinkedHashMap<>();
    private String defaultEngineId = DecompilerEngines.VINEFLOWER;

    public synchronized void registerEngine(DecompilerEngine engine) {
        Objects.requireNonNull(engine, "engine");
        engines.put(engine.getId(), engine);
    }

    public synchronized void unregisterEngine(String engineId) {
        engines.remove(engineId);
        if (!isEngineAvailable(defaultEngineId)) {
            String[] candidates = {
                    DecompilerEngines.VINEFLOWER,
                    DecompilerEngines.FERNFLOWER,
                    DecompilerEngines.CFR,
                    DecompilerEngines.JADX
            };
            for (String candidate : candidates) {
                if (isEngineAvailable(candidate)) {
                    defaultEngineId = candidate;
                    return;
                }
            }
            defaultEngineId = DecompilerEngines.VINEFLOWER;
        }
    }

    public synchronized List<DecompilerEngine> getEngines() {
        List<DecompilerEngine> available = new ArrayList<>();
        for (DecompilerEngine engine : engines.values()) {
            if (engine.isRuntimeSupported()) available.add(engine);
        }
        return Collections.unmodifiableList(available);
    }

    public synchronized boolean isEngineAvailable(String engineId) {
        DecompilerEngine engine = engines.get(engineId);
        return engine != null && engine.isRuntimeSupported();
    }

    public synchronized String getDefaultEngine() { return defaultEngineId; }

    /** Set the default engine used by requests that do not specify an engine ID. */
    public synchronized void setDefaultEngine(String engineId) {
        DecompilerEngine engine = requireEngine(engineId);
        if (!engine.isRuntimeSupported()) {
            throw new UnsupportedOperationException(engine.getName() + " is not supported on this Android Runtime");
        }
        defaultEngineId = engineId;
    }

    /** Alias for callers exposing an explicit engine switch action. */
    public void setEngine(String engineId) {
        setDefaultEngine(engineId);
    }

    public DecompileResult decompile(DecompileRequest request) throws IOException {
        Objects.requireNonNull(request, "request");
        final DecompilerEngine engine;
        synchronized (this) {
            String requested = request.getEngineId();
            if (requested != null) {
                engine = requireEngine(requested);
                if (!engine.isRuntimeSupported() || !engine.supports(request)) {
                    throw new UnsupportedOperationException(
                            engine.getName() + " does not support this input or Android runtime");
                }
            } else {
                DecompilerEngine preferred = engines.get(defaultEngineId);
                if (preferred != null && preferred.isRuntimeSupported() && preferred.supports(request)) {
                    engine = preferred;
                } else {
                    engine = findFallback(request);
                    if (engine == null) {
                        throw new IllegalStateException(
                                "No registered decompiler supports this input on the current Android runtime: "
                                        + request.getInput());
                    }
                }
            }
        }
        File output = request.getOutputDirectory();
        if (!output.exists() && !output.mkdirs()) {
            throw new IOException("Cannot create output directory: " + output);
        }
        long started = System.nanoTime();
        DecompileResult result;
        try {
            result = engine.decompile(request);
        } catch (IOException | RuntimeException | LinkageError failure) {
            if (request.getEngineId() != null) throw failure;
            result = executeFallback(request, engine.getId(), failure);
        }
        long elapsed = (System.nanoTime() - started) / 1_000_000L;
        return new DecompileResult(result.getEngineId(), result.getOutputDirectory(),
                elapsed, result.getGeneratedFileCount());
    }

    private DecompileResult executeFallback(
            DecompileRequest request, String failedEngineId, Throwable originalFailure)
            throws IOException {
        final DecompilerEngine fallback;
        synchronized (this) {
            fallback = findFallback(request, failedEngineId);
        }
        if (fallback == null) {
            throw new IOException("Decompiler engine " + failedEngineId
                    + " failed and no compatible fallback is registered", originalFailure);
        }
        try {
            return fallback.decompile(request);
        } catch (Exception | LinkageError fallbackFailure) {
            fallbackFailure.addSuppressed(originalFailure);
            throw new IOException("Both " + failedEngineId + " and " + fallback.getId()
                    + " failed to decompile " + request.getInput(), fallbackFailure);
        }
    }

    private DecompilerEngine findFallback(DecompileRequest request) {
        return findFallback(request, null);
    }

    private DecompilerEngine findFallback(DecompileRequest request, String excludedEngineId) {
        // Prefer the lightweight JVM engine first; JADX handles DEX and Android package formats.
        String[] fallbackOrder = {
                DecompilerEngines.CFR,
                DecompilerEngines.JADX,
                DecompilerEngines.FERNFLOWER
        };
        for (String id : fallbackOrder) {
            if (id.equals(excludedEngineId)) continue;
            DecompilerEngine candidate = engines.get(id);
            if (candidate != null && candidate.isRuntimeSupported() && candidate.supports(request)) return candidate;
        }
        return null;
    }

    private DecompilerEngine requireEngine(String id) {
        DecompilerEngine engine = engines.get(id);
        if (engine == null) {
            throw new IllegalStateException("Decompiler engine is not registered: " + id);
        }
        return engine;
    }
}
