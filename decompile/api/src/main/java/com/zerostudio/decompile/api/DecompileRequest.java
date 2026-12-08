package com.zerostudio.decompile.api;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Immutable input and configuration for one decompilation operation. */
public final class DecompileRequest {
    private final File input;
    private final File outputDirectory;
    private final String engineId;
    private final Map<String, String> options;

    private DecompileRequest(Builder builder) {
        input = builder.input;
        outputDirectory = builder.outputDirectory;
        engineId = builder.engineId;
        options = Collections.unmodifiableMap(new LinkedHashMap<>(builder.options));
    }

    public File getInput() { return input; }
    public File getOutputDirectory() { return outputDirectory; }
    /** Null means use the currently selected default engine. */
    public String getEngineId() { return engineId; }
    public Map<String, String> getOptions() { return options; }

    public static Builder builder(File input, File outputDirectory) {
        return new Builder(input, outputDirectory);
    }

    public static final class Builder {
        private final File input;
        private final File outputDirectory;
        private String engineId;
        private final Map<String, String> options = new LinkedHashMap<>();

        private Builder(File input, File outputDirectory) {
            this.input = Objects.requireNonNull(input, "input");
            this.outputDirectory = Objects.requireNonNull(outputDirectory, "outputDirectory");
        }

        public Builder engine(String id) { engineId = id; return this; }
        public Builder option(String key, String value) {
            options.put(Objects.requireNonNull(key), Objects.requireNonNull(value));
            return this;
        }
        public DecompileRequest build() {
            if (!input.exists() || !input.isFile()) {
                throw new IllegalArgumentException("Input file does not exist: " + input);
            }
            return new DecompileRequest(this);
        }
    }
}
