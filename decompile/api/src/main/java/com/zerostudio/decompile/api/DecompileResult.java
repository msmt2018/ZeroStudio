package com.zerostudio.decompile.api;

import java.io.File;

/** Result of a completed decompilation operation. */
public final class DecompileResult {
    private final String engineId;
    private final File outputDirectory;
    private final long durationMillis;
    private final int generatedFileCount;

    public DecompileResult(String engineId, File outputDirectory, long durationMillis,
                           int generatedFileCount) {
        this.engineId = engineId;
        this.outputDirectory = outputDirectory;
        this.durationMillis = durationMillis;
        this.generatedFileCount = generatedFileCount;
    }

    public String getEngineId() { return engineId; }
    public File getOutputDirectory() { return outputDirectory; }
    public long getDurationMillis() { return durationMillis; }
    public int getGeneratedFileCount() { return generatedFileCount; }
}
