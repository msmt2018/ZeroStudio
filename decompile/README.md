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

- Vineflower 1.8.1 is selected as the Android-compatible baseline because upstream documents that
  Vineflower 1.9+ requires Java 11 and 1.11+ requires Java 17. Newer releases must not be selected
  merely because the app is compiled with Java 17: ART does not provide a full desktop JDK.
- CFR 0.152 is written in Java 6 and is suitable for ART bytecode/API compatibility, subject to
  functional testing against real class files.
- JADX officially documents Android use, but warns about CPU/memory pressure and possible issues
  below API 26. It is an opt-in engine, not the default.
- IntelliJ Fernflower uses the same `org.jetbrains.java.decompiler` namespace as Vineflower.
  Both cannot be dexed into one APK as independent implementations without relocation/isolation.
  Keep its adapter optional and do not package it together with Vineflower.

## Modules

| Module | Purpose |
| --- | --- |
| `:decompile:api` | Java API, requests/results, engine registry and switching |
| `:decompile:vineflower` | Default JVM bytecode decompiler |
| `:decompile:jadx` | Android/Dalvik and JVM decompiler |
| `:decompile:cfr` | Lightweight JVM bytecode decompiler |
| `:decompile:fernflower` | Optional IntelliJ engine adapter; mutually exclusive with Vineflower in one classpath |

## API usage

```java
JavaDecompiler decompiler = new JavaDecompiler();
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
engine ID on a request overrides the default.

## Important input distinction

CFR and Vineflower/Fernflower consume JVM bytecode (.class/.jar). They do not directly decompile
Dalvik DEX. JADX handles DEX/APK and can also process JVM bytecode. Engine selection should be
based on input type; the API rejects unsupported input rather than silently routing DEX to CFR.

## Licensing

Each upstream engine retains its own license and notices. Include the upstream license and
third-party notices in the application distribution when packaging an adapter.
