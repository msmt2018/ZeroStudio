# Class Import Dependency 依赖关系分析 — 未来开发计划

> **文档状态：未来功能规划 / 尚未实施**
>
> 正式功能名称：**Class Import Dependency**（类导入依赖关系分析）。本文描述目标能力、分析模型、技术路线和验收标准，不代表当前仓库已经具备完整的跨文件符号解析或依赖图能力。

## 1. 功能目标

Class Import Dependency 面向 Java / Kotlin 源码，以用户选定的一个 Class 为分析中心，解析该类的语法结构，并检索整个项目源码中与它存在关联的上游和下游关系。

它不是简单的文本搜索或 Import 列表展示，而是建立**以 Class 符号为中心的源码依赖关系视图**：

- **上游（Incoming / Who uses this class）**：哪些源码文件导入、引用、继承、实现、构造、持有或调用了目标类。
- **下游（Outgoing / What this class uses）**：目标类导入、引用、继承、实现、实例化或调用了哪些其他类、接口、方法和字段。
- **关系快照（Dependency Snapshot）**：将一次分析的结果、源码位置、关系类型、解析状态和文档版本保存为可查询快照。
- **关系追踪（Dependency Traversal）**：允许从当前 Class 沿上游或下游继续展开，逐层检查依赖链。

目标是帮助开发者快速理解陌生源码、追踪调用链、识别影响范围、分析模块耦合，以及在修改某个类之前掌握其上下游依赖。

## 2. 核心使用场景

1. 在编辑器中打开 Java / Kotlin 文件，选择一个 Class，执行 Class Import Dependency 分析。
2. 从项目源码索引中查找所有能够解析到该 Class 符号的使用位置。
3. 查看目标 Class 的 Import、继承、实现、构造、字段、参数、返回类型、注解和方法调用等依赖。
4. 点击关系条目，跳转到具体源码文件和行列位置。
5. 展开某个上游或下游 Class，继续分析其依赖，形成多层关系链。
6. 对比不同时间或不同文档版本的分析快照，识别新增、删除或变化的依赖。
7. 在修改目标 Class 前，查看可能受影响的调用方和关联源码。

## 3. 分析范围与关系类型

### 3.1 上游关系（Incoming）

以目标 Class 为中心，检索项目中引用它的其他源码。

| 关系类型 | 说明 | 示例 |
| --- | --- | --- |
| Import | 显式导入目标类型 | Java import、Kotlin import |
| Type Reference | 在类型声明或类型位置使用目标类 | 字段、局部变量、参数、返回值 |
| Inheritance | 继承目标类 | extends |
| Implementation | 实现目标接口 | implements |
| Construction | 创建目标类实例 | new、构造函数调用 |
| Annotation | 使用目标类作为注解类型 | 类、方法、字段上的注解 |
| Generic Reference | 在泛型参数或边界中使用目标类型 | List<Target>、T extends Target |
| Method Call | 调用目标类实例或静态方法 | receiver.method()、Target.method() |
| Field Access | 访问目标类的字段或属性 | receiver.field、receiver.property |
| Extension Usage | Kotlin 扩展函数或扩展属性关联目标类型 | Target.ext() |
| Nested Type Reference | 引用目标类的内部类或嵌套类型 | Target.Inner |

必须区分“导入了目标类”和“实际使用了目标类”：仅存在 Import 不代表实际调用；没有显式 Import 也不代表不存在依赖（同包类型、限定名、Kotlin 同包引用等）。

### 3.2 下游关系（Outgoing）

解析目标 Class 自身依赖的其他符号。

