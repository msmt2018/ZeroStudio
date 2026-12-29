# Terminal UI

This module is the user-facing ZeroStudio terminal product. It is an Android library
embedded by `:core:app`; it is not a standalone application module.

## Runtime boundary

- `:terminal:runtime` owns deployment, Rootfs registration and leases, backend
  preflight/authorization, PTY processes, session supervision and service IPC.
- `:terminal:emulator-adapter` translates Runtime byte streams and resize events
  into `:terminal:emulator` external PTY sessions. Input is forwarded through a
  bounded queue on an IO coroutine; the UI thread never performs synchronous IPC.
- `:terminal:view` renders the emulator session.
- `:terminal:ui` owns Compose navigation, Rootfs selection/deployment controls,
  session tabs, virtual keys and hardware shortcut dispatch.

The UI never launches Android `sh`, PRoot or another process directly and never
owns native PTY descriptors or Rootfs leases.

## Lifecycle

Terminal sessions are owned by the Runtime service and survive Activity recreation.
The UI stores only session identifiers and process metadata, detaches emulator
streams on disposal, and reattaches to the service-owned session when recreated.
Explicitly closing a session requests Runtime termination. Deployment is owned by
the separate deployment service and remains active when the UI is disposed.

## Rootfs deployment

Available archives are derived from `:core:rootfs-catalog` and filtered through
`RootfsArchiveResolver` for the current Android ABI. The UI submits a
`RuntimeDeploymentRequest` to `TerminalDeploymentClient`; downloading,
checksum verification, extraction, metadata repair, initialization, activation
and registry writes remain in `:terminal:runtime`.

## Input

The virtual key strip supports Escape, Tab, Ctrl, Alt, Shift, navigation keys,
Home/End, paging, Backspace and common control sequences. Hardware shortcuts:
Ctrl+Shift+N creates a session, Ctrl+Shift+W closes the selected session,
Ctrl+Tab / Ctrl+Shift+Tab switch sessions, Ctrl+C sends ETX, Ctrl+D sends EOT
and Ctrl+L sends form-feed.

## Theme

The screen inherits ZeroStudio's `ZeroStudioTheme` Material 3 color scheme.
Terminal foreground/background and ANSI colors are mapped from Material 3 color
roles; no separate app-wide theme or hardcoded host palette is introduced.
