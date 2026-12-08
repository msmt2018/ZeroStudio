package com.zerostudio.language;

import com.zerostudio.language.parser.JavaParserFacade;
import com.zerostudio.language.service.*;
import com.zerostudio.language.model.*;
import com.zerostudio.language.source.SourceResolver;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class LibraryJumpTest {
    @Test
    public void clickOnImportedClassOpensDecompiledView() throws Exception {
        File classpathRoot = Files.createTempDirectory("library-classes").toFile();
        Path packageDirectory = classpathRoot.toPath().resolve("com/thirdparty");
        Files.createDirectories(packageDirectory);

        Path sourceFile = packageDirectory.resolve("ImportantLib.java");
        String source = "package com.thirdparty; public class ImportantLib { "
                + "public static void doWork(String s) {} }";
        Files.writeString(sourceFile, source);

        Process process = new ProcessBuilder("javac", "-d", classpathRoot.getAbsolutePath(),
                sourceFile.toAbsolutePath().toString()).redirectErrorStream(true).start();
        String compilerOutput = new String(process.getInputStream().readAllBytes());
        assertEquals("javac failed: " + compilerOutput, 0, process.waitFor());

        // SourceResolver now delegates class-file decompilation to decompile/api and its engines.
        SourceResolver resolver = new SourceResolver();
        resolver.addClasspathEntry(
                SourceResolver.ClasspathEntry.classJar(classpathRoot.getAbsolutePath()));

        String userCode = "import com.thirdparty.ImportantLib;\n"
                + "public class Main {\n"
                + "    public static void main(String[] args) {\n"
                + "        ImportantLib.doWork(\"hi\");\n"
                + "    }\n"
                + "}";
        JavaParserFacade facade = new JavaParserFacade();
        ParsedFile parsedFile = facade.parse("Main.java", userCode);
        assertEquals("", parsedFile.packageName);

        Reference importReference = parsedFile.references.stream()
                .filter(reference -> reference.kind == Reference.ReferenceKind.IMPORT)
                .filter(reference -> reference.name.contains("ImportantLib"))
                .findFirst().orElse(null);
        assertNotNull("should find import reference", importReference);

        ImportResolver importResolver = new ImportResolver(resolver);
        java.util.Optional<ResolutionResult> resolved =
                importResolver.resolveImport(parsedFile, importReference);
        assertTrue("should resolve ImportantLib", resolved.isPresent());
        assertTrue("should be resolved: " + resolved.get().failure, resolved.get().isResolved());
        assertEquals(SourceResolver.Kind.DECOMPILED,
                resolver.resolve("com.thirdparty.ImportantLib").kind);

        EditorIntegration open = new EditorIntegration();
        AtomicReference<String> openedFile = new AtomicReference<>();
        AtomicBoolean openedReadOnly = new AtomicBoolean(false);
        open.setOpenHandler(request -> {
            openedFile.set(request.file);
            openedReadOnly.set(request.readOnly);
        });

        DebugHostSync sync = new DebugHostSync(open);
        LanguageService languageService = new LanguageService(LanguageId.JAVA) {
            @Override
            public java.util.Optional<ResolutionResult> resolve(ParsedFile file, Reference reference) {
                return java.util.Optional.empty();
            }
        };
        languageService.setSourceResolver(resolver);
        sync.setLanguageService(languageService);
        sync.freezeEditor();
        sync.openResolved(resolved.get());

        assertTrue("should have opened virtual decompiled source: " + openedFile.get(),
                openedFile.get().startsWith("["));
        assertTrue("decompiled source should be read-only", openedReadOnly.get());
        assertTrue("editor should remain frozen", sync.isFrozen());
    }
}