| 关系类型 | 说明 |
| --- | --- |
| Import | 显式导入的类型、静态成员或别名 |
| Type Dependency | 父类、接口、字段类型、参数类型、返回类型、泛型参数和边界 |
| Construction | 构造或创建的其他类型 |
| Method Invocation | 调用的实例方法、静态方法、顶层函数或扩展函数 |
| Field / Property Access | 读取或写入的字段、属性 |
| Annotation | 使用的注解类型及其参数 |
| Nested Type | 使用的内部类、嵌套类和对象声明 |
| Inheritance / Implementation | 目标类向外依赖的父类和接口 |
| Delegation | Kotlin 委托属性及委托对象相关依赖 |
| Type Constraint | Kotlin where 约束、Java 泛型边界等类型约束 |

下游关系应尽量区分声明级依赖和执行路径中的调用关系，不能将所有关系都笼统标记为“调用”。

### 3.3 关系证据与解析状态

每条关系至少应记录：

- 源文件 URI / 项目内路径；
- 源码起止偏移和行列位置；
- 源 Class / 源成员；
- 目标 Class / 目标成员；
- 关系类型；
- 语法节点类型及必要的源码片段范围；
- 解析状态：已解析、候选匹配、未解析、歧义；
- 分析所使用的文档版本、索引版本和快照 ID。

关系结果应保留可回溯的源码证据。不能仅凭类名相同就将两个符号认定为同一个 Class。

## 4. 技术架构

### 4.1 总体数据流

```text
Workspace / Project Sources
          |
          v
Source Discovery
          |
          v
Java / Kotlin Language Detection
          |
          v
ATS / Tree-sitter Syntax Parsing
          |
          v
Syntax Fact Extraction
          |
          v
Import & Declaration Index
          |
          v
Project Symbol Resolution
          |
          v
Reference / Call Relationship Index
          |
          +----------------------+
          |                      |
          v                      v
Incoming Dependency       Outgoing Dependency
          |                      |
          +----------+-----------+
                     |
                     v
             Dependency Graph
                     |
                     v
             Snapshot Builder
                     |
                     v
       Compose Class Import Dependency Explorer
```

### 4.2 ATS 语法解析层

复用项目现有 ATS / Tree-sitter 语言解析能力，负责把 Java / Kotlin 源码解析为结构化语法信息。

解析层应提取：

- package 声明；
- Import 声明及别名、静态导入、通配符导入；
- Class、Interface、Enum、Record、Object 等类型声明；
- 构造函数、方法、属性、字段和参数声明；
- extends / implements / Kotlin supertype；
- 泛型参数、类型边界和嵌套类型；
- 方法调用、构造表达式、字段/属性访问；
- 注解、委托、扩展函数及扩展属性；
- 类型引用、限定名和相关源码范围。

**职责边界：** Tree-sitter / ATS 负责语法结构识别和源码范围定位；它本身不应被当作完整的 Java / Kotlin 编译器或跨项目符号解析器。语法节点不能直接证明一个引用最终解析到了哪个声明。

### 4.3 语法事实提取层（Syntax Fact Extraction）

将语法树转换为与具体语法节点解耦的中间事实模型。

建议核心模型：

- `SourceFileFact`：文件身份、语言、包名、文档版本；
- `ImportFact`：导入路径、别名、静态/通配符标记、源码范围；
- `TypeDeclarationFact`：类型全名候选、类型种类、修饰符、父子关系；
- `MemberDeclarationFact`：方法、构造函数、字段、属性等声明；
- `TypeReferenceFact`：类型引用及上下文；
- `CallReferenceFact`：调用表达式、接收者、参数和源码范围；
- `MemberAccessFact`：字段/属性读取或写入；
- `AnnotationFact`：注解类型和使用位置。

事实模型必须保留原始源码范围，并关联所属文件和文档版本。Java 与 Kotlin 的语法差异由语言适配器消化，不能让上层依赖大量语言特定 AST 节点判断。

### 4.4 项目符号索引（Project Symbol Index）

建立项目级声明索引，支持从类型名、限定名和成员签名定位符号。

建议索引维度：

