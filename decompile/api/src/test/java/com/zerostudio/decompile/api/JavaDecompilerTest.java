package com.zerostudio.decompile.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.io.IOException;
import org.junit.Test;

public class JavaDecompilerTest {
    @Test
    public void defaultEngineFallsBackWhenPreferredEngineDoesNotSupportRuntimeInput() throws Exception {
        File input = File.createTempFile("decompiler-test", ".class");
        File output = new File(input.getParentFile(), input.getName() + "-out");
        try {
            JavaDecompiler decompiler = new JavaDecompiler();
            decompiler.registerEngine(new FakeEngine(DecompilerEngines.VINEFLOWER, false));
            decompiler.registerEngine(new FakeEngine(DecompilerEngines.CFR, true));

            DecompileResult result = decompiler.decompile(
                    DecompileRequest.builder(input, output).build());

            assertEquals(DecompilerEngines.CFR, result.getEngineId());
        } finally {
            input.delete();
            deleteRecursively(output);
        }
    }

    @Test
    public void explicitUnsupportedEngineFailsInsteadOfSilentlySwitching() throws Exception {
        File input = File.createTempFile("decompiler-test", ".class");
        File output = new File(input.getParentFile(), input.getName() + "-out");
        try {
            JavaDecompiler decompiler = new JavaDecompiler();
            decompiler.registerEngine(new FakeEngine(DecompilerEngines.VINEFLOWER, false));

            assertThrows(UnsupportedOperationException.class, () ->
                    decompiler.decompile(DecompileRequest.builder(input, output)
                            .engine(DecompilerEngines.VINEFLOWER).build()));
        } finally {
            input.delete();
            deleteRecursively(output);
        }
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }

    private static final class FakeEngine implements DecompilerEngine {
        private final String id;
        private final boolean supported;

        FakeEngine(String id, boolean supported) {
            this.id = id;
            this.supported = supported;
        }

        @Override public String getId() { return id; }
        @Override public String getName() { return id; }
        @Override public boolean supports(DecompileRequest request) { return supported; }

        @Override
        public DecompileResult decompile(DecompileRequest request) throws IOException {
            return new DecompileResult(id, request.getOutputDirectory(), 0L, 0);
        }
    }
}
