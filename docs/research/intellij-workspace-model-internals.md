# IntelliJ Platform Workspace Model：Entity Schema、Symbolic ID、Entity Source 与增量事务

> **源码基线：** [msmt2018/intellij-community@beee6679d2961d92e2946d8fe3be5d035104bb30](https://github.com/msmt2018/intellij-community/commit/beee6679d2961d92e2946d8fe3be5d035104bb30)。
>
> **Android Studio 对照基线：** [msmt2018/Android-Plugin-for-IntelliJ-IDEA@2ee33b6814d7aaf17861f1db27f480be92874f52](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/commit/2ee33b6814d7aaf17861f1db27f480be92874f52)。
>
> **官方 API 文档：** IntelliJ Platform Plugin SDK Workspace Model 系列文档，链接见文末。
>
> **范围：** Entity Schema、generated builder、SymbolicEntityId、EntitySource、hard/soft relationship、MutableEntityStorage、applyChangesFrom、replaceBySource、WorkspaceModel.update、eventLog 和 Gradle phased sync 实际用法。

---

## 1. 核心结论

Workspace Model 不是普通的 ORM，也不是把 DataNode 改名为 Entity。

它是一个面向 IDE 工程状态的统一实体存储：

- Entity Schema 描述项目结构和领域数据；
- ImmutableEntityStorage 提供不可变快照；
- MutableEntityStorage 构造变更；
- EntitySource 定义实体归属和替换边界；
- SymbolicEntityId 提供稳定业务身份；
- Parent/Child 关系维护实体树完整性；
- Symbolic reference 提供可失效的跨实体引用；
- WorkspaceModel.update 提交事务；
- replaceBySource 按数据来源替换模型；
- eventLog 以 Kotlin Flow 暴露实体增量变化。

IDEA Gradle phased sync 正是利用这些机制，将每个 Gradle Build/Project/Sync Phase 的模型分批构造并提交，而不是每次清空所有 Module、Library 和 Content Root。

## 2. Workspace Model 的整体结构

~~~mermaid
flowchart TB
  SCHEMA["Workspace Entity Schema"]
  GEN["Generated Entity / Builder / Modify APIs"]
  ID["SymbolicEntityId"]
  SRC["EntitySource"]
  IMM["ImmutableEntityStorage Snapshot"]
  MUT["MutableEntityStorage Builder"]
  UPDATE["WorkspaceModel.update Transaction"]
  DIFF["Entity Change Diff"]
  FLOW["WorkspaceModel.eventLog Flow"]
  CONSUMERS["Project View / Index / Editor / Build / Dependency Cache"]

  SCHEMA --> GEN
  SCHEMA --> ID
  SCHEMA --> SRC
  GEN --> IMM
  GEN --> MUT
  ID --> IMM
  SRC --> MUT
  IMM --> MUT
  MUT --> UPDATE
  UPDATE --> DIFF
  DIFF --> IMM
  DIFF --> FLOW
  FLOW --> CONSUMERS
~~~

Workspace Model 的关键优势：

1. 不同项目子系统可以用统一实体存储表示；
2. 旧快照不受新事务修改；
3. 可在事务外准备模型，再短时间提交；
4. 按 Entity Source 替换局部模型；
5. 用 Symbolic ID 跨模型引用实体；
6. 通过事件流更新下游缓存，而不是每次全量扫描。

## 3. Entity Schema

官方文档：

- [Workspace Model](https://plugins.jetbrains.com/docs/intellij/workspace-model.html)
- [Entity Declaration](https://plugins.jetbrains.com/docs/intellij/workspace-model-entity-declaration.html)
- [Entity Properties](https://plugins.jetbrains.com/docs/intellij/workspace-model-entity-properties.html)

Entity 以 Kotlin interface 声明，直接或间接继承 WorkspaceEntity。属性是只读声明，实际修改通过生成的 Builder API。

### 3.1 Schema 示例

~~~kotlin
interface GradleProjectEntity : WorkspaceEntityWithSymbolicId {
  @Parent
  val build: GradleBuildEntity

  val name: String
  val path: String
  val identityPath: String
  val url: VirtualFileUrl
  val module: ModuleEntity?

  override val symbolicId: GradleProjectEntityId
    get() = GradleProjectEntityId(build.symbolicId, identityPath)
}
~~~

这是 IDEA Gradle 插件中的真实 Entity Schema。它将 Gradle Project 作为 Gradle Build 的子实体，同时允许关联 IDE ModuleEntity。

### 3.2 Generated Builder

平台为 Entity Schema 生成：

- Entity implementation；
- nested Builder interface；
- companion factory；
- modify<Entity>Entity；
- Entity connection / reference 维护逻辑；
- storage add/remove/update 适配代码。

生成代码不能手工修改。Schema 变更后应重新运行 Workspace Model implementation generator。

### 3.3 属性类型约束

官方 SDK 文档列出的可支持属性类型包括：

- primitive；
- String；
- enum；
- immutable data class；
- sealed immutable data class/object；
- nullable supported type；
- List / Set / Map；
- VirtualFileUrl；
- EntitySource；
- SymbolicEntityId；
- 对其他 Entity 的引用。

不适合把任意 Gradle Project、Task、Configuration、AGP Variant、Kotlin Compiler Environment 等运行时对象直接塞入 Entity。

应先转换为稳定、可序列化的 DTO/value object。

### 3.4 VirtualFileUrl

文件和目录应使用 VirtualFileUrl，而不是在 Entity 中到处保存 String path。

VirtualFileUrl：

- 可被 Workspace Model 文件索引使用；
- 降低重复字符串路径的开销；
- 可查询对应 VirtualFile；
- 能更好地配合路径变更和索引。

String path 仍适合 Gradle Project path、configuration name、task path 等逻辑标识，但不应替代文件 URL。

### 3.5 Entity Schema API 的限制

当前 IntelliJ Platform SDK 文档明确说明：

- Entity Declaration 可供理解和使用 Workspace Model；
- 自定义 Entity 的生成能力目前不向普通第三方插件开放；
- Generate Workspace Model Implementation 工具目前仅对 IntelliJ IDEA 项目自身启用。

这一区别必须写入 ZeroStudio 技术选型：

- 如果 ZeroStudio 是独立 IDE/平台工程，可以拥有自己的 Entity Schema/codegen；
- 如果只作为普通 IntelliJ 第三方插件，不能假定可自由声明和生成任意自定义 Workspace Entity；
- IDEA/Android Studio 内部 Gradle 插件源码中的 Entity Schema 属于平台内部实现，不等于所有外部插件都能照搬其 codegen。

## 4. Parent / Child：硬引用

官方文档：

- [Entity Properties — References between Entities](https://plugins.jetbrains.com/docs/intellij/workspace-model-entity-properties.html)

Parent/Child 适合表达结构上必须归属的关系：

- GradleBuild → GradleProject；
- GradleProject → AndroidProjectModel；
- AndroidVariant → AndroidArtifact；
- KotlinTarget → KotlinCompilation；
- ContentRoot → SourceRoot。

例如：

~~~kotlin
interface GradleBuildEntity : WorkspaceEntity {
  val projects: List<GradleProjectEntity>
}

interface GradleProjectEntity : WorkspaceEntity {
  @Parent
  val build: GradleBuildEntity
}
~~~

Storage 会维护双向关系一致性：

- 删除 parent 时，必须 Parent 的 child 会级联删除；
- 删除 child 时，parent 的 child list 会自动更新；
- 从 parent 移除 child 引用时，必须 Parent 的 child 会被移除；
- 可空 Parent 可以允许 detach，而不一定删除 child。

因此 Parent/Child 表示的是实体生命周期和结构归属，不只是普通外键。

## 5. SymbolicEntityId：业务身份

官方文档：

- [Entity Properties — SymbolicEntityId](https://plugins.jetbrains.com/docs/intellij/workspace-model-entity-properties.html)

SymbolicEntityId 是业务主键，不是随机 UUID。

它应该由稳定的业务身份组成：

- Gradle Build Identity；
- Gradle Project Identity Path；
- Android Module Identity；
- Kotlin Target / Compilation Identity；
- Artifact Identity；
- Dependency Configuration Identity。

### 5.1 IDEA Gradle 的真实 ID 设计

源码：

- [GradleBuildEntity.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/model/projectModel/GradleBuildEntity.kt)
- [GradleProjectEntity.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/model/projectModel/GradleProjectEntity.kt)
- [GradleBuildEntityId.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/model/projectModel/GradleBuildEntityId.kt)
- [GradleProjectEntityId.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/model/projectModel/GradleProjectEntityId.kt)

GradleBuildEntityId 使用：

- ExternalProjectEntityId；
- Gradle settings/build URL。

GradleProjectEntityId 使用：

- GradleBuildEntityId；
- identityPath。

因此同一个 identityPath 在不同 Gradle Build 下不会冲突。

GradleProjectEntity 的 path 与 identityPath 不同：

- path：相对于当前 Build 的 Gradle project path；
- identityPath：相对于 root build 的身份路径；
- linkedProjectId：供 External System/Module 兼容关系使用。

### 5.2 Symbolic Reference 是软引用

Symbolic reference 不保证一定 resolve 成实体：

- 被引用实体删除后，引用值仍可能保留；
- resolve 结果可能为 null；
- 被引用实体 Symbolic ID 变化时，Storage 会更新其他实体中相同的 symbolic ID 引用；
- Storage 提供 referrers() 索引查询哪些实体引用了某个 SymbolicEntityId。

因此依赖关系不应该只用 Module Name。建议保存 ModuleId / GradleProjectEntityId，并保留 unresolved 状态。

## 6. EntitySource：实体所有权和替换范围

官方文档：

- [Entity Properties — EntitySource](https://plugins.jetbrains.com/docs/intellij/workspace-model-entity-properties.html)

EntitySource 表示实体来自哪里。常见来源：

- 配置文件；
- 外部构建系统；
- IDE 用户设置；
- 自动生成算法；
- 其他插件/子系统。

EntitySource 必须可序列化，SDK 对其属性类型有约束。通常使用私有 immutable data class 实现。

### 6.1 IDEA GradleEntitySource

源码：

- [GradleEntitySource.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/GradleEntitySource.kt)

接口包含：

- projectPath；
- phase。

projectPath 标识一个独立 Gradle model，不等于 IDE Project ID。

Gradle 8.0 以前 buildSrc 可能作为独立 Gradle model 同步，因此需要独立 source，避免主 Build 同步覆盖 buildSrc 实体。

phase 标识实体属于哪个 Gradle Sync Phase，使得当前阶段可以只替换自己拥有且不晚于当前阶段的实体。

### 6.2 Android Gradle Model Entity 的另一种所有权方式

源码：

- [GradleAndroidModelEntity.kt](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/entities/GradleAndroidModelEntity.kt)

Android Gradle Model Entity：

- @Parent ModuleEntity；
- Symbolic ID 使用 ModuleId；
- 保存 GradleAndroidModelImpl；
- 保存 selected/resolved IdeVariantImpl；
- Entity Source 继承 ModuleEntity 的 Entity Source。

这与 IDEA Gradle Project Entity 的独立 GradleEntitySource 不同。

含义：

- Gradle Build/Project/SourceSet 等基础项目结构以 Gradle Build + ProjectPath + Phase 管理；
- Android model 被视为 Module 的 Android 扩展状态，跟随 Module 的 Entity Source；
- 不能假设所有 Android/Gradle Entity 都使用同一种 EntitySource 策略。

## 7. replaceBySource：按来源替换模型

官方文档：

- [Entity Mutation — Replace By Source](https://plugins.jetbrains.com/docs/intellij/workspace-model-entity-mutation.html)

replaceBySource 的概念：

~~~text
replaceBySource(predicate, newStorage)
~~~

其语义是：

1. 根据 EntitySource predicate 找出旧 storage 中需要替换的实体；
2. 从 newStorage 取出对应的新模型；
3. 对匹配 source 的实体计算新增、修改和删除；
4. 尽量最小化实际实体变化；
5. 不影响 predicate 不匹配的实体。

这比全量清空后重建更安全，也比手动逐个比较所有 DTO 字段更容易保证一致性。

### 7.1 IDEA Gradle 的真实替换条件

源码：

- [GradleBaseSyncExtension.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/extensions/GradleBaseSyncExtension.kt)

shouldReplace 条件：

- Entity Source 必须实现 GradleEntitySource；
- entitySource.projectPath 必须等于当前 resolver context projectPath；
- entitySource.phase 不得晚于当前 phase；
- GradleBridgeEntitySource 在 phased sync 未启用时不按普通 Gradle Entity 替换。

因此一次 Gradle Sync 不会无条件删除：

- 用户创建的 Module；
- 其他 Gradle Build 的 Entity；
- 其他 BuildSrc 独立模型；
- 更晚 Phase 已有的模型；
- 非 Gradle Source 的项目实体。

### 7.2 Phase 与实体成熟度

源码：

- [GradleSyncPhase.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/GradleSyncPhase.kt)

Phase 类别：

- Static；
- Dynamic；
- DataServices。

具体 Phase 包含 Initial、Base Script、Project Model、Source Set Model、Dependency Model、Script Model、Additional Model 和 Data Services。

Phase 的核心语义：

- Static 阶段不依赖 Gradle daemon 完整模型；
- Dynamic 阶段随 Model Fetch 阶段推进；
- DataServices 阶段对应旧 External System DataService；
- 同一阶段类别内累积 Contributor 输出；
- 阶段类别变化时，模型可以整体替换；
- 后续更准确的模型可替换前面早期模型；
- 较晚阶段的实体不应被较早阶段覆盖。

这不是 UI progress percentage，而是模型一致性/准确性边界。

## 8. MutableEntityStorage 与事务

官方文档：

- [Entity Mutation](https://plugins.jetbrains.com/docs/intellij/workspace-model-entity-mutation.html)

MutableEntityStorage 是构造新模型和修改模型的 Builder：

- 可以从空 storage 构建；
- 可以基于现有 snapshot 修改；
- 记录新增、修改、删除；
- 不是线程安全对象；
- IDE 内修改通过 WorkspaceModel.update 执行。

### 8.1 Immutable Snapshot

WorkspaceModel 提供当前 ImmutableEntityStorage snapshot。

修改时不是原地改变旧 snapshot，而是构造新版本。旧 snapshot 在新版本提交后仍然可以被之前的读操作安全使用。

这对于后台代码分析、索引和 UI 读取尤其重要。

### 8.2 WorkspaceModel.update

IDEA Gradle 的真实代码：

- [GradleSyncProjectConfigurator.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/GradleSyncProjectConfigurator.kt)

该实现：

1. 在 Gradle daemon 执行前运行 Static Contributor；
2. Model Fetch phase callback 触发 Dynamic Contributor；
3. 用 TreeSet 按 Phase 排序；
4. 同一 Phase callback 只 claim 一次；
5. Contributor 返回 ImmutableEntityStorage；
6. 使用 storage.toBuilder() 构造 sync builder；
7. 按顺序运行 GradleSyncExtension；
8. 在 WorkspaceModel.update 内更新 project storage；
9. commit 后运行 Bridge Model callback；
10. 发布 Sync Phase Completed。

performSyncContributorsBlocking 明确检查当前不能处于 write access 中。

这说明重型模型获取与构造不应该放在 WorkspaceModel.update 事务内。事务只负责把已经准备好的实体变更合并到当前项目 storage。

### 8.3 applyChangesFrom

MutableEntityStorage 还支持 applyChangesFrom：

- 独立 Builder 可以并行读取/解析不同配置文件；
- 每个任务在自己的 MutableEntityStorage 中产生变更；
- 最终把这些变更合并到主 Builder。

适合并行构建 SourceSet、Android Variant、Dependency 和语言模型，但要先定义冲突处理和 EntitySource 归属。

## 9. replaceBySource 与 applyChangesFrom 的区别

| 操作 | 语义 | 适用场景 |
|---|---|---|
| addEntity / modifyEntity / removeEntity | 单实体增删改 | 轻量局部修改 |
| applyChangesFrom | 把一个 Builder 记录的变更应用到另一个 Builder | 并行解析、延迟 Apply、批量合并 |
| replaceBySource | 按 EntitySource 替换指定来源的完整模型切片 | Gradle/Maven/JPS 等外部模型重同步 |

不要把 replaceBySource 当作普通 applyChangesFrom。前者表达“某个数据源的完整新状态”；后者表达“另一个 Builder 中记录的增量操作”。

## 10. eventLog：Workspace Model 增量事件

官方文档：

- [Event Listening](https://plugins.jetbrains.com/docs/intellij/workspace-model-event-listening.html)

WorkspaceModel.eventLog 通过 Kotlin Flow 发布实体变化。

EntityChange 的顺序：

1. Removed；
2. Replaced；
3. Added。

### 10.1 三种变化

- Added：实体新增；
- Removed：实体删除；
- Replaced：实体任意字段或关系发生变化。

Parent/Child 关系变化可能同时生成多条事件：

- 删除 Child：Child Removed + Parent Replaced；
- 增加 Child：Child Added + Parent Replaced；
- 删除 Parent：Parent 与级联 Child Removed；
- 把 Child 从 Parent A 移到 Parent B：Parent A / Child / Parent B Replaced。

### 10.2 Incremental Computation

通过 collectIndexed：

- 第 0 个事件提供初始 storageAfter；
- 后续事件提供变化；
- 下游缓存可先从 snapshot 建立；
- 后续只处理 EntityChange，而不是每次全量重扫。

适合：

- Project View；
- Dependency Graph；
- Kotlin/Java Source Set Index；
- Android Variant Index；
- Generated Source Root Index；
- Build/Run Configuration Cache；
- Symbolic ID Reverse Reference Index。

### 10.3 异步索引注意事项

WorkspaceModel eventLog listener 是异步的。

官方文档明确提醒：不能保证 WorkspaceModel listener 收到事件时，WorkspaceFileIndex 或 Project Model 上的其他索引已经完成更新。

ZeroStudio 的下游缓存应基于事件中的 storage snapshot / EntityChange 更新自己的索引，不要假设其他子系统同步完成。

## 11. ZeroStudio 推荐 Workspace Model 方案

建议按所有权划分：

| Entity Source | 归属 |
|---|---|
| UserOwned | 用户手工创建/修改 |
| GradleBuildOwned | Gradle Build / Project 模型 |
| AndroidPluginOwned | AGP Variant / Artifact / Manifest / Resource |
| KotlinPluginOwned | Kotlin Target / Compilation / Source Set |
| GeneratedOwned | KAPT / KSP / 代码生成 |
| LegacyImported | 旧 DataNode/DataService 尚未迁移的实体 |
| DerivedOwned | 索引、诊断、分析和临时计算实体 |

每个 Entity Source 建议携带：

- workspaceId；
- buildIdentity；
- projectIdentity；
- producer；
- modelKind；
- syncPhase；
- schemaVersion。

### 11.1 替换策略

不要全局清空 Workspace。

建议：

- Gradle Build Sync 只替换对应 buildIdentity/projectIdentity 的 GradleOwned；
- Android Variant Sync 只替换对应 Project + Variant 的 AndroidPluginOwned；
- Kotlin Sync 只替换对应 Target/Compilation/SourceSet 的 KotlinPluginOwned；
- KAPT/KSP generated outputs 只替换对应 Processor + Compilation 的 GeneratedOwned；
- UserOwned 永不被自动同步删除；
- DerivedOwned 按上游 Entity ID 失效范围重算。

### 11.2 同步事务策略

推荐流程：

1. 生成 SyncOperationId。
2. 在事务外请求 Gradle / AGP / KGP Tooling Models。
3. 对 DTO 做 schema version / path / identity 校验。
4. 按 Contributor 分领域构建 Immutable Sync Snapshot。
5. 在独立 Builder 中合并并执行冲突校验。
6. 使用短 WorkspaceModel.update 事务提交。
7. 通过 eventLog 通知下游索引、UI、代码分析和缓存。
8. 失败时不提交半成品，保留上次成功 snapshot。
9. 对部分模型失败记录 Failed/Unavailable 状态，不要误删其他领域的有效模型。

### 11.3 ZeroStudio 需要自己实现的关键能力

- Entity schema generator；
- Symbolic ID registry / uniqueness validator；
- Entity Source ownership policy；
- Snapshot versioning；
- Mutable builder transaction；
- replaceBySource；
- applyChangesFrom；
- EntityChange diff；
- eventLog Flow；
- cross-domain dependency indexes；
- schema migration；
- crash-safe snapshot persistence。

如果 ZeroStudio 不直接基于 IntelliJ Platform Workspace Model，应实现这些语义，而不是只复制接口命名。

## 12. 验收测试

- [ ] 相同 SymbolicEntityId 不允许重复实体。
- [ ] Build ID + Project Identity Path 组合可唯一定位 Gradle Project。
- [ ] 同一项目重复 Sync 后实体集合稳定。
- [ ] 一个 Gradle Build Sync 不会删除另一个 Build 的实体。
- [ ] 一个 Phase 不会删除更晚 Phase 的实体。
- [ ] UserOwned 实体不会被 Gradle Sync 替换。
- [ ] replaceBySource 只影响 predicate 命中的 EntitySource。
- [ ] replaceBySource 能识别删除实体。
- [ ] Parent 删除时必需 Child 自动级联删除。
- [ ] Child 删除后 Parent references 正确更新。
- [ ] Symbolic reference resolve 失败可被显式表示。
- [ ] 修改 Symbolic ID 后 referrers 中的引用一致更新。
- [ ] MutableEntityStorage 不跨线程共享。
- [ ] WorkspaceModel.update 事务内不执行 Gradle Tooling API / 大量文件扫描。
- [ ] eventLog 的 Added / Removed / Replaced 顺序稳定。
- [ ] eventLog listener 以初始 snapshot 建立缓存。
- [ ] listener 不假定其他异步索引已经完成更新。

## 13. 参考资料

### IntelliJ Platform SDK

- [Workspace Model](https://plugins.jetbrains.com/docs/intellij/workspace-model.html)
- [Entity Declaration](https://plugins.jetbrains.com/docs/intellij/workspace-model-entity-declaration.html)
- [Entity Properties](https://plugins.jetbrains.com/docs/intellij/workspace-model-entity-properties.html)
- [Entity Mutation](https://plugins.jetbrains.com/docs/intellij/workspace-model-entity-mutation.html)
- [Event Listening](https://plugins.jetbrains.com/docs/intellij/workspace-model-event-listening.html)

### IntelliJ Community 源码

- [GradleBuildEntity](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/model/projectModel/GradleBuildEntity.kt)
- [GradleProjectEntity](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/model/projectModel/GradleProjectEntity.kt)
- [GradleBuildEntityId](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/model/projectModel/GradleBuildEntityId.kt)
- [GradleProjectEntityId](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/model/projectModel/GradleProjectEntityId.kt)
- [GradleEntitySource](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/GradleEntitySource.kt)
- [GradleBaseSyncExtension](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/extensions/GradleBaseSyncExtension.kt)
- [GradleSyncProjectConfigurator](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/GradleSyncProjectConfigurator.kt)

### Android Studio 源码

- [GradleAndroidModelEntity](https://github.com/msmt2018/Android-Plugin-for-IntelliJ-IDEA/blob/2ee33b6814d7aaf17861f1db27f480be92874f52/project-system-gradle/src/com/android/tools/idea/gradle/project/entities/GradleAndroidModelEntity.kt)
