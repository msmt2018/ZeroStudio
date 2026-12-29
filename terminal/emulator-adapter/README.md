# Terminal Emulator Adapter

This module is the boundary between the service-owned PTY in `:terminal:runtime`
and the existing `:terminal:emulator` / `:terminal:view` implementation.

- `RuntimeExternalTerminalSessionAdapter` creates an emulator-side
  `TerminalSession` backed by Runtime input/output streams.
- `RuntimeTerminalViewClient` bridges emulator callbacks, clipboard, input
  modifiers and `TerminalView` interactions.
- Input uses a bounded queue and an IO coroutine; it never performs
  `runBlocking` or synchronous Binder work on the UI thread.
- Output uses a bounded pipe so backpressure is propagated rather than stored
  in an unbounded buffer.
- Detach releases local emulator/IPC resources but leaves the Linux process
  owned by Runtime. Explicit termination requests Runtime to stop the session.
- Existing sessions can be reattached using the Runtime session ID and process
  metadata after Activity recreation.

No process, PTY descriptor, Rootfs lease or backend lifecycle is owned here.
