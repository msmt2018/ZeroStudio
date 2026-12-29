# ZeroStudio AI Agent — 完整 UI/UX 设计与交互规范

> 面向原生 Android IDE（Jetpack Compose Material 3 + Adaptive Layout）的嵌入式 AI Agent 子面板完整设计规范。融合 **Zinc & Amber** 工程仪器级视觉语言、**Android Studio Gemini Agent Mode** 批改与审批流、以及 **Cursor** 全量高阶编程工作流（Worktrees、Canvases、`/multitask`、MCP、Providers 协议映射、模型调参、`.cursor/` 治理）。

---

## 1. 架构定位：嵌入式 IDE 子面板（非独立 App）

1. **宿主集成而非独立应用**：ZeroStudio AI Agent 是 Android IDE 编辑器右侧/底部的**嵌入式子面板（Embedded Tool Window）**，因此**禁止在 Compact 竖屏模式中使用侧滑抽屉（`ModalNavigationDrawer`）或顶部/底部 Tab 切换栏**。
2. **宿主上下文顶栏（IDE Host Context Bar）**：
   - 左侧展示当前激活文件、光标行号与 Worktree 分支状态（如 `MainActivity.kt :42 · Worktree: feat...`），附带状态指示圆点。
   - 右侧固定 **`Editor` 折叠按钮**（`v Editor`），点击即刻收起 AI 子面板并回到代码编辑器。
3. **静态子面板头部（Static Sub-Panel Header）**：
   - 每个子面板仅展示自身的静态主标题与技术副标题（如 `AI Chat` / `claude-3.7 · T=0.2`），不内置跨面板切换下拉框；子面板之间的跳转由宿主 IDE 工具栏统一调度。
   - 右侧保留该子面板专属的高频动作按钮（如 `8.4k` Context Sheet 触发器、`+ MCP`、`+ Custom`、`Sync`、`settings.json`）以及明暗主题切换按钮。
4. **双端自适应（Compact vs Expanded）**：
   - **竖屏手机（Compact `< 600dp`）**：单栏垂直流布局，触控目标不低于 `48dp × 48dp`（视觉控件 `36–40dp` 配合外边距补足热区），底部 Composer 固定吸底。
   - **平板 / 折叠屏大屏（Expanded `>= 840dp`）**：四栏工程工作台（`72dp` Navigation Rail + `280dp` Sessions/Worktrees 列表 + `flex-1` 主交互区 + `320dp` 可折叠 Context Inspector）。

---

## 2. 视觉语言与设计令牌（Zinc & Amber）

### 2.1 设计原则
- **克制的工程仪器感（Calm Engineering Instrument）**：拒绝紫蓝渐变、纯黑死黑背景与消费级聊天大圆角气泡；使用中性 **Zinc** 灰阶与单一 **Amber** 琥珀色强调，降低长时间审阅代码与 Diff 的视觉疲劳。
- **WCAG AA 对比度硬性约束**：深色模式下所有可读标签与次要状态统一使用 `ink-secondary`（`#A1A1AA`，对比度 >= 4.5:1），禁止将弱灰 `#71717A` 用于关键交互文本。

### 2.2 色彩令牌（Color Tokens）

