# SweetLine v{{VERSION}}

Cross-platform native SDK for SweetLine.

## Assets

- Native SDK: `{{NATIVE_ASSET_NAME}}`

## Included Platforms

- Android: `arm64-v8a`, `x86_64`
- iOS: `arm64/libsweetline.dylib`, `simulator-arm64/libsweetline.dylib`, `SweetLineCoreIOS.xcframework.zip`
- macOS: `arm64`, `x86_64` (`libsweetline.dylib`, `libsweetline_static.a`), `SweetLineCoreMacOS.xcframework.zip`
- Linux: `x86_64`, `aarch64` (`libsweetline.so`, `libsweetline_static.a`)
- Windows: `x64` (`sweetline.dll` with static CRT `/MT`, `sweetline.lib`, and `static/{md,mt}/{Release,Debug}/sweetline_static.lib`)
- OHOS: `arm64-v8a`, `x86_64`
- WebAssembly: `sweetline.js`, `sweetline.wasm`, `sweetline.d.ts`

## Package Layout

- `include/sweetline/`: C/C++ headers
- `lib/cmake/SweetLine/`: CMake package config (`find_package(SweetLine CONFIG REQUIRED)`)
- `prebuilt/`: native binaries grouped by platform
- `README.txt`: package metadata and included platforms
- `SHA256SUMS.txt`: checksums for all packaged files

## Notes

- Commit: `{{COMMIT}}`
- Set `CMAKE_PREFIX_PATH` to the extracted archive root to link `SweetLine::sweetline` (C ABI DLL/SO/DYLIB) or `SweetLine::sweetline_static` (C/C++ static library with automatic MSVC CRT matching).
