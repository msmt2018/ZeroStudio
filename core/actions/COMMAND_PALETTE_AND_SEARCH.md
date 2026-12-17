# Actions Command Palette 与模糊搜索引擎

> 状态：首版实现已进入 `refactor/actions-gallery-final`。本文描述代码接口和 Host 接入边界；CI 验证状态以对应 PR 的最新 Actions 运行结果为准。

## 1. 目标与边界

Command Palette 是所有可发现 Action 的统一入口。它不建立第二套命令定义、执行器或快捷键系统：

- `ActionDefinition` 仍是命令元数据的唯一来源。
- `ActionRegistry` / `ActionTreeSnapshot` 仍负责注册、上下文状态和可见性。
- `ActionSearchEngine` 负责纯 Kotlin 搜索、匹配和排序。
- `ActionHistory` 负责跨入口的使用历史契约。
- `ActionCommandPalette` 负责 Compose 模态 UI 和用户交互。
- `ActionInvoker` / `ActionDispatcher` 仍是执行链路；Palette 不直接调用 Handler。
- `ShortcutRegistry` 仍负责快捷键冲突检测和 Scope 解析。

快捷键基础设施现已独立到 `:core:shortcuts:core`、`:core:shortcuts:android` 与 `:core:shortcuts:compose`。ActionSearchEngine 仍属于 `:core:actions:core`，Command Palette UI 仍属于 `:core:actions:compose`；Actions 只通过 `ShortcutCommandId` 适配快捷键，不再拥有快捷键模型、注册表或平台 KeyEvent 映射。

## 2. 源码地图

| 文件 | 职责 |
|---|---|
| `core/.../model/ActionDefinition.kt` | Action 元数据：title、subtitle、description、aliases、keywords、pinyinInitials、surfaces、shortcuts |
| `core/.../search/ActionSearchEngine.kt` | 多字段索引投影、模糊匹配、匹配高亮位置、过滤和综合评分 |
| `core/.../search/ActionHistory.kt` | 历史契约、不可变快照、有界线程安全内存实现 |
| `core/.../shortcut/ActionCommandPaletteShortcut.kt` | Actions 专属的 Ctrl+Shift+P 命令适配器；基础注册表位于 `core/shortcuts` |
| `compose/.../components/ActionCommandPalette.kt` | 模态 UI、搜索输入、分类/Scope 筛选、匹配高亮、快捷键徽标和键盘导航 |
| `compose/.../keyboard/ActionCommandPaletteShortcut.kt` | 将注册的 Palette ActionId 路由到 Host 的打开回调 |
| `core/.../search/*Test.kt` | JVM 算法、历史排序和快捷键冲突测试 |
| `compose/src/androidTest/.../components/ActionCommandPaletteTest.kt` | Compose 搜索与分类过滤测试 |

## 3. 搜索文档模型

`ActionSearchDocument` 是从 ActionDefinition 与树位置创建的不可变搜索投影：

- **title**：主命令标题，最高文本权重。
- **aliases**：同义词、旧命令名、用户常用表达。
- **tags**：`ActionDefinition.keywords`，用于领域术语和功能标签。
- **categoryPath**：从 Group/Submenu 层级生成，例如 `Source Control › Git`。
- **subtitle / description**：解释性文本，权重低于标题。
- **ActionId**：稳定 ID，可用于熟悉命令 ID 的用户快速定位。
- **pinyinInitials**：显式拼音首字母，可由定义提供或 Host 注入 Provider。
- **scopes**：从该 Action 的 Shortcut 声明提取，用于作用域筛选。

`ActionDefinition.aliases` 与 `ActionDefinition.pinyinInitials` 是新增可选元数据，默认空集合，不影响既有调用方。keywords 保留为 tags，不强制将标签语义与别名混为一谈。

## 4. 匹配算法

### 4.1 查询处理

1. 限制查询长度最多 256 字符。
2. 去除首尾空白，并按非字母/数字边界拆分 token；标点符号不会成为必须匹配的独立 token。
3. 每个 token 必须至少命中当前命令的一个可搜索字段。
4. 每个 token 在所有字段中选择最高加权匹配。
5. 对每条命令汇总 token 分数，再加入历史和定义优先级。

这意味着 `git push` 可以分别命中标题/标签/分类中的字段，不要求两个词必须出现在同一个连续片段。

### 4.2 Fuzzy subsequence

对 query token 与候选字段执行顺序子序列匹配。查询字符必须按原顺序出现在候选文本中，但不要求相邻。

分数由以下信号组成：

- 字符覆盖率；
- 匹配位置的紧凑度；
- 连续字符奖励；
- 单词边界奖励；
- 前缀奖励；
- 完全相等奖励；
- 字符间隔惩罚。