| 语义角色 | Material 3 映射 | Dark (`#18181B`) | Light (`#F4F4F5`) | 用途说明 |
| :--- | :--- | :--- | :--- | :--- |
| `canvas` | `background` | `#18181B` | `#F4F4F5` | 主画布、对话时间轴底色 |
| `raised` | `surface` | `#202024` | `#FFFFFF` | 卡片底、代码块底、Review Changes 面板、Composer 底 |
| `elevated` | `surfaceVariant` | `#27272A` | `#EDEDEF` | 栏头、Chips、输入框背景、次级按钮底 |
| `ink` | `onBackground` / `onSurface` | `#FAFAFA` | `#18181B` | 主标题、正文、代码主色 |
| `ink-secondary` | `onSurfaceVariant` | `#A1A1AA` | `#52525B` | 次要说明、时间戳、次级按钮文字 |
| `border` | `outline` | `#3F3F46` | `#D4D4D8` | `1dp` 细线分割与卡片描边 |
| `amber` | `primary` | `#D6A24A` | `#8A5A12` | 主操作按钮（`Send`/`Accept`）、Active 态、Worktree 高亮 |
| `on-amber` | `onPrimary` | `#18181B` | `#FFFFFF` | 琥珀主按钮前景色 |
| `success` | Extended `success` | `#65A982` | `#28734A` | Diff 新增行数 (`+14`)、`Keep`、Tool Calling 标签、已连接状态 |
| `warning` | Extended `warning` | `#D6A24A` | `#8A5A12` | `Waiting Review` 状态、Deep Reasoning 标签 |
| `error` | `error` | `#E07878` | `#B42318` | Diff 删除行数 (`-3`)、`Undo`、Denylist、`vLLM (401)` 告警 |

### 2.3 排版与圆角体系
- **UI 字体 (`Roboto`)**：`title-md` (`16sp/24sp`, Medium)、`body-md` (`14sp/20sp`, Regular)、`body-sm` (`12sp/16sp`, Regular)、`label-lg` (`14sp/20sp`, Medium)、`label-md` (`12sp/16sp`, Medium)。
- **代码与元数据字体 (`JetBrains Mono`)**：`code` (`13sp/20sp`, Regular)、`code-sm` (`12sp/16sp`, Medium, `tabular-nums`)。
- **圆角体系**：`compact = 8dp`（按钮、Chips、输入框、下拉选择器）、`standard = 12dp`（Diff 代码块、Review Changes 卡片、模型/设置卡片、Composer 容器）、`prominent = 16dp`（BottomSheet / 弹窗）。

---

## 3. 五大核心子面板功能与交互规范

### 3.1 AI Chat（对话、批改与复合输入）
1. **对话时间轴与检查点（Checkpoints）**：
   - 用户消息附带上下文引用 Chips（`@MainActivity.kt`、`@LSP (2)`），底部提供 `Checkpoint #2` 的 **`Restore`**（回滚工作区快照）与 **`Fork`**（分叉新会话）快捷入口。
   - Agent 回复头部显示模型 ID、Token 消耗与 **`Waiting Review`** 状态徽章；内联 Diff 代码块支持一键 `Copy`。
2. **Review Changes 批改面板**：
   - 头部显示 `Review Changes (3)`，右侧提供 **`AI Commit`**（自动生成规范提交信息）、**`Accept`**（全部采纳）与 **`Reject`**（全部拒绝）。
   - 单文件行展示文件名、`+14 -3` 行数统计，以及单文件 **`Keep`** / **`Undo`** 操作。
   - 面板底部内置**内联批改意见输入框**（`输入批改意见，如：改用 StateFlow...` + **`批改`** 按钮），支持对当前变更集直接追加定向重构指令，无需重新描述上下文。
   - 卡片下方提供快捷动作条：`Copy`、`Regenerate`、`Canvases`、`Run Gradle`。
3. **底部复合输入区（Composite IDE Composer）**：
   - 顶部横向可滚动 `@` 引用条：`@Files`、`@Past Chats`、`@Linter (2)`、`@Docs`、`@Git`。
   - 多行输入框提示：`Ask Agent... @file, @linter, /multitask, /automate`。
   - 底部控制行（从左到右）：
     - **智能体模式选择器（Agent Mode）**：`Agent / Plan / Ask / Debug` 下拉选择，紧邻思考深度控制。
     - **思考深度选择器（Thinking Depth）**：`High · 8k`（支持切换 `Off / Low · 2k / Medium · 4k / High · 8k`）。
     - **语音输入 & 附件按钮**：支持语音指令与图片/日志附件。
     - **发送主按钮（`Send`）**：琥珀色高对比度主按钮。

