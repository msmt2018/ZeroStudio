# IntelliJ IDEA Gradle Integration：DataNode → Workspace Model 迁移机制（第三轮源码审计）

> **研究对象：** `msmt2018/intellij-community` 的 Gradle 插件实现。
>
> **源码审计基线：** `beee6679d2961d92e2946d8fe3be5d035104bb30`（2026-12-18，仓库镜像 `msmt2018/intellij-community` 的 master HEAD）。
>
> **研究范围：** External System DataService、GradleSyncContributor、GradleSyncExtension、GradleSyncPhase、EntitySource、JPS Bridge 及迁移期 ProjectDataImportExtension。
>
> **定位：** 本文是 IDEA Gradle 集成架构与第二轮源码深度审计的第三轮补充。结论仅覆盖列出的真实源码，不表示已逐文件审计整个 IntelliJ Platform Workspace Model 或整个 Gradle 插件。

---

## 1. 本轮结论

IDEA Gradle 项目的 DataNode → Workspace Model 演进，并不是一次性替换，而是**按模型职责、同步阶段和 Entity Source 进行渐进迁移**。

源码可以确认以下机制同时存在：

1. **旧 External System DataNode / DataService 路径仍然注册并执行。**
   - `GradleSourceSetDataService` 创建 Source Set Module。
   - `CompositeBuildDataService` 回写 Composite Build 项目设置。
   - `GradleExtensionsDataService` 保存 Gradle Extensions 模型。
2. **新 Workspace Model 路径由 Contributor 分阶段构建实体。**
   - `GradleSyncContributor` 负责从 Gradle 模型构造实体存储。
   - `GradleSyncProjectConfigurator` 调度 Contributor，并提交 `WorkspaceModel.update`。
3. **SyncExtension 负责把同步实体与当前项目实体协调起来。**
   - `GradleBaseSyncExtension` 按 EntitySource 选择性替换实体。
   - `GradleJpsSyncExtension` 处理旧 JPS 导入实体、重复模块、重复 URL、卸载模块等兼容问题。
   - `GradleDependencySyncExtension` 在当前依赖表示受限时手工合并依赖。
   - `GradleDependencySubstitutionSyncExtension` 执行依赖替换更新。
4. **迁移期 Bridge 明确承担新旧路径的衔接。**
   - `SyncContributorCleanup` 在旧 DataService 执行前清理一部分 Contributor 预建实体。
   - `ModuleToGradleProjectConnector` 在 DataService 导入后关联 Gradle Project Entity 与 Module Entity。
   - `SyntheticEntitySourceMarker` 在特定 Registry 开关下标记 DataService 新增实体。

因此，不能把当前 IDEA 的模型导入概括成“DataNode 已被 Workspace Model 完全替代”。更准确的说法是：**Workspace Model 已承担越来越多的 Gradle 项目结构，但旧 DataService 与桥接扩展仍然是迁移流程的一部分。**

## 2. 总体数据流

```mermaid
flowchart TB
  subgraph FETCH["Gradle 模型获取"]
    GM["Gradle Tooling API / BuildAction"]
    CTX["ProjectResolverContext"]
    GM --> CTX
  end

  subgraph NEW["新式 Workspace Model 路径"]
    PHASE["GradleSyncPhase"]
    CONTRIB["GradleSyncContributor"]
    SYNCSTORE["Sync ImmutableEntityStorage"]
    EXT["GradleSyncExtension"]
    PROJECTSTORE["Project MutableEntityStorage"]
    UPDATE["WorkspaceModel.update"]
    PHASE --> CONTRIB --> SYNCSTORE
    SYNCSTORE --> EXT
    PROJECTSTORE --> EXT
    EXT --> UPDATE
  end

  subgraph LEGACY["旧 External System 路径"]
    DATANODE["DataNode<ProjectData>"]
    DATASERVICE["Project / Module DataService"]
    IMPORT["IdeModifiableModelsProvider"]
    DATANODE --> DATASERVICE --> IMPORT
  end

  subgraph BRIDGE["迁移桥接"]
    CLEAN["SyncContributorCleanup"]
    CONNECT["ModuleToGradleProjectConnector"]
    MARK["SyntheticEntitySourceMarker"]
  end

  CTX --> PHASE
  CTX --> DATANODE
  SYNCSTORE --> CLEAN
  CLEAN --> DATASERVICE
  IMPORT --> CONNECT
  IMPORT --> MARK
```