字段权重默认值：

| 字段 | 权重 |
|---|---:|
| title | 100 |
| alias | 92 |
| pinyin | 90 |
| tag | 82 |
| category | 68 |
| subtitle | 54 |
| description | 38 |
| ActionId | 26 |

字段匹配分数归一化到 0..1 后乘以字段权重。权重由 `ActionSearchRanking` 注入配置，不固化在 Compose。

### 4.3 首字母和驼峰缩写

引擎从标题和分类路径提取词边界，生成 acronym 字段：

- `Git Commit & Push` → `gcp`
- `OpenDefaultFile` → `odf`
- `HTTPServerSettings` → `hss`

匹配 acronym 时，结果会把首字母位置映射回原始标题，以便 Compose 高亮。

### 4.4 中文拼音首字母

Core 不依赖 Android SDK、ICU 或特定拼音库，因此可继续在 JVM、桌面、测试和其它 Host 中复用。Android Compose 默认提供 ICU 实现，非 Android Host 可注入自己的 Provider 或使用显式元数据。

提供两种接入方式：

1. 定义元数据：`ActionDefinition(pinyinInitials = listOf("dksz"))`。
2. Compose 默认注入 `AndroidPinyinInitialsProvider`，使用 Android ICU 的 `Han-Latin` transliterator；Host 也可传入自定义 `ActionPinyinInitialsProvider` 替换默认实现。

示例：

```kotlin
val pinyinProvider = ActionPinyinInitialsProvider { text ->
    pinyinService.getInitials(text) // Host 自己选择拼音实现
}
val engine = ActionSearchEngine(pinyinInitialsProvider = pinyinProvider)
```

Core 会将 Provider 返回的缩写作为 pinyin 字段参与匹配。Android ICU 实现位于 `compose/search/AndroidPinyinInitialsProvider.kt`，Core 不硬编码不完整的中文字典，也不引入 Android 依赖。

## 5. 历史权重与时间衰减

`ActionHistory` 是跨入口共享的历史接口。它不与 Compose 生命周期绑定。

`ActionHistoryEntry` 至少记录：

- ActionId；
- invocationCount；
- lastUsedAtMillis。

默认历史分数：

```text
frequency = min(cap, ln(1 + invocationCount) * frequencyWeight)
age = max(0, now - lastUsedAtMillis)
recency = recencyWeight * exp(-ln(2) * age / halfLife)
historyScore = frequency + recency
```

默认参数：

- frequencyWeight = 5；
- frequencyCap = 18；
- recencyWeight = 18；
- halfLife = 7 days。

该模型同时体现重复使用频率和最近使用时间；随着时间增长，recency 以半衰期连续衰减，不会在某个时间点突然清零。频率分数封顶，避免一个历史高频命令永久压过更相关的新命令。

生产 Host 应实现持久化 `ActionHistory`（DataStore/Room/数据库均可），并在成功执行后记录。Toolbar、快捷键、菜单、自动化等入口必须使用同一历史源。Palette 不把“点击结果”伪装成成功执行，也不擅自记录成功历史。历史更新后递增 Palette 的 `historyRevision`，触发新快照参与排序。

`InMemoryActionHistory` 是线程安全、有界实现，适合预览、测试和短生命周期 Host；默认最多保留 2,000 个 Action。

## 6. 分类和 ShortcutScope 过滤

分类过滤使用完整路径精确筛选，例如：

```text
Source Control › Git
```

ShortcutScope 过滤复用现有层级语义。若某条快捷键声明 Scope 是 Application，活动 Scope 是其下属 Project/Editor，则该命令在该活动 Scope 中仍然适用。兄弟 Project/Editor Scope 不会互相泄漏。

没有快捷键声明的 Action 不会出现在特定 ShortcutScope 过滤结果中；选择 All scopes 时仍可正常搜索。

## 7. Compose 交互

`ActionCommandPalette` 提供：

- Dialog 模态窗口，宽度上限 760dp；
- 实时输入和匹配字符高亮；
- 分类路径 FilterChip；
- ShortcutScope FilterChip；
- 右侧快捷键 `ActionBadge`；
- Arrow Up / Arrow Down 移动当前结果；
- Enter 执行当前可交互结果；
- Escape 关闭；
- 不可见 Action 不进入索引；
- 不支持 COMMAND_PALETTE 的 Action 不进入索引；
- 父 Group/Submenu disabled 状态沿树向下传播；
- Action 正在 loading/progress 时不可执行。

Palette 只消费当前已解析的 `ActionTreeSnapshot`，不在 Composable 内调用 Handler evaluate，也不在 UI 层自行读取 Registry。

## 8. Ctrl+Shift+P Host 接入