### 3.2 Agents & MCP（并发工作树、画布、技能与协议扩展）
1. **Worktrees, Canvases & Cloud（`Multi-root (2)`）**：
   - **Git Worktree 隔离并发**：展示当前活跃工作树（如 `Worktree #1 (feat/splash)`、`Step 3/4`、`Isolated branch · 2 Repos · 1-Click Merge`）。
   - **Cloud & Multiplayer Agents**：`Slack @Cursor · Self-Hosted / E2B / Vercel`（`Live Apps`）。
   - **Canvases & Compose Design**：`Architecture Graph · UI Picker` 开关。
2. **Skills, /Commands & Hooks（`.cursor/`）**：
   - `/multitask & /automate`（异步子智能体编排与定时/自动化触发器）。
   - `/fix-crash & /summarize`（Logcat + LSP 快速修复与上下文压缩）。
   - 规则与钩子状态：`hooks.json · rules/*.mdc · environment.json`（`On`）。
3. **MCP, Origin Bots & CLI（`4 Active`）**：
   - 本地 `stdio` 服务：`android-adb-mcp · gradle-mcp`（`stdio · 10`）。
   - 远程 `SSE/HTTP` 服务：`github-mcp · context7-docs`。
   - 审查机器人：`Bugbot · Security Rollouts`（`PR Audit`）。
   - 终端无头模式：`cursor-agent CLI · TS/Py SDK`（`Headless`）。

### 3.3 Providers & Protocols（大模型供应商、协议映射与移动网络）
1. **多供应商状态栏**：横向切换 `Anthropic`、`Gemini`、`OpenAI`、`vLLM (401)`（异常状态以红色边框与状态码明确警示）。
2. **协议与鉴权配置**：
   - `Protocol Family`（`Anthropic Messages v1` / `OpenAI Chat Completions` / `Gemini GenerateContent` / `Custom OpenAI-Compatible`）。
   - `Auth Method`（`x-api-key Header` / `Bearer Token` / `Query Param`）。
   - `API Base URL`、`Chat Endpoint`、Models Endpoint。
   - **Android Keystore Encrypted** 密钥输入框与 **`Test`** 连通性测试（显示延迟与可用模型数，如 `Messages v1 · 142ms · 6 models`）。
3. **API Mapping & Fallback**：
   - **Prompt Caching (Ephemeral)**：自动为 `system` 与 `AGENTS.md` 注入 `cache_control`。
   - **Strip Unsupported Params**：自动为 `o3` / `DeepSeek R1` 等推理模型剔除 `temperature` 等不兼容参数。
   - **Fallback Provider on 429 / 5xx**：限流或服务端异常时自动降级切换至备用供应商（如 `Google Gemini (gemini-2.5-pro)`）。
4. **Mobile Network & Retry**：
   - `Stream Mode`（`SSE (HTTP/2)` / `HTTP/1.1`）、`Timeout (ms)`（`60000`）、`Follow System HTTP Proxy`（`127.0.0.1:7890 · TLS Verify`）与 **`Save & Sync Models`** 主按钮。

### 3.4 Models & Tuning（模型路由与精细调参）
1. **检索与能力过滤**：关键词搜索框 + 能力筛选 Chips（`Auto Mode`、`All (18)`、`Tool-Use`、`Reasoning`）。
2. **模型卡片与参数调优**：
   - 头部显示模型名、`Default` 徽章、启用复选框、供应商/上下文窗口/最大输出（如 `Anthropic · 200k ctx · 64k out`）。
   - 能力标签：`Tool Calling`、`Reasoning`、`Vision`、`JSON Schema`。
   - 展开调参区：`Assigned Role`（`Default Agent / Chat` / `Inline Edit` / `Tab Completion` / `Commit Message`）、`Temperature`（`0.2`）、`Top-P`（`0.95`）、`Max Output`（`16384`）、`Thinking Budget`（`8192`）、`Structured JSON Schema` 开关。

