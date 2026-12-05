# ZeroStudio Debugger Protocol and Test Strategy

Status: implementation plan and test contract; this document does not claim device-level validation.
Repository: msmt2018/ZeroStudio
Scope: Java/Kotlin ART JDWP first; Android control plane and native LLDB are separate tracks.

## 1. Non-negotiable architecture rules

1. A single JDWP engine owns the entire JDWP session: handshake, packet reader, packet writer, command IDs, pending replies, VM events, IDSizes, EventRequest lifecycle, suspend/resume and detach.
2. A transport adapter only provides one ordered, bidirectional byte stream plus close/cancellation and metadata. It must not parse JDWP, send a second handshake, issue VM.Version probes, or own a second packet reader.
3. Authorization and transport are separate concepts. Root, Shizuku, ADB authorization, and app-side helper installation determine whether a transport can be acquired; none is itself a JDWP protocol.
4. AIDL/Binder is a control plane for authorization, service lifecycle, process discovery, FD handoff and helper commands. It is not the JDWP packet channel unless a separately specified byte-stream FD transport is deliberately implemented.
5. One target process has one active JDWP session owner. Do not let an injected host agent and the IDE JDWP engine independently issue commands to the same ART endpoint.
6. Java JDWP and native LLDB sessions remain separate engines. A coordinator may bind their process lifecycle, but it must not mix protocol IDs, frames, stop reasons or transports.
7. All blocking operations have explicit deadlines and cancellation. A test must fail with a useful timeout instead of hanging a Gradle worker indefinitely.

## 2. Layered architecture

    Debugger UI / editor gutter
              |
    Debugger application coordinator
      - device and process selection
      - session state machine / cancellation
      - breakpoint identity and UI mapping
              |
              +----------------------------+
              |                            |
    Java/ART JDWP engine          Native LLDB engine (separate workstream)
      - handshake                  - lldb-server lifecycle
      - packet codec/reader        - GDB-remote / DAP
      - pending reply routing      - ELF Build-ID / DWARF symbols
      - VM event routing           - native threads/frames/registers
      - breakpoints/step/eval
              |
    JdwpTransport contract
      - InputStream / OutputStream
      - close + timeout/cancel
      - target/process metadata
              |
    Transport providers
      - ADB JDWP forward
      - Root process/FD/stream bridge
      - Shizuku socket/FD bridge
      - instrumented host reverse connection
      - loopback test transport
              |
    Android ART JDWP endpoint

    Separate Android control plane:
      - ADB shell / Shizuku Binder / Root
      - target discovery and PID identity
      - launch, stop, broadcast, test fixture control
      - helper/service lifecycle

## 3. Correct Android attach paths

### 3.1 ADB path: first golden path

1. Discover the device and verify the ADB transport is authorized and online.
2. Enumerate JDWP-enabled processes; do not use a package-only PID guess as the final identity.
3. Resolve a concrete process identity: device serial/transport, package, process name, PID, UID and process start identity where available.
4. Establish the JDWP stream using the device's PID-specific ADB JDWP service/forward.
5. Hand the raw stream to the JDWP engine.
6. The engine performs exactly one JDWP-Handshake, then negotiates VirtualMachine.Version, VirtualMachine.IDSizes and capabilities.
7. Install class-prepare and breakpoint requests; validate real event delivery and resume/step behavior.
8. On detach, clear requests owned by the session, close the transport and remove the ADB forward. Do not send VirtualMachine.Dispose as a synonym for ordinary detach.

The PID is mandatory. A fixed localabstract:jdwp endpoint is not a correct substitute for selecting the intended process. ADB's JDWP service uses a per-process endpoint/FD handoff; it is not just an arbitrary TCP port.

### 3.2 Root path

1. Obtain and verify the user's root authorization.
2. Discover the target process and verify that the process actually has a usable ART JDWP endpoint.
3. Acquire a stream/FD through a supported Android socket/FD bridge; validate SELinux and device behavior.
4. Return the raw bidirectional stream to the same JDWP engine used by ADB.
5. Do not make RootConnection perform its own handshake or VM.Version probe.