此图是源码职责关系图，并不意味着每一次同步都必然执行全部桥接分支。Registry 开关和具体实体来源会影响桥接行为。

## 3. 旧 DataService：不是单纯的节点到实体转换

注册位置：

- [intellij.gradle.xml（固定审计基线）](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/plugin-resources/intellij.gradle.xml)

描述符将以下实现注册为 `externalProjectDataService`：

- `GradleSourceSetDataService`
- `CompositeBuildDataService`
- `GradleExtensionsDataService`
- `GradleExcludeBuildFilesDataService`

前三个服务的源码已逐个检查。

### 3.1 GradleSourceSetDataService

源码：

- [GradleSourceSetDataService.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/data/GradleSourceSetDataService.java)

实现特征：

- 继承 `AbstractModuleDataService<GradleSourceSetData>`。
- 使用 `GradleSourceSetData.KEY` 作为目标 Data Key。
- 外部 Module 类型为 `GRADLE_SOURCE_SET_MODULE_TYPE_KEY`。
- 创建 Source Set Module 时，从父级 `DataNode<ModuleData>` 读取父 Module。
- 根据 `linkedExternalProjectPath` 查找 Gradle Project Settings。
- 当 `useQualifiedModuleNames` 开启时，将 Source Set Module 名称调整为父模块名称与 Source Set 名称组合。
- 对已存在的模块名使用 `~1`、`~2` 等后缀进行去重。
- 最后委托给父类完成模块创建。

**架构含义：** Source Set 导入包含模块层级、名称策略和项目设置语义。若迁移为 Contributor，不能只创建一个 ModuleEntity；还要保持父子关联、模块身份、命名冲突和外部项目路径语义。

### 3.2 CompositeBuildDataService

源码：

- [CompositeBuildDataService.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/data/CompositeBuildDataService.java)

实现特征：

- 继承 `AbstractProjectDataService<CompositeBuildData, Project>`。
- 期望导入的 Composite Build DataNode 最多只有一个；多个节点会抛出异常。
- 没有节点时，如果项目设置中的 Composite Build 定义来源是 `SCRIPT`，则清除旧的脚本定义 Composite Build 设置。
- 有节点时，按 Root Project Path 找到 `GradleProjectSettings`。
- 将 `BuildParticipant` 逐个复制到 `GradleProjectSettings.CompositeBuild`。
- 将定义来源设置为 `CompositeDefinitionSource.SCRIPT`。

**架构含义：** 这项服务的主要结果不是 Workspace Entity，而是项目级持久设置状态。迁移时必须区分：
- Gradle Build / Included Build 的 IDE 项目模型；
- 用户设置中的 Composite Build 配置；
- 当前同步发现的脚本定义结果。

不能因为 Contributor 已经创建 Included Build Entity，就认定该 DataService 的职责已经被覆盖。

### 3.3 GradleExtensionsDataService

源码：

- [GradleExtensionsDataService.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/data/GradleExtensionsDataService.java)

实现特征：

- 继承 `AbstractProjectDataService<GradleExtensions, Module>`。
- 使用独立的 Key，处理权重在 `BuildScriptClasspathData.KEY` 之后。
- 如果 `ProjectData` 为空或导入集合为空则直接返回。
- 否则将模型交给 `GradleExtensionsSettings.add(...)` 保存。

**架构含义：** Gradle Extensions 是供 IDE 功能使用的模型/设置数据，不等同于 Module Entity。迁移目标可以是新的 Workspace Entity，也可以是独立的项目模型服务；应先看消费者和生命周期，再决定是否实体化。

## 4. 新式 GradleSyncContributor

源码：

- [GradleSyncContributor.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/GradleSyncContributor.kt)

接口的关键契约：

- `phase` 指定该 Contributor 所属同步阶段。
- `createProjectModel(context, storage)` 接收 `ProjectResolverContext` 和当前 `ImmutableEntityStorage`。
- 返回新的 `ImmutableEntityStorage`。
- 所有新实体都必须使用实现 `GradleEntitySource` 的 Entity Source。
- 其他 Entity Source 创建的实体，在替换项目存储中 Gradle 同步实体时会被忽略。
- 注释明确要求所有阶段严格按顺序处理。

这是一种纯模型构建接口：Contributor 不应直接把 Gradle Tooling API 的连接、执行或 UI 交互塞进实体构建过程；模型应通过统一 Context 提供。

### 4.1 当前插件描述符注册的默认 Contributor

在固定审计基线的 `intellij.gradle.xml` 中，注册了：