### 3.5 Agent Settings（安全护栏、工具链、索引与隐藏标志）
1. **Privacy & Agent Guardrails（`Zero Retention`）**：
   - `Auto-Run / Yolo Policy`（`Allowlist Only (Safe)` / `Ask Every Time` / `Full Auto`）。
   - `Allowlist`（`./gradlew test, git`）与红色高亮 `Denylist`（`rm -rf, --force`）。
   - `Delete File Protection & Shadow Workspace`（删文件审批 + 后台 Linter 预检）。
   - `Remote Control (iOS) & Voice Chat`。
2. **Android & Gradle Toolchain（`LSP4J + ADB`）**：
   - `Iterative Lint & Gradle Loop`（自动修复 LSP 报错并执行 `./gradlew assembleDebug`）。
   - `Logcat & Design Mode Picker`（设备截屏 + UI 组件拾取）。
3. **Indexing, @Docs & Memories（`+ Add Doc`）**：
   - `Codebase RAG + Multi-root`（`1,240 files · 48k chunks · 2 Repos`）。
   - `.cursor/ Rules, Hooks & Memories`（`rules/*.mdc + hooks.json (6 Memories)`）。
   - `.cursorignore` vs `.cursorindexingignore` 双规则编辑器（如 `local.properties, *.jks, .env | index-ignore: build/`）。
4. **Tab, Network & JSON Flags（`Diagnostics`）**：
   - `Diff Review Mode`（`Unified Inline` / `Side-by-Side`）、`Checkpoints` 上限（`20`）。
   - `Tab Partial Accepts & Auto-Save`（映射 `shouldAutoSaveNonDirtyFiles`、`usePreviewBox`）。
   - `HTTP/1.1 Compatibility Mode`（代理 / VPN 流式降级兼容，实时显示 API 延迟）。

---

## 4. 控件尺寸、颜色与位置精确规格表（Exact Geometry & Styling）

> 所有尺寸以 Android `dp` / `sp` 为单位；Compact 视口基准宽度 `390dp`，Expanded 视口基准宽度 `1280dp`。

### 4.1 顶栏与嵌入式导航骨架

| 控件 | 位置与对齐 | 尺寸（宽 × 高 / 内边距） | 背景 / 描边 / 圆角 | 文字与图标色（Dark / Light） |
| :--- | :--- | :--- | :--- | :--- |
| **宿主上下文栏** (`IdeHostContextBar`) | 面板最顶部 Sticky，左文右按钮 | 宽 `100%` × 高 `32dp`，`padding(12dp, 6dp)` | 背景 `raised`，底边 `1dp border` | 状态点 `8dp` 圆形 `amber`；文本 `ink-secondary` (`12sp` Mono) |
| **`Editor` 折叠按钮** | 宿主栏最右侧，`CenterVertically` | 视觉高 `26dp`（热区 `48dp`），`padding(10dp, 4dp)` | 背景 `elevated`，描边 `1dp border`，圆角 `8dp` | 图标 `14dp` `ink-secondary`；文字 `ink` (`12sp` Medium) |
| **静态子面板头部** (`StaticSubPanelHeader`) | 宿主栏正下方，左标题右动作 | 宽 `100%` × 高 `56dp`，`padding(12dp, 10dp)` | 背景 `canvas`，底边 `1dp border` | 主标题 `ink` (`16sp` Medium)；副标题 `ink-secondary` (`12sp` Mono) |
| **Context Token 胶囊** (`8.4k`) | 头部右侧（主题按钮左侧 `8dp`） | 高 `32dp`，`padding(10dp, 6dp)` | 背景 `elevated`，描边 `1dp border`，圆角 `8dp` | 图标 `14dp` `amber`；数字 `ink` (`12sp` Mono `tnum`) |
| **主题切换按钮** | 头部最右侧 | 视觉 `36dp × 36dp`，触控热区 `48dp × 48dp` | 透明背景，无边框，圆角 `8dp` | 图标 `18dp` `ink-secondary` |

### 4.2 AI Chat 与 Review Changes 批改区