Root permission does not create a JDWP agent in a process that has no JDWP endpoint. It also does not bypass ART/runtime policy, SELinux, or vendor-specific restrictions by itself.

### 3.3 Shizuku path

1. Probe Shizuku availability and permission independently from target-process debuggability.
2. Use Binder for authorization, user-service lifecycle, process discovery and optional FD transfer.
3. Acquire a socket/FD/stream that reaches the selected process's JDWP endpoint.
4. Pass that stream to the JDWP engine unchanged.
5. InHostPlugin and SOCKS modes are alternative ways to acquire/bridge a stream, not alternative JDWP implementations.

The InHostPlugin LocalSocket path and SOCKS Socket path must both implement the same transport contract. A java.net.Socket-only adapter is insufficient.

### 3.4 No-root instrumented-host path

This path is only valid when the target application includes or receives the required helper/agent and the helper can legitimately reach the target process's ART JDWP endpoint. The helper's reverse connection is transport rendezvous/byte forwarding; it is not proof that JDWP is working. The JDWP engine still performs the one handshake and owns all packets.

Do not describe this as a universal way to debug arbitrary non-debuggable third-party apps without authorization. If the target has no JDWP endpoint or the OS does not grant access to it, the attach must fail with a capability/permission diagnosis.

### 3.5 AIDL + Root hybrid

AIDL may coordinate Root operations or transfer a file descriptor, but control messages and JDWP bytes must remain distinct. If an FD is transferred, the FD-backed stream becomes the JdwpTransport; Binder transactions must not interleave with or parse JDWP frames.

## 4. JDWP engine contract

The engine owns:
- one 14-byte ASCII JDWP-Handshake, with bounded read/write;
- packet framing: big-endian length, ID, flags and command/reply header;
- one reader loop and one serialized writer;
- concurrent command/reply correlation by unique packet ID;
- asynchronous VM command/event routing, including Composite Events;
- negotiated IDSizes for object, reference type, method, field, frame and related IDs;
- Version, CapabilitiesNew and VM lifecycle handling;
- EventRequest.Set/Clear and request-ID-to-breakpoint binding;
- suspend-policy-aware thread/frame/variable inspection;
- step request creation and cleanup;
- explicit detach, terminate, VM death and transport-disconnect semantics.

A transport must not send a handshake, issue VM.Version or other JDWP commands, read from the stream after handing it to the engine, keep a competing read loop, or send VM.Dispose during ordinary detach unless the user explicitly chose VM termination/disposal.

## 5. Test pyramid and required fixtures

### Level A — pure JVM unit tests (no Android services, no real device)

**Packet codec**
- command and reply headers, endian order, minimum/maximum packet lengths;
- fragmented header/body reads and EOF at every byte boundary;
- malformed flags/header and truncated reply error code;
- packet IDs and wraparound/collision policy.

**JDWP payload codecs**
- Version, IDSizes, capabilities, classes, methods, line tables, locations;
- Composite Events with multiple event kinds and all suspend policies;
- variable-width IDs (do not hard-code every ID to 8 bytes);
- unknown event kinds and unknown/unsupported command errors.

**Session/engine**
- one handshake only;
- multiple outstanding commands replied out of order;
- VM event arrives between command and reply;
- event request install/clear and request-ID mapping;
- class-prepare then deferred breakpoint binding;
- suspend -> frames -> locals/objects -> step -> resume;
- detach while command is pending;
- VM_DEATH, EOF, malformed packet, timeout and cancellation;
- reconnect creates a new VM identity and invalidates old thread/frame/object IDs.

**Transport contract**
- socket, piped stream and fake FD-backed stream all preserve byte order;
- close propagates to both ends and unblocks readers;
- exactly one owner reads the inbound stream;
- no transport-specific JDWP parsing.

### Level B — loopback protocol integration tests

