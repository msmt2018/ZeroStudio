# ZeroStudio LSP4J 协议状态机与悬浮交互规范文档

## 1. 概述与架构目标

本规范定义了 **ZeroStudio** 在 Android 竖屏手机（Compact `< 600dp`）与平板/桌面大屏（Expanded `>= 840dp`）上，基于 **Eclipse LSP4J (`org.eclipse.lsp4j`)** 与 **Jetpack Compose Material 3** 构建的完整 IDE 悬浮窗与嵌入式编码交互体系。

核心设计原则：
1. **零遮挡空间编排**：`textDocument/signatureHelp` 强制锚定在光标行**上方**，`textDocument/completion` 锚定在光标行**下方**，两者并发时不互相遮挡。
2. **闭环交互流**：`诊断列表浮层` → 点击条目平滑滚动并呼出 `诊断悬浮窗` → 点击 `More...` 无缝切换至 `快速修复弹窗 (CodeAction)`。
3. **移动端单手防迷失**：`Show Usages` 采用「单击下方 5 行只读预览 + 再次点击跳转」，`SelectionRange` 在原生复制菜单旁提供 `[ + 扩大选区 ]` / `[ - 缩小选区 ]`，`InlayHint` 支持点击实体化写入源码，`CodeLens` 在窄屏收拢至行号旁图标。

---

## 2. LSP4J 协议方法与 UI 组件映射矩阵

| 交互形态 | LSP4J 方法 / 通知 | 触发条件 | 竖屏手机 (Compact) | 桌面大屏 (Expanded) |
| :--- | :--- | :--- | :--- | :--- |
| **代码补全悬浮窗** | `textDocument/completion`<br>`completionItem/resolve` | 输入 `.` / 字母或 `Ctrl+Space` | 编辑器下方全宽/紧凑浮窗 + 可折叠 Doc 抽屉 | 光标下方双栏浮窗（左补全列表 + 右 Quick Doc） |
| **诊断悬浮窗** | `textDocument/publishDiagnostics` | 点击波浪线 / 列表条目 | 锚定在报错行下方，含 `More...` 与 `↑↓` | 锚定在报错行下方，含 `More...` 与 `↑↓` |
| **快速修复弹窗** | `textDocument/codeAction` | 点击 `💡` / `More...` | 紧凑动作列表 + 底部/弹窗 Diff 预览 | 左侧动作列表 + 右侧实时 Diff 预览 |
| **纯符号文档窗** | `textDocument/hover` | 长按符号 / `Ctrl+Q` | 顶部签名包名 + 中部滚动 KDoc + 底部 3 按钮 | 锚定浮窗 + 完整 KDoc 参数表 + 快捷键提示 |
| **参数签名气泡** | `textDocument/signatureHelp` | 光标位于 `(` 内 / `Ctrl+P` | **强制上方**紧凑气泡 + `1/4 ▲▼` 重载切换 | **强制上方**轻量化横条 + `1/4 ▲▼` 重载切换 |
| **内联重命名浮窗** | `textDocument/prepareRename`<br>`textDocument/rename` | 选中符号 → Rename (`Shift+F6`) | 符号上方迷你浮层 + 实时高亮多处引用 | 符号上方迷你浮层 + 实时高亮 + Preview 开关 |
| **符号引用预览窗** | `textDocument/references`<br>`textDocument/implementation` | Find Usages / `Ctrl+Alt+F7` | 上半分组列表 + 下半 5 行只读预览 | 宽体分栏浮窗 + 5 行预览 + Enter 跳转 |
| **诊断聚合列表** | `textDocument/publishDiagnostics` | 点击右上角 `× 2 ▲ 1` 角标 | 下拉列表按行号排序，点击直达诊断窗 | 右上角锚定下拉列表，点击联动诊断窗 |
| **Git Diff & CodeLens** | `textDocument/codeLens`<br>`git diff` Gutter | 点击行号色块或播放图标 | 顶部 `Diff \| Lens` 切换，CodeLens 收拢图标 | 行间 `3 usages \| Run Test` + 并排 Diff/Lens 浮窗 |
| **符号大纲与面包屑** | `textDocument/documentSymbol` | 点击面包屑 / `Ctrl+F12` | 顶部面包屑 + 实时过滤框 + 树状大纲 | 居中 File Structure 浮窗 + 实时过滤 |
| **调用与继承层级** | `textDocument/prepareCallHierarchy`<br>`callHierarchy/incomingCalls`<br>`callHierarchy/outgoingCalls` | 长按函数 → Call Hierarchy | 半屏 `ModalBottomSheet` + Incoming/Outgoing Tab | 锚定层级浮窗 + 树状折叠 + 右侧跳转 |
| **颜色选择器浮窗** | `textDocument/documentColor`<br>`textDocument/colorPresentation` | 点击源码色块方块 | 色块预览 + 色相/透明度条 + M3 预设色卡 | 紧凑调色盘浮窗 + 实时回写十六进制代码 |
| **选区智能扩展** | `textDocument/selectionRange` | 长按选中单词 (`Ctrl+W`) | 悬浮菜单旁 `[ - 缩小 ]` / `[ + 扩大选区 ]` 胶囊 | 行上方悬浮胶囊 + AST 层级指示器 |
| **行内幽灵与伴随栏** | `textDocument/inlayHint`<br>`textDocument/foldingRange`<br>Snippet `$1..$0` | 编辑态自动驻留 | 行内半透明标签 + Error Lens + 键盘上方动态栏 | 行内标签 + 行尾 Error Lens + 底部伴随栏 |
| **全局符号搜索窗** | `workspace/symbol`<br>`workspaceSymbol/resolve` | `Shift+Shift` / `Ctrl+T` / 搜索图标 | 顶部搜索框 + `All \| Class \| Func \| @Composable` 胶囊 | 双栏弹窗（左模块符号列表 + 右声明预览） |
| **全局诊断问题窗** | `workspace/diagnostic` | 点击工程问题面板 / `Alt+6` | 按 `:app` / `:core-lsp` / `:runtime` 分组与严重级筛选 | 底部停靠分栏（左工程问题树 + 右单键 Apply Fix） |
| **语义高亮与联动编辑** | `textDocument/documentHighlight`<br>`textDocument/linkedEditingRange` | 光标停留读写符号 / 成对标签 | `W/R` 读写计数条 + 成对标签实时镜像输入框 | 编辑器成对框选 + 右侧 `Document Highlights` 面板 |
| **格式化与导入整理** | `textDocument/formatting`<br>`textDocument/rangeFormatting` | `Ctrl+Alt+L` / `Ctrl+Alt+O` | 选项勾选 + 统一 Diff 预览 + `Selection \| Apply` | 双栏 Before / After Diff 预览 + 局部/全文件应用 |