Core 注册默认快捷键：

```kotlin
val registration = ActionCommandPaletteShortcut.register(shortcutRegistry)
when (registration) {
    is ShortcutRegistrationResult.Registered -> Unit
    is ShortcutRegistrationResult.Conflicted -> {
        // 展示冲突信息；不要覆盖现有快捷键
    }
    is ShortcutRegistrationResult.Duplicate -> Unit
}
```

Compose 焦点 Host 连接当前快照：

```kotlin
Box(
    Modifier.actionCommandPaletteShortcut(
        registrySnapshot = shortcutRegistrySnapshot,
        activeScope = activeShortcutScope,
        onOpen = { paletteVisible = true },
    ),
) {
    EditorContent()
    ActionCommandPalette(
        snapshot = actionTreeSnapshot,
        history = actionHistory,
        historyRevision = actionHistoryRevision,
        visible = paletteVisible,
        onDismissRequest = { paletteVisible = false },
        onAction = { node ->
            paletteVisible = false
            actionInvoker.invoke(node.definition, ActionSource.COMMAND_PALETTE)
        },
    )
}
```

上例中的状态、注册表、快照和 Invoker 均由 Host 创建和持有。生产代码应在 dispatch 成功回调处调用 `actionHistory.record(actionId)`，并更新 `actionHistoryRevision`。关闭 Host 时关闭 shortcut registration handle。

默认注册 Scope 是 `ShortcutScope.GLOBAL`。注册由 `ShortcutRegistry` 原子处理；若已有重叠 Scope 的 Ctrl+Shift+P，返回 Conflicted，不覆盖用户或功能快捷键。

## 9. 复杂度与性能

设可搜索命令数为 N，平均字段字符数为 L，查询字符总数为 Q，字段数量为 F：

- 文档构建：O(N × F)，由 Compose 对不可变树快照 remember。
- 单字段子序列匹配：O(L + Q)。
- 一次查询：O(N × F × (L + Q))，之后对匹配结果排序 O(M log M)，M 为命中数。
- 历史快照：O(H)，H 受内存实现的 maximumEntries 限制。
- 匹配高亮：只为结果保留标题命中位置，不创建 Compose AnnotatedString 直到对应行实际组合。

Actions 注册表通常远小于全文索引规模。若后续出现数万条插件命令，可在不改变公开 API 的情况下增加预编译字段索引、前缀倒排表或分段检索；当前实现不引入 Trie/数据库依赖，避免对普通 IDE 命令规模过度设计。

## 10. 验证范围

Core JVM tests 覆盖：

- `gcp` → `Git Commit & Push`；
- CamelCase 和部分字符匹配；
- aliases/tags/category path；
- 注入式和显式拼音首字母；
- 历史频率排序；
- 历史时间衰减；
- ShortcutScope 祖先匹配；
- 分类 + Scope 组合过滤；
- 有界历史和频率累计；
- Ctrl+Shift+P 注册及冲突不覆盖。

Compose instrumentation tests 覆盖：

- acronym 搜索和命令回调；
- 分类路径过滤；
- Android ICU 中文拼音首字母默认接入。

这些测试源码存在不代表 CI 已通过。验收必须等 exact-head Actions Core JVM test、Compose 编译与 instrumentation workflow 完成。


快捷键注册现由独立 `:core:shortcuts:core` 提供。精确冲突会拒绝注册；Chord 前缀遮蔽作为 `Registered.warnings` 返回，并可通过 `ShortcutRegistry.auditConflicts()` 获取完整审计。Actions 仅将 `ActionId` 映射为 `ShortcutCommandId`，不再持有按键模型或平台映射器。

独立快捷键层现在同时提供 Android KeyEvent/USB HID 适配与 Desktop JVM AWT/Swing 适配；Compose 层通过 ShortcutBadge、ShortcutKeymapHudHost 和 ShortcutRecorder 提供平台 UI。纯 JVM core 不依赖 Android 或 AWT。

快捷键独立模块现在包含 `:core:shortcuts:desktop` 的 AWT/Swing 适配；Compose 层提供独立的 `ShortcutBadge`、`ShortcutKeymapHudHost` 与 `ShortcutRecorder`。自定义物理键盘布局支持按键、左右修饰键和虚拟文本映射，并可持久化当前布局选择。

注册新快捷键时只对新绑定与现有绑定做线性前缀审计，避免每次注册都执行全表 O(n²) 检查；完整冲突报告仍可按需通过 auditConflicts 获取。

ShortcutKeymapHudHost 的上下文面板现在可由宿主按 Action 状态过滤不可用命令，并对 Ctrl 与 Cmd 同时按住的情况保持正确的显示/释放状态。