Use a scripted fake JDWP VM over a real loopback socket pair or piped streams. The fixture must implement the same protocol sequence as a real VM and assert the exact bytes received. It must not call the production JDWP encoder to generate every expected response, or the test can reproduce the same bug on both sides.

Required scenarios:
1. accept transport and complete handshake;
2. answer Version, IDSizes and CapabilitiesNew;
3. announce VM_START / VM_INIT and class-prepare;
4. receive EventRequest.Set and return request IDs;
5. send a Composite BREAKPOINT event with a real thread/location payload;
6. answer AllThreads, Frames, GetValues and relevant object queries;
7. execute Step/Resume and verify the correct event/suspend transitions;
8. clear requests and detach without killing the target;
9. inject malformed/fragmented packets, delayed replies, EOF and duplicate attach;
10. assert every test has an outer timeout and closes all sockets/threads in finally.

### Level C — Android instrumentation/device integration

Build a dedicated debuggable fixture APK with:
- a deterministic Java/Kotlin method containing line breakpoints;
- a worker thread and local variables;
- a second process (android:process) to prove PID selection;
- a bound service / Activity lifecycle;
- optional JNI method for later dual Java/native tests.

On each supported Android API/ABI test device:
1. install and launch fixture;
2. enumerate its processes and assert exact package/process/PID;
3. attach through ADB JDWP forward;
4. verify Version/IDSizes, set breakpoint, hit breakpoint, inspect thread/frame/local;
5. step over/into/out and resume;
6. detach and assert app continues running;
7. kill/restart fixture and assert stale PID/session IDs are rejected;
8. test process death, debugger death, device disconnect and attach timeout.

The instrumentation harness must collect logcat, test result XML, transport trace (without secrets), process identity and a bounded packet summary on failure.

### Level D — authorization/transport matrix

Run each case as an independent capability test, not as a fake alias of the ADB path:

| Route | Authorization assertion | Stream acquisition assertion | JDWP assertion |
|---|---|---|---|
| ADB USB/Wi-Fi | ADB device authorized/online | PID-specific JDWP forward | full engine attach and breakpoint |
| Root | root grant present and command works | root FD/stream reaches selected PID | same JDWP engine tests |
| Shizuku | Shizuku running and app permission granted | user service / socket / FD bridge reaches selected PID | same JDWP engine tests |
| Instrumented host | helper installed/loaded and target capability verified | reverse channel forwards target JDWP bytes | same JDWP engine tests |
| AIDL + Root | Binder caller authorized; root helper authorized | explicit FD handoff or stream bridge | same JDWP engine tests |

Expected unsupported cases must be tested too: no root grant, Shizuku unavailable/denied, ADB unauthorized/offline, non-debuggable app with no JDWP endpoint, process exit, stale PID, and helper absent. They must fail quickly with distinct errors, not silently fall back to a different authorization model.

## 6. IntelliJ IDEA / Android Studio alignment

Use IntelliJ's debugger as the reference for debugger session ownership, breakpoint lifecycle, thread/frame inspection, stepping, and test discipline. Use Android Studio's Attach to Android Process flow as the Android-specific reference: choose device, select a concrete process, choose Java and/or Native debugger, attach, then interact with the app to hit breakpoints.

Do not copy desktop transport assumptions unchanged. ZeroStudio runs on Android, so its ADB, Root and Shizuku adapters are Android-side transport providers. The debugger engine should remain transport-neutral.

## 7. Current ZeroStudio code gaps to close

The current source tree has both debugger/Breakpoint-debugger/ide-debugger and the older core/app/.../debugger/connection implementation. The migration must establish one owner for JDWP protocol semantics.