| 控件 | 位置与对齐 | 尺寸（宽 × 高 / 内边距） | 背景 / 描边 / 圆角 | 文字与图标色（Dark / Light） |
| :--- | :--- | :--- | :--- | :--- |
| **用户消息气泡** | 时间轴右对齐，最大宽 `88%` | `padding(12dp)`，内部控件间距 `8dp` | 背景 `raised`，描边 `1dp border`，圆角 `12dp` | 正文 `ink` (`14sp/20sp`)；Chips `elevated` + `ink-secondary` |
| **Checkpoint 操作行** | 用户气泡右下角下方 `4dp` | 行高 `20dp`，项间距 `10dp` | 无背景 | `Checkpoint #2` `ink-secondary`；`Restore` `amber`；`Fork` `ink-secondary` |
| **内联 Diff 代码块** | Agent 回复中流式嵌入 | 宽 `100%`，头高 `30dp`，代码区 `padding(12dp)` | 整体 `raised` + `1dp border`，头栏 `elevated`，圆角 `12dp` | `+` 行 `success`；`-` 行 `error`；普通行 `ink` (`13sp/20sp` Mono) |
| **Review Changes 卡片** | Agent 回复下方 | 宽 `100%`，`padding(12dp)`，内部行间距 `10dp` | 背景 `raised`，描边 `1dp border`，圆角 `12dp` | 标题 `ink` (`14sp` Medium) |
| **批量操作按钮** (`AI Commit` / `Accept` / `Reject`) | Review 卡片头部右侧，`6dp` 间距 | 高 `28dp`，`padding(8dp, 5dp)` | `Accept`: `amber` 底/`on-amber` 字；其余 `elevated` + `1dp border`，圆角 `8dp` | `Accept` `on-amber`；`AI Commit` `ink`；`Reject` `ink-secondary` |
| **单文件批改行** | Review 卡片中部列表 | 每行高 `>= 32dp`，左文件名右统计+操作 | `1dp border` 顶部分割，无额外描边 | `+14` `success`；`-3` `error`；`Keep` `success`；`Undo` `error` |
| **内联批改意见输入行** | Review 卡片最底部 | 输入框高 `36dp` (`weight(1f)`) + `批改` 按钮高 `32dp` | 输入框 `canvas` 底 + `1dp border`（聚焦 `amber`），圆角 `8dp` | 提示词 `ink-secondary`；`批改` 按钮文字 `amber` |

### 4.3 底部复合输入区（Composite IDE Composer）

| 控件 | 位置与对齐 | 尺寸（宽 × 高 / 内边距） | 背景 / 描边 / 圆角 | 文字与图标色（Dark / Light） |
| :--- | :--- | :--- | :--- | :--- |
| **`@` 引用快捷条** | Composer 最顶部，横向滚动 | 行高 `32dp`，Chip 间距 `6dp` | `elevated` 底 + `1dp border`（`@Linter` 错误态用 `error` 半透明描边），圆角 `8dp` | 常规 `ink-secondary`；`@Linter (2)` `error` |
| **多行 Prompt 输入框** | Composer 容器上部 | `1–4` 行自适应（`40dp–104dp`） | `raised` 底，无独立边框 | 输入文本 `ink` (`14sp`)；Placeholder `ink-secondary` (`12sp`) |
| **Agent Mode 选择器** (`Agent / Plan / Ask / Debug`) | 底部控制行最左侧 | 高 `30dp`，`padding(10dp, 5dp)`，右距 Thinking `6dp` | `elevated` 底 + `1dp amber/60%` 描边，圆角 `8dp` | 文字与下拉箭头 `amber` (`12sp` Medium) |
| **Thinking Depth 按钮** (`High · 8k`) | 紧邻 Agent Mode 右侧 `6dp` | 高 `30dp`，`padding(10dp, 5dp)` | `elevated` 底 + `1dp border`，圆角 `8dp` | 文字 `ink` (`12sp` Mono) |
| **语音 & 附件图标** | Thinking Depth 右侧 `4dp` 间距 | 图标 `18dp`，热区 `36dp × 36dp`（可扩展至 `48dp`） | 透明底 | 语音 `amber`；附件 `ink-secondary` |
| **`Send` 主按钮** | 底部控制行最右侧 | 最小 `68dp × 36dp`，`padding(14dp, 8dp)` | 背景 `amber`，无边框，圆角 `8dp` | 文字 `on-amber` (`14sp` Medium) |

