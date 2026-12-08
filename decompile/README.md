# Android Java decompilation

This directory contains the in-process Java decompiler API and engine adapters used by ZeroStudio.

## Runtime contract

All engines run inside the Android app process on ART. No external JVM, Termux, shell command, or
desktop Java installation is used. Engine calls are blocking CPU work and must be dispatched to
a worker thread. Inputs and outputs are ordinary app-accessible files.

The API is independent of any specific engine. Engines are registered explicitly and can be
selected at runtime:

- Default: **Vineflower**
- **JADX**: DEX/APK/AAB and JVM class/JAR input; resource intensive on mobile devices
- **CFR**: JVM class/JAR input; Java 6 runtime baseline
- **IntelliJ Fernflower**: optional alternative adapter

## Android compatibility

Android API 26 is the minimum runtime target for this integration. This is not equivalent to
claiming every upstream desktop release runs on every ART version. Engine adapters are versioned
and validated independently.

- Vineflower 1.12.0 is the preferred engine, but upstream requires Java 17. The adapter applies a
  conservative Android 14+ runtime gate; this is a compatibility guard, not proof of complete JDK
  equivalence. Validate it on physical ART devices before enabling it on additional API levels.
  On API 26–33, JVM class/JAR requests fall back to CFR; DEX/APK-family inputs fall back to JADX.
- CFR 0.152 is written in Java 6 and is suitable for ART bytecode/API compatibility, subject to
  functional testing against real class files.
- JADX 1.5.3 officially documents Android use, but warns about CPU/memory pressure and possible
  issues below API 26. It is an opt-in engine, not the default.
- IntelliJ Fernflower uses the same `org.jetbrains.java.decompiler` namespace as Vineflower.
  Both cannot be dexed into one APK as independent implementations without relocation/isolation.
  Keep its adapter optional and do not package it together with Vineflower.

## Modules

| Module | Purpose |
| --- | --- |
| `:decompile:api` | Java API, requests/results, engine registry and switching |
| `:decompile:engine-vineflower` | Default JVM bytecode decompiler |
| `:decompile:engine-jadx` | Android/Dalvik and JVM decompiler |
| `:decompile:engine-cfr` | Lightweight JVM bytecode decompiler |
| `:decompile:engine-fernflower` | Optional IntelliJ engine adapter; mutually exclusive with Vineflower in one classpath |

## API usage

```java
JavaDecompiler decompiler = new JavaDecompiler();
// The packaged build contains Vineflower OR IntelliJ Fernflower, never both.
decompiler.registerEngine(new VineflowerEngine());
decompiler.registerEngine(new JadxEngine());
decompiler.registerEngine(new CfrEngine());

decompiler.setDefaultEngine(DecompilerEngines.VINEFLOWER);
DecompileResult result = decompiler.decompile(
    DecompileRequest.builder(inputFile, outputDirectory).build()
);
```

The call above is synchronous. Invoke it from an executor/IO dispatcher, never from the Android
main thread. Call `setEngine` / `setDefaultEngine` to switch the selected engine. An explicit
engine ID on a request overrides the default. Register only providers whose modules are included
in the host APK. The Fernflower provider is an alternative build choice, not a co-packaged provider. The app
build defaults to Vineflower; use
`-Pzero.decompile.fernflower=true` to package IntelliJ Fernflower instead. The settings UI
lists only providers that are actually packaged.

## Selecting IntelliJ Fernflower

Vineflower and IntelliJ Fernflower both define `org.jetbrains.java.decompiler` classes, so they
must not be included in the same APK. The app build selects one:

```sh
./gradlew :core:app:assembleDebug -Pzero.decompile.fernflower=true
```

Without that property, the default Vineflower module is packaged. JADX and CFR remain available
in both variants. The runtime registry discovers only providers present in the APK.

## Important input distinction

CFR and Vineflower/Fernflower consume JVM bytecode (.class/.jar). They do not directly decompile
Dalvik DEX. JADX handles DEX/APK and can also process JVM bytecode. Engine selection should be
based on input type; the API rejects unsupported input rather than silently routing DEX to CFR.

## Build and test

```sh
./gradlew :decompile:api:testDebugUnitTest
./gradlew :core:app:assembleDebug
./gradlew :core:app:assembleDebug -Pzero.decompile.fernflower=true
```

Device validation should cover API 26, API 33, and API 34+ with representative `.class`, `.jar`,
`.dex`, and `.apk` inputs. Verify memory and cancellation behavior on low-memory devices before
using JADX for large archives.

## Licensing

Each upstream engine retains its own license and notices. Include the upstream license and
third-party notices in the application distribution when packaging an adapter.
