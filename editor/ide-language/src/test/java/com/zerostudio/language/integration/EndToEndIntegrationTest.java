package com.zerostudio.language.integration;

import com.zerostudio.decompile.api.DecompilerEngines;
import com.zerostudio.decompile.api.JavaDecompiler;
import com.zerostudio.language.index.DefaultProjectIndex;
import com.zerostudio.language.index.ProjectIndex;
import com.zerostudio.language.model.ParsedFile;
import com.zerostudio.language.model.Reference;
import com.zerostudio.language.parser.JavaParserFacade;
import com.zerostudio.language.service.CallHierarchyService;
import com.zerostudio.language.service.FindReferencesService;
import com.zerostudio.language.service.HoverService;
import com.zerostudio.language.source.LanguageDecompiler;
import com.zerostudio.language.source.SourceJarIndex;
import com.zerostudio.language.source.SourceLocator;
import com.zerostudio.language.source.SmartSourceLocator;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** End-to-end language-service tests using the shared decompile/ engine API. */
public class EndToEndIntegrationTest {

    @Test
    public void decompileClassAndIndex() throws Exception {
        byte[] classBytes = readClassBytes("org/junit/Assert.class");
        assertNotNull("could not read Assert.class", classBytes);
        String source = LanguageDecompiler.decompileClass(
                LanguageDecompiler.createDefault(), "org.junit.Assert", classBytes);
        assertTrue("decompiler should produce Java source", source.contains("class Assert"));

        JavaParserFacade parser = new JavaParserFacade();
        ParsedFile parsedFile = parser.parse("org/junit/Assert.java", source);
        assertEquals("org.junit", parsedFile.packageName);
        assertTrue("expected at least one reference", parsedFile.references.size() > 0);

        ProjectIndex index = new DefaultProjectIndex();
        index.index(parsedFile);
        FindReferencesService service = new FindReferencesService(index);
        List<FindReferencesService.Match> references = service.findByName("Assert", true);
        assertTrue("expected at least one reference, got " + references.size(),
                references.size() >= 1);
    }

    @Test
    public void hoverOnDecompiledClass() throws Exception {
        byte[] classBytes = readClassBytes("junit/framework/TestCase.class");
        assertNotNull(classBytes);
        String source = LanguageDecompiler.decompileClass(
                LanguageDecompiler.createDefault(), "junit.framework.TestCase", classBytes);

        JavaParserFacade parser = new JavaParserFacade();
        ParsedFile parsedFile = parser.parse("TestCase.java", source);
        ProjectIndex index = new DefaultProjectIndex();
        index.index(parsedFile);

        Reference classReference = null;
        int line = 1;
        int column = 1;
        for (Reference reference : parsedFile.references) {
            if (reference.kind == Reference.ReferenceKind.CLASS) {
                classReference = reference;
                if (reference.range != null && reference.range.start != null) {
                    line = reference.range.start.line;
                    column = reference.range.start.column;
                }
                break;
            }
        }
        assertNotNull("expected a class reference", classReference);
        HoverService hover = new HoverService(index);
        hover.hover("TestCase.java", line, column);
        assertNotNull(hover);
    }

    @Test
    public void decompilerEngineCanBeSwitched() {
        JavaDecompiler decompiler = LanguageDecompiler.createDefault();
        assertTrue("CFR provider should be packaged",
                decompiler.isEngineAvailable(DecompilerEngines.CFR));
        decompiler.setEngine(DecompilerEngines.CFR);
        assertEquals(DecompilerEngines.CFR, decompiler.getDefaultEngine());
    }

    @Test
    public void mixedSourceAndDecompiledIndex() throws Exception {
        ProjectIndex index = new DefaultProjectIndex();
        JavaParserFacade parser = new JavaParserFacade();
        ParsedFile source = parser.parse("Caller.java",
                "package my;\n"
                        + "public class Caller {\n"
                        + "    public void run() {\n"
                        + "        junit.framework.TestCase t = new MyTest();\n"
                        + "    }\n"
                        + "}\n");
        index.index(source);

        byte[] classBytes = readClassBytes("junit/framework/TestCase.class");
        assertNotNull(classBytes);
        String decompiledSource = LanguageDecompiler.decompileClass(
                LanguageDecompiler.createDefault(), "junit.framework.TestCase", classBytes);
        ParsedFile decompiled = parser.parse("TestCase.java", decompiledSource);
        index.index(decompiled);

        assertNotNull(index.fileFor("my.Caller"));
        assertNotNull(index.fileFor("junit.framework.TestCase"));
    }