### 4.4 配置类子面板卡片与表单控件（Agents / Providers / Models / Settings）

- **外层分组卡片（Section Card）**：宽度 `100%`，`padding(12dp)`，卡片间距 `12dp`，背景 `raised`，描边 `1dp border`（选中默认模型或激活状态时描边切换为 `1dp amber`；异常状态如 `vLLM (401)` 使用 `1dp error`），圆角 `12dp`。
- **内嵌表单输入框 / 键值框**：宽度 `100%`（双列并排时各 `weight(1f)`，列间距 `8dp`），高度 `36dp–40dp`，背景 `canvas`，描边 `1dp border`，圆角 `8dp`，字号 `12sp` `JetBrains Mono`。
- **能力与状态标签（Capability Badges）**：高 `22dp`，`padding(8dp, 3dp)`，圆角 `6dp`，`Tool Calling` 使用 `success` 描边与文字，`Deep Reasoning` 使用 `amber` 描边与文字，其余使用 `border` + `ink-secondary`。

---

## 5. UX 状态切换与行为切换矩阵（State & Behavior Transitions）

### 5.1 Agent Mode 行为切换（底部 Composer 左侧选择器）

| 模式 | 角色定位 | 上下文自动挂载 | 工具权限与输出形态 |
| :--- | :--- | :--- | :--- |
| **`Agent`（默认）** | 全自动编码智能体 | `@Files` + `@LSP` + `AGENTS.md` | 允许跨文件编辑、Worktree 隔离、终端/Gradle 执行；输出含 `Execution Plan` 与 `Review Changes` 批改卡片 |
| **`Plan`** | 架构规划师（只读） | 全库 RAG + 多根索引 | **禁用文件写入与终端修改**；仅输出分步实施计划、受影响文件清单与 `Canvases` 依赖图 |
| **`Ask`** | 轻量代码问答 | 当前光标文件 / 选中片段 | 隐藏 `Review Changes` 与命令审批卡，仅保留文本解释与可复制代码片段，最大化响应速度 |
| **`Debug`** | 故障排查专精 | 自动注入 `@Linter` + `@Logcat` | 优先解析堆栈异常、生成最小化修复 Diff，并自动附带 `Run Gradle` / `ADB` 验证按钮 |

### 5.2 Thinking Depth 思考深度切换（紧邻 Agent Mode）
- **交互方式**：点击 `High · 8k` 循环切换或长按/点击下拉选择 `Off (0)` → `Low · 2k` → `Med · 4k` → `High · 8k`。
- **行为联动**：实时更新请求体 `thinking.budget_tokens`，并在头部副标题或请求前预览预估推理耗时；当切换至不兼容 `temperature` 的推理模型（如 `DeepSeek R1` / `o3`）时，Providers 层的 `Strip Unsupported Params` 自动剥离温度参数，防止接口报错。

### 5.3 Review Changes 批改状态机
1. **`Pending`（待批改）**：Agent 完成写入后进入，头部显示 `Waiting Review` 琥珀色徽章，`Review Changes (N)` 列出全部变更文件。
2. **`Keep` / `Undo`（单文件裁决）**：点击单行 `Keep` 将该文件标记为已采纳（绿色锁定）；点击 `Undo` 立即回滚该文件至编辑前快照，行文字置灰（`ink-quiet`）并更新未决计数。
3. **`Inline 批改`（定向二次迭代）**：用户在底部输入框填写局部修改意见（如 `改用 StateFlow`）并点击 **`批改`**，系统将当前 Diff 与批改意见打包为增量上下文发起下一轮 Turn，保留原有 `Checkpoint` 以便随时回退。
4. **`Accept` / `Reject` / `AI Commit`（全局裁决）**：`Accept` 一键落盘所有变更并激活 `AI Commit` 自动生成 Conventional Commit 信息；`Reject` 整体回滚至 `Checkpoint #N`。

