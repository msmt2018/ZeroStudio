# Terminal module status

The former `:terminal:app` and `:terminal:application` application implementations are retired and are not registered Gradle modules.

Terminal functionality must be implemented in the existing terminal capability modules according to their responsibilities:

- `:terminal:runtime`: process, PTY session, deployment and Rootfs lifecycle.
- `:terminal:emulator`: terminal emulation.
- `:terminal:view`: terminal rendering and input presentation.
- `:terminal:components`: reusable terminal UI components.

Do not restore either retired application module or introduce another standalone terminal APK. The IDE host owns application navigation and lifecycle integration. Reusable terminal UI must be implemented against explicit contracts and validated in the host application, not copied from the retired application source tree.