| Contributor | Phase | 源码可确认的主要职责 |
|---|---|---|
| `GradleProjectRootSyncContributor` | `INITIAL_PHASE` | 创建项目根 ModuleEntity 与 ContentRootEntity |
| `GradleContentRootSyncContributor` | `PROJECT_MODEL_PHASE` | 创建 Gradle Build / Project 实体，以及项目级 Module / Content Root |
| `GradleVersionCatalogSyncContributor` | `ADDITIONAL_MODEL_PHASE` | 将 Version Catalog 信息加入 Gradle Build Entity |

该表只列出该插件描述符显式注册的三个实现，不代表其他插件（例如 Kotlin Gradle 插件）没有自己的 Contributor。

### 4.2 GradleProjectRootSyncContributor

源码：

- [GradleProjectRootSyncContributor.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/contributors/GradleProjectRootSyncContributor.kt)

主要行为：

- Phase 为 `INITIAL_PHASE`。
- 通过 `Path.of(context.projectPath)` 取得项目根路径。
- 创建 `ModuleEntity`，名称取项目根目录名。
- 初始依赖为 `InheritedSdkDependency` 和 `ModuleSourceDependency`。
- 创建对应的 `ContentRootEntity`。
- Entity Source 是实现 `GradleBridgeEntitySource` 的私有数据类。

这里使用 Bridge Entity Source，而不是普通的 `GradleEntitySource`，与后面的迁移清理逻辑直接相关。

### 4.3 GradleContentRootSyncContributor

源码：

- [GradleContentRootSyncContributor.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/contributors/GradleContentRootSyncContributor.kt)

主要行为：

- Phase 为 `PROJECT_MODEL_PHASE`。
- 创建 `ExternalProjectEntity`，其 `gradleBuilds` 包含 Context 中的所有 Build。
- 每个 Build 创建 `GradleBuildEntity`。
- 每个 Project 创建 `GradleProjectEntity`，包含 name、path、identityPath、url、linkedProjectId。
- 从 `ExternalProject` Tooling Model 读取 group、version、projectDir 等信息。
- 为每个 Project 创建 `ModuleEntity` 和 `ContentRootEntity`。
- Module Entity 带有 `ExternalSystemModuleOptionsEntity`，包括 externalSystem、linkedProjectId、linkedProjectPath、rootProjectPath、group、version。
- Gradle Build/Project 实体使用 `GradleEntitySource`。
- 为了与 DataService / JPS Bridge 兼容，部分 Module / ContentRoot 使用 `GradleBridgeEntitySource`。

这揭示一个关键细节：同一个 Contributor 可以在同一批模型里创建两类来源的实体：
- 真正由新式 Gradle 同步管理的 Gradle Entity；
- 仅用于兼容旧模块结构的 Bridge Entity。

两者在后续替换、清理和标记时采用不同策略。

### 4.4 GradleVersionCatalogSyncContributor

源码：

- [GradleVersionCatalogSyncContributor.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/contributors/GradleVersionCatalogSyncContributor.kt)

主要行为：

- Phase 为 `ADDITIONAL_MODEL_PHASE`。
- 遍历 Context 中的所有 Gradle Build。
- 通过 Build Entity ID 定位对应 `GradleBuildEntity`。
- 读取 `VersionCatalogsModel`。
- 将 Catalog 名称和文件路径转换为 `GradleVersionCatalogEntity`。
- 通过 `modifyGradleBuildEntity` 将 Catalog 列表写入 Build Entity。

它展示了后期模型可以只修改已有实体树的一部分，而不是重新创建全部 Project / Module 模型。

## 5. GradleEntitySource：增量替换的身份边界

源码：

- [GradleEntitySource.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/GradleEntitySource.kt)

接口包含两个关键字段：

- `projectPath`：标识独立 Gradle 模型，通常对应一个已链接 Gradle Project Settings。Gradle 8.0 以前的 `buildSrc` 可能作为独立模型同步，因此不能只用 IDE Project ID。
- `phase`：标识实体来自哪个 Gradle Sync Phase，用于分阶段替换。

源码注释明确指出：Entity Source 应实现为私有 data class，并正确实现 equals/hashCode/toString。

**设计结论：** Entity Source 同时承担来源归属、替换范围和阶段版本标记。它不是简单的“由 Gradle 创建”标签。