---

## 3. 协议状态机 (LspOverlayState)

### 3.1 互斥与并发规则
为了避免移动端小屏出现多个浮窗叠压，状态机将浮层划分为 **3 个正交通道**：

1. **PrimaryOverlay (互斥主浮层通道)**：同一时间只允许存在 1 个主浮层：
   - `None`
   - `Completion(items, selectedIndex, resolvedDoc)`
   - `DiagnosticsHover(diagnostic, allInFile, currentIndex)`
   - `QuickFix(actions, selectedIndex, previewEdit)`
   - `QuickDoc(hover, signature, packageName)`
   - `InlineRename(range, currentText, searchComments)`
   - `ShowUsages(symbol, groupedLocations, selectedIndex)`
   - `DiagnosticsList(diagnostics)`
   - `GutterDiffOrCodeLens(mode, diffHunk, lenses)`
   - `DocumentOutline(symbols, filterQuery)`
   - `CallHierarchy(rootItem, direction, treeNodes)`
   - `ColorPicker(colorInfo, currentArgb)`
   - `WorkspaceSymbol(query, kindFilter, hits, selectedIndex)`
   - `WorkspaceDiagnostics(groups, severityFilter)`
   - `LinkedEditing(ranges, currentTag, wordPattern)`
   - `FormattingDiff(fileUri, diffLines, optimizeImports, edits)`
2. **AboveLinePill (行上方伴随气泡通道)**：
   - `SignatureHelp(signatures, activeSignature, activeParameter)` — 可与 `Completion` 并发，固定渲染在光标行上方。
   - `SelectionRangeBar(ranges, currentDepth)` — 在文本选中态时悬浮。
3. **InlineAndDockChannel (非浮窗常驻通道)**：
   - `inlayHints: List<InlayHint>`（支持点击通过 `WorkspaceEdit` 实体化）
   - `documentHighlights: List<DocumentHighlight>`（按 `Write` / `Read` / `Text` 区分底色）
   - `inlineErrorLens: Diagnostic?`（当前行或最近报错行的单行摘要）
   - `dockMode: ContextualBar | SnippetTabstops(index, total)`

### 3.2 关键状态流转

