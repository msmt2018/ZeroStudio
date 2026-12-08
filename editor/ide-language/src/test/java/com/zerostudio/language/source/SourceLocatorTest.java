package com.zerostudio.language.source;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class SourceLocatorTest {
    private SourceLocator locator;
    private File workspace;

    @Before
    public void setUp() throws Exception {
        locator = new SourceLocator();
        workspace = Files.createTempDirectory("ws-loc").toFile();
        locator.addWorkspaceRoot(workspace);
    }

    @Test
    public void locateFromWorkspace() throws Exception {
        Path file = workspace.toPath().resolve("com/x/Y.java");
        file.getParent().toFile().mkdirs();
        Files.writeString(file, "package com.x; public class Y { }");
        SourceLocator.LocatedSource result = locator.locate("com.x.Y");
        assertTrue("should resolve", result.isResolved());
        assertEquals(SourceLocator.Kind.WORKSPACE_SOURCE, result.kind);
    }

    @Test
    public void locateBuiltinForJavaLang() {
        SourceLocator.LocatedSource result = locator.locate("java.lang.String");
        assertEquals(SourceLocator.Kind.BUILTIN, result.kind);
        assertNotNull(result.sourceText);
    }

    @Test
    public void missingForUnknown() {
        SourceLocator.LocatedSource result = locator.locate("does.not.Exist");
        assertEquals(SourceLocator.Kind.MISSING, result.kind);
    }

    @Test
    public void cacheReturnsSameResult() throws Exception {
        Path file = workspace.toPath().resolve("com/x/Z.java");
        file.getParent().toFile().mkdirs();
        Files.writeString(file, "package com.x; public class Z { }");
        SourceLocator.LocatedSource first = locator.locate("com.x.Z");
        SourceLocator.LocatedSource second = locator.locate("com.x.Z");
        assertSame("cached", first, second);
    }

    @Test
    public void decompileFromClassDirectoryUsingSharedEngineApi() throws Exception {
        File classpathRoot = Files.createTempDirectory("decompile-locator").toFile();
        File sourceFile = new File(classpathRoot, "Foo.java");
        Files.writeString(sourceFile.toPath(),
                "public class Foo { public int bar() { return 42; } }");
        Process process = new ProcessBuilder("javac", "-d", classpathRoot.getAbsolutePath(),
                sourceFile.getAbsolutePath()).redirectErrorStream(true).start();
        String compilerOutput = new String(process.getInputStream().readAllBytes());
        assertEquals("javac failed: " + compilerOutput, 0, process.waitFor());

        locator.addClasspathEntry(
                SourceLocator.ClasspathEntry.classJar(classpathRoot.getAbsolutePath()));
        SourceLocator.LocatedSource result = locator.locate("Foo");

        assertTrue("should resolve: " + result.failure, result.isResolved());
        assertEquals(SourceLocator.Kind.DECOMPILED, result.kind);
        assertTrue(result.sourceText.contains("class Foo"));
    }
}