对 ZeroStudio 的借鉴：
- 至少区分 IDE Workspace、Gradle Build、Included Build、Project、Source Set、Android Variant 等实体来源。
- 每次 Sync 使用稳定 Build Identity，而不是只用本地路径字符串。
- Entity Source 应携带同步阶段或模型分区信息。
- 替换策略必须按 Build Identity + Entity Kind + Model Phase 定义，不能无条件清空 Workspace。

## 6. GradleSyncPhase：同步阶段不只是进度条

源码：

- [GradleSyncPhase.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/GradleSyncPhase.kt)

阶段分为三类：

| Phase 类别 | 含义 |
|---|---|
| `Static` | Gradle Daemon 侧开始执行前，IDE 已可构建的模型 |
| `Dynamic` | 对应 Gradle Model Fetch Phase，随着 Gradle 侧模型抓取推进 |
| `DataServices` | 对应 IntelliJ Platform Data Services 执行阶段，是迁移期内部机制 |

已定义的主要阶段：

- `INITIAL_PHASE`
- `BASE_SCRIPT_MODEL_PHASE`
- `PROJECT_MODEL_PHASE`
- `SOURCE_SET_MODEL_PHASE`
- `DEPENDENCY_MODEL_PHASE`
- `SCRIPT_MODEL_PHASE`
- `ADDITIONAL_MODEL_PHASE`
- `DATA_SERVICES_PHASE`

源码还明确描述 Phase 类别的替换语义：

- 每个 Phase 类别产生完整、自洽的项目模型。
- 不同 Phase 类别的模型可能相互冲突，后面的类别整体替换前面的类别。
- 较早阶段更快但精度较低，较晚阶段更慢但更准确。
- 同一 Phase 类别内部累积 Contributor 实体；切换 Phase 类别时，Sync Storage 会重置。
- 只有至少一个 Contributor 注册到某阶段时，该阶段才会执行；阶段常量本身不会自动触发执行。

因此不能把 Phase 简单理解成“同步进度百分比”。它定义了模型准确性和替换边界。

## 7. GradleSyncProjectConfigurator：阶段调度与 Workspace 提交

源码：

- [GradleSyncProjectConfigurator.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/GradleSyncProjectConfigurator.kt)

### 7.1 Static Phase

`onResolveProjectInfoStarted(context)`：

- 创建 `GradleSyncActionRunner`。
- 在 Gradle Daemon 正式执行前运行 Static Contributor。
- 使用 `runBlockingCancellable` 执行。
- 明确禁止在 write action 内调用。

这允许 IDE 在完整 Gradle 模型尚未准备好之前，先建立基础项目模型。

### 7.2 Dynamic Phase

`createModelFetchResultHandler(context)` 返回模型抓取监听器：

- Model Fetch Phase 完成时，执行所有 `modelFetchPhase <= 当前已完成阶段` 的 Dynamic Contributor。
- Project Loaded Action 完成时，执行 ProjectLoaded 对应 Contributor。
- Model Fetch 完成时，执行 BuildFinished 对应 Contributor。
- Model Fetch 失败和结构化 Model Fetch Failure 分开处理。
- 使用同一个 Runner 保证重叠阶段回调只执行一次，并按序处理。

### 7.3 Contributor 的执行顺序

Runner：

1. 从 Extension Point 取得所有 Contributor 的 Phase。
2. 使用有序集合排序阶段。
3. 对每个阶段检查是否已经 claim。
4. 执行该阶段对应的 Contributor。
5. 每个 Contributor 返回新的 Immutable Storage。
6. 构造同步 Storage Builder。
7. 按顺序执行 SyncExtension。
8. 调用 `WorkspaceModel.update(...)`。
9. 执行 Bridge Model 更新回调。
10. 通知 Sync Listener 阶段完成。

### 7.4 Write Action 约束

`GradleSyncExtension.updateProjectModel()` 在 `WorkspaceModel.update` 内执行。接口文档明确禁止在此进行重量级操作，因为它处于 write action。

因此：
- Gradle Tooling API 请求、文件扫描、重型模型计算应在 Workspace 更新之前完成；
- Extension 在 update 中应做轻量实体协调、合并、删除、替换；
- 不能把 Gradle Sync 整个过程放进一个长时间 write action。

## 8. GradleSyncExtension：新旧 Workspace 模型合并

源码：

- [GradleSyncExtension.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/GradleSyncExtension.kt)

接口有两个不同时间点：

1. `updateProjectModel()`：在 Workspace Model update 中修改 Sync Storage 和 Project Storage。
2. `updateBridgeModel()`：在 Workspace commit 后更新 Bridge Model；当前方法已标记 Obsolete。