    @Test
    public void sourceJarIndexScan() throws Exception {
        File sourceJar = File.createTempFile("test-sources", ".jar");
        sourceJar.deleteOnExit();
        try (ZipOutputStream output = new ZipOutputStream(new FileOutputStream(sourceJar))) {
            addToZip(output, "com/x/A.java",
                    "package com.x;\npublic class A { public void foo() {} public void bar() {} }");
            addToZip(output, "com/x/B.java",
                    "package com.x;\npublic class B { public int calc(int n) { return n+1; } }");
        }

        SourceJarIndex index = new SourceJarIndex();
        index.indexArchive(sourceJar.getAbsolutePath());
        assertEquals(2, index.methodsOf("com.x.A").size());
        assertEquals(1, index.find("com.x.A", "foo").size());
    }

    @Test
    public void smartSourceLocatorSelectsBestCandidate() {
        SmartSourceLocator selector = new SmartSourceLocator();
        selector.setStrategy(SmartSourceLocator.SelectionStrategy.PREFER_SHADED);
        List<SourceLocator.LocatedSource> candidates = new ArrayList<>();
        candidates.add(SourceLocator.LocatedSource.of(
                SourceLocator.Kind.SOURCE_JAR, "com.x.A",
                "lib-1.0.jar", "// src", "lib-1.0.jar"));
        candidates.add(SourceLocator.LocatedSource.of(
                SourceLocator.Kind.SOURCE_JAR, "com.x.A",
                "lib-1.0-shaded.jar", "// src", "lib-1.0-shaded.jar"));

        SourceLocator.LocatedSource best = selector.select(candidates);
        assertNotNull(best);
        assertEquals("lib-1.0-shaded.jar", best.originPath);
    }

    @Test
    public void sourceLocatorCachesDecompiledClass() throws Exception {
        byte[] classBytes = readClassBytes("org/junit/Assert.class");
        assertNotNull(classBytes);
        File classpathRoot = Files.createTempDirectory("language-classpath").toFile();
        File classFile = new File(classpathRoot, "org/junit/Assert.class");
        assertTrue(classFile.getParentFile().mkdirs());
        Files.write(classFile.toPath(), classBytes);

        SourceLocator locator = new SourceLocator();
        locator.addClasspathEntry(
                SourceLocator.ClasspathEntry.classJar(classpathRoot.getAbsolutePath()));

        SourceLocator.LocatedSource first = locator.locate("org.junit.Assert");
        SourceLocator.LocatedSource second = locator.locate("org.junit.Assert");
        assertTrue("decompile failed: " + first.failure, first.isResolved());
        assertEquals(SourceLocator.Kind.DECOMPILED, first.kind);
        assertSame("second lookup should hit the source locator cache", first, second);
    }

    @Test
    public void callHierarchyAcrossFiles() {
        ProjectIndex index = new DefaultProjectIndex();
        JavaParserFacade parser = new JavaParserFacade();
        ParsedFile a = parser.parse("A.java",
                "package x;\n"
                        + "public class A {\n"
                        + "    public void start() {\n"
                        + "        helper();\n"
                        + "    }\n"
                        + "    public void helper() {}\n"
                        + "}\n");
        ParsedFile b = parser.parse("B.java",
                "package x;\n"
                        + "public class B {\n"
                        + "    public void run() {\n"
                        + "        new A().start();\n"
                        + "    }\n"
                        + "}\n");
        index.index(a);
        index.index(b);
        CallHierarchyService service = new CallHierarchyService(index);
        List<CallHierarchyService.CallSite> callers = service.callersOf("helper");
        assertTrue("expected at least one caller, got " + callers.size(), callers.size() >= 1);
    }

    private byte[] readClassBytes(String entry) {
        try (InputStream input =
                     EndToEndIntegrationTest.class.getClassLoader().getResourceAsStream(entry)) {
            return input == null ? null : input.readAllBytes();
        } catch (Exception ignored) {
            return null;
        }
    }

    private void addToZip(ZipOutputStream output, String name, String content) throws Exception {
        output.putNextEntry(new ZipEntry(name));
        output.write(content.getBytes());
        output.closeEntry();
    }
}
