# IntelliJ / Android Studio：AGP Project Model 与 Android 工程导入链路

> **审计对象：** Android Gradle Plugin / Android Studio Gradle integration。
>
> **源码基线：** [msmt2018/Android-Plugin-for-IntelliJ-IDEA@2ee33b6814d7aaf17861f1db27f480be92874f52](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/commit/2ee33b6814d7aaf17861f1db27f480be92874f52)。
>
> **IDEA 核心对照基线：** [msmt2018/intellij-community@beee6679d2961d92e2946d8fe3be5d035104bb30](https://github.com/msmt2018/intellij-community/commit/beee6679d2961d92e2946d8fe3be5d035104bb30)。
>
> **研究范围：** AGP V1/V2 model acquisition、variant discovery、DTO serialization、Android model data services、Workspace Entity、artifact/dependency/source-provider schema。
>
> **边界：** 本文以实际抓取的 Android plugin 源码为依据，不把 AGP 内部所有版本的模型兼容行为推断成统一稳定协议。

---

## 1. 核心结论

Android Studio 的 Android 工程模型不是 Gradle 通用 ExternalProject 模型的简单扩展。它存在独立的 Android Tooling Model 抓取、版本协商、Variant 发现、Artifact/Dependency 转换和 IDE 模型落地过程。

本轮核实到的完整主链：

~~~mermaid
flowchart TD
  A["Gradle Build / AGP plugins"] --> B["AndroidExtraModelProvider"]
  B --> C["AndroidExtraModelProviderWorker"]
  C --> D{"AGP model capability"}
  D -->|"V2 supported"| E["AGP V2 models"]
  D -->|"V2 unavailable"| F["Legacy V1 models"]
  E --> G["ModelCacheV2Impl"]
  F --> H["V1 model adapter"]
  G --> I["VariantDiscovery"]
  H --> I
  I --> J["AndroidGradleProjectResolver"]
  J --> K["GradleAndroidModelData DTO"]
  K --> L["DataNode<GradleAndroidModelData>"]
  L --> M["AndroidModuleDataService"]
  M --> N["GradleAndroidModelEntity"]
  N --> O["Android Project System / AndroidFacet / Variant consumers"]
~~~

关键结论：

1. Android model provider 在 Gradle Build 侧读取 AGP 模型，IDE 侧不能直接持有 Gradle/AGP daemon 对象。
2. Android 模型先转换为可序列化的 IDE DTO，再经 External System DataNode 进入 IDE。
3. DataService 负责将 DTO 变成模块级 Android 模型，并把核心模型写入 Workspace Model 的 GradleAndroidModelEntity。
4. Variant、Artifact、Source Provider、Build Type、Product Flavor 和 Dependency 是不同层级的模型，不应合并成一个扁平 Module DTO。
5. Android dependency 有 declared 与 resolved 两种语义；依赖声明坐标不等于 variant 的 compile/runtime classpath。
6. Manifest 模型不仅是文件路径，还包括 source provider、namespace、manifest placeholders、variant 合并规则和资源相关信息。

## 2. Tooling Model 获取与 DTO 边界

### 2.1 AndroidExtraModelProvider

源码：

- [AndroidExtraModelProvider.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-sync/src/com/android/tools/idea/gradle/project/sync/AndroidExtraModelProvider.kt)
- [AndroidExtraModelProviderWorker.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-sync/src/com/android/tools/idea/gradle/project/sync/AndroidExtraModelProviderWorker.kt)

AndroidExtraModelProvider 是 Gradle Project Import Model Provider。它通过 Gradle Model Controller / BuildAction 在 Gradle 侧读取模型，再把模型消费结果交给 IDE resolver。

模型 provider 是跨进程边界：IDE 侧的 provider 定义如何请求模型，Gradle daemon 侧 worker 执行模型抓取。不能把 Gradle Project、AGP Variant、AGP Artifact 等 Gradle 进程对象直接存进 IDE 项目状态。

### 2.2 V2 / V1 能力协商

AndroidExtraModelProviderWorker 的模型选择不是只按 AGP 版本做简单 if/else：

1. 当 V2 model feature flag 开启时，先读取 Versions model。
2. 读取模型版本与 feature 集合，判断是否存在 V2 models。
3. 支持 V2 时使用 BasicV2AndroidModuleGradleProject。
4. V2 不可用时再尝试 LegacyV1AgpVersionModel。
5. 没有 Android plugin model 的项目按普通 Gradle module 处理。
6. 同步时检查多个 Android module 是否使用不兼容的 AGP 版本。

这说明版本适配更适合通过“模型能力协商 + 兼容 adapter”实现，而不是在 IDE 业务代码中散落大量 AGP 版本判断。

### 2.3 VariantDiscovery

源码：

- [VariantDiscovery.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-sync/src/com/android/tools/idea/gradle/project/sync/VariantDiscovery.kt)

VariantDiscovery 负责发现和选择可导入的 Variant，并协调 app/library module 的 variant 对应关系。

必须区分：

- 项目可以声明的全部 Variant；
- IDE 当前同步时实际抓取的 Variant；
- 用户当前选择的 Variant；
- 对应的 AndroidTest / UnitTest / TestFixtures / TestSuite Artifact。

Android 项目模型常采用当前选中 Variant 的完整模型作为主要 IDE 工作集；Project Structure 等功能需要时再请求全部 Variant。这样可以控制同步成本和内存占用。

对依赖 module 不能仅按字符串拼接 Variant 名称。应考虑 Build Type、Flavor Dimension、matchingFallbacks、missingDimensionStrategy、依赖模块可用 Variant 和 AGP 的匹配结果。

### 2.4 ModelCacheV2Impl

源码：

- [ModelCacheV2Impl.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-sync/src/com/android/tools/idea/gradle/project/sync/ModelCacheV2Impl.kt)

ModelCacheV2Impl 将 AGP V2 模型转换为 IDE 可消费的模型实现，主要涉及：

- Android project metadata；
- Variant / Artifact；
- Build Type / Product Flavor；
- Source Provider；
- Resolved Dependency / Library；
- Manifest、resource、assets、generated source 路径；
- Build / Project / Module 之间的路径与身份映射。

转换层要处理 AGP 版本差异、文件路径规范化、模型缺失和跨进程序列化约束。不要将 AGP 内部接口作为 ZeroStudio 持久化 DTO。

## 3. GradleAndroidModelData：Android 模型的 DTO 根对象

源码：

- [GradleAndroidModelData.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/model/GradleAndroidModelData.kt)

当前 DTO 的关键字段：

| 字段 | 含义 |
|---|---|
| androidSyncVersion | Android Studio / IDEA 构建版本及模型缓存兼容版本 |
| moduleName | IDE Module 名称 |
| rootDirPath | Android module 根目录 |
| androidProject | 项目级 Android metadata |
| declaredDependencies | Gradle 配置声明的依赖坐标 |
| variants | 当前同步抓取的 Variant 模型集合 |
| selectedVariantName | 当前选中的 Variant |

DTO 构造时验证 androidSyncVersion。如果缓存由不同 IDE build 或不同模型 schema 写入，反序列化会失败并要求重新同步。

这是非常重要的工程原则：**模型 schema version 必须与缓存版本绑定**。不能假定 IDE 更新后旧模型缓存仍然兼容。

## 4. Android Project Model 的实体分层

### 4.1 IdeAndroidProject

源码：

- [IdeAndroidProject.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeAndroidProject.kt)

项目级字段包括：

- AGP version、project path、project type；
- default Source Provider；
- MultiVariantData；
- Basic Variant / Core Variant；
- flavor dimensions；
- compile target、boot classpath；
- signing configs、AAPT、Lint、Java compile options；
- build folder、build tools version、resource prefix；
- dynamic features、base feature；
- namespace、test namespace；
- AGP flags、test suites、lint jars、desugaring config。

Android Project 是工程级事实，不应把其中的 compile target、namespace、flavor dimension 等字段复制到每一个 Source Root 或普通 Module 上。

### 4.2 IdeVariantCore

源码：

- [IdeVariant.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeVariant.kt)

Variant Header 描述：

- name；
- buildType；
- productFlavors；
- displayName。

Variant Core 描述：

- mainArtifact；
- deviceTestArtifacts；
- hostTestArtifacts；
- testFixturesArtifact；
- testSuiteArtifacts；
- minSdk / targetSdk / maxSdk；
- versionCode / versionName；
- resourceConfigurations；
- resValues；
- manifestPlaceholders；
- testInstrumentationRunner 与 arguments；
- proguard / consumer proguard files；
- tested target variants；
- desugared methods；
- experimental properties。

Variant 不是一个单纯的 build type/flavor 字符串，而是把配置组合和构建产物关联起来的模型节点。

### 4.3 Build Type 与 Product Flavor

源码：

- [IdeMultiVariantData.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeMultiVariantData.kt)
- [IdeBuildType.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeBuildType.kt)
- [IdeProductFlavor.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeProductFlavor.kt)
- [IdeBaseConfig.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeBaseConfig.kt)

MultiVariantData 有：

- defaultConfig；
- buildTypes；
- productFlavors。

BaseConfig 共享 applicationIdSuffix、versionNameSuffix、resValues、proguard files、manifest placeholders 等配置。

BuildType 特有字段包括：

- isDebuggable；
- isJniDebuggable；
- isPseudoLocalesEnabled；
- isMinifyEnabled；
- isZipAlignEnabled；
- matchingFallbacks。

ProductFlavor 特有字段包括：

- dimension；
- applicationId；
- versionCode / versionName；
- minSdk / targetSdk / maxSdk；
- matchingFallbacks；
- missingDimensionStrategy；
- testApplicationId；
- instrumentation runner 与 arguments；
- resourceConfigurations。

**ZeroStudio 必须保留配置来源和合并结果两种语义。** BuildType 或 Flavor 自己声明的字段，不一定就是最终 Variant 生效的值。最终值应由 AGP 模型提供，不应在 IDE 中重新实现 AGP 的 DSL merge 规则。

## 5. Manifest、Resource、Source Provider

源码：

- [IdeSourceProvider.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeSourceProvider.kt)

Source Provider 模型包含：

- manifestFile；
- Java / Kotlin directories；
- resourcesDirectories；
- resDirectories；
- assetsDirectories；
- AIDL / RenderScript；
- JNI libs；
- shaders；
- ML models；
- custom source directories；
- baseline profile directories；
- keep rules / AAR keep rules；
- api / implementation / compileOnly / runtimeOnly / annotationProcessor / kapt configuration names。

### 5.1 Manifest

IDE DTO 记录 manifest 文件位置与各 Source Provider 的归属。Variant Core 还提供 manifestPlaceholders；Android Project 提供 namespace 和 testNamespace。

这不意味着 IDE DTO 自己解析并执行完整的 Manifest Merger。最终 manifest merge 语义仍由 AGP 构建模型和任务负责。IDE 的模型主要用于导航、编辑器支持、项目结构、资源引用、配置预览和同步。

### 5.2 Resource

资源模型至少应拆成：

- source provider 的 res / assets / resources 目录；
- variant 的 generatedResourceFolders / generatedAssetFolders；
- resValues；
- resourceConfigurations；
- AAPT options；
- namespace 与资源前缀；
- Resource / Manifest 相关的构建产物和生成目录。

不要把 Android res 目录等同于普通 Java resources 目录。二者在 Android 构建系统中的处理链不同。

### 5.3 Generated Sources

Artifact 模型包含 generatedSourceFolders、generatedClassPaths、ideSetupTaskNames。IDE setup tasks 用于在项目索引/编辑前准备需要的生成文件。

Generated Source Root 应独立标记来源、所属 Variant、所属 Artifact 和生成任务，不能与用户手写 Source Root 混为一谈。

## 6. Artifact 模型

源码：

- [IdeBaseArtifact.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeBaseArtifact.kt)
- [IdeAndroidArtifact.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeAndroidArtifact.kt)

Base Artifact 字段：

- artifact name；
- compileTaskName / assembleTaskName；
- classesFolder；
- variantSourceProvider / multiFlavorSourceProvider；
- ideSetupTaskNames；
- generatedSourceFolders；
- isTestArtifact；
- unresolvedDependencies；
- generatedClassPaths；
- bytecodeTransforms；
- compileClasspath / runtimeClasspath。

Android Artifact 额外包含：

- applicationId；
- signingConfigName / isSigned；
- generatedResourceFolders；
- additionalRuntimeApks；
- testOptions；
- abiFilters；
- buildInformation；
- codeShrinker；
- compile/runtime dependency models；
- desugaredMethodsFiles；
- generatedAssetFolders；
- R8 mapping files。

Variant 可以同时拥有 main、device test、host test、test fixtures、test suite artifacts。它们的任务、classpath、source roots 和测试属性都可能不同。

ZeroStudio 不应只在 Variant 上挂一个 outputDirectory。建议 Artifact 作为独立实体，关联 Variant、ArtifactKind、CompileTask、AssembleTask、Classpath、GeneratedRoot 和 TestComponent。

## 7. Dependency Model：声明依赖与解析依赖必须分开

源码：

- [IdeDependencies.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeDependencies.kt)
- [IdeDependenciesCore.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeDependenciesCore.kt)
- [IdeDependency.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/IdeDependency.kt)
- [IdeDeclaredDependenciesImpl.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-models/src/com/android/tools/idea/gradle/model/impl/IdeDeclaredDependenciesImpl.kt)

### 7.1 Declared Dependencies

IdeDeclaredDependenciesImpl 将 Gradle configuration name 映射到依赖坐标集合，例如：

- api；
- implementation；
- compileOnly；
- runtimeOnly；
- annotationProcessor；
- kapt。

这是声明视图，适合展示构建脚本中声明了什么依赖。

### 7.2 Resolved Dependencies

IdeDependenciesCore 的 dependencies 同时包含 direct 和 transitive dependencies，并要求保持 Gradle 提供的顺序。

IdeDependencyCore 使用：

- target：LibraryReference；
- dependencies：指向其他依赖节点的整数引用集合（旧 AGP V1 模型可能没有该字段）。

LibraryReference 包含 libraryIndex 和 ResolverType。ResolverType 在当前模型中区分 GLOBAL 与 KMP_ANDROID。

IdeLibraryModelResolver.resolve() 把引用解析成实际 IdeLibrary 对象。IdeDependencies 包装 classpath，并为调用方提供解析入口。

### 7.3 Compile / Runtime Classpath

Android Artifact 独立提供 compileClasspath 和 runtimeClasspath。二者不能合并成一个依赖列表：

- compile classpath 决定编译期可见类型和 API；
- runtime classpath 决定运行时依赖；
- test artifacts 可能有独立 compile/runtime classpath；
- Android library module 依赖需要 variant matching 和 artifact mapping；
- KMP Android dependencies 使用独立 resolver namespace。

ZeroStudio 的依赖实体至少应保存 scope、variant、artifact、configuration、direct/transitive、resolved/unresolved、origin、order、artifact file、module identity 和 metadata transformation。

## 8. Android Resolver 如何把模型附加到 DataNode

源码：

- [AndroidGradleProjectResolver.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/sync/idea/AndroidGradleProjectResolver.kt)
- [AndroidProjectKeys.java](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/sync/idea/data/service/AndroidProjectKeys.java)

AndroidProjectKeys 定义 DataService 的处理顺序：

1. GradleModuleModelDataService；
2. NdkModuleModelDataService；
3. AndroidModuleDataService；
4. ProjectCleanupDataService。

顺序具有语义：

- GradleModuleModelDataService 先创建 Gradle Facet，让每个 Module 具备 Gradle path，供后续跨模块依赖映射使用。
- NdkModuleModelDataService 先于 AndroidModuleDataService，避免 Android model 覆盖更精确的 NDK/JNI source 信息。
- AndroidModuleDataService 最后配置 Android Facet、SDK、语言级别和 Android 模型。

AndroidGradleProjectResolver 从 Gradle Extra Project Model 取得 Android、Kotlin MPP、KAPT、Gradle Plugin、Declared Dependency 等模型，并把 Android 模型挂到 Module DataNode。

### 8.1 AndroidModuleDataService

源码：

- [AndroidModuleDataService.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/projectsystem/gradle/sync/AndroidModuleDataService.kt)
- [GradleModuleModelDataService.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/sync/idea/data/service/GradleModuleModelDataService.kt)

AndroidModuleDataService：

- 根据 DataNode 找到 ModuleData；
- 处理模块名冲突后的名称回写；
- 构造 GradleAndroidModelImpl；
- 通过 IdeModifiableModelsProviderImpl.actualStorageBuilder 获取当前 Workspace storage builder；
- 调用 setGradleAndroidModelFromDataNode；
- 创建或配置 AndroidFacet；
- 对模型、SDK、语言级别和依赖执行校验；
- 同步移除 Android Facet 和 Android Module Group 状态。

## 9. Android 模型如何进入 Workspace Model

源码：

- [GradleAndroidModelEntity.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/entities/GradleAndroidModelEntity.kt)
- [GradleAndroidModel.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/model/GradleAndroidModel.kt)
- [GradleAndroidDependencyModel.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/model/GradleAndroidDependencyModel.kt)

GradleAndroidModelEntity 的 schema：

- 实现 WorkspaceEntityWithSymbolicId；
- @Parent module: ModuleEntity；
- gradleAndroidModel: GradleAndroidModelImpl；
- resolvedVariant: IdeVariantImpl?；
- symbolicId 由 ModuleId(moduleName) 构成。

setGradleAndroidModelFromDataNode 的行为：

1. 通过 ModuleId(module.name) 在 MutableEntityStorage 中 resolve ModuleEntity。
2. 从 coreModel.variants 中定位 selectedVariantName。
3. 创建带依赖解析器的 IdeVariantImpl。
4. 如果已有 GradleAndroidModelEntity，则修改实体。
5. 如果不存在，则创建新的 GradleAndroidModelEntity。
6. 新实体使用 moduleEntity.entitySource，保持与父 Module 的来源归属一致。

这说明 Android 模型不是单纯放在 Facet user data 中；它被持久化到 Workspace Entity，并且 selected/resolved variant 是独立字段。

GradleAndroidDependencyModel 再把 coreModel 与已解析 Variant 包装起来，提供：

- selectedVariantWithDependencies；
- variantsWithDependencies；
- mainArtifactWithDependencies；
- selectedAndroidTestCompileDependencies；
- AndroidTest / screenshot test artifact 查询。

## 10. 对 ZeroStudio 的模型建议

建议采用以下实体关系，而不是一个 AndroidProjectDto 大对象直接传给 UI：

~~~mermaid
erDiagram
  WORKSPACE ||--o{ GRADLE_BUILD : owns
  GRADLE_BUILD ||--o{ GRADLE_PROJECT : contains
  GRADLE_PROJECT ||--o| ANDROID_PROJECT_MODEL : has
  ANDROID_PROJECT_MODEL ||--o{ BUILD_TYPE : declares
  ANDROID_PROJECT_MODEL ||--o{ PRODUCT_FLAVOR : declares
  ANDROID_PROJECT_MODEL ||--o{ ANDROID_VARIANT : exposes
  ANDROID_VARIANT ||--o{ ANDROID_ARTIFACT : produces
  ANDROID_ARTIFACT ||--o{ SOURCE_PROVIDER : uses
  ANDROID_ARTIFACT ||--o{ DEPENDENCY_EDGE : resolves
  SOURCE_PROVIDER ||--o{ SOURCE_ROOT : contains
  ANDROID_ARTIFACT ||--o{ GENERATED_ROOT : generates
  DEPENDENCY_EDGE }o--|| LIBRARY : targets
~~~

建议实体：

- AndroidProjectModelEntity
- AndroidVariantEntity
- AndroidBuildTypeEntity
- AndroidProductFlavorEntity
- AndroidArtifactEntity
- AndroidSourceProviderEntity
- AndroidSourceRootEntity
- AndroidManifestEntity
- AndroidResourceRootEntity
- AndroidGeneratedRootEntity
- AndroidDependencyConfigurationEntity
- AndroidDependencyEdgeEntity
- AndroidLibraryEntity
- AndroidTestComponentEntity

每个模型实体要有明确的 Producer、Build Identity、Project Identity、Variant Identity 和 Entity Source。

### 10.1 不要把以下概念混淆

| 概念 | 正确定位 |
|---|---|
| AGP AndroidProject | 项目级 Android metadata |
| Variant | Build Type + Product Flavor 等配置组合 |
| Artifact | 某个 Variant 下的 main/test/fixture 等构建产物 |
| Source Provider | 一组 manifest/source/resource/assets 输入目录 |
| Manifest | 文件路径、namespace、placeholders 与 AGP merge 结果之间的关系 |
| Declared Dependency | 构建脚本声明的坐标和 configuration |
| Resolved Dependency | Variant / Artifact 的 compile/runtime 依赖图 |
| AndroidFacet | IDE 兼容和 Android 功能入口，不是完整模型唯一存储 |
| Workspace Entity | IDE 当前项目状态中的结构化、可增量更新模型 |

## 11. 迁移实施顺序

1. 建立 Build / Project / Module Identity。
2. 导入基础 AndroidProjectModel 和 AGP Version。
3. 导入 BuildType、ProductFlavor、FlavorDimension。
4. 导入 Variant 与当前选中 Variant。
5. 导入 Artifact、Task、Output 和 Test Component。
6. 导入 SourceProvider、Manifest、Resource、Assets、Generated Roots。
7. 导入 Declared Dependency Configuration。
8. 导入 Resolved Compile / Runtime Dependency Graph。
9. 导入 AndroidTest / UnitTest / TestFixtures / TestSuite 模型。
10. 增加 variant switch 和增量重同步。
11. 通过 Workspace Model 事务提交，失败时保留上次成功模型。

## 12. 未完成审计

- [ ] Android Project System 的全部 DataService / Project Setup 消费者。
- [ ] AGP V1 与 V2 每个模型字段的差异矩阵。
- [ ] Variant matching / fallback / missing dimension 的完整算法。
- [ ] Manifest merger 与 resource merger 的 IDE 侧消费链。
- [ ] Android Gradle Plugin Workspace Entity 的所有引用者和生命周期。
- [ ] Android dependency table 对 AAR、project dependency、KMP Android、native artifact 的所有 resolver 分支。
- [ ] Gradle sync cache 的磁盘布局、淘汰策略和 schema migration。
- [ ] AGP 8.x / 9.x 内置 Kotlin 支持对 Android/Kotlin Source Provider 的影响。

## 13. 源码索引

- [Android plugin repository commit](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/commit/2ee33b6814d7aaf17861f1db27f480be92874f52)
- [AndroidGradleProjectResolver](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/sync/idea/AndroidGradleProjectResolver.kt)
- [AndroidExtraModelProviderWorker](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-sync/src/com/android/tools/idea/gradle/project/sync/AndroidExtraModelProviderWorker.kt)
- [ModelCacheV2Impl](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-sync/src/com/android/tools/idea/gradle/project/sync/ModelCacheV2Impl.kt)
- [VariantDiscovery](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle-sync/src/com/android/tools/idea/gradle/project/sync/VariantDiscovery.kt)
- [GradleAndroidModelEntity](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/entities/GradleAndroidModelEntity.kt)
- [AndroidModuleDataService](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/projectsystem/gradle/sync/AndroidModuleDataService.kt)