接口注释说明 Extension 主要为兼容旧行为或修补 Platform 问题而存在，主数据贡献应优先由 Contributor 承担。

### 8.1 GradleJpsSyncExtension

源码：

- [GradleJpsSyncExtension.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/extensions/GradleJpsSyncExtension.kt)

执行顺序：`GradleBaseSyncExtension.ORDER - 1000`。

处理内容：

- 删除与新同步 Content Root 冲突的非 External System Module。
- 遵守 Unloaded Modules 列表，不重新导入用户卸载的 Module。
- 识别已有项目存储中的 `JpsImportedEntitySource`，且 externalSystemId 为 Gradle 的实体，处理新旧 Bridge Module 冲突。
- 为重复 Module Name 生成可用名称。
- 对 ContentRoot、ExcludeUrl、SourceRoot 进行 URL 去重。
- 根据 Shared Source 支持状态决定去重 Key 是否包含 Module Name。

**重要：** 这不是简单清理重复项，而是保证 Gradle 导入实体与用户现有 JPS/IDE 项目模型共存，避免删除用户已有的非 Gradle 模块或重复 Content Root。

### 8.2 GradleDependencySyncExtension

源码：

- [GradleDependencySyncExtension.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/extensions/GradleDependencySyncExtension.kt)

执行顺序：`GradleBaseSyncExtension.ORDER - 500`。

源码注释明确承认当前 Workspace Entity 依赖表示不支持复杂合并：

- 可以覆盖 SDK。
- 可以把新增依赖追加到现有依赖列表末尾。
- 不能根据每条依赖的 Entity Source 清理旧依赖。
- 依赖清理预期由 DataService 完成。

具体逻辑：
- 读取当前项目存储中同一 Module 的依赖。
- 保留原依赖顺序。
- 优先使用同步模型显式指定的 SDK，其次使用已有 SDK，否则继承 SDK。
- 去掉重复依赖后追加新增依赖。
- 对新依赖引用的 Library Entity，必要时从旧项目存储复制到 Sync Storage。

**这是迁移中的限制证据：** 新模型的实体化并不意味着所有关系都已经具备完整 Entity Source 和自动清理能力。

### 8.3 GradleBaseSyncExtension

源码：

- [GradleBaseSyncExtension.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/extensions/GradleBaseSyncExtension.kt)

执行顺序：`ORDER = 0`。

核心逻辑：

`projectStorage.replaceBySource({ shouldReplace(context, it, phase) }, syncStorage)`

替换条件：

- Entity Source 必须实现 `GradleEntitySource`。
- `entitySource.projectPath` 必须等于当前 Context 的 `projectPath`。
- Entity Source 的 phase 不得晚于当前阶段。
- `GradleBridgeEntitySource` 在 phased sync bridge 未启用时不纳入正常替换。

这意味着 IDEA 以来源过滤而不是“清空全部 Gradle 模块”的方式更新 Workspace。不同 Build / 不同 phase 的实体可以保留或替换。

### 8.4 GradleDependencySubstitutionSyncExtension

源码：

- [GradleDependencySubstitutionSyncExtension.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/extensions/GradleDependencySubstitutionSyncExtension.kt)

执行顺序：`GradleBaseSyncExtension.ORDER + 10000`。

它调用 Platform 的 `DependencySubstitutionUtil.updateDependencySubstitutions(projectStorage)` 更新依赖替换。

从执行顺序可确认它晚于 Base 替换；不要将其误认为 Gradle Tooling Model Provider。

## 9. 迁移 Bridge：明确的过渡期机制

固定基线的 `intellij.gradle.xml` 注册了三个 `externalProjectData.extension`：

- `SyncContributorCleanup`
- `ModuleToGradleProjectConnector`
- `SyntheticEntitySourceMarker`

它们揭示当前迁移并未完成。

### 9.1 SyncContributorCleanup

源码：

- [SyncContributorCleanup.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/bridge/SyncContributorCleanup.kt)

源码注释直接说明：

- 该 ProjectDataImportExtension 会移除由 GradleSyncContributor 扩展创建的实体。
- 这样做是为了确保 DataService 执行后的结果与当前 DataService 实现一致。
- 当所有或大多数 DataService 被重实现为 GradleSyncContributor 后，该 Extension 将被移除。
- 这是迁移期临时内部 API。