- 完整限定名（Qualified Name）；
- 包名与简单类名；
- 源文件路径与模块归属；
- 类型种类及可见性；
- 嵌套类型路径；
- 成员名称、参数类型、返回类型和静态/实例属性；
- Java / Kotlin 语言身份；
- 源码版本和索引版本。

符号身份不能只使用简单类名。优先使用可稳定区分的符号 ID，并保留模块、包、嵌套类型和声明位置等信息。

### 4.5 跨文件符号解析（Symbol Resolution）

根据项目上下文将语法引用关联到真实声明。

解析顺序应结合语言规则和可用构建信息，至少考虑：

1. 当前文件内声明与嵌套类型；
2. 当前包中的类型；
3. 显式 Import 和 Kotlin Import Alias；
4. Java 静态 Import 与通配符 Import；
5. 限定名引用；
6. 同一模块源码及可见依赖；
7. Java / Kotlin 混合源码的互操作关系；
8. 可用的生成源码和外部依赖符号。

解析器必须支持一对多候选和歧义状态。缺少 classpath、模块依赖或构建配置时，应明确标记解析不完整，而不是静默猜测。

对于重载方法，应结合接收者类型、参数表达式、可用类型信息和语言解析规则进行匹配。仅靠方法名不能认定为同一个调用目标。

### 4.6 关系索引（Reference / Call Index）

把已提取的引用事实和解析结果转化为可反向查询的关系索引。

至少支持：

- 按目标 Class 查询所有引用位置；
- 按源 Class 查询其所有依赖；
- 按成员查询调用方和被调用方；
- 按关系类型过滤；
- 按模块、目录和文件范围过滤；
- 从引用位置跳转到声明；
- 从声明反向定位引用。

上游与下游应由同一组规范化关系边派生，避免分别维护两套互相矛盾的数据。

### 4.7 快照生成（Dependency Snapshot）

每次分析生成一个逻辑快照，至少包含：

- 目标符号 ID；
- 快照创建时间；
- 工作区 / 项目身份；
- 文档版本或源码内容哈希；
- 解析器与语言适配器版本；
- 项目符号索引版本；
- 关系边集合；
- 未解析引用和歧义引用；
- 分析覆盖范围与完成状态。

快照必须区分完整分析、局部增量分析和不完整分析。不能把部分索引的结果展示成完整项目结论。

快照对比应能够识别新增、删除、关系类型变化、解析状态变化和源码位置变化。源码偏移变化不应自动等价于依赖关系变化。

## 5. Java / Kotlin 语言兼容性

### Java

重点处理：

- 普通 Import、静态 Import、通配符 Import；
- package-private、protected、public 等可见性；
- extends、implements、泛型和嵌套类型；
- 构造函数、方法重载、字段访问；
- 注解、Record、Enum、内部类；
- 静态方法与实例方法调用；
- 同包引用和全限定名引用。

### Kotlin

重点处理：

- Import Alias、通配符 Import；
- 顶层函数和顶层属性；
- class、interface、object、companion object；
- 构造函数、属性访问器和委托属性；
- 扩展函数、扩展属性；
- 泛型、where 约束、类型别名；
- suspend 函数、函数类型和高阶调用；
- Java / Kotlin 混合工程中的互操作。

### 暂不保证完全静态解析的场景

以下场景应明确记录解析边界：

- Java Reflection；
- Kotlin Reflection；
- 运行时依赖注入和 Service Locator；
- 字符串驱动的类加载；
- 动态代理和运行时生成类型；
- 运行时注册的回调；
- 复杂控制流下的间接调用；
- 缺少 classpath / 构建模型时无法确定的重载解析；
- 代码生成但未进入当前索引范围的符号。

这类情况可以在后续接入字节码索引、构建模型或专门的框架适配器，但不能伪装成 ATS 语法分析已经能够准确得出的结论。

## 6. 增量分析与缓存

项目可能包含大量 Java / Kotlin 文件，因此不能在每次点击 Class 时重新解析整个工作区。

