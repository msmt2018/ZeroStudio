package com.zerostudio.decompile.api;

import java.io.IOException;

/** A pluggable in-process decompilation engine. Implementations execute on the caller's thread. */
public interface DecompilerEngine {
    /** Stable identifier used by preferences and API calls. */
    String getId();

    /** Human-readable engine name. */
    String getName();

    /** Whether this engine can run on the current Android Runtime. */
    default boolean isRuntimeSupported() { return true; }

    /** Whether this engine can process the supplied input. */
    boolean supports(DecompileRequest request);

    /** Decompile the request and return generated output metadata. */
    DecompileResult decompile(DecompileRequest request) throws IOException;
}