行为：
- Registry `gradle.phased.sync.bridge.disabled` 未启用时：
  - 找出 `GradleBridgeEntitySource` 对应 Module；
  - 从 Modifiable Module Model dispose；
  - 从 Workspace Entity Storage 移除全部 Bridge Entity。
- Registry 启用时：
  - 不做清理；
  - 先保存 DataService 执行前的 Workspace Storage Snapshot，供后续 Source 标记逻辑使用。

### 9.2 ModuleToGradleProjectConnector

源码：

- [ModuleToGradleProjectConnector.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/bridge/ModuleToGradleProjectConnector.kt)

行为：
- 在 `finalizeImportData` 阶段运行。
- 取得 `IdeModifiableModelsProviderImpl.actualStorageBuilder`。
- 当 `gradle.phased.sync.bridge.disabled` 启用时直接返回。
- 否则建立 `linkedProjectId → ModuleEntity` 映射。
- 遍历 `GradleProjectEntity`，根据 linkedProjectId 找到 ModuleEntity。
- 修改 GradleProjectEntity，把对应 Module Entity 关联进去。

该桥接让旧 DataService 创建的 Module 与新 Gradle Project Entity 保持关系。

### 9.3 SyntheticEntitySourceMarker

源码：

- [SyntheticEntitySourceMarker.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/bridge/SyntheticEntitySourceMarker.kt)

行为：
- 仅在 `gradle.phased.sync.bridge.disabled` 启用且 ProjectData 非空时运行。
- 读取 DataService 执行前保存的 Workspace Storage Snapshot。
- 比较执行前后属于当前 Gradle Project Path 的实体。
- 对 DataService 新增或由 DataService 恢复来源的实体，改写 Entity Source 为内部 `DataServiceEntitySource`。
- 该 Source 实现 `GradleEntitySource`，phase 为 `DATA_SERVICES_PHASE`。

这样 DataService 生成的实体也能参与统一的 Gradle Entity Source / Phase 管理。

### 9.4 Registry 开关语义

`gradle.phased.sync.bridge.disabled` 这个名称容易造成误读。源码行为应按实际条件理解：

| Registry 状态 | Cleanup | Module Connector | Synthetic Marker |
|---|---|---|---|
| 未启用 | 删除 Bridge Contributor 实体 | 执行 Module 关联 | 不执行 |
| 启用 | 保存 DataService 前 Snapshot，不删除 | 不执行 | 给 DataService 实体标记 DataServices Source |

不能仅凭 Registry 名称推断“启用即关闭所有 Bridge”。它实际控制的是这组 phased sync bridge 的迁移行为分支。

## 10. 关键时序

```mermaid
sequenceDiagram
  participant R as GradleProjectResolver
  participant C as GradleSyncProjectConfigurator
  participant P as GradleSyncContributor
  participant W as WorkspaceModel
  participant D as External System DataServices
  participant B as Bridge Extensions

  R->>C: onResolveProjectInfoStarted
  C->>P: Static Phase contributors
  P-->>C: ImmutableEntityStorage
  C->>W: WorkspaceModel.update

  R->>C: Model Fetch phase callback
  C->>P: Dynamic Phase contributors
  P-->>C: ImmutableEntityStorage
  C->>W: WorkspaceModel.update

  R->>B: prepareImportData
  B->>B: Cleanup bridge entities or snapshot
  R->>D: Import DataNode services
  D->>D: Create/update modules and settings
  R->>B: finalizeImportData
  B->>B: Connect Module ↔ GradleProject or mark EntitySource
```

时序图概括职责阶段，不代表所有 Contributor 都在每次同步中执行，也不表示每个 DataService 都创建 Module。

## 11. 对 ZeroStudio 的直接架构建议

以下是基于 IDEA 源码事实提出的 ZeroStudio 设计建议，不是 IDEA 源码本身的结论。

### 11.1 建立自己的 Workspace Model，不复制 DataNode API

ZeroStudio 当前有 `tooling/model`、`tooling/builder-model-impl`、`core/projects` 等层。建议明确：

- Tooling DTO：跨 JVM/RPC 的可序列化模型；
- Sync Snapshot：某次同步生成的不可变结果；
- Workspace Store：IDE 当前工作区实体；
- Sync Contributor：按模型领域创建/更新 Workspace 实体；
- Sync Reconciler：处理旧快照、用户修改和新快照之间的冲突；
- Legacy Import Adapter：仅用于尚未迁移的旧导入逻辑。