建议采用分层缓存：

1. **文件语法缓存**：以文件身份、内容版本和语言解析器版本为键。
2. **语法事实缓存**：保存 Import、声明、引用和调用事实。
3. **符号索引缓存**：保存声明到符号 ID 的映射。
4. **引用索引缓存**：保存引用到目标符号的解析关系。
5. **依赖快照缓存**：保存某次分析的关系结果和覆盖范围。

文件发生修改时：

- 仅重新解析变更文件；
- 更新该文件的声明、Import 和引用事实；
- 使受影响的符号解析结果失效；
- 对被删除或重命名的符号更新反向引用；
- 增量重建受影响的关系边；
- 对正在运行的旧版本分析结果进行版本校验，避免覆盖新结果。

应将解析和索引构建放在后台执行，支持取消、进度反馈、任务合并和过期任务丢弃。UI 线程只消费稳定的分析状态与结果。

## 7. Compose UI / UX 规划

所有界面采用 Jetpack Compose + Material 3，遵循新编辑器架构规范。

### 7.1 Class Import Dependency 入口

建议在编辑器 Class / Symbol 上下文操作中提供：

- Analyze Class Dependencies；
- View Incoming References；
- View Outgoing Dependencies；
- Refresh Dependency Snapshot。

入口应能明确显示当前选中的 Class，避免用户误以为分析的是整个文件中的所有符号。

### 7.2 分析结果界面

建议采用可切换的关系视图：

- **Overview**：目标 Class 信息、分析状态、关系数量、未解析数量；
- **Incoming**：上游导入与引用；
- **Outgoing**：下游导入与依赖；
- **Graph**：多层关系图；
- **Snapshot**：当前快照、历史快照及差异。

每条关系展示关系类型、源文件、成员名称、源码位置和解析状态。点击条目可跳转到对应源码位置。

### 7.3 关系图交互

关系图应支持：

- 以目标 Class 为中心；
- 上游和下游方向区分；
- 按关系类型筛选；
- 按模块 / 包分组；
- 展开和折叠节点；
- 限制展开深度和节点数量；
- 防止循环依赖造成无限展开；
- 节点详情与源码位置跳转；
- 对未解析、歧义和外部依赖使用明确的状态标识。

大型项目不应一次渲染全部关系节点。采用按需展开、分页/分组和视口可见节点渲染。

## 8. 性能、可靠性与正确性约束

- 不得将全项目源码拼接为一个大字符串进行搜索。
- 不得在 UI 线程执行全项目解析或符号索引构建。
- 不得将 ATS 语法节点直接当作已解析符号。
- 不得只依靠简单类名匹配来认定跨文件依赖。
- 不得将 Import、Type Reference、Method Call 混为同一种关系。
- 所有关系必须能够回溯到具体源码证据。
- 分析结果必须绑定文档版本和索引版本。
- 对缺少构建模型、依赖或语言信息的结果明确标注覆盖范围。
- 解析失败、文件读取失败和任务取消不能被表示为“没有依赖”。
- 索引和快照应有容量控制、失效策略及可恢复机制。

## 9. 测试与验收标准

### 9.1 语法事实测试

覆盖 Java / Kotlin 的：

- Import、Alias、静态 Import、通配符；
- Class / Interface / Enum / Object / Record；
- 继承、实现、泛型和嵌套类型；
- 构造、方法调用、字段和属性访问；
- 注解、扩展函数、委托属性；
- 同包引用、限定名和混合语言引用。

### 9.2 符号解析测试

- 同名不同包 Class；
- 同名不同模块 Class；
- Java / Kotlin 混合引用；
- Kotlin Import Alias；
- Java 静态导入；
- 方法重载；
- 嵌套类型；
- 缺少 classpath；
- 多候选歧义；
- 生成源码和外部依赖。

### 9.3 关系正确性测试

