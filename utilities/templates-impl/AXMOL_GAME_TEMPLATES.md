# Axmol 游戏引擎模板与 ZeroStudio Gradle 构建集成方案

> 状态：可行性已核对；本文是模板与构建服务的实施规格，不代表 Axmol 模板已经完成代码实现或 APK 已经构建通过。

## 1. 结论

Axmol 可以作为 ZeroStudio 的原生游戏引擎接入，支持创建 C++ / Lua 游戏项目，并使用 ZeroStudio 的 Gradle 构建服务构建 Android APK / AAB。

Axmol 不是普通的 Android UI 库。它的 Android 工程由 Android Gradle Plugin、NDK、CMake 和 Axmol C++ 引擎共同构建：

- Android 应用模块由 Gradle / AGP 负责打包、Manifest、资源、签名和 APK/AAB。
- C++ 游戏代码和 Axmol 引擎由 NDK + CMake 编译为 Android 原生库。
- Axmol Android 平台模块负责 Activity、JNI、渲染窗口和平台生命周期。
- 游戏资源由 Axmol 的 Content 目录管理，并在 Android 构建时复制到 APK assets。
- Gradle 构建任务可以由 ZeroStudio 现有 Gradle Build Service 调用，不要求用户必须安装 Android Studio。

因此，**可以实现“ZeroStudio 新建 Axmol 游戏项目 → 编辑 C++/Lua 和资源 → Gradle Build Service 构建 → 安装 APK”的完整工作流**。但当前 Axmol 原生工程目录和 ZeroStudio 服务的 Gradle 根目录约定不一致，且 NDK/CMake 版本策略需要适配，不能仅复制 Axmol 模板后就宣称已经兼容。

## 2. Axmol 能力与版本策略