Known defects from the source audit and current code:
- The legacy attachedSocket() API remains for compatibility; new integration uses attachedTransport() for Socket, LocalSocket and Root process streams.
- ConnectionBackedDebugger now adopts the already-negotiated transport without sending a second handshake. The active adapter is retained by DebuggerController and released on disconnect/stop.
- Root and AIDL LocalBridge no longer start a competing read loop after transport handoff; Shizuku, ADB and SOCKS paths also use the engine as the sole packet reader.
- The current adapters still perform the first handshake and VM.Version probe; moving that negotiation into the JDWP engine remains Phase 2.
- JdwpPacketReader and JdwpClient now accept stream transports instead of requiring java.net.Socket.
- AdbForwardConnection must bind the forward to the selected PID and must not rely on a package-only single-PID shortcut for multi-process apps.
- HostAttachAgent must not hard-code localabstract:jdwp; it must target a verified endpoint for the selected process.
- HELLO/control negotiation must not share a socket with raw JDWP bytes unless the handoff protocol has explicit framing and a single reader owner.
- Generated/injected host code must not create a second JDWP client that competes with the IDE engine.
- Existing connection tests mostly stop at resolve/connect/attach state and synthetic Version replies; they do not prove breakpoint event, frame, variable, step and detach semantics.

## 8. Implementation order and merge gates

### Phase 1 — transport-neutral JDWP engine
- Add a stream/FD-neutral transport contract to ide-debugger.
- Make JdwpPacketReader and JdwpClient consume that contract; keep Socket as one adapter.
- Expose attachedTransport() from IDebugConnection; Socket, LocalSocket and Root process streams now hand off to the engine.
- Ensure the connection layer does not run a competing reader after handoff.
- Add engine tests for socket, non-socket streams and pre-negotiated transport adoption.
- Merge gate: all engine unit tests pass; no Android authorization dependency in JVM tests.

### Phase 2 — single JDWP session owner
- Move handshake and Version/IDSizes/capability negotiation fully into the JDWP engine.
- Change every connection implementation's attach stage to acquire and return a raw stream only; today it still performs the initial handshake and Version probe before handing off.
- Move VM.Version/IDSizes/capability negotiation into the engine and expose the resulting VM metadata through the session.
- Remove connection-layer protocol probes and duplicate host-side JDWP clients; keep AIDL/Binder strictly in the control plane.
- Merge gate: one handshake per attach, one reader per stream, detach leaves target alive.

### Phase 3 — ADB golden path
- Implement device/process enumeration and stable process identity.
- Verify PID-specific ADB JDWP forwarding against a debuggable fixture on emulator and physical device.
- Merge gate: breakpoint -> Composite Event -> frames/variables -> step/resume -> detach.

### Phase 4 — Root and Shizuku adapters
- Implement both adapters against the same transport contract.
- Add real permission-denied and unsupported-endpoint tests.
- Merge gate: each route passes the same JDWP engine conformance suite on a device.

### Phase 5 — host helper and AIDL control plane
- Separate control socket from JDWP data stream.
- Implement explicit handshake/versioned control messages, target PID identity and FD/stream ownership.
- Merge gate: helper absent, stale helper, duplicate attach and helper process death all terminate cleanly.

### Phase 6 — Native and dual debugging
- Add LLDB/lldb-server/DAP as an independent engine and test matrix.
- Link Java and Native sessions by process identity, not by reusing protocol IDs.
- Merge gate: independent Java/native breakpoints and coordinated lifecycle tested on device.

## 9. Upstream references

- Java Debug Wire Protocol specification: https://docs.oracle.com/en/java/javase/26/docs/specs/jdwp/jdwp-spec.html
- Android Studio for Platform — Attach to Android Process and Java/Native debugging: https://developer.android.com/studio/platform/debug
- AOSP ART JDWP ↔ ADB transport implementation: https://android.googlesource.com/platform/art/+/master/runtime/jdwp/jdwp_adb.cc
- AOSP ADB JDWP service: https://android.googlesource.com/platform/system/core/+/master/adb/jdwp_service.cpp
- AOSP JDWP enablement on userdebug builds: https://source.android.com/docs/core/runtime/configure#jdwp-options
- IntelliJ IDEA Community source: https://github.com/JetBrains/intellij-community
- IntelliJ debugger manager implementation: https://github.com/JetBrains/intellij-community/blob/master/java/debugger/impl/src/com/intellij/debugger/impl/DebuggerManagerImpl.java
