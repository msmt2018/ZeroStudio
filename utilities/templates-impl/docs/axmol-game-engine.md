# Axmol 游戏引擎模板与 ZeroStudio Gradle 构建集成

> 状态：可行性与集成设计文档（Research / Integration Specification）
>
> 本文只记录已经核对的引擎能力、ZeroStudio 当前模板/构建接口，以及后续模板实现约束。**本文档提交不代表 Axmol 模板已经注册到模板列表，也不代表 APK 构建已经通过真机验证。**

## 1. 结论

Axmol 可以接入 ZeroStudio，生成完整的 Android 游戏工程，并通过 ZeroStudio 的 Gradle 构建服务生成 APK。它不是普通的 Android Kotlin/Java 模板，也不能只套用现有的 Basic C++ JNI 模板。

正确的构建链路应当是：

1. 模板生成完整的 Axmol 游戏工程结构。
2. 工程固定一个 Axmol 源码版本，并提供 Android 平台的引擎 Gradle Library 模块。
3. Gradle 的 `:app` 模块通过 AGP `externalNativeBuild.cmake` 调用 NDK/CMake。
4. CMake 编译游戏 C++ 代码、Axmol 引擎及其原生依赖，生成 Android ABI 对应的共享库。
5. Axmol 的资源/Shader 编译步骤生成游戏运行时资产。
6. AGP 将 Java/Kotlin Activity、Axmol Android Library、原生 .so 和游戏资产打包为 APK。
7. ZeroStudio Gradle Tooling API 服务执行 `:app:assembleDebug` 或 `:app:assembleRelease`。

Axmol 自己的 `axmol -p android` 命令仍可作为开发者桌面环境下的辅助工具，但不应成为 ZeroStudio APK 构建的必需入口。ZeroStudio 的目标是让打开的游戏工程由 Gradle/AGP/NDK 完成构建。

## 2. Axmol 仓库核对