不要让 Tooling DTO 直接成为 UI 状态对象，也不要让 Workspace Entity 引用 Gradle Daemon 内部对象。

### 11.2 Entity Source / Model Ownership

建议每个实体至少具有：

- `workspaceId`
- `buildIdentity`
- `projectIdentity`
- `modelKind`
- `syncPhase`
- `producer`
- `schemaVersion`

实体来源建议分为：
- UserOwned：用户手工创建或修改；
- GradleOwned：Gradle 模型同步生成；
- AndroidPluginOwned：AGP / Android Variant 模型生成；
- KotlinPluginOwned：Kotlin / KMP 模型生成；
- Generated：索引、派生或临时计算实体；
- LegacyImported：尚未迁移的旧导入实体。

替换规则应保护 UserOwned 实体，按 Build Identity + Producer + Model Kind + Phase 精确替换自动生成实体。

### 11.3 不要让 Contributor 直接执行构建

Contributor 只应消费已取得的 Tooling Model 并构造实体。模型获取、Gradle 进程生命周期、取消、超时、RPC 和缓存应留在 Tooling 层。

建议流程：

1. Build Sync Coordinator 创建 Sync Operation ID。
2. Tooling API Server 抓取 Gradle / AGP / Kotlin Models。
3. 模型经过 DTO 序列化与 Schema 校验。
4. Sync Contributors 在后台构建新的 Sync Snapshot。
5. Reconciler 计算增量实体变化。
6. 在短事务中提交 Workspace Store。
7. 发送 Workspace Changed 事件给 Project View、Editor、Code Insight、Build UI。

### 11.4 依赖关系必须具备来源与可清理性

IDEA 当前 DependencySyncExtension 的注释明确暴露依赖列表合并受限、清理依赖仍依赖 DataService 的现实问题。

ZeroStudio 应避免同样的隐患：
- Dependency Relation 应拥有独立稳定 ID；
- 关系应有 Entity Source / Producer；
- 声明配置与解析结果分开；
- compile / runtime / test / annotationProcessor / KSP 等 classpath 分开；
- 同一依赖由不同 Source Set / Variant 引入时不可错误去重；
- 每次同步可按来源删除过期依赖；
- 依赖冲突和 unresolved 状态应有结构化诊断。

### 11.5 Phase 要表达模型成熟度，而不是固定百分比

可考虑：
- Bootstrap：项目根和最小可编辑结构；
- Project Graph：Build、Project、Included Build；
- Source Model：Source Set、Source Root；
- Dependency Model：解析依赖和 classpath；
- Android Model：Variant、Artifact、Manifest、Resource；
- Language Model：Kotlin Compilation、KMP Source Set；
- Auxiliary Model：Version Catalog、脚本模型、运行配置元数据。

较早阶段可以先提供基本编辑能力，后续阶段用更准确的数据替换；但必须明确哪些实体允许降级、哪些实体需要保留上一轮成功快照。

## 12. 迁移风险与验收要求

| 风险 | 产生原因 | ZeroStudio 验收要求 |
|---|---|---|
| 重复 Module | DataService 与 Contributor 同时创建 | 同一 Build/Project/SourceSet 只能有一个逻辑实体 |
| 模块被错误删除 | 全量替换范围过大 | UserOwned 与其他 Build 实体不受影响 |
| Source Root 丢失 | Phase 替换时实体来源不完整 | Source Root 有明确 Producer 和清理规则 |
| 依赖持续累积 | 旧依赖无法按来源清理 | 重复同步 N 次后依赖集合保持稳定 |
| Included Build 关联丢失 | Build Identity / Project Identity 不稳定 | 同步后 Project 与 Build Participant 关联一致 |
| 用户卸载模块被重新导入 | 未保留 unloaded 状态 | 同步遵守用户卸载状态 |
| 早期模型覆盖精确模型 | Phase 顺序或替换规则错误 | 后阶段只替换允许覆盖的模型域 |
| 同步失败破坏旧工作区 | 提前清空旧实体 | 新快照提交失败时保留上一轮成功模型 |
| 长时间 UI 卡顿 | 重型工作放在 Workspace 写事务 | Tooling 与模型构建在事务外完成，提交事务短小 |

## 13. 本轮源码证据清单

审计基线统一固定为：

`beee6679d2961d92e2946d8fe3be5d035104bb30`