- 上游结果能够定位所有已知引用；
- 下游结果能够列出已知类型和成员依赖；
- Import 与实际调用分别统计；
- 关系边可以反向查询；
- 删除、重命名和移动文件后索引正确更新；
- 快照差异不会把纯位置变化误判为依赖变化。

### 9.4 增量与性能测试

- 单文件修改只触发必要的重解析；
- 多文件快速连续修改能够合并或取消过期任务；
- 大型项目首次索引和增量索引有独立性能指标；
- 结果查询不会触发不必要的全项目扫描；
- 分析取消、文件删除和项目关闭不会遗留任务或资源。

### 9.5 UI 测试

- 分析中、完成、部分完成、失败和取消状态；
- Incoming / Outgoing 切换；
- 关系类型过滤和多层展开；
- 源码跳转；
- 未解析和歧义状态展示；
- 大量节点下的滚动、折叠和交互性能。

**验收底线：** 结果可追溯、方向正确、关系类型准确区分、解析不确定性可见、增量更新不产生陈旧关系，并且不会阻塞编辑器主线程。

## 10. 分阶段实施路线

| 阶段 | 交付内容 | 完成标志 |
| --- | --- | --- |
| Phase 1 — Syntax Extraction | Java / Kotlin ATS 语法事实提取 | 能稳定提取 Import、声明、类型引用和调用位置 |
| Phase 2 — Symbol Index | 项目级 Class / Member 声明索引 | 能区分同名类并定位声明 |
| Phase 3 — Symbol Resolution | 跨文件符号解析 | 能解析常见 Import、类型引用和成员调用，并标记歧义 |
| Phase 4 — Dependency Index | 上游 / 下游关系索引 | 能双向查询并跳转源码 |
| Phase 5 — Snapshot | 快照、缓存和增量更新 | 修改源码后仅更新受影响关系 |
| Phase 6 — Compose Explorer | Class Import Dependency 分析界面和关系图 | 可筛选、展开、定位和查看状态 |
| Phase 7 — Advanced Analysis | 更完整的调用解析、构建模型和框架适配 | 提升重载、混合语言和动态框架场景的解析能力 |

## 11. 后续可扩展能力

在 Class Import Dependency 基础能力稳定后，可进一步扩展：

- Method Call Hierarchy：方法调用层级；
- Class Inheritance Hierarchy：继承与实现层级；
- Field / Property Usage：字段与属性使用追踪；
- Module Dependency Analysis：模块依赖分析；
- Package Dependency Analysis：包级依赖分析；
- Change Impact Analysis：修改影响范围分析；
- Circular Dependency Detection：循环依赖检测；
- Dependency Snapshot Diff：依赖快照差异；
- Symbol Rename Impact：符号重命名影响范围；
- Dead Reference / Unused Import Analysis：无效引用与未使用导入分析。

这些属于后续扩展，不应导致第一阶段偏离“以单个 Class 为中心，准确建立上下游依赖关系”的目标。

## 12. 与新编辑器架构的关系

本功能属于新编辑器的语言分析与源码索引能力：

- 语法解析复用新编辑器现有 ATS / Tree-sitter 语言解析基础设施；
- Java / Kotlin 语法适配与项目符号解析分层实现；
- 关系索引、快照和增量更新不依赖 Compose UI；
- UI 通过编辑器公共 API / 状态模型消费分析结果；
- 不复用根目录已废弃的旧 `editor/` 源码；
- 新模块归属与依赖方向以 [新编辑器架构与开发要求](NEW_EDITOR_ARCHITECTURE.md) 和仓库当前 Gradle 模块结构为准。

---

**维护规则：** 本文是未来开发计划。开始实施时，应先审计现有 ATS / Tree-sitter 解析器、Java / Kotlin 语言适配、项目文件索引和构建模型，复用现有能力并明确缺口；不得在未验证现有实现前重复建设解析器或虚构已经支持的解析能力。