### 5.4 子面板切换与键盘避让行为
- **Compact 模式子面板切换**：由宿主 IDE 工具栏触发，**不使用侧滑抽屉或内部 Tab**；切换时保持 `IdeHostContextBar` 固定，仅替换下方内容区。
- **软键盘（IME）联动**：Composer 绑定 `Modifier.imePadding()`，键盘弹出时 Composer 平滑上移贴合键盘顶部，同时 `LazyColumn` 自动保留底部内容可见性，避免遮挡最新一条 `Review Changes` 卡片。
- **Provider 异常降级切换**：当主供应商返回 `401` 或 `429 / 5xx` 时，顶部胶囊立即切为红色 `error` 描边并显示状态码，若开启 `Fallback Provider`，下一条请求自动无感切换至备用供应商并在消息元数据中标注实际响应模型。

---

## 6. 动效、动画与触觉反馈规范（Motion, Animation & Haptics）

### 6.1 Material 3 缓动曲线与时长基准

| 动画场景 | 缓动曲线（Easing） | 时长（Duration） | Compose API 规范 |
| :--- | :--- | :--- | :--- |
| **子面板展开 / 收起（相对 IDE 编辑器）** | `EmphasizedDecelerate` (`0.05, 0.7, 0.1, 1.0`) / `EmphasizedAccelerate` (`0.3, 0.0, 0.8, 0.15`) | 展开 `300ms` / 收起 `200ms` | `AnimatedVisibility`（`slideInHorizontally` + `fadeIn`） |
| **Context Inspector `ModalBottomSheet`** | `EmphasizedDecelerate` | `300ms` | M3 `ModalBottomSheet` 默认物理弹簧 + 遮罩 `alpha` 渐显（`0f → 0.52f`） |
| **子面板内容切换** | `FastOutSlowInEasing` | `200ms` | `AnimatedContent`（`fadeIn(200ms) + slideInVertically { it / 16 }`） |
| **明暗主题切换（Zinc Dark ↔ Light）** | `FastOutSlowInEasing` | `220ms` | `animateColorAsState` 对 `canvas`、`raised`、`ink`、`amber` 平滑插值 |
| **模型卡片 / 批改面板高度变化** | `Spring.StiffnessMediumLow`, `DampingRatioNoBouncy` | 物理驱动（约 `250ms`） | `Modifier.animateContentSize()` |
| **流式思考呼吸指示器** | `LinearEasing` / `FastOutSlowInEasing` | `900ms` 往复 | `rememberInfiniteTransition` 驱动 `alpha` (`0.35f ↔ 1.0f`) |
| **单文件 Keep / Undo 行状态过渡** | `FastOutSlowInEasing` | `150ms` | `animateColorAsState` + `animateFloatAsState`（置灰 `alpha = 0.55f`） |

### 6.2 微交互与触觉反馈（Haptic Feedback）
- **轻触微震（`TextHandleMove`）**：切换 `Agent Mode`、点击循环切换 `Thinking Depth`、点击 `@` 引用快捷 Chip 注入上下文时触发。
- **确认强震（`LongPress`）**：执行 `Accept` 全部批改、`Undo` / `Reject` 回滚代码、`Restore` Checkpoint、以及 `Save & Sync Models` 时触发，强化不可逆或高影响操作的安全感知。
- **禁用过度动效**：列表滚动与代码 Diff 渲染期间**禁止**对每行代码施加逐行入场动画，确保在 120Hz 高刷屏与大 Diff 场景下保持零掉帧的工程级跟手度。