```text
[Idle]
  ├── 输入 '.' / 字母 ──────────────────► [Completion] (+ 可并发 [SignatureHelp])
  ├── 点击报错波浪线 ───────────────────► [DiagnosticsHover]
  │     └── 点击 "More..." ─────────────► [QuickFix] (返回键 ──► [DiagnosticsHover])
  ├── 点击右上角 "× 2 ▲ 1" ─────────────► [DiagnosticsList]
  │     └── 点击某条诊断 ───────────────► 滚动编辑器 + [DiagnosticsHover]
  ├── 长按无错符号 / Ctrl+Q ────────────► [QuickDoc]
  │     └── 点击 "Usages" ──────────────► [ShowUsages]
  │           ├── 单击条目 ─────────────► 更新下方 5 行预览
  │           └── 再次点击 / Open ──────► 跳转文件并关闭 → [Idle]
  ├── 触发 Rename (Shift+F6) ───────────► prepareRename → [InlineRename]
  │     └── 点击 Refactor ──────────────► apply WorkspaceEdit → [Idle]
  ├── 触发 Search Everywhere (Ctrl+T) ──► workspace/symbol → [WorkspaceSymbol]
  ├── 打开 Project Problems (Alt+6) ────► workspace/diagnostic → [WorkspaceDiagnostics]
  ├── 光标落入成对标签 ─────────────────► linkedEditingRange → [LinkedEditing]
  ├── 触发格式化 (Ctrl+Alt+L) ──────────► formatting/rangeFormatting → [FormattingDiff]
  └── 点击行内 InlayHint 标签 ──────────► 写入具名参数/类型 → 刷新 inlayHint
```

---

## 4. 暗色模式色彩与无障碍规范 (Material 3 Dark)

所有 LSP 浮窗严格采用 `DESIGN.md` 中的高对比度暗色 Token（禁止在深色背景使用低对比度前景或纯黑 `#000000`）：
- **浮窗表面层级**：编辑器底色 `surfaceContainerLowest (#0F0D13)` → 浮窗主体 `surfaceContainerHigh (#2B292F)` → 浮窗标题/底栏 `surfaceContainer (#211F24)`，边框 `outline (#948E9C)` / `outlineVariant (#494551)`。
- **高对比语法与状态 Token**：
  - 标识符/类型/LSP 协议标签：`#56CFE1` (`swatch-ice`)
  - 关键字：`#E86A42` (`swatch-coral`)
  - 数值/警告：`#E7C365` (`dark-tertiary`)
  - 选中高亮/激活参数：`#CFBCFF` (`dark-primary`) 搭配 `primaryContainer (#6750A4)`
  - 错误提示/Diff 删除：`#FFB4AB` (`dark-error`) 与 `errorContainer (#93000A)`

---

## 5. 补全早期 LSP 基础设施与服务监控规范 (`window/*` & `$/progress`)

除上述编辑器内悬浮窗外，ZeroStudio 的 LSP 基础设施层还包含以下全局服务面板与通知组件，均通过 `LanguageClient` 回调驱动：

1. **窗口通知与进度条 (`window/showMessage`, `window/showMessageRequest`, `$/progress`)**：
   - `WorkDoneProgressBegin` / `Report` / `End` 绑定至状态栏后台任务胶囊与通知抽屉。
   - `window/logMessage` 按 `MessageType`（Error / Warning / Info / Log）分级写入 LSP 控制台流。
2. **语言服务器生命周期管理 (`LspLanguageServices`)**：
   - 展示 `kotlin-lsp`、`clangd`、`rust-analyzer` 等多语言进程的运行状态、内存占用、Capabilities 开关（Completion / Hover / InlayHint / SemanticTokens）及一键重启按钮。
3. **嵌套定义预览窗 (`Peek Definition` / `textDocument/definition`)**：
   - 在大屏端支持直接在当前编辑器行间内嵌可折叠的只读子编辑器视图，避免破坏主编辑区上下文。

---

## 6. 扩展工作区与编辑增强协议契约 (`workspace/*` & `formatting`)

1. **全局符号搜索 (`workspace/symbol`)**：
   - 输入防抖 `150ms`，新请求发出时自动取消上一次未完成的 `CompletableFuture` (`$/cancelRequest`)。
   - 桌面端支持右侧声明只读预览；手机端采用单列高密度列表 + 底部 `Open` 确认跳转。
2. **工作区诊断 (`workspace/diagnostic`)**：
   - 按 Gradle 模块（`:app`、`:core-lsp`、`:runtime`）聚合，支持 `Error` / `Warning` 过滤与单键触发 `workspace/applyEdit` 修复。
3. **语义高亮与联动编辑 (`textDocument/documentHighlight` & `linkedEditingRange`)**：
   - `DocumentHighlightKind.Write` 使用主色容器底色，`Read` 使用冰蓝次级底色；`LinkedEditingRanges` 返回的成对区间在本地输入时同步镜像更新，校验 `wordPattern` 后再批量同步 `didChange`。
4. **格式化与导入整理 (`textDocument/formatting` & `rangeFormatting`)**：
   - 服务端返回的 `List<TextEdit>` 先在客户端生成 Diff 预览（`-` 删除行 / `+` 新增行），用户点击 `Apply` 或 `Selection` 后再原子提交到编辑器文档缓冲区。