目标仓库：[msmt2018/axmol](https://github.com/msmt2018/axmol)

该仓库是 [axmolengine/axmol](https://github.com/axmolengine/axmol) 的 fork。仓库默认分支为 `dev`。本次核对的 `dev` 分支 HEAD：

- Commit：`65f2ff35e5725694a9b5b575970fbe05cd29eee4`
- README：[README.md](https://github.com/msmt2018/axmol/blob/dev/README.md)
- Android 工程模板：[templates/common/proj.android](https://github.com/msmt2018/axmol/tree/dev/templates/common/proj.android)
- C++ 游戏模板：[templates/cpp](https://github.com/msmt2018/axmol/tree/dev/templates/cpp)
- Lua 游戏模板：[templates/lua](https://github.com/msmt2018/axmol/tree/dev/templates/lua)
- 3D C++ 示例：[templates/3d/cpp/Source](https://github.com/msmt2018/axmol/tree/dev/templates/3d/cpp/Source)
- Android 构建配置：[axmol/platform/android](https://github.com/msmt2018/axmol/tree/dev/axmol/platform/android)
- 开发/构建说明：[docs/DevSetup.md](https://github.com/msmt2018/axmol/blob/dev/docs/DevSetup.md)

### 2.1 引擎能力

仓库 README 声明 Axmol 面向 2D/3D 游戏，支持 C++ 和 Lua，并覆盖 Android、iOS、Windows、Linux、macOS、tvOS、WebAssembly 和 Xbox/UWP 等目标平台。

当前检查到的模板包括：

| 上游模板 | 语言 | 用途 | ZeroStudio 模板建议 |
|---|---|---|---|
| `templates/cpp` | C++ | 基础 2D 游戏工程 | Axmol 2D C++ |
| `templates/lua` | Lua + C++ 宿主 | Lua 脚本游戏工程 | Axmol 2D Lua |
| `templates/3d/cpp` | C++ | 3D 场景示例 | Axmol 3D C++（预览） |

3D 示例使用 `MeshRenderer`、`MeshMaterial`、Camera、AmbientLight、DirectionLight 等 3D API，并通过独立 UI Camera 绘制 2D UI。这说明它可以作为 3D 游戏模板的起点，也可展示 2D UI 与 3D 场景混合渲染。

不要据此宣称 Lua 模板已经完整覆盖 3D API：本次核对到的专门 3D 示例是 C++ 模板。

### 2.2 v2 LTS 与 v3 dev 必须区分

Axmol README 和 DevSetup 对版本线作了明确区分：

| 分支 | 定位 | C++ 标准 | Android NDK 文档要求 | 建议 |
|---|---|---:|---|---|
| `release/2.x` | 稳定 v2 LTS | C++20 | NDK r23d | 作为生产模板默认版本 |
| `dev` | v3 开发/预发布分支 | C++23 | NDK r27d | 作为 v3/3D 预览模板，明确标记实验性 |

README 当前将 v3 beta1 描述为准备阶段，并明确提示 dev 分支 API 和实验功能可能变化。DevSetup 也建议生产项目使用 `release/2.x`，不要将 dev 当作稳定生产版本。

v3 README 中提到的 Box2D v3、Jolt、Vulkan/D3D 等集成能力是 v3 开发线信息，不能无条件写到 v2 LTS 模板说明中。

模板实现必须把引擎版本作为明确配置，而不是跟随 `dev` 浮动更新。建议记录远端仓库 URL、分支/Tag、解析后的 commit SHA 和源码校验值。模板发布后应固定 commit，更新引擎时单独审查和测试。

## 3. Axmol Android 工程结构

Axmol 当前 Android 模板不是单模块 JNI 工程。检查到的上游结构至少包含：

- `:app`：Android Application，提供 Activity、Manifest、资源入口和 APK 打包配置。
- `:libaxmol`：Android Library，位于引擎源码 `axmol/platform/android/libaxmol`。
- 游戏根目录的 `CMakeLists.txt`、`Source/`、`Content/` 和 CMake modules。
- 引擎 Android DSL：`axmol/platform/android/dsl/axmol.gradle`。
- Android 原生入口：`app/jni/main.cpp`，负责创建 `AppDelegate`。
- Java Activity：继承 Axmol 的 `AxmolActivity`，并调用 `SharedLoader.load()`。
- 资源任务：通过 Axmol Gradle DSL 将游戏内容和 Shader 编译输出复制到 Android assets。

上游 `templates/common/proj.android/app/build.gradle` 使用：

- `com.android.application`
- `externalNativeBuild.cmake`
- 根游戏目录的 CMakeLists
- `implementation project(':libaxmol')`
- `assets.srcDir "build/assets"`
- Axmol 的 `AxmolUtils.resolveBuildProfiles(project)` 和 `AxmolUtils.setupCopyAssets(project)`

上游 `settings.gradle` 会定位 Axmol 根目录，并将 `:libaxmol` 指向引擎源码中的 Android Library。引擎的 Gradle DSL 会读取引擎配置文件 `1k/.env`，解析 Android SDK、NDK、CMake、Ninja 及构建 profile。资源复制任务还会检查 Shader 编译输出目录；缺失时会主动让构建失败。

因此，以下做法是不完整的：

- 仅生成一个 `app/src/main/cpp/CMakeLists.txt`。
- 仅调用 `System.loadLibrary("native-lib")`。
- 仅复制 `templates/3d/cpp/Source/MainScene.cpp`，却不提供匹配的头文件、引擎依赖和 CMake 工程。
- 只把 Axmol C++ 源码放进项目，却不生成 `:libaxmol`、Activity、Manifest、assets 和 Shader 处理流程。
- 把桌面端 `axmol` CLI 命令当作 Android Gradle 项目本身。

## 4. ZeroStudio 当前可复用的能力

本次核对的 ZeroStudio `main` 源码包含以下模板接口：

| 组件 | 当前职责 | 对 Axmol 的价值 |
|---|---|---|
| `ProjectTemplateBuilder` | 创建完整 Gradle 项目、settings/build 文件、Gradle Wrapper、Version Catalog | 生成游戏工程的根构建结构 |
| `defaultAppModuleWithNdk()` | 生成带 NDK 配置的默认 Android App 模块 | 可作为 App 模块的部分基础 |
| `NdkModuleTemplateBuilder` | 生成 C++ 文件、CMakeLists 或 JNI/NDK 文件 | 可复用基础 CMake/NDK 写入能力 |
| `AndroidModuleTemplateBuilder` | 生成 Manifest、Android 资源和模块 Gradle 配置 | 生成游戏 Activity、Manifest、资源 |
| `TemplateProviderImpl` | 注册模板和分类 | 将 Axmol 模板放入 Native 分类 |
| `TemplateCategory.Native` | 当前原生构建模板分类 | Axmol 模板的合理归属 |

当前 Native 分类已经注册 ImGui Native Build 模板。Axmol 可以沿用模板发现/注册机制，但不能沿用 ImGui 的 `Android.mk/Application.mk` 方案：Axmol 上游 Android 工程使用 CMake 和独立的 `:libaxmol` Gradle Library。

### 4.1 ZeroStudio Gradle 服务执行能力

ZeroStudio 有两条任务执行路径，不能混为一谈：

1. Android 端 `BuildService.executeTasks(...)`：直接通过 `ProcessBuilder` 启动项目的 `gradlew`。
2. Tooling API RPC 的 `execute(ExecutionRequest)`：由独立 Tooling JVM 通过 `GradleConnector`、`ProjectConnection.newBuild()` 和 `BuildLauncher` 执行 Gradle 任务。

`ExecutionRequest` 已包含：

- `tasks`
- `arguments`
- `jvmArguments`
- `environmentVariables`
- `operationTypes`

Tooling API 服务端会将 `environmentVariables` 传给 `BuildLauncher.setEnvironmentVariables()`。这对 Axmol 的 `AX_ROOT`、Android SDK/NDK 路径和构建环境变量非常重要。

Gradle Tooling API 默认会读取目标项目的 Gradle Wrapper；ZeroStudio 的 Gradle 服务也允许配置 Gradle distribution。**ZeroStudio 自身的 Gradle Wrapper 版本，不等于用户打开的 Axmol 游戏工程所使用的 Wrapper 版本。**

本次检查到的版本差异：

- ZeroStudio 仓库根 Wrapper：Gradle 9.6.0。
- ZeroStudio 打包的 Gradle Tooling API：9.5.1。
- Axmol 当前 dev Android 模板：Gradle Wrapper 9.9.3，根构建脚本声明 AGP 9.5.3。

这是一项必须做真实兼容性验证的版本组合。不能仅凭 ZeroStudio 自身构建成功，就认定 Axmol 工程的 Wrapper/AGP/Tooling API 组合也能工作。模板实现时应锁定一组经过验证的版本，并提供 Gradle sync 与 APK 构建测试。

### 4.2 当前能力边界

ZeroStudio 的模板 API 已有通用 CMake/NDK 工程生成能力，但 Axmol 需要额外的工程适配：

- 自定义 Gradle 根工程和 `:app`、`:libaxmol` 两个模块的映射。
- 引擎源码根目录定位。
- Axmol 的 Gradle DSL 与 ZeroStudio SDK/NDK/CMake 环境对接。
- Axmol CMake 配置和原生目标链接。
- Shader/资源构建任务及其任务依赖。
- 多 ABI 配置与 APK 打包。
- 游戏工程的 Gradle 同步和构建模型识别。

ZeroStudio 当前源码树中可以看到 NativeModule 数据模型类型和转换数据类，但本次审查没有确认一条完整的 native build model → Workspace/C++ 项目模型 → 原生调试链路。因此，本文的可行性结论针对 **Gradle 工程同步与 APK 构建**；C++ 智能补全、CMake target 浏览、Native Debugger、LLDB attach 等 IDE 能力必须单独实现和验收，不能随 APK 构建支持自动宣称已完成。

## 5. 建议提供的模板

建议在 `TemplateCategory.Native` 下增加以下模板。第一阶段至少实现前三项：

### 5.1 Axmol 2D C++ Game

- 默认使用 Axmol `release/2.x` 稳定线。
- 使用 C++20。
- 基础场景、Sprite/Label、触摸/鼠标事件和游戏循环。
- 提供 `Source/AppDelegate.*`、`Source/MainScene.*`、`Content/`。
- Android 目标使用 Axmol Activity、`:libaxmol`、CMake 和 assets 流程。
- 作为默认 2D 游戏模板。

### 5.2 Axmol 2D Lua Game

- 默认使用 Axmol `release/2.x` 稳定线。
- C++ 作为 Android 宿主和引擎入口，Lua 作为主要游戏逻辑。
- 提供 `Content/src/main.lua`、`Content/src/config.lua`、基础场景脚本和资源目录。
- Android 仍由 Gradle/AGP/NDK/CMake 构建宿主及引擎；Lua 脚本和资源进入 assets。
- 模板描述必须明确：这是 Lua 游戏工程，不是无需原生编译的纯 Lua APK。

### 5.3 Axmol 3D C++ Game（Preview）

- 基于 Axmol v3 `dev` 线。
- 使用 C++23，并按 v3 文档选择 NDK/CMake 工具链。
- 提供 Mesh、Material、Camera、Light、3D Scene 的可运行示例。
- 默认同时包含 2D UI Camera，展示 HUD 与 3D 场景组合。
- 模板卡片和项目 README 必须标记 Preview/Experimental，不应作为稳定生产模板默认项。

### 5.4 Axmol 2D + 3D Hybrid C++（后续）

- 基于 v3。
- 一个场景中组合 2D UI、精灵/文本和 3D Mesh/Camera/Light。
- 可作为 3D 模板的增强版，也可在 3D 模板稳定后合并为可选示例。
- 不应与 2D C++、3D C++ 模板重复复制大量引擎源码。

模板的语言选项建议只影响游戏代码和脚本入口。Android 宿主层仍需保留 Axmol 要求的 Java/Kotlin Activity 和 C++ JNI 入口。

## 6. 推荐的生成工程布局

为了让 ZeroStudio 将游戏源码作为同一个 Workspace 管理，建议把 Gradle 根工程放在生成项目根目录，而不是把整个 Gradle 工程隐藏在 `proj.android/` 子目录中。

建议目标结构：

```text
AxmolGame/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradle/
│   └── wrapper/
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/ 或 kotlin/
│       │   └── <package>/GameActivity.*
│       ├── res/
│       └── assets/             # 或由 Axmol 资源任务生成到 build/assets
├── axmol/                     # 固定版本的 Axmol 引擎源码
│   └── axmol/platform/android/libaxmol/
├── Source/
│   ├── AppDelegate.cpp
│   ├── AppDelegate.h
│   ├── MainScene.cpp
│   └── MainScene.h
├── Content/
│   ├── res/
│   └── src/                   # Lua 模板使用
├── cmake/
│   └── modules/
└── CMakeLists.txt
```

建议 Gradle 项目映射：

- `:app` → `<project>/app`
- `:libaxmol` → `<project>/axmol/axmol/platform/android/libaxmol`

`:app` 的 CMake 外部构建入口指向游戏根目录的 `CMakeLists.txt`。游戏根目录 CMake 配置再加载 Axmol 提供的 engine setup、source setup、target setup、platform setup 和 final setup 模块。

这是 ZeroStudio 推荐的工程布局，不是说 Axmol 上游模板已经采用了这一布局。上游当前把 Gradle 工程放在 `proj.android/`，并通过相对路径访问游戏根目录。模板实现时需要有意识地重排或适配路径，不能直接复制后假定路径仍然正确。

## 7. 引擎源码获取与版本固定

Axmol 是大型 C++ 引擎源码工程，不应把完整引擎仓库无条件复制进 `templates-impl/src/main/assets`：

- 会显著扩大 ZeroStudio APK 和模板资源体积。
- 多个模板重复携带同一份引擎源码。
- 引擎更新会导致模板资源和项目生成逻辑难以维护。
- 大型源码解压、复制会显著增加项目生成时间和存储占用。

推荐采用独立的引擎源码获取步骤：

1. 模板定义引擎仓库 URL、版本线、commit SHA 和归档校验值。
2. 项目首次初始化时下载固定 commit 的源码归档，或让用户选择已有的本地 Axmol 源码目录。
3. 下载到临时目录，验证归档和 SHA-256 后再原子移动到 `axmol/`。
4. 校验必要目录和文件：`axmol/platform/android/libaxmol/build.gradle`、`axmol/platform/android/dsl/axmol.gradle`、`1k/.env`、根 CMake modules。
5. 写入本项目的 `axmol-version.properties`，记录仓库、commit、版本线和校验值。
6. Gradle 构建期间不跟随远端分支自动更新源码。

不要把未经验证的浮动分支压缩包作为可复现构建依赖。离线模式下，如果本地没有所需版本的引擎源码，应明确提示缺失，不应在后台无限重试下载。

## 8. Axmol 构建脚本与 ZeroStudio 环境的适配要求

Axmol 上游 Android Gradle DSL 读取 `1k/.env`，并解析 SDK、NDK、CMake、Ninja 和 build profiles。它还会调用资源复制逻辑，并检查 Shader 编译输出。

ZeroStudio 模板不能简单地要求用户在 Android 设备上执行完整的桌面 `setup.ps1`。推荐拆分为：

### 8.1 工具链解析

- Android SDK：优先使用 ZeroStudio 当前工程构建环境提供的 SDK 路径。
- NDK：从已安装 NDK 版本中选择与 Axmol 版本线兼容的版本。
- CMake：使用 Android SDK 安装的 CMake，并与 Axmol build profile 要求匹配。
- Ninja：使用 SDK/CMake 工具链附带或明确安装的 Ninja。
- ABI：默认优先 `arm64-v8a`；模拟器可选择 `x86_64`。其它 ABI 应按引擎版本和依赖实际支持情况开放。

不要把 ImGui 模板的 NDK r29 默认值直接复制给 Axmol。Axmol v2/v3 文档要求的 NDK 基线不同，最终版本应以模板实际编译验证为准。

### 8.2 Gradle 环境变量

通过 Tooling API 的 `ExecutionRequest.environmentVariables` 传递构建所需变量，例如：

- `AX_ROOT`：Axmol 引擎源码根目录。
- `ANDROID_SDK_ROOT` / `ANDROID_HOME`：当前 Android SDK 路径（按工具链实际要求设置）。
- 需要时的代理配置和其它 CMake/Ninja 环境变量。

环境变量名称必须与所调用的 Axmol CMake/Gradle 脚本读取方式一致。不能只在模板创建阶段设置 JVM System Property，然后假定后续 Gradle daemon 和 CMake 子进程一定继承了该值。

### 8.3 不要直接依赖上游桌面初始化脚本

上游 `axmol.gradle` 对 `1k/.env` 和安装配置有明确依赖。ZeroStudio 集成时有两种实现路线：

**路线 A：适配上游 DSL（优先评估）**

- 保留 Axmol 的 build profile、CMake 和 assets 任务。
- 在工程初始化阶段生成符合当前 Axmol 版本格式的 `1k/.env`。
- 将 SDK/NDK/CMake/Ninja 路径映射到 ZeroStudio 已安装的工具链。
- 对 Axmol DSL 进行最小补丁，使其优先读取 Gradle/ZeroStudio 提供的路径，而不是强制依赖桌面 setup 状态。

**路线 B：维护 ZeroStudio Android Gradle Adapter**

- 不调用桌面 `setup.ps1`。
- 直接配置 `:app` 和 `:libaxmol` 的 AGP/NDK/CMake。
- 将 Axmol CMake 模块、Shader 编译和 assets 复制任务封装成明确的 Gradle Task。
- 对每个固定 Axmol commit 做适配测试。

路线 B 的维护责任更大，但可以避免把桌面安装流程硬搬到 Android IDE。无论采用哪条路线，都必须保留 Axmol 原有的 Shader 编译和资源依赖关系，不能只编译 .so 就认为游戏工程完整。

## 9. APK 构建入口

推荐由 ZeroStudio 的 Gradle Tooling API 路径执行任务：

### Debug APK

```text
:app:assembleDebug
```

### Release APK

```text
:app:assembleRelease
```

### 构建前检查

```text
:app:tasks
:app:externalNativeBuildDebug
:app:assembleDebug
```

具体 Native task 名称可能随 AGP、variant 和 Axmol CMake 配置变化，模板实现时应以实际生成的 Gradle task graph 为准。不要在 UI 中硬编码某个 CMake task 名称作为唯一构建入口。

Release 签名应使用 ZeroStudio 现有签名配置/Gradle properties 机制，不得把密钥、密码写入模板源码或提交到 Git。APK 的 ABI filters 应与 CMake 实际生成的 ABI 一致。

## 10. 模板注册和资源约定

实现时应遵循 `utilities/templates-impl` 当前结构：

1. 每种模板放在独立 package 目录中，例如 `impl/axmol/twoD/cpp`、`impl/axmol/twoD/lua`、`impl/axmol/threeD/cpp`。
2. 使用 `baseProjectImpl` / `ProjectTemplateBuilder` 创建模板对象。
3. 对需要的 Android App 模块使用 NDK/CMake 配置，但 Axmol 的 `:libaxmol` 和自定义根工程文件必须通过项目 recipe 显式生成。
4. 模板资源放在 `src/main/assets/templates/axmol/`，仅存放 ZeroStudio 自己维护的适配脚本、默认配置和小型示例资源；不要把完整 Axmol 源码归档重复打包。
5. 在 `TemplateProviderImpl.initializeTemplates()` 中注册到 `TemplateCategory.Native`。
6. 添加模板名称、说明、缩略图和必要的多语言资源。
7. 项目生成完成后，必须生成 Gradle Wrapper、settings、root build、app build、Manifest、Activity、CMakeLists、引擎版本锁定文件和资源目录。

注意：`defaultAppModuleWithNdk()` 当前用于生成默认 Android App 模块，不能自动代替 Axmol 的完整多模块工程 recipe。不要把 `:libaxmol` 错误地生成为普通的 JNI app 模块。

## 11. 分阶段实现计划

### Phase 1 — 工程生成和 2D C++

- 实现 Axmol 源码版本获取/本地源码复用。
- 生成根 Gradle 工程、`:app` 和 `:libaxmol`。
- 生成 Axmol CMake 工程和 Android Activity。
- 接通 Axmol assets/Shader 任务。
- 在 ZeroStudio 中执行 Gradle Sync 和 Debug APK 构建。
- 安装到 arm64 Android 设备，验证首屏场景、触摸输入、资源加载和生命周期。

### Phase 2 — 2D Lua

- 基于 Phase 1 的 Android 宿主和引擎构建结构。
- 增加 Lua 运行入口、脚本目录和资源打包。
- 验证 Lua 脚本加载、场景切换和资源热更新策略（如有实现）。

### Phase 3 — 3D C++ Preview

- 使用固定的 v3 commit。
- 校验 C++23、NDK、CMake、Vulkan/GL 后端的 Android 配置。
- 增加 3D Mesh、Material、Camera、Light 示例。
- 验证真实 Android 设备渲染和资源加载。
- 明确标记预览版本，不覆盖稳定 v2 模板。

### Phase 4 — IDE 原生开发能力

单独推进 C++ 工程模型、CMake target、include paths、compile commands、代码补全、错误诊断、断点和 LLDB 调试。该阶段不能仅以 APK 构建通过作为完成标准。

## 12. 验收标准

一个 Axmol 模板只有同时满足以下条件，才能标记为“可用”：

- [ ] 在 ZeroStudio 模板选择器中可见，名称/描述/图标正确。
- [ ] 新建工程后目录结构完整，工程根目录可由 ZeroStudio 正确打开。
- [ ] 引擎源码版本固定且可校验；不依赖浮动分支。
- [ ] Gradle Wrapper、AGP、Tooling API、NDK、CMake 版本组合经过验证。
- [ ] ZeroStudio Gradle Sync 成功，`:app` 和 `:libaxmol` 均被识别。
- [ ] CMake 成功配置并编译引擎和游戏代码。
- [ ] Shader/资源生成任务成功，APK 内包含必要 assets。
- [ ] `:app:assembleDebug` 成功并生成 APK。
- [ ] APK 可安装启动，不出现 native library load failure。
- [ ] 验证至少一个真实 Android arm64 设备。
- [ ] 验证暂停/恢复、屏幕旋转策略、Activity 重建和应用退出。
- [ ] Release 构建、R8/ProGuard、ABI filters 和签名配置经过验证。
- [ ] v2 稳定模板和 v3 预览模板分别在各自锁定的引擎版本上测试。

未通过真机运行和完整资产打包测试之前，不应将模板描述为“完整支持 2D/3D 游戏开发”。

## 13. 已知风险

| 风险 | 影响 | 必须采取的措施 |
|---|---|---|
| Axmol 源码体积大 | 模板 APK 和生成耗时增加 | 源码独立下载/复用，不打进模板 assets |
| 上游 DSL 依赖 `1k/.env` | Android 设备环境不具备桌面 setup 状态 | 生成环境配置或维护 Android Gradle Adapter |
| AGP/Gradle/TAPI 版本差异 | Sync 或构建失败 | 锁定版本组合并做 Tooling API 集成测试 |
| v3 dev API 变化 | 3D 示例或构建脚本失效 | 固定 commit，单独发布 Preview 模板 |
| Shader 资源构建遗漏 | APK 能安装但游戏运行时缺资源 | 把 axslc 与 assets 任务纳入 Gradle task graph |
| ABI 与引擎依赖不一致 | 某些设备安装/启动失败 | 按 ABI 分别编译和验证 |
| Native Workspace 模型不完整 | C++ 编辑、索引和调试体验不完整 | 独立实现 NativeModule/CMake 模型链路 |
| Release 原生符号与混淆 | 崩溃难定位或库被错误处理 | 配置 native symbols、ProGuard 和签名流程 |

## 14. 参考源码

### Axmol

- [msmt2018/axmol README](https://github.com/msmt2018/axmol/blob/dev/README.md)
- [Axmol DevSetup](https://github.com/msmt2018/axmol/blob/dev/docs/DevSetup.md)
- [C++ template](https://github.com/msmt2018/axmol/tree/dev/templates/cpp)
- [Lua template](https://github.com/msmt2018/axmol/tree/dev/templates/lua)
- [3D C++ sample](https://github.com/msmt2018/axmol/tree/dev/templates/3d/cpp/Source)
- [Android project template](https://github.com/msmt2018/axmol/tree/dev/templates/common/proj.android)
- [Axmol Android Library](https://github.com/msmt2018/axmol/tree/dev/axmol/platform/android/libaxmol)
- [Axmol Android Gradle DSL](https://github.com/msmt2018/axmol/blob/dev/axmol/platform/android/dsl/axmol.gradle)
- [Axmol CMake options](https://github.com/msmt2018/axmol/blob/dev/CMakeOptions.md)

### ZeroStudio

- `utilities/templates-api/.../ProjectTemplateBuilder.kt`
- `utilities/templates-api/.../NdkModuleTemplateBuilder.kt`
- `utilities/templates-api/.../AndroidModuleTemplateBuilder.kt`
- `utilities/templates-api/.../modules/android/buildGradle.kt`
- `utilities/templates-impl/.../nativeTemplate/imguiActivityProject/ImguiActivityProject.kt`
- `utilities/templates-impl/.../TemplateProviderImpl.kt`
- `tooling/api/.../messages/ExecutionRequest.kt`
- `tooling/impl/.../ToolingApiServerImpl.kt`
- `tooling/ARCHITECTURE.md`