| 源码 | 核验点 |
|---|---|
| `plugin-resources/intellij.gradle.xml` | Extension Point、Contributor、Extension、DataService、Bridge 注册 |
| `GradleSourceSetDataService.java` | Source Set Module 创建与命名 |
| `CompositeBuildDataService.java` | Composite Build Settings 回写和清理 |
| `GradleExtensionsDataService.java` | Gradle Extensions Settings 保存 |
| `GradleSyncContributor.kt` | Contributor API 和 Entity Source 契约 |
| `GradleSyncExtension.kt` | Workspace 协调与 Bridge 更新 API |
| `GradleSyncPhase.kt` | Static / Dynamic / DataServices Phase 语义 |
| `GradleEntitySource.kt` | projectPath + phase 的实体来源身份 |
| `GradleSyncProjectConfigurator.kt` | 阶段调度、Contributor 执行、WorkspaceModel.update |
| `GradleProjectRootSyncContributor.kt` | 初始项目根实体 |
| `GradleContentRootSyncContributor.kt` | Gradle Build/Project/Module/ContentRoot 实体 |
| `GradleVersionCatalogSyncContributor.kt` | Version Catalog 实体 |
| `GradleJpsSyncExtension.kt` | JPS 兼容、重复实体和模块冲突 |
| `GradleDependencySyncExtension.kt` | 依赖合并限制 |
| `GradleBaseSyncExtension.kt` | Entity Source 条件替换 |
| `GradleDependencySubstitutionSyncExtension.kt` | 依赖替换更新 |
| `SyncContributorCleanup.kt` | DataService 前清理与 Snapshot |
| `ModuleToGradleProjectConnector.kt` | Module / GradleProject 关联 |
| `SyntheticEntitySourceMarker.kt` | DataService 实体来源标记 |

## 14. 尚未完成的专项审计

本轮没有声称完成以下工作：

- [ ] 逐个审计 Kotlin Gradle 插件注册的所有 Contributor / Extension。
- [ ] 逐个审计 Android Gradle Plugin / Android Studio 对 Gradle Workspace Model 的扩展。
- [ ] 审计所有 Source Set / Dependency Contributor 的具体实体转换与清理策略。
- [ ] 追踪 Workspace Entity Schema 定义、生成代码和 Symbolic ID 设计。
- [ ] 追踪 WorkspaceModel replaceBySource 的 Platform 内部实现及事务行为。
- [ ] 对照 Registry `gradle.phased.sync.bridge.disabled` 的所有测试和启用场景。
- [ ] 审计 Gradle 7.x、8.x、9.x 下旧 DataService 与 phased sync 的差异。
- [ ] 审计 Sync 失败、取消、重试、部分模型失败时的实体回滚和旧快照保留行为。
- [ ] 对照 Android Variant / Artifact / Manifest / Resource / Dependency 的完整 Workspace Entity 落地链。

## 15. 参考源码

所有链接固定到审计基线 commit，避免 master 后续变动造成源码位置和行为漂移：

- [IntelliJ Community commit](https://github.com/msmt2018/intellij-community/commit/beee6679d2961d92e2946d8fe3be5d035104bb30)
- [Gradle plugin descriptor](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/plugin-resources/intellij.gradle.xml)
- [Gradle sync action package](https://github.com/msmt2018/intellij-community/tree/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction)
- [Gradle project data services](https://github.com/msmt2018/intellij-community/tree/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/data)


---

## 16. 第四轮 Workspace Model 内核与 AGP Entity 补充

第四轮进一步核验了 Entity Schema、Symbolic ID、Entity Source 和增量事务语义，并对照 Android Studio 的 GradleAndroidModelEntity。

- IDEA GradleBuildEntity / GradleProjectEntity 使用父子关系和 SymbolicEntityId 表达 Build / Project 身份。
- GradleProjectEntityId 由 GradleBuildEntityId + identityPath 组成，避免不同 Included Build 中相同 project path 冲突。
- GradleEntitySource 使用 projectPath + phase 控制 Gradle 模型所有权与替换范围。
- GradleBaseSyncExtension 通过 replaceBySource 按 source 和 phase 选择性替换。
- GradleSyncProjectConfigurator 在事务外执行模型抓取与 Contributor 构造，在 WorkspaceModel.update 中提交。
- Android Gradle Model Entity 则以 ModuleEntity 为 Parent，使用 ModuleId 作为 Symbolic ID，并继承 ModuleEntity 的 EntitySource。

完整 Entity Schema、硬/软引用、事务、applyChangesFrom、eventLog 和 ZeroStudio 设计见 [Workspace Model Internals](intellij-workspace-model-internals.md)。
