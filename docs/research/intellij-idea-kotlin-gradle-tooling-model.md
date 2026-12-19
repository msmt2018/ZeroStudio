# IntelliJ IDEA：Kotlin Gradle Tooling Model、KMP、KAPT 与 KSP 导入链路

> **IDEA/Kotlin 源码基线：** [msmt2018/intellij-community@beee6679d2961d92e2946d8fe3be5d035104bb30](https://github.com/msmt2018/intellij-community/commit/beee6679d2961d92e2946d8fe3be5d035104bb30)。
>
> **Android/KAPT 协同源码基线：** [msmt2018/Android-Plugin-for-IntelliJ-IDEA@2ee33b6814d7aaf17861f1db27f480be92874f52](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/commit/2ee33b6814d7aaf17861f1db27f480be92874f52)。
>
> **KSP 源码基线：** [google/ksp@f06db5a64e610293591eb4a7793fce618a8e9229](https://github.com/google/ksp/commit/f06db5a64e610293591eb4a7793fce618a8e9229)。
>
> **范围：** Kotlin Gradle Tooling Model、KotlinCompilation、KotlinTarget、KotlinSourceSet、KMP dependency resolution、KAPT model、KSP generated source integration，以及 IDEA resolver 导入。

---

## 1. 核心结论

Kotlin Gradle 集成并不是把 Kotlin 插件版本和 compiler arguments 塞进 Gradle Module。IDEA 需要理解 Kotlin 的 Target、Compilation、Source Set、dependsOn graph、编译任务、输出目录、编译器参数、依赖元数据和生成源码。

源码中存在三层：

1. **Gradle daemon 侧 Tooling Model Builder**：读取 KGP 的真实模型和任务，通过反射兼容不同 Kotlin Gradle Plugin 版本，构造可序列化 DTO。
2. **IDE resolver 层**：把 Tooling Model 转换为 External System DataNode、Kotlin Source Set Data、模块关系、Source Root 和依赖关系。
3. **IDE Kotlin Project Model / Workspace 消费层**：将 Source Set、Compilation、平台信息和依赖交给 Kotlin IDE 功能、索引、代码分析、运行/测试入口。

KAPT 与 KSP 的生成源码链路不同：

- KAPT 提供专用 KaptGradleModel，包含 generated source/classes/kotlin directories。
- KSP 的 Tooling Model 本身非常小，生成目录主要通过 KGP Kotlin Source Set 的 generatedKotlin/kotlin source directories 接入，再由 Kotlin Tooling Model Builder 统一导出给 IDE。

## 2. 总体数据流

~~~mermaid
flowchart TD
  A["Kotlin Gradle Plugin / Gradle daemon"] --> B["KotlinGradleModelBuilder"]
  A --> C["KotlinMPPGradleModelBuilder"]
  A --> D["KaptModelBuilderService"]
  A --> E["KSP Gradle plugin"]
  E --> F["KGP SourceSet generatedKotlin / kotlin.srcDirs"]
  F --> B
  B --> G["KotlinGradleModel"]
  C --> H["KotlinMPPGradleModel"]
  D --> I["KaptGradleModel"]
  E --> J["Ksp Tooling Model: plugin marker"]
  G --> K["KotlinGradleProjectResolverExtension"]
  H --> L["KotlinMppGradleProjectResolver"]
  I --> M["Android / Kapt resolver integration"]
  J --> N["KSP plugin detection"]
  K --> O["KotlinGradleProjectData + KotlinGradleSourceSetData"]
  L --> P["MPP Source Set / Compilation module graph"]
  M --> Q["Generated KAPT sources / classes / library roots"]
  O --> R["IDE Kotlin project model"]
  P --> R
  Q --> R
  N --> R
~~~

## 3. 普通 Kotlin Gradle Model

源码：

- [KotlinGradleModelBuilder.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-tooling/impl/src/org/jetbrains/kotlin/idea/gradleTooling/KotlinGradleModelBuilder.kt)
- [KotlinGradleProjectResolverExtension.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-java/src/org/jetbrains/kotlin/idea/gradleJava/configuration/KotlinGradleProjectResolverExtension.kt)

KotlinGradleModel 的字段：

| 字段 | 用途 |
|---|---|
| hasKotlinPlugin | 是否应用 Kotlin 插件 |
| compilerArgumentsBySourceSet | 按 Source Set 分组的编译器参数 |
| additionalVisibleSourceSets | Kotlin 可见 Source Set |
| coroutines | 协程配置 |
| platformPluginId | Kotlin 平台插件标识 |
| implements | Kotlin 项目实现的其他 Gradle Project |
| kotlinTarget | 平台/Target 标识 |
| kotlinTaskProperties | 按 Source Set 关联的编译任务属性 |
| gradleUserHome | Gradle User Home |
| kotlinGradlePluginVersion | KGP 版本 |
| generatedSourcesRoots | 生成源码目录 |
| kotlinCompilerVersion | Kotlin Compiler 版本 |

Tooling Model Builder 会检查 Kotlin plugin、Kotlin compile tasks、Source Set、Kotlin compiler arguments、Kotlin plugin version、compiler version 和 generated source roots。

它并不把 Gradle Task 对象序列化到 IDE；而是把 Task 的有效属性提取成 DTO。

### 3.1 反射兼容

KGP 的 Gradle API 和内部类型随版本演进。IDEA 侧的 Tooling Extension 通过反射读取 Kotlin extension、target、compilation、source set、compile task 等信息。

因此 ZeroStudio 不应将某个 KGP 版本的内部类直接写入长期 DTO schema。建议：

- 以 Gradle/KGP Tooling Model API 作为输入；
- 用版本适配器读取 KGP；
- 将反射结果归一化为自有 DTO；
- DTO 不引用 Gradle Project、Task、Configuration 或 KGP 内部对象；
- 记录 KGP version、compiler version 和 model schema version。

## 4. 普通 Kotlin Source Set 如何进入 IDE

KotlinGradleProjectResolverExtension 的实际导入流程：

1. 先创建常规 Gradle Module DataNode。
2. 从 ProjectResolverContext 读取 KotlinGradleModel。
3. 创建 KotlinGradleProjectData，并附加到 Module DataNode。
4. 对每个 compilerArgumentsBySourceSet 条目创建 KotlinGradleSourceSetData。
5. 解析编译器参数并规范化路径。
6. 写入 additionalVisibleSourceSets 和对应 Kotlin plugin version。
7. 根据 resolveModulePerSourceSet 设置决定是否为 Source Set 建立独立 GradleSourceSetData Module。

KotlinGradleProjectData 负责项目级 Kotlin 状态；KotlinGradleSourceSetData 负责每个 Source Set 的编译参数和可见关系。

### 4.1 Module-per-Source-Set

IDEA 的普通 Kotlin Gradle resolver 支持两种表现方式：

- 一个 Gradle Module，内部附带多个 Kotlin Source Set Data；
- 一个 Gradle Module 下进一步创建每个 Source Set 的独立模块节点。

Android 项目会通过 resolver context 标记禁用普通 module-per-source-set 路径，因为 Android Artifact/Variant 自己有 main、unit test、android test 等模块语义。

### 4.2 Generated Source Roots

KotlinGradleModelBuilder 会调用 KGP source-set generated roots API 收集生成源码目录。

KotlinGradleProjectResolverExtension 再把原始 ContentRootData 中的普通 SOURCE / TEST 路径重新标记：

- SOURCE → SOURCE_GENERATED；
- TEST → TEST_GENERATED。

这说明 generated source 是模型中的显式属性，不应只靠路径包含 build/generated 这种字符串规则猜测。

## 5. Kotlin Multiplatform Model

源码：

- [KotlinMPPGradleModelBuilder.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-tooling/impl/src/org/jetbrains/kotlin/idea/gradleTooling/KotlinMPPGradleModelBuilder.kt)
- [KotlinMPPGradleModel.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-tooling/impl/src/org/jetbrains/kotlin/idea/gradleTooling/KotlinMPPGradleModel.kt)
- [IdeaMppProjectProvider.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-tooling/impl/src/org/jetbrains/kotlin/idea/gradleTooling/IdeaMppProjectProvider.kt)
- [KotlinSourceSetBuilder.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-tooling/impl/src/org/jetbrains/kotlin/idea/gradleTooling/builders/KotlinSourceSetBuilder.kt)
- [KotlinCompilationBuilder.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-tooling/impl/src/org/jetbrains/kotlin/idea/gradleTooling/builders/KotlinCompilationBuilder.kt)
- [KotlinMultiplatformDependenciesBuilder.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-tooling/impl/src/org/jetbrains/kotlin/idea/gradleTooling/builders/KotlinMultiplatformDependenciesBuilder.kt)

KMP model 至少区分：

- Target；
- Compilation；
- Source Set；
- Source Set dependsOn graph；
- Compilation association；
- Dependency；
- Metadata dependency transformation；
- Platform-specific extensions；
- Compilation output；
- Compiler arguments；
- Gradle task names。

### 5.1 KotlinTarget

Target 表示编译平台/目标，例如 JVM、Android、JS、Native、Wasm。

模型会保留 target name、platform、compilations、test/native run task 信息和平台扩展。

### 5.2 KotlinCompilation

KotlinCompilationBuilder 的实际行为：

- 从 KGP reflection 取得 compilation name；
- 读取 compilation source sets；
- 将 source set 名称映射到 KotlinSourceSet DTO；
- 找到 compile Kotlin task；
- 构建 compilation output；
- 读取 compiler arguments；
- 获取 task properties；
- 处理 associateCompilations；
- 计算 allSourceSets 与 declaredSourceSets；
- 构造 compile/runtime dependencies；
- 标记 test compilation；
- 保存 Native / Wasm 扩展和 archive file。

关键区别：

- declaredSourceSets：Compilation 直接声明的 Source Set；
- allSourceSets：直接 Source Set 加上它们通过 dependsOn 关系传递可见的 Source Set。

二者不能混为一个 List。Common Source Set 可能被多个 target/compilation 共享。

### 5.3 KotlinSourceSet

KotlinSourceSetBuilder 读取：

- Kotlin source directories；
- resource directories；
- generated Kotlin directories；
- language settings；
- dependsOn 直接关系；
- dependsOn 传递关系；
- regular dependencies；
- intransitive dependencies；
- 可见 Source Set；
- Source Set 平台信息；
- 是否 test component；
- 是否由 Android built-in Kotlin plugin 管理。

Orphan Source Set 与实际被 Compilation 使用的 Source Set 不同；IDE 不应把所有配置中存在的 Source Set 都误认为有可运行编译任务。

### 5.4 MPP Dependency Resolution

KotlinMultiplatformDependenciesBuilder 会：

1. 通过 Compilation 的 compile/runtime configuration accessor 找到 Gradle Configuration。
2. 确认 Configuration 可解析。
3. 调用 DependencyResolver.resolveDependencies。
4. 通过 DependencyAdjuster 调整 project/external/file dependencies。
5. 应用 Kotlin Metadata Dependency Transformations。
6. 保留依赖 scope 和 classpath 顺序。
7. 处理重复 FileCollectionDependency。
8. 将最终依赖写入 dependency mapper，并由 ID 引用。

KotlinCompilationBuilder 分别收集 COMPILE 与 RUNTIME 依赖。Native Compilation 还会从 declared source sets 补充特定依赖，因为 Native 的编译 classpath 不一定包含 IDE 需要的全部项目依赖。

### 5.5 Intransitive Metadata Configuration

KotlinMppGradleProjectResolver 会向 Gradle 加入：

~~~text
-Pkotlin.mpp.enableIntransitiveMetadataConfiguration=true
~~~

其含义是告诉 KGP 当前 IDE 能理解独立的 intransitive metadata configuration，避免某些依赖错误传播到 dependsOn Source Set。

这对 commonized libraries、Native、metadata-only dependencies 等场景尤其重要。

## 6. KMP Model 如何进入 IDE

源码：

- [KotlinMppGradleProjectResolver.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-java/src/org/jetbrains/kotlin/idea/gradleJava/configuration/KotlinMppGradleProjectResolver.kt)

KotlinMppGradleProjectResolver：

- 通过 IdeaMppProjectProvider 请求 KotlinMPPGradleModel；
- createModule 时调用 populateMppModuleDataNode；
- populateModuleContentRoots 时调用 populateContentRoots；
- populateModuleCompileOutputSettings 时调用 populateModuleCompileOutputSettings；
- populateModuleDependencies 时调用 populateModuleDependencies；
- 建立 external system run tasks；
- resolveFinished 时调用 MPP resolver extension 的 afterResolveFinished；
- 完成后清除 DataNode 上的临时 resolver context。

这里有一组独立的 MPP extension hooks，允许 Kotlin 插件不同模块补充 Source Set / Compilation 导入。

普通 Kotlin/JVM resolver 和 MPP resolver 不应被合并为一个只识别 moduleName 的导入函数。

## 7. KAPT

源码：

- [KaptModelBuilderService.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-tooling/impl/src/org/jetbrains/kotlin/idea/gradleTooling/model/kapt/KaptModelBuilderService.kt)
- [AndroidGradleProjectResolver.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/sync/idea/AndroidGradleProjectResolver.kt)

KaptGradleModel 包含：

- isEnabled；
- buildDirectory；
- sourceSets。

每个 KaptSourceSetModel 包含：

- sourceSetName；
- isTest；
- generatedSourcesDir；
- generatedClassesDir；
- generatedKotlinSourcesDir。

KaptModelBuilderService 只在应用 kotlin-kapt 插件时收集 KAPT 模型。它遍历 Kotlin targets/compilations 和 Kotlin compile tasks，读取 KAPT plugin 暴露的 generated directories，并支持 AndroidAwareGradleModelProvider 传入 Variant 过滤参数，避免收集不活跃 Variant。

AndroidGradleProjectResolver 会：

- 将 KaptModelBuilderService 加入 Tooling Extension；
- 请求 KaptGradleModel；
- 对当前 Android Variant 查找匹配 KaptSourceSetModel；
- 将 generatedClassesDir 作为 kaptGeneratedClasses Library Dependency 加入对应 GradleSourceSetData。

Android resolver 的源码注释指出，KAPT 项目模型本应由 KaptProjectResolverExtension 或 AGP 模型负责；但当不采用 module-per-source-set 时，旧 resolver 不能完整处理，因此 Android resolver 需要补丁。

因此 KAPT 与 KSP 不应共用一个粗糙的 GeneratedSourceProvider：

- KAPT 需要处理 annotation processor、generated Java/Kotlin source、generated classes；
- KSP 需要处理 per-compilation processor classpath、KSP task、generated source/resource/class outputs 和 KGP/AGP source set 注册。

## 8. KSP

源码：

- [KspSubplugin.kt](https://github.com/google/ksp/blob/f06db5a64e610293591eb4a7793fce618a8e9229/gradle-plugin/src/main/kotlin/com/google/devtools/ksp/gradle/KspSubplugin.kt)
- [KspModelBuilder.kt](https://github.com/google/ksp/blob/f06db5a64e610293591eb4a7793fce618a8e9229/gradle-plugin/src/main/kotlin/com/google/devtools/ksp/gradle/model/builder/KspModelBuilder.kt)
- [Ksp.kt](https://github.com/google/ksp/blob/f06db5a64e610293591eb4a7793fce618a8e9229/gradle-plugin/src/main/kotlin/com/google/devtools/ksp/gradle/model/Ksp.kt)
- [KspImpl.kt](https://github.com/google/ksp/blob/f06db5a64e610293591eb4a7793fce618a8e9229/gradle-plugin/src/main/kotlin/com/google/devtools/ksp/gradle/model/impl/KspImpl.kt)

### 8.1 KSP Tooling Model 并不承载全部生成目录

KspModelBuilder 实现 Gradle ToolingModelBuilder，canBuild 检查 Ksp model class name，buildAll 只返回 KspImpl(project.name)。

因此 KSP Tooling Model 是轻量的插件存在/项目识别模型，不是完整 generated source/dependency model。

### 8.2 KSP 输出目录

KSP 默认输出结构按 target 和 source set 分区：

~~~text
build/generated/ksp/<target>/<sourceSet>/
  classes/
  java/
  kotlin/
  resources/
~~~

KSP 还为 processor classpath、KSP API、cache 和 task 建立独立 configuration/task。

### 8.3 KSP 如何被 IDEA 识别为 Generated Source

KspGradleSubplugin.applyToCompilation：

1. 根据 KotlinCompilation 找到 compile Kotlin task。
2. 为 compilation 建立 KSP task。
3. 计算 target 和 default Source Set。
4. 获取 KSP class/java/kotlin/resource output directories。
5. 将 KSP task 注册为这些输出的 builtBy。
6. 普通 KGP compilation 将 generated Java/Kotlin outputs 注册到 Kotlin Source Set 的 generatedKotlin 或 kotlin.srcDirs。
7. AGP built-in Kotlin 与 Android KMP 使用 AndroidPluginIntegration 专用同步路径。
8. KotlinGradleModelBuilder 调用 KGP API 收集 generated source roots。
9. KotlinGradleProjectResolverExtension 将这些路径标记为 SOURCE_GENERATED / TEST_GENERATED。

这才是 KSP 生成源码进入 IDE 的关键路径。不能误认为 KSP Tooling Model 自己传输了所有输出目录。

### 8.4 Android / Android KMP 特殊分支

KSP 对 Android built-in Kotlin 和 Android KMP 存在特殊处理：

- 某些 compilation 不使用普通 Kotlin sourceSet registration；
- 通过 AndroidPluginIntegration.syncSourceSets 注册 Android component 的源码输出；
- Android KMP 在 afterEvaluate 后调用 registerGeneratedSourcesKmp；
- common compilation 不直接把生成目录加入 common source set，避免破坏 downstream source-set 依赖方案。

ZeroStudio 的 KSP 集成必须保留这些分支，否则普通 Kotlin/JVM 可以工作但 Android/KMP 生成源码可能无法正确索引。

## 9. ZeroStudio Kotlin 工程模型建议

建议实体层级：

~~~mermaid
erDiagram
  GRADLE_PROJECT ||--o{ KOTLIN_TARGET : declares
  KOTLIN_TARGET ||--o{ KOTLIN_COMPILATION : contains
  KOTLIN_COMPILATION }o--o{ KOTLIN_SOURCE_SET : uses
  KOTLIN_SOURCE_SET }o--o{ KOTLIN_SOURCE_SET : dependsOn
  KOTLIN_COMPILATION ||--o{ KOTLIN_TASK : compilesWith
  KOTLIN_COMPILATION ||--o{ KOTLIN_DEPENDENCY_EDGE : resolves
  KOTLIN_SOURCE_SET ||--o{ KOTLIN_SOURCE_ROOT : contains
  KOTLIN_SOURCE_SET ||--o{ GENERATED_SOURCE_ROOT : generates
  KOTLIN_DEPENDENCY_EDGE }o--|| LIBRARY_OR_PROJECT : targets
  KOTLIN_COMPILATION ||--o{ PROCESSOR_CONFIGURATION : uses
  PROCESSOR_CONFIGURATION ||--o{ GENERATED_SOURCE_ROOT : produces
~~~

建议实体：

- KotlinGradleProjectEntity
- KotlinTargetEntity
- KotlinCompilationEntity
- KotlinSourceSetEntity
- KotlinSourceSetDependsOnEntity
- KotlinCompilationAssociationEntity
- KotlinCompilerOptionsEntity
- KotlinTaskEntity
- KotlinDependencyConfigurationEntity
- KotlinDependencyEdgeEntity
- KotlinMetadataTransformationEntity
- KotlinGeneratedSourceEntity
- KaptConfigurationEntity
- KaptGeneratedOutputEntity
- KspConfigurationEntity
- KspTaskEntity
- KspGeneratedOutputEntity

### 9.1 不要把 Compilation 当 Module

Compilation 是一次编译单元/任务图；Source Set 是源码与依赖声明单元；Target 是平台目标；IDE Module 是项目组织和索引容器。

一个 Kotlin Source Set 可能被多个 Compilation 使用；一个 Compilation 可能使用多个 Source Set；一个 Source Set 也可能跨 Target 共享。

ZeroStudio 的索引层必须支持多对多关系，不能把 Source Set 名称直接当 Module 唯一 ID。

### 9.2 Dependency Model 要分层

建议分别保存：

- declared configuration dependencies；
- resolved compile dependencies；
- resolved runtime dependencies；
- source set metadata dependencies；
- intransitive metadata dependencies；
- project-to-project variant mapping；
- processor classpath；
- generated output dependencies；
- unresolved dependencies。

每条依赖关系应保留 sourceSet/compilation/target/variant/scope/origin/ordering 和 metadata transform。

## 10. 尚未完成的审计

- [ ] KGP 不同大版本的 reflection adapter 差异矩阵。
- [ ] Kotlin MPP Source Set DataNode helper 的完整实现和所有 extension hook。
- [ ] Kotlin Gradle Tooling Model 到新 Workspace Model Contributor 的迁移状态。
- [ ] Kotlin Native / Wasm / JS / Android KMP 每种 target 的 dependency artifact mapping。
- [ ] KAPT 与 KSP 的 generated source indexing、package prefix 和 source root removal。
- [ ] KSP incremental cache、task invalidation 与 IDE generated root refresh。
- [ ] KGP 2.x 与 AGP built-in Kotlin model 的完整协作。
- [ ] Kotlin compiler arguments 与 IDE compiler settings / code analysis 的同步优先级。

## 11. 源码索引

- [IntelliJ Community audit commit](https://github.com/msmt2018/intellij-community/commit/beee6679d2961d92e2946d8fe3be5d035104bb30)
- [KotlinGradleModelBuilder](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-tooling/impl/src/org/jetbrains/kotlin/idea/gradleTooling/KotlinGradleModelBuilder.kt)
- [KotlinMPPGradleModelBuilder](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-tooling/impl/src/org/jetbrains/kotlin/idea/gradleTooling/KotlinMPPGradleModelBuilder.kt)
- [KotlinGradleProjectResolverExtension](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-java/src/org/jetbrains/kotlin/idea/gradleJava/configuration/KotlinGradleProjectResolverExtension.kt)
- [KotlinMppGradleProjectResolver](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-java/src/org/jetbrains/kotlin/idea/gradleJava/configuration/KotlinMppGradleProjectResolver.kt)
- [KaptModelBuilderService](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/kotlin/gradle/gradle-tooling/impl/src/org/jetbrains/kotlin/idea/gradleTooling/model/kapt/KaptModelBuilderService.kt)
- [KSP Gradle subplugin](https://github.com/google/ksp/blob/f06db5a64e610293591eb4a7793fce618a8e9229/gradle-plugin/src/main/kotlin/com/google/devtools/ksp/gradle/KspSubplugin.kt)
