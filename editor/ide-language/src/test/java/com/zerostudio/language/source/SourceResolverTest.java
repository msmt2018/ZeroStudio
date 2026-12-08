package com.zerostudio.language.source;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class SourceResolverTest {
    private SourceResolver resolver;
    private File workspace;

    @Before
    public void setUp() throws Exception {
        resolver = new SourceResolver();
        workspace = Files.createTempDirectory("ws").toFile();
        resolver.setWorkspaceRoot(workspace);
    }

    @Test
    public void workspaceTakesPrecedenceOverSourceJar() throws Exception {
        Path javaFile = workspace.toPath().resolve("com/example/Foo.java");
        javaFile.getParent().toFile().mkdirs();
        Files.writeString(javaFile, "package com.example; public class Foo {}");
        resolver.addClasspathEntry(SourceResolver.ClasspathEntry.sourceJar("/fake.jar"));
        SourceResolver.ResolvedSource result = resolver.resolve("com.example.Foo");
        assertEquals(SourceResolver.Kind.WORKSPACE_SOURCE, result.kind);
    }

    @Test
    public void resolvesWorkspaceSource() throws Exception {
        Path javaFile = workspace.toPath().resolve("com/thirdparty/ImportantLib.java");
        javaFile.getParent().toFile().mkdirs();
        Files.writeString(javaFile,
                "package com.thirdparty; public class ImportantLib { public static void doWork(String s) {} }");
        SourceResolver.ResolvedSource result = resolver.resolve("com.thirdparty.ImportantLib");
        assertTrue("should resolve", result.isResolved());
        assertEquals(SourceResolver.Kind.WORKSPACE_SOURCE, result.kind);
    }

    @Test
    public void missingWhenNothingFound() {
        SourceResolver.ResolvedSource result = resolver.resolve("does.not.Exist");
        assertEquals(SourceResolver.Kind.MISSING, result.kind);
    }

    @Test
    public void builtinJavaLangResolved() {
        SourceResolver.ResolvedSource result = resolver.resolve("java.lang.String");
        assertEquals(SourceResolver.Kind.BUILTIN, result.kind);
        assertNotNull(result.sourceText);
    }

    @Test
    public void decompiledFromClassDirectoryUsingSharedEngineApi() throws Exception {
        File sourceRoot = Files.createTempDirectory("source-root").toFile();
        File classRoot = Files.createTempDirectory("class-root").toFile();
        File sourceFile = new File(sourceRoot, "com/thirdparty/ImportantLib.java");
        assertTrue(sourceFile.getParentFile().mkdirs());
        Files.writeString(sourceFile.toPath(),
                "package com.thirdparty; public class ImportantLib { "
                        + "public static void doWork(String s) { System.out.println(s); } }");

        Process process = new ProcessBuilder("javac", "-d", classRoot.getAbsolutePath(),
                sourceFile.getAbsolutePath()).redirectErrorStream(true).start();
        String compilerOutput = new String(process.getInputStream().readAllBytes());
        assertEquals("javac failed: " + compilerOutput, 0, process.waitFor());

        resolver.addClasspathEntry(
                SourceResolver.ClasspathEntry.classJar(classRoot.getAbsolutePath()));
        SourceResolver.ResolvedSource result = resolver.resolve("com.thirdparty.ImportantLib");

        assertTrue("should resolve through decompile/ engines: " + result.failure, result.isResolved());
        assertEquals(SourceResolver.Kind.DECOMPILED, result.kind);
        assertTrue(result.sourceText.contains("class ImportantLib"));
    }
}