官方仓库：[axmolengine/axmol](https://github.com/axmolengine/axmol)

Axmol 是 MIT 许可的跨平台 C++ 游戏引擎，支持 C++ 和 Lua，目标平台包括 Android、iOS、Windows、Linux、macOS、WebAssembly 和 UWP/Xbox。引擎仓库包含 2D、3D、Android 平台层、CMake 构建系统以及 C++ / Lua 项目模板。

### 2.1 2D 与 3D

Axmol 不只是 2D Sprite 引擎。其源码具有独立的 2D、3D、渲染、物理和 Android 平台模块。可基于同一引擎工程创建：

- 2D 游戏：场景、节点、Sprite、动画、粒子、UI、音频、地图和 2D 物理。
- 3D 游戏：Mesh、模型、材质、骨骼动画、相机、灯光、天空盒、地形及 3D 物理能力。
- 2D/3D 混合项目：在同一个 Axmol 应用中组合 2D UI、HUD、精灵和 3D 场景。

3D 项目的具体功能应以所固定 Axmol 版本中的 API 和扩展模块为准。模板不能仅通过更改项目名称或显示标签，就把一个空白 2D 工程宣传成完整 3D 示例；3D 模板必须包含真实的 3D 场景、相机、模型/几何体和渲染验证代码。

### 2.2 推荐固定稳定分支

Axmol 当前仓库默认分支为 `dev`，其 README 将其标注为 v3 开发分支，v3 处于 beta 准备阶段；官方建议生产项目使用 `release/2.x` 稳定 LTS 分支。

建议 ZeroStudio 第一阶段：

- 默认引擎版本：Axmol `release/2.x`，固定到明确 tag 或 commit，不直接跟随浮动分支。
- 默认语言：C++。
- Lua 模板：使用相同固定引擎版本的 Lua 项目模板。
- v3：作为可选实验通道，不能在没有独立工具链和构建测试的情况下替换稳定模板的默认版本。

版本信息必须集中管理，避免项目模板、下载器、Gradle 配置和 CMake 配置分别使用不同的 Axmol 版本。

## 3. 建议提供的项目模板

模板放在 ZeroStudio 的模板系统中，归入 `TemplateCategory.Native` 下的 `Game Engines / Axmol` 子分类。不要把 Axmol 作为 Android Library 模块加入 ZeroStudio 主工程；它是用户创建的独立游戏应用工程。

| 模板 | 语言 | 目标 | 初始内容 |
|---|---|---|---|
| Axmol 2D Game (C++) | C++ | 2D | AppDelegate、MainScene、Sprite/场景示例、触摸输入、资源目录 |
| Axmol 3D Game (C++) | C++ | 3D | 3D 场景、相机、灯光、基础几何体或模型、材质和渲染示例 |
| Axmol 2D Game (Lua) | Lua | 2D | Lua 入口、场景脚本、精灵/动画示例、资源目录 |
| Axmol Hybrid Game (C++ + Lua) | C++ + Lua | 2D/3D 扩展 | C++ 引擎入口、Lua 脚本目录、脚本加载和桥接示例 |

说明：

1. C++ 2D 和 C++ 3D 是首批必须通过真实 Android 构建和运行验证的模板。
2. Lua 2D 应复用 Axmol 官方 Lua 模板及其 Android JNI 启动方式，不要把普通 Lua 文件简单复制进 C++ 工程就认为脚本运行环境已经接通。
3. Hybrid 模板需要确认固定版本的 Lua bindings、C++/Lua 桥接能力和 Android 打包规则；如果桥接尚未验证，应先标记为实验模板。
4. 是否提供独立的 Lua 3D 模板，应以该版本 Lua bindings 对 3D API 的实际覆盖范围为依据。不能把 C++ 3D API 完整性直接推断成 Lua 3D API 完整性。

### 3.1 模板生成参数

建议每个模板共用以下参数：

- Project name：项目显示名称。
- Package name：Android applicationId / namespace。
- Axmol version：默认稳定版本，可选择已验证版本。
- Android ABI：默认 `arm64-v8a`，可扩展 `armeabi-v7a`、`x86_64`。
- Orientation：Landscape / Portrait。
- Minimum SDK：读取 Axmol 与 ZeroStudio 的兼容配置，不允许模板随意硬编码。
- Build script：Groovy DSL（与 Axmol 官方 Android 模板保持兼容）；只有完成等价迁移和构建测试后才提供 Kotlin DSL 选项。

模板参数必须经过现有 Parameter / Widget / Constraint 机制校验。包名使用 PACKAGE 约束，项目名称使用 NONEMPTY 约束。

## 4. Axmol Android 工程结构

Axmol 官方 C++ 模板采用如下主要结构（Lua 模板有对应脚本目录）：

```text
MyAxmolGame/
├── .axproj
├── CMakeLists.txt
├── Source/
│   ├── AppDelegate.h
│   ├── AppDelegate.cpp
│   ├── MainScene.h
│   └── MainScene.cpp
├── Content/
│   ├── textures/
│   ├── audio/
│   ├── fonts/
│   └── ...
├── cmake/
│   └── modules/
├── proj.android/
│   ├── settings.gradle
│   ├── build.gradle
│   ├── gradle.properties
│   ├── gradlew
│   ├── gradle/wrapper/
│   └── app/
│       ├── build.gradle
│       ├── AndroidManifest.xml
│       ├── jni/main.cpp
│       ├── res/
│       └── src/
└── proj.ios_mac/             # 可选，跨平台模板保留
```

关键点：

- 根目录的 `CMakeLists.txt` 是跨平台游戏目标的入口。
- `proj.android/app/build.gradle` 配置 Android Application、externalNativeBuild、CMake 路径、ABI、签名和资源打包。
- `proj.android/settings.gradle` 注册 `:libaxmol` 和 Android 应用模块，并定位 Axmol 引擎源码。
- `proj.android/app/jni/main.cpp` 创建 AppDelegate，连接 Android JNI 启动流程。
- `Content/` 是游戏资源源目录。官方 Android 模板通过 Gradle task 将 Content 复制到 assets。
- `.axproj` 保存 Axmol 项目配置，例如 package name、engine version 和 project type。

不要删除或重命名 Axmol 官方工程中的平台目录、CMake 模块或 JNI 启动代码，除非已经理解并验证了对应构建链路。

## 5. ZeroStudio 模板系统接入

当前模板系统已经具备项目模板、参数、Recipe 和 Asset 复制机制，主要入口如下：

- `utilities/templates-api`：`Template`、`ProjectTemplate`、`TemplateRecipe`、`RecipeExecutor`、参数和 Builder API。
- `utilities/templates-impl`：内置模板注册、模板实现和 APK assets 中的模板文件。
- `TemplateProviderImpl.initializeTemplates()`：注册默认模板。
- `TemplateRecipeExecutor`：实现文件复制、文本写入、Asset 读取和目录递归复制。
- `RecipeExecutor.extractAsset()`：支持解压 Asset 中的 tar.xz 资源包。

建议实现目录：

```text
utilities/templates-impl/
├── docs/
│   └── AXMOL_GAME_TEMPLATES.md
└── src/main/
    ├── assets/templates/axmol/
    │   ├── common/
    │   ├── cpp-2d/
    │   ├── cpp-3d/
    │   ├── lua-2d/
    │   └── cpp-lua/
    └── java/com/zerostudio/idea/templates/impl/axmol/
        ├── AxmolTemplateFactory.kt
        ├── AxmolProjectRecipe.kt
        ├── AxmolTemplateParameters.kt
        └── ...
```

实现原则：

1. 在 `TemplateProviderImpl` 中注册 `Native → Game Engines → Axmol` 模板，不修改现有 Android、Compose、C++ NDK 和 ImGui 模板的行为。
2. 复用 `ProjectTemplate`、`TemplateRecipe` 和 `RecipeExecutor`，不要另建一套项目创建框架。
3. 模板 Asset 只放项目骨架、示例代码、配置文件和轻量资源；不要把完整 Axmol 引擎源码复制进每一个模板目录。
4. 使用统一的占位符替换项目名、包名、应用显示名称和项目配置；替换范围必须限定在文本文件，不能对图片、压缩包或二进制文件做文本替换。
5. 生成项目时写入明确的 Axmol 版本锁定信息，并记录引擎源码缓存位置。
6. 项目创建完成后检查关键文件是否存在：根 CMakeLists、.axproj、Android Manifest、app/build.gradle、settings.gradle、JNI 入口和 Gradle wrapper。
7. 项目模板应支持重新打开、重新同步和重新构建；不能依赖模板创建时的临时工作目录。

## 6. Axmol 引擎源码与依赖分发

Axmol 的 Android Gradle 工程需要访问引擎源码中的 Android 平台模块，例如：

`<AX_ROOT>/core/platform/android/libaxmol`

其 Gradle settings 会把该目录注册为 `:libaxmol`，CMake 再通过 Axmol 的 CMake 模块构建引擎与游戏代码。因此，仅复制 `Source/`、`Content/` 和 Android app 模块是不完整的。

建议使用独立的 Engine Provisioner 管理引擎源码：

- 缓存目录：ZeroStudio 用户级工具链目录，例如 `$HOME/.zerostudio/toolchains/axmol/<version>/`。
- 下载源：Axmol 官方 release/tag 对应的源码归档，或经校验的镜像。
- 校验：保存固定 commit/tag、归档 SHA-256、下载 URL 和许可信息。
- 并发：同一版本只允许一个下载/解压任务，避免多个项目同时解压到同一目录。
- 完整性：检查 `CMakeLists.txt`、`core/platform/android/libaxmol`、`1k/build.profiles` 和所需模板目录。
- 离线：已经缓存的引擎版本必须可离线使用；下载失败不能破坏现有缓存。
- 升级：切换 Axmol 版本只更新项目锁定配置，不自动覆盖用户的游戏代码和资源。

可以采用用户级共享引擎缓存，不需要把完整引擎源码重复放进每个游戏项目。项目配置必须记录所依赖的引擎版本，并且能从缓存中确定唯一的 AX_ROOT。

Axmol 是 MIT 许可项目，但引擎的第三方依赖和扩展可能有各自的许可证。ZeroStudio 应保留 Axmol 的 LICENSE、AUTHORS 和第三方许可证文件；不能把整个引擎及其所有扩展统一标注成 MIT。

## 7. 通过 ZeroStudio Gradle Build Service 构建 APK

### 7.1 现有服务能力

ZeroStudio 已有 Gradle 构建链路：

- `core/projects/.../BuildService.kt` 提供初始化项目、执行任务、取消构建和清理资源等接口。
- `core/app/.../GradleBuildService.kt` 实现 Gradle wrapper 检查、任务执行和 Tooling API 转发。
- `tooling/api/.../ExecutionRequest.kt` 支持任务列表、Gradle 参数、JVM 参数、环境变量和操作类型。
- `InitializeProjectParams` 通过项目目录初始化 Tooling API。

Axmol Android 工程本身就是 Gradle 工程；其 Android app 模块通过 AGP 的 `externalNativeBuild.cmake` 启动 NDK/CMake 编译。因此不需要另造一个 APK 打包器，也不应该让 ZeroStudio 直接调用 C++ 编译器绕过 AGP。

### 7.2 当前必须解决的目录差异

这是接入的首要代码适配点。

Axmol 官方模板把 Gradle wrapper 放在：

`<project>/proj.android/gradlew`

而当前 ZeroStudio `GradleBuildService` 检查的是：

`<project>/gradlew`

同时当前服务的 wrapper 安装、任务执行和 daemon 清理逻辑也以打开的项目根目录作为工作目录。**因此，原封不动的 Axmol 官方工程不能保证被当前 GradleBuildService 识别和构建。**

推荐给 ZeroStudio 增加统一的 Gradle project root 解析机制，而不是在每个 Axmol 项目中复制一份 wrapper 并维护两套 settings：

1. 打开项目根目录仍然是用户游戏项目根目录。
2. 增加 Gradle root locator：优先读取项目元数据中显式声明的 Gradle 根目录；没有声明时再使用项目根目录。
3. Axmol 模板将 Gradle 根目录声明为 `proj.android`。
4. wrapper 可用性检查、wrapper 安装、`executeTasks`、Gradle daemon stop、Tooling API initialize 和项目模型读取全部使用同一个解析后的 Gradle 根目录。
5. 任务执行目录必须是 `proj.android`，而不是游戏项目根目录。
6. 保留原有普通 Android 项目默认使用项目根目录 wrapper 的行为，不能影响现有模板。

建议项目元数据示意：

```properties
# .zerostudio/gradle-project.properties
gradleProjectDir=proj.android
gradleProjectKind=axmol-android
axmolVersion=<pinned-version>
axmolRoot=<resolved-engine-cache-path>
```

路径必须规范化并限制在当前项目目录或受信任的 ZeroStudio 工具链缓存目录内，不能允许任意外部路径注入。

### 7.3 Axmol Android Gradle 模块与任务

Axmol 官方 Android settings 主要注册：

- `:libaxmol`：来自 Axmol 引擎源码的 Android Library。
- `:Dummy`：游戏 Android Application 模块，实际目录是 `proj.android/app`。

官方 app build 脚本配置了 CMake externalNativeBuild，并且将游戏根目录的 `CMakeLists.txt` 作为 CMake 工程入口。它还将 `Content/` 复制到 Android assets，并让资源复制任务依赖 native build，避免 APK 打入旧资源或不完整资源。

构建任务应以实际 settings 中的模块名为准，官方模板当前的典型任务为：

```bash
./gradlew :Dummy:assembleDebug
./gradlew :Dummy:assembleRelease
./gradlew :Dummy:bundleRelease
```

上述命令应在 `proj.android/` 中执行。ZeroStudio 构建 UI 可将 Debug APK、Release APK 和 Release AAB 暴露为标准构建变体。Release 签名必须复用 ZeroStudio 的安全签名配置，不得把 keystore 密码写入模板、项目源码或普通日志。

### 7.4 Axmol 所需环境变量和 ABI

Axmol 的 Android Gradle 模板使用 `AX_ROOT` 定位引擎源码，使用 Android SDK 路径解析 SDK/NDK/CMake，并使用 `__1K_ARCHS` 生成 ABI filters。

因此 Gradle Build Service / Tooling API 初始化时必须确保这些值可用：

- `ANDROID_HOME` 或项目 `local.properties` 中的 `sdk.dir`。
- `AX_ROOT`：固定版本的 Axmol 引擎根目录。
- `__1K_ARCHS`：明确的 ABI 列表，例如 `arm64-v8a`。
- CMake、NDK 的实际安装目录和版本。
- 项目级 CMake options / Axmol build profile。

ABI 列表不能依赖开发机上未声明的 shell 环境。应由 ZeroStudio 的构建配置生成并传给 Gradle 进程。构建日志应输出最终解析到的 Axmol 版本、AX_ROOT、ABI、NDK 和 CMake 版本，便于复现问题。

## 8. NDK、CMake、Gradle 版本兼容性

Axmol 与 ZeroStudio 当前存在需要显式处理的工具链差异。

| 项目 | 当前源码/配置依据 | 接入要求 |
|---|---|---|
| Axmol 稳定分支 | `release/2.x` | 固定 tag/commit |
| Axmol Android NDK profile | `1k/build.profiles` 当前为 `r27d` | 与 ZeroStudio 的 NDK r29 配置做实际兼容构建；不可只假设新版本必然兼容 |
| Axmol CMake profile | 当前 profile 要求 CMake 4.2.0 / 4.2.1+ | ZeroStudio 的 CMake 参数枚举当前最高列出 4.1.2，需要增加并安装 4.2.1，或固定到兼容的 Axmol revision |
| Axmol Gradle wrapper | 官方 Android 模板为 Gradle 9.7.1 | 由 Gradle Service 按项目 wrapper 运行，不应强制使用 IDE 自身版本 |
| Axmol Android Gradle Plugin | 官方模板为 AGP 9.3.2 | 检查 Tooling API 与项目 wrapper 的兼容性 |
| Axmol Android min SDK | build profile 当前为 21 | 与 ZeroStudio SDK 配置及目标设备策略统一，不能静默覆盖 |

ZeroStudio 的统一 Android 构建配置当前使用 NDK `29.0.14206865`。Axmol 官方稳定分支 profile 当前指定 NDK `r27d`。两者需要通过 Axmol 的项目 profile 覆盖机制或工具链选择策略协调。

建议原则：

1. 不修改 Axmol 引擎仓库的全局 `1k/build.profiles` 来迁就某个用户项目。
2. 允许 Axmol 项目声明经过验证的 NDK/CMake 版本。
3. 如果必须使用 ZeroStudio 全局 NDK r29，应在固定 Axmol revision 上完成 C++ 编译、链接和设备运行测试后再设为默认。
4. CMake 4.2.x 未纳入 ZeroStudio 工具链管理前，不能宣称当前 Axmol 稳定分支可直接构建。
5. 版本不满足时，在构建开始前给出明确的缺失工具链提示，而不是让 CMake 在数分钟后才以难以理解的错误退出。

## 9. 构建产物与调试

建议统一识别以下产物：

- Debug APK：用于设备安装和调试。
- Release APK：用于发布或侧载。
- Release AAB：用于 Google Play 发布。
- Native symbols：保留未剥离符号或对应符号文件，以便 native crash 符号化。
- CMake / NDK 构建日志：关联 ABI、variant、CMake configure 和 native link 阶段。

构建失败时，ZeroStudio 应区分：

- Gradle settings / plugin resolution 错误。
- Axmol 引擎源码路径错误（AX_ROOT）。
- SDK / NDK / CMake 缺失或版本不匹配。
- CMake configure 失败。
- C++ 编译或链接失败。
- Android Manifest、资源合并、D8/R8 或 APK 打包失败。

不要把所有 native 构建失败都归类为普通 Kotlin 编译失败。

## 10. 测试验收标准

模板完成前，必须在 ZeroStudio 环境中执行以下验收：

### 模板生成

- 每种模板可以从模板列表创建项目。
- 项目名、包名、方向和版本参数替换正确。
- 生成后的目录结构完整，所有关键文件存在。
- 资源文件不会被文本替换逻辑破坏。
- 重启 ZeroStudio 后项目仍可重新打开。

### Gradle 与 Native 构建

- Gradle Service 能发现 `proj.android` wrapper。
- Tooling API 初始化使用 `proj.android` 作为 Gradle root。
- Debug APK 构建成功。
- Release APK 构建成功。
- AAB 构建成功。
- `arm64-v8a` 至少通过；其他 ABI 按模板声明逐一测试。
- CMake externalNativeBuild 确实编译游戏和 Axmol 引擎。
- Content 复制任务发生在 native build 之后，且 APK 内包含资源。
- 构建取消、服务销毁、Gradle daemon stop 不会留下僵尸进程。

### 设备运行

- 2D C++ 模板能够启动并显示实际场景、精灵或基础图形。
- 3D C++ 模板能够启动并显示 3D 场景、相机和可见几何体/模型。
- 触摸输入、屏幕旋转策略、暂停/恢复和音频生命周期正常。
- Lua 模板能够实际执行入口脚本并加载资源。
- Release 构建在目标 Android 设备上运行正常。

### 回归

- 原有 Empty Activity、Compose Activity、Basic C++、ImGui 和其他模板不受影响。
- 普通 Android 项目仍然从项目根目录解析 Gradle wrapper。
- Gradle Build Service 的取消、通知、日志、任务进度和构建产物收集行为保持一致。

## 11. 实施顺序

建议分阶段推进，避免同时引入模板、引擎下载和构建服务改造而难以定位故障。

1. **工具链验证**：固定 Axmol release/2.x commit，在 ZeroStudio 当前 NDK/CMake/Gradle 环境中手动构建官方 C++ Android 示例。
2. **Gradle root 支持**：为 GradleBuildService 增加项目级 Gradle 根目录解析，并保证所有 wrapper / Tooling API 入口一致使用该路径。
3. **引擎 Provisioner**：实现 Axmol 固定版本下载、校验、解压、缓存和离线复用。
4. **C++ 2D 模板**：完成项目创建、Gradle 构建和设备运行验收。
5. **C++ 3D 模板**：加入真实 3D 场景示例并完成设备渲染验收。
6. **Lua 2D 模板**：验证 Lua bindings、脚本入口和 Android assets。
7. **Hybrid 模板**：验证 C++/Lua 双向调用及脚本资源加载后再开放。
8. **发布和回归**：完善模板缩略图、描述、文档、错误提示和自动化构建测试。

## 12. 关键参考

### Axmol 官方资料

- [Axmol GitHub 仓库](https://github.com/axmolengine/axmol)
- [Axmol README / 版本策略 / 2D 与 3D 能力](https://github.com/axmolengine/axmol/blob/dev/README.md)
- [Axmol 稳定分支 Android 模板](https://github.com/axmolengine/axmol/tree/release/2.x/templates/common/proj.android)
- [Axmol C++ 项目模板](https://github.com/axmolengine/axmol/tree/release/2.x/templates/cpp)
- [Axmol Lua 项目模板](https://github.com/axmolengine/axmol/tree/release/2.x/templates/lua)
- [Axmol Android build profiles](https://github.com/axmolengine/axmol/blob/release/2.x/1k/build.profiles)
- [Axmol Android Gradle setup](https://github.com/axmolengine/axmol/blob/release/2.x/core/platform/android/dsl/axmol.gradle)
- [Axmol Development Setup](https://github.com/axmolengine/axmol/blob/release/2.x/docs/DevSetup.md)
- [Axmol 3D source](https://github.com/axmolengine/axmol/tree/release/2.x/core/3d)

### ZeroStudio 当前实现入口

- [TemplateProviderImpl](https://github.com/msmt2018/ZeroStudio/blob/main/utilities/templates-impl/src/main/java/com/zerostudio/idea/templates/impl/TemplateProviderImpl.kt)
- [Template API](https://github.com/msmt2018/ZeroStudio/tree/main/utilities/templates-api/src/main/java/com/zerostudio/idea/templates)
- [TemplateRecipeExecutor](https://github.com/msmt2018/ZeroStudio/blob/main/core/app/src/main/java/com/zerostudio/idea/utils/TemplateRecipeExecutor.kt)
- [GradleBuildService](https://github.com/msmt2018/ZeroStudio/blob/main/core/app/src/main/java/com/zerostudio/idea/services/builder/GradleBuildService.kt)
- [BuildService API](https://github.com/msmt2018/ZeroStudio/blob/main/core/projects/src/main/java/com/zerostudio/idea/projects/builder/BuildService.kt)
- [Tooling ExecutionRequest](https://github.com/msmt2018/ZeroStudio/blob/main/tooling/api/src/main/java/com/zerostudio/idea/tooling/api/messages/ExecutionRequest.kt)

---

## 当前结论与未完成事项

| 项目 | 状态 |
|---|---|
| Axmol 具备 2D / 3D 引擎能力 | 已从官方仓库源码和 README 确认 |
| Axmol 提供 C++ / Lua 工程模板 | 已确认 |
| Axmol Android 工程使用 Gradle + AGP + NDK + CMake | 已确认 |
| ZeroStudio 有模板 Recipe / Asset 机制 | 已从现有源码确认 |
| ZeroStudio 有 Gradle Build Service / Tooling API | 已从现有源码确认 |
| Axmol 原始 wrapper 布局可被当前服务直接识别 | **不兼容：wrapper 位于 proj.android/** |
| Axmol NDK r27d 与 ZeroStudio NDK r29 的组合 | **待实际构建验证** |
| Axmol CMake 4.2.x 与 ZeroStudio 当前 CMake 管理范围 | **需要扩展工具链或固定兼容引擎版本** |
| Axmol 模板已写入并完成 APK 验证 | **尚未实现** |

**最终判断：项目方向可行，且可以复用 ZeroStudio 现有 Gradle 服务。第一阶段的关键工作不是编写几个空模板，而是先打通 Axmol 官方 Android 工程的 Gradle 根目录、AX_ROOT、ABI、NDK 和 CMake 工具链。完成这部分后，再将经过验证的 C++ 2D、C++ 3D 和 Lua 模板接入现有模板注册机制。**
