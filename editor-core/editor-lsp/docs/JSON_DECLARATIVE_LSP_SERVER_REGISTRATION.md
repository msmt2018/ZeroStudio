# ZeroStudio editor-lsp：JSON 声明式 LSP 服务器注册与发现设计

> 文档类型：模块级架构设计与实施规范  
> 适用模块：`:editor-core:editor-lsp`  
> 协议实现：Eclipse LSP4J 1.0.0  
> 配置格式：JSONC（JSON with comments，文件扩展名仍为 `.json`）  
> 状态：设计基线；本文不表示下述所有功能已经实现或通过 CI。

## 1. 目标与范围

本设计定义 ZeroStudio 如何通过 JSON 声明式配置发现、校验、注册、启动、连接、初始化和管理外部 LSP 服务器。用户只需要放置或导入一个服务器定义文件，编辑器 Host 即可根据文件扩展名、语言 ID、项目根目录和连接策略选择服务器，并使用现有 LSP4J 客户端建立标准 LSP 会话。

本阶段只实现 JSON/JSONC，不同时引入 TOML、YAML、Lua。其他格式将来如有需求，应先转换为本设计定义的规范化 JSON 模型，不得为不同格式创建不同的运行时注册机制。

目标能力：

- 服务器定义文件的多来源发现：应用内置预设、用户全局目录、项目级目录、SAF 导入。
- 文件名作为稳定服务器 ID，配置正文不得覆盖 ID。
- JSONC 解析、严格类型校验、大小限制、错误隔离和原子保存。
- 根据扩展名及语言 ID 匹配服务器，处理多个服务器声明同一扩展名的冲突。
- 支持 AUTO、PROCESS、SOCKET 三种连接策略。
- 复用当前 LSP4J Launcher、TransportFactory、SessionFactory、SessionManager 和 SessionRegistry。
- 将项目工作区路径转换为服务器真正可访问的 file URI。
- 管理服务器启动、初始化超时、停止、崩溃、重启和状态事件。
- LSP 服务器统一通过 ZeroStudio Terminal 的 Linux RootFS 后端执行（PRoot / proroot；具备真实 root 与隔离挂载能力后才可启用 chroot），不依赖 Termux。
- 对命令执行、配置导入、环境变量、工作目录和网络监听进行安全控制。

非目标：

- 本阶段不实现 LSP 协议或 JSON-RPC 编解码；必须使用 Eclipse LSP4J。
- 本阶段不提供 TOML/YAML/Lua 解析。
- 不承诺任意 Android 存储路径在所有系统版本、ROM 和权限状态下均可访问；RootFS 只能继承 Android 宿主应用实际获准访问的路径。
- 不把 SAF 的 content URI 直接传给 LSP 服务器。
- 不以 WakeLock 作为进程存活保证。
- 不将 LSP 注册等同于服务器安装。注册定义只描述如何找到或连接服务器。

## 2. 参考源码与复用原则

本设计明确以仓库现有参考实现为基础，而不是重新设计一套独立 LSP 客户端。

### 2.1 参考实现 A：旧版 LSP 模块

目录：`docs/Development-Plan/editor/core/lsp/`

关键源码：

| 参考文件 | 可复用设计 |
|---|---|
| `lsp/LanguageServerSpec.kt` | 服务器定义、扩展名、languageIds、rootMarkers、initializationOptions、enabled、Connection sealed model |
| `src/main/kotlin/x/github/module/lsp/LspClientConfig.kt` | rootUri、workspaceFolders、clientName、clientVersion、initializationOptions、请求/初始化超时 |
| `lsp/LanguageServers.kt` | 内置服务器预设、语言扩展名映射、默认命令和服务器配置 |
| `lsp/ServerConnections.kt` | Process / Socket / Stream 连接抽象与连接创建 |
| `lsp/DocumentPaths.kt` | 本地文件路径、URI 和文档路径转换 |
| `README_CN.md` | 旧版共享存储、LSP 文件 URI 和 Android 进程限制说明；旧实现不沿用 |

旧版 `LanguageServerSpec.kt` 已采用每个服务器一个 JSON 文件的约定，文件名提供服务器 ID；JSON 正文包含 extensions、languageIds、rootMarkers、initializationOptions、initializeTimeout 和 connection。该模式是本次配置发现的直接参考。

旧版 README 关于 `content://` 不能直接作为 LSP 文件 URI 的约束仍然有效；旧版外部终端启动方式不适用于本项目。ZeroStudio 的 LSP 命令必须由项目自带 Terminal 的 RootFS 后端执行，并通过 RootFS 可见的真实路径访问工作区。

### 2.2 参考实现 B：当前 editor-lsp 模块

当前实现位于：

`editor-core/editor-lsp/src/main/kotlin/com/zerostudio/idea/editor/lsp/`

| 当前源码 | 本设计中的职责 |
|---|---|
| `model/LspServerDefinition.kt` | 规范化服务器定义、JSONC 解析、连接配置模型、扩展名和 language ID 映射 |
| `model/LspServerDefinitionStore.kt` | 用户配置文件的读写、列表、校验、原子保存、预设草稿 |
| `client/LspServerTransportFactory.kt` | AUTO / PROCESS / SOCKET 解析；通过 Terminal RootFS 执行命令并建立可供 LSP4J 使用的字节流通道 |
| `client/ProcessLspTransport.kt` | 进程 stdin/stdout LSP 通道，stderr 独立消费 |
| `Lsp4jSessionFactory.kt` | 使用 LSP4J 连接既有 Transport |
| `LspServerSessionManager.kt` | initialize 生命周期、超时、注册已初始化会话 |
| `LspSessionRegistry.kt` | 按 server ID / language ID 管理会话 |
| `LspInitializeParamsFactory.kt` | 组装 InitializeParams、workspace folders、capabilities |
| `LspDocumentSyncCoordinator.kt` | 文档同步生命周期 |
| `editor-api/lsp/LspContracts.kt` | 对外连接、Transport、Session 和事件处理契约 |

本设计优先扩展上述类。不得复制一份旧版 `x.github.module.lsp.LspClient` 或创建第二套 LSP4J Launcher。旧版源码只作为设计参考，不能将旧包名、旧 DTO 和旧实现直接混入当前模块。

### 2.3 当前实现与目标的差距

当前 `LspServerDefinition.parse()` 已解析 JSONC，并支持 AUTO、PROCESS、SOCKET；当前 `LspServerDefinitionStore` 已支持用户目录下的 JSON 文件列表、读取、保存、删除和预设草稿；当前 `LspServerSessionManager` 已能启动启用的定义、初始化并按 language ID 注册 Session。

仍需明确补齐或验证：

1. 从内置资源、全局目录、项目目录和 SAF 导入建立统一发现结果。
2. 处理多个配置来源的优先级、覆盖和冲突，而不是简单合并文件列表。
3. 在注册之前验证配置和执行策略，并向 UI 暴露诊断。
4. 将项目 URI 映射为 LSP 进程可访问的真实 file URI。
5. 明确 AUTO 的 RootFS executable 定位、RootFS 会话启动和传输通道边界。
6. 将配置更新与运行中 Session 的重启/停止行为关联。
7. 为文件发现、配置冲突、启动、连接、初始化、路径映射和恢复提供集成测试。
8. 验证 Android 版本、Terminal RootFS 类型、PRoot/proroot/chroot 后端、存储权限和真实设备行为。

## 3. 总体架构

```mermaid
flowchart TD
  A[Built-in JSON presets] --> D[Definition Discovery]
  B[User global JSON directory] --> D
  C[Project .zerostudio/lsp] --> D
  I[SAF JSON import] --> V[JSONC Parser and Validator]
  D --> V
  V --> M[Definition Source Merger]
  M --> S[LspServerDefinitionStore]
  S --> R[Language and Workspace Resolver]
  R --> P[Launch Policy and Workspace Path Resolver]
  P --> T[LspServerTransportFactory]
  T --> X[Terminal RootFS Process / Socket Bridge]
  X --> L[Lsp4jSessionFactory]
  L --> Q[LspServerSessionManager]
  Q --> G[LspSessionRegistry]
  G --> E[Editor Host / LSP Feature Facades]
  Q --> O[Lifecycle State and Logs]
  O --> UI[Server Management UI]
```

核心原则：

- Discovery 负责找文件，不启动进程。
- Parser 负责解析和类型校验，不访问文件系统之外的资源。
- Store 负责持久化，不负责 LSP 初始化。
- Resolver 负责按工作区和文档选择定义，不启动服务器。
- Launch Policy 负责信任、可执行路径和连接策略检查。
- TransportFactory 负责创建字节流通道。
- LSP4J 负责 JSON-RPC / LSP 协议。
- SessionManager 负责握手和会话生命周期。
- SessionRegistry 负责会话索引和查找。
- Editor Host 负责把会话能力路由到当前文档。

## 4. JSON 文件约定

### 4.1 文件命名和 ID

每个服务器独立一个文件：

```text
<config-root>/
  clangd.json
  rust-analyzer.json
  kotlin-language-server.json
  pyright.json
```

文件名（不含扩展名）是 server ID。例如 `clangd.json` 对应 `id = "clangd"`。文件正文不再声明 `id`，避免文件名和正文出现双重身份。

Server ID 必须满足：

- 非空，最多 96 个字符。
- 不以点开头。
- 不包含路径分隔符、冒号、通配符、引号、控制字符。
- 只能用于注册身份和配置文件定位，不能直接作为 shell 命令。
- ID 在同一配置来源内唯一。

仅扫描普通文件，扩展名大小写不敏感地匹配 `.json`。不跟随目录符号链接；不读取临时文件、隐藏临时文件和非 JSON 文件。

### 4.2 clangd 示例

`clangd.json`：

```json
{
  "enabled": false,
  "extensions": ["c", "h", "cc", "cpp", "cxx", "hpp", "hh", "hxx"],
  "languageIds": {
    "h": "c",
    "hpp": "cpp",
    "hh": "cpp",
    "hxx": "cpp"
  },
  "rootMarkers": [
    ".git",
    "compile_commands.json",
    "compile_flags.txt",
    ".clangd",
    "CMakeLists.txt"
  ],
  "connection": {
    "type": "auto",
    "command": [
      "clangd",
      "--background-index",
      "--header-insertion=never"
    ],
    "host": "127.0.0.1",
    "port": 5001,
    "env": {}
  },
  "initializationOptions": {},
  "initializeTimeout": 60
}
```

默认 `enabled=false`。首次导入的服务器配置不应未经用户确认就执行外部命令。用户在服务器管理 UI 明确启用后才允许启动。

### 4.3 PROCESS 示例

适用于应用自带工具链目录中的可执行程序：

```json
{
  "enabled": false,
  "extensions": ["rust"],
  "languageIds": {
    "rs": "rust"
  },
  "rootMarkers": [".git", "Cargo.toml"],
  "connection": {
    "type": "process",
    "command": [
      "/absolute/path/to/rust-analyzer"
    ],
    "env": {
      "RUST_LOG": "warn"
    }
  },
  "initializationOptions": {},
  "initializeTimeout": 60
}
```

正式配置一般应将 `extensions` 写为文件扩展名，例如 `["rs"]`；上例中的 `"rust"` 仅用于说明时应由校验器拒绝或纠正，不能作为可直接保存的生产样例。正确的完整配置为：

```json
{
  "enabled": false,
  "extensions": ["rs"],
  "languageIds": {"rs": "rust"},
  "rootMarkers": [".git", "Cargo.toml"],
  "connection": {
    "type": "process",
    "command": ["/absolute/path/to/rust-analyzer"],
    "env": {"RUST_LOG": "warn"}
  },
  "initializationOptions": {},
  "initializeTimeout": 60
}
```

### 4.4 SOCKET 示例

适用于用户已经启动的本地服务或受信任的外部桥接：

```json
{
  "enabled": false,
  "extensions": ["py"],
  "languageIds": {"py": "python"},
  "rootMarkers": [".git", "pyproject.toml", "setup.py"],
  "connection": {
    "type": "socket",
    "host": "127.0.0.1",
    "port": 5007
  },
  "initializationOptions": {},
  "initializeTimeout": 60
}
```

### 4.5 SOCKET 示例（外部已运行服务）

本节只描述用户明确配置的外部 socket 服务，不定义第三方终端启动字段。

### 4.6 字段规范

| 字段 | 类型 | 必需 | 默认/约束 |
|---|---|---:|---|
| `enabled` | Boolean | 否 | false；导入后默认禁用 |
| `extensions` | String[] | 是 | 小写、不含点、去重、至少一个 |
| `languageIds` | Object<String,String> | 否 | 未指定时按默认映射或扩展名本身 |
| `root` | String | 否 | 显式项目根路径；必须经工作区路径解析 |
| `rootMarkers` | String[] | 否 | 未指定时使用模块默认标记 |
| `connection` | Object | 是 | type 为 auto/process/socket |
| `connection.type` | String | 是 | auto / process / socket |
| `connection.command` | String[] | AUTO/PROCESS | 非空；数组首项是 executable，后续项是参数 |
| `connection.host` | String | SOCKET/AUTO | 默认 127.0.0.1；默认不接受公网监听 |
| `connection.port` | Integer | SOCKET/AUTO | 1..65535 |
| `connection.env` | Object<String,String> | 否 | 只允许策略批准的变量 |
| `connection.execution` | Object | PROCESS | 目标执行环境；本项目 RootFS 服务器使用 `backend=terminal-rootfs` |
| `initializationOptions` | JSON value | 否 | 透传给 LSP initialize |
| `initializeTimeout` | Number | 否 | 秒；正数；转换为毫秒 |
| `requestTimeout` | Number | 否 | 秒；正数；后续可由客户端策略使用 |

解析时必须拒绝错误类型。例如 `port: "5001"`、`enabled: "false"`、`command: "clangd"` 不得静默转换成合法配置。

### 4.7 JSONC 规则

为兼容旧版参考实现，配置使用 kotlinx.serialization JSON parser，并开启：

- `ignoreUnknownKeys = true` 仅可用于明确标记为兼容扩展字段的场景；核心字段仍需严格校验。
- `allowComments = true`。
- `allowTrailingComma = true`。
- UTF-8 编码。
- 最大配置字节数默认 1 MiB。
- 最大嵌套深度、数组长度和字符串长度必须有限制。

未知字段应在诊断中提示。是否拒绝未知字段由 schemaVersion/兼容策略决定，不应无提示地丢弃用户配置。

本阶段可增加可选 `schemaVersion`，但必须保持旧版无 schemaVersion 配置可读。未知主版本应标记 INVALID，不得启动。

## 5. 配置发现位置与优先级

### 5.1 配置根目录

建议统一如下：

```text
应用私有目录/
  files/lsp/
    servers/                 # 用户全局 JSON 配置
    presets/                 # 由应用版本管理的预设快照，不直接修改
    cache/
      discovery-index.json

项目根目录/
  .zerostudio/
    lsp/
      servers/
        clangd.json
        rust-analyzer.json
```

- 全局用户配置目录：由 Android Host 传入 `LspServerDefinitionStore.defaultDirectory(externalFilesDir)`，不得由纯模型代码硬编码应用 ID。
- 项目配置目录：项目根目录下 `.zerostudio/lsp/servers/`。
- 内置预设：优先使用 APK assets 或受版本控制的 raw resources，由 `LspServerPresetProvider` 提供文本；不要把内置预设当成可变用户文件。
- SAF 导入：由 UI 通过 ACTION_OPEN_DOCUMENT 取得 URI，读取内容后交给配置导入 API；不要求配置文件必须先复制到任意公共目录。

### 5.2 来源优先级

对同一个 server ID，优先级从高到低：

1. 当前项目级配置。
2. 用户全局配置。
3. 应用内置预设。

合并以 server ID 为单位，不逐字段深度合并。高优先级定义完整替换低优先级定义，避免 command、env、root 等字段从不同来源拼接成意外执行命令。

内置预设永远只作为只读默认值。用户首次编辑预设时，复制到用户全局目录；项目覆盖则写入项目配置目录。

### 5.3 发现结果

发现结果应保留来源和诊断信息：

- `serverId`
- `sourceKind`: BUILTIN / USER_GLOBAL / PROJECT / SAF_IMPORT
- `sourceUri` 或受控文件引用
- `priority`
- `definition`
- `status`: ENABLED / DISABLED / INVALID / SHADOWED / CONFLICT
- `diagnostics`

一个坏配置不能导致整个目录发现失败。每个文件单独解析并产生结果；目录扫描本身失败时，产生目录级错误。

### 5.4 冲突处理

两个不同 server ID 声明相同扩展名时，不允许依赖文件扫描顺序决定服务器。

解析顺序：

1. 先按项目作用域过滤定义。
2. 再按配置来源优先级覆盖相同 ID。
3. 对剩余定义建立 extension -> server candidates 索引。
4. 一个扩展名只有一个候选项时自动匹配。
5. 多个候选项时，读取项目级显式选择；没有选择时标记冲突并提示用户。
6. 不得同时对同一文档打开多个语言服务器，除非未来引入明确的多 provider 复合模型。

建议增加项目设置映射：

`extensionServerOverrides: Map<String, String>`

此映射由项目设置持久化层管理，不直接写回某个服务器 JSON 文件。

## 6. 发现与注册调用链

### 6.1 启动发现

```mermaid
sequenceDiagram
  participant Host as Editor Host
  participant Discovery as Definition Discovery
  participant Parser as JSONC Parser
  participant Store as Definition Store
  participant Resolver as Workspace Resolver
  participant Manager as Session Manager
  participant Transport as Transport Factory
  participant LSP4J as LSP4J

  Host->>Discovery: discover(global, project, builtins)
  Discovery->>Parser: parse each JSONC file with filename ID
  Parser-->>Discovery: validated definition or diagnostic
  Discovery->>Store: publish normalized entries
  Host->>Resolver: resolve(document, workspace, language)
  Resolver-->>Host: selected enabled definition
  Host->>Manager: start(definition, initializeParams, handler, root)
  Manager->>Transport: connect(definition, root)
  Transport-->>Manager: LspTransport
  Manager->>LSP4J: connect and startListening
  Manager->>LSP4J: initialize
  LSP4J-->>Manager: InitializeResult
  Manager-->>Host: registered LspSession
  Host->>LSP4J: didOpen / didChange / requests
```

### 6.2 文件监听与刷新

- 初次打开项目时执行一次发现。
- 用户保存配置后重新解析该文件。
- 项目配置目录变化时，使用文件观察器或项目文件事件触发防抖刷新。
- 全局配置变化通知所有打开项目刷新候选定义。
- SAF 导入明确触发导入，不依赖 SAF URI 的文件系统观察。
- 刷新只更新定义索引；不应对所有运行中的 Session 无条件重启。

配置文件监听事件必须防抖并合并，避免编辑器写入临时文件时连续重启服务器。

### 6.3 配置变化对 Session 的影响

- 只改 display metadata / extensions / languageIds：更新匹配索引；若当前 Session 语言范围变化，应重新绑定或重启受影响 Session。
- 修改 command / env / connection / root / initializationOptions：标记需要重启；由用户确认或明确的自动重启策略执行。
- enabled 从 true 改为 false：拒绝新文档绑定；现有文档按策略完成关闭后停止 Session。
- 删除定义：停止对应 Session，并移除 registry 索引。
- 无效新配置：保留上一个有效定义运行，UI 显示新文件错误；不得因编辑中的半成品 JSON 杀死健康 Session。

## 7. Workspace 与 URI 路径映射

这是 Android 项目必须单独实现的关键边界。

### 7.1 约束

SAF 返回的 `content://` URI 不能直接作为普通 LSP 服务器的文件 URI。LSP 服务器通常会在自己的进程/运行环境中调用操作系统文件 API，要求 URI 指向它能访问的真实文件系统路径。

编辑器项目层和 Terminal 共享目录的方案必须明确存储后端，不能将“SAF 已授权”误认为“RootFS 可通过普通 bind mount 直接访问”。

### 7.2 推荐路径模型

```text
ProjectId
  -> WorkspaceId
  -> WorkspaceStorageDescriptor
  -> LspWorkspacePath
  -> file:///.../workspace-relative-path
```

`WorkspaceStorageDescriptor` 至少表达：

- Android 侧 DocumentTree URI 或私有目录。
- Host 可访问的本地路径（若存在）。
- Terminal RootFS 内映射后的 guest path，以及对应 Android host source path。
- 路径映射类型：DIRECT / SHARED_DIRECTORY / MIRROR / UNSUPPORTED。
- 映射能力：read / write / watch / rename / delete。
- 同步策略、冲突策略和当前映射状态。

### 7.3 路径策略

**DIRECT**：项目本身位于 Android app-private 目录或已验证可访问的共享目录，且 Terminal RootFS 已将 host path 映射到稳定 guest path。向 LSP 发送 guest path 对应的 file URI，不得误用 Android Host 路径。

**SHARED_DIRECTORY**：项目位于 Android 共享存储目录，Android Host 与 Terminal RootFS 通过 bind mapping 暴露同一底层目录。必须先验证应用对 host source 的实际读写权限，再验证 PRoot/proroot 的 guest mapping。

**MIRROR**：项目通过 SAF `content://` 提供、无法获得可供 RootFS bind 的真实 host path，或 provider 的权限/语义不支持直接映射。通过 ContentResolver 在 Android Host 侧读写，并将内容镜像到 app-private 的 Terminal 可访问目录；同步器负责双向同步、版本检查、冲突处理和文件操作回写。

**UNSUPPORTED**：找不到双方可访问的路径，也无法建立镜像。禁用需要磁盘路径的 LSP 连接，并显示原因；不能伪造 file URI。

### 7.4 Android Storage 到 RootFS 的挂载穿透

Storage 访问分为两层，不能混为一谈：Android Host 的权限决定应用能否读取/写入 host source；Terminal 的 bind mapping 决定 RootFS 内出现哪个 guest path。PRoot 的 `-b host_path:guest_path` 是用户态路径重定向，不会绕过 Android scoped storage、SELinux、文件系统权限或 URI grant。

目标必须覆盖并验证以下路径类别：

| Android Host 路径 | RootFS guest 映射目标 | 约束 |
|---|---|---|
| `/storage/emulated/0/` | `/storage/emulated/0/`，并可按发行版约定提供 `/sdcard/` | 仅在 Android Host 进程确实有访问权限时可读写；需验证目录枚举、创建、覆盖、删除、重命名和大文件 I/O |
| `/storage/emulated/0/Android/data/<package-name>/` | 同路径或 Terminal 明确约定的 guest path | 仅对本应用实际获准访问的应用专属目录可映射；其他应用的 Android/data 通常受系统限制。MANAGE_EXTERNAL_STORAGE 不应被视为跨应用绕过保证；需逐版本验证 |
| Terminal app-private RootFS / shared development dir | `/opt/zerostudio` 等稳定 guest path | 由 Terminal 自身管理，不能暴露无关 app-private 数据 |
| SAF `content://` tree/document | 不直接 bind | 使用 ContentResolver 读写或镜像到 app-private 可访问目录；只有取得真实可访问文件路径且权限有效时才可映射 |

挂载/映射实现职责：

1. `terminal:app` 负责查询 Android 侧授权状态、解析可访问 host path、构造每个 session 的 mount plan，并把 mount plan 传给 RootFS launcher。
2. `terminal:app` 的 `MkSession` / RootFS session builder 负责在启动会话前创建并校验映射源、目标目录，避免把不存在的 guest target 交给后端。
3. `terminal:proot` 负责审计并扩展 PRoot bind 参数处理/路径重定向行为，确保多个 bind 规则、嵌套路径、符号链接和重配置时保持确定性；不应在 C 层硬编码某台设备的 `/storage` 绝对路径。
4. `proroot` 后端使用其已支持的 bind 参数和自身约束；不得把 PRoot 特有参数未经核实传给 proroot。
5. `chroot` 后端必须在真实 mount namespace/权限条件满足后执行 bind mount，并在 session 结束时按引用计数或会话所有权清理；当前未实现时应返回 UNSUPPORTED。
6. 映射失败必须报告具体 host source、guest target、errno/权限原因和后端，不得静默回退到一个看似成功但不可写的目录。
7. 多个 Terminal session 应使用一致的共享 storage mapping；session 私有临时目录仍独立，避免相互覆盖。

对于 `/storage/emulated/0/` 和 `Android/data` 的完整覆盖，不能仅修改 PRoot C 源码：必须同时处理 Android 权限申请/状态、Storage Access Framework、Terminal app 的 session mount plan、发行版启动脚本以及后端 bind 参数。`/storage/emulated/0/Android/data/<package-name>/` 需区分本应用目录和其他应用目录；后者通常不可由普通应用任意访问。只有 host 侧权限真正允许的路径才能穿透进 RootFS；RootFS fake-root 不会增加 Android Host 权限。

### 7.5 URI 规则

- 使用规范化绝对路径构造 file URI，不能通过字符串拼接手工编码空格、#、非 ASCII 字符。
- 文件 URI 的路径必须位于当前 Workspace 授权根目录下，防止 `../` 越界。
- 对大小写敏感性和符号链接进行一致处理。
- 保存并同步文件后再发送 didOpen/didChange。
- didChange 的版本与编辑器 DocumentVersion 绑定；镜像同步失败时不能继续假定服务器已看到最新内容。
- LSP WorkspaceEdit 回写前必须校验 URI 所属 workspace、路径范围和当前文档版本。
- 对不支持文件创建/删除/重命名的 SAF provider，必须显式拒绝对应 WorkspaceEdit 操作并向服务器返回失败，不得静默成功。

### 7.5 Workspace root 发现

优先顺序：

1. JSON 定义中的显式 `root`（经过 Workspace Path Bridge 解析）。
2. 从当前文档目录向上查找定义中的 `rootMarkers`。
3. 找不到标记时使用项目根目录。
4. 项目根目录不可用时使用当前文档目录（仅当策略允许）。

rootMarkers 是文件名或目录名，不是任意路径表达式。查找必须限制在当前项目根目录以内，不能向上无限遍历。

## 8. 连接模式与 Terminal RootFS 执行约定

### 8.1 AUTO

- 先通过注入的 `LspExecutableLocator` 检查应用允许执行的本地工具链目录。
- 找到可执行文件后使用 PROCESS 启动。
- 先检查当前 Terminal RootFS 的已批准 executable；未找到时再检查应用自带且明确允许的宿主 executable；最后才考虑显式配置的 SOCKET。
- 不允许通过系统 PATH 任意搜索并执行不受信任的二进制。
- 不允许把 RootFS 内的 `/usr/bin/...` 当成 Android 宿主可直接执行的路径；必须通过 Terminal 后端执行。

### 8.2 PROCESS

- 命令必须是 argv 列表，禁止 `sh -c` 拼接。
- executable 必须经过路径定位和信任策略校验。
- stdout 专用于 LSP4J JSON-RPC；stderr 独立消费，避免 pipe 填满阻塞服务器。
- workingDirectory 必须是已授权 workspace 内的真实目录。
- 环境变量使用 allowlist/denylist 策略；禁止从 JSON 中覆盖动态链接器敏感变量，除非工具链管理器明确允许。

### 8.3 SOCKET

- 默认只允许 loopback：127.0.0.1 / ::1。
- 非 loopback 主机需要显式安全确认和策略放行。
- 连接超时、重试间隔和总启动超时均有上限。
- Socket transport 关闭时释放 Socket。
- 如果配置指定 RootFS 启动策略，连接失败后最多重新创建一次受控执行通道，再进入有界重试。

### 8.4 Terminal RootFS

LSP 服务器命令必须在 ZeroStudio Terminal 已配置的 Linux RootFS 中执行，由 Terminal 后端负责选择并调用运行时：

- 默认后端：PRoot（以 Android 应用 UID 运行）。
- 可选后端：proroot（按项目现有 ARM64/API/运行时约束执行）。
- chroot：只有设备真实 root、挂载权限、隔离与清理流程全部实现并通过设备验证后才可启用；不得把 PRoot fake-root 当成 chroot 或真实 root。
- Alpine / Arch / Ubuntu / Debian 等 RootFS 由当前 Terminal 的发行版启动器选择；LSP 配置不得自行拼接 PRoot/chroot 启动参数或绕过 Terminal 后端。

LSP 服务器是非交互进程，不能直接复用交互终端的 PTY 字节流作为 LSP stdio：终端回显、提示符、颜色控制序列和 Shell 输出会破坏 JSON-RPC framing。Terminal 应提供独立的 RootFS 命令执行通道，至少支持 argv、工作目录、环境变量、stdin/stdout/stderr、退出码和取消；stdout 原样专用于 LSP4J，stderr 单独采集。若当前 TerminalSession 只能提供 PTY，则需要由 Terminal 后端在 RootFS 内启动受控 loopback socket bridge，再由 LSP4J 连接该 bridge；bridge 只绑定 loopback 并有随机会话凭据，不能开放局域网端口。

目标执行链：

```text
LspServerDefinition
  -> LspServerResolver
  -> RootfsExecutionRequest
  -> terminal:app RootFS Session/Command API
  -> selected PRoot / proroot backend
  -> distro launcher (Ubuntu/Debian/Alpine/Arch)
  -> RootFS executable + argv + cwd + env
  -> dedicated stdio pipe or authenticated loopback bridge
  -> LspTransport
  -> LSP4J
```

配置应声明 RootFS 运行目标，而不是声明第三方终端应用：

```json
{
  "enabled": false,
  "extensions": ["rs"],
  "languageIds": {"rs": "rust"},
  "rootMarkers": [".git", "Cargo.toml"],
  "connection": {
    "type": "process",
    "execution": {
      "backend": "terminal-rootfs",
      "distribution": "auto",
      "executable": "/usr/bin/rust-analyzer",
      "arguments": ["--stdio"],
      "workingDirectory": "workspace"
    },
    "env": {"RUST_LOG": "warn"}
  },
  "initializeTimeout": 60
}
```

此为目标配置契约示例，需在实现时纳入当前 LspServerDefinition schema；在模型和 Terminal 执行 API 尚未实现前，不得把该字段当作现有可运行能力。executable 和 workingDirectory 均为 RootFS 视角路径。distribution=auto 表示使用当前项目/终端已选 RootFS，不表示任意发行版都已安装该服务器。

Terminal 的执行 API 必须传递参数数组，不能把 JSON 中的命令拼接成 `sh -c` 字符串。需要 Shell 语义时，必须由受控脚本文件承载，并将脚本路径与参数分别传递。LSP Server 的 stdout 不得混入 Shell prompt、登录 banner 或启动脚本输出。

`SOCKET` 仍可用于用户明确配置的服务端，但本项目内置 RootFS 服务器默认应使用 Terminal RootFS 执行通道；不能强制所有 LSP 服务器走 TCP。`AUTO` 的首选顺序为：已批准的 Terminal RootFS executable -> 应用自带且明确允许的宿主 executable -> 显式 SOCKET。
## 9. Terminal RootFS 会话生命周期、保活与 WakeLock

进程管理与设备唤醒是两个不同问题。

- WakeLock 只能影响设备休眠行为，不能保证 Android 不杀进程。
- Partial WakeLock 不能绕过后台执行限制、进程优先级、厂商 ROM 清理策略。
- 不应为每个 LSP Server 各自申请一个 WakeLock。
- 默认不持有 WakeLock；仅在用户开启“持续后台运行”时，由统一的后台运行服务按需持有，并设置超时/释放条件。
- LSP RootFS 子进程的父级生命周期属于 Terminal session；Terminal 应统一管理 session、子进程回收和前台服务/通知。LSP 模块不得私自启动另一套终端会话守护进程。
- ZeroStudio 不应依赖第三方终端应用的通知栏或 WakeLock 设置；应通过自身 Terminal 的正式生命周期 API 管理。
- 用户切回编辑器时，先检查 Session/transport 状态；若进程已退出，按重启策略恢复，而不是认为 WakeLock 必然保证进程存活。

Android 前台服务类型、启动限制和权限必须按目标 SDK 与系统版本单独验证。前台服务也不构成绝对不被回收的承诺。

## 10. 启动与注册状态机

建议统一状态：

```text
DISCOVERED
  -> VALIDATING
  -> DISABLED | READY | INVALID | CONFLICT
READY
  -> RESOLVING_WORKSPACE
  -> CHECKING_EXECUTABLE
  -> CONNECTING
  -> INITIALIZING
  -> RUNNING
CONNECTING / INITIALIZING
  -> FAILED
RUNNING
  -> STOPPING
  -> STOPPED
RUNNING
  -> CRASHED
CRASHED
  -> BACKOFF
  -> CONNECTING
```

规则：

- INVALID、DISABLED、CONFLICT 不得启动。
- 同一 server ID + workspace 同一时刻最多一个启动中的 Session。
- initialize 超时必须关闭 Transport/Session，避免悬挂线程和子进程。
- 只有 initialize 成功后才注册为 RUNNING。
- SessionRegistry 不得在握手前暴露半初始化 Session。
- 服务器退出后清理语言索引和文档绑定。
- 重启必须重新 initialize、重新 didOpen 当前打开文档，并重新同步最新快照。
- 关闭顺序：停止新请求 -> didClose 文档 -> shutdown -> exit -> 关闭 transport -> 释放进程监控资源。

## 11. 服务器匹配与文档生命周期

### 11.1 选择规则

输入：Workspace、Document URI、文件名、语言身份和用户显式选择。

处理：

1. 从 Document URI 解析 workspace-relative path。
2. 获取文件扩展名。
3. 查找已合并定义的 extension 索引。
4. 应用项目级 extensionServerOverrides。
5. 过滤 disabled、invalid、conflict 和不适用 workspace 的定义。
6. 选择唯一候选。
7. 计算 languageId：显式 languageIds > 默认映射 > 扩展名。
8. 获取或启动对应 Session。
9. 将文档 URI 和文本快照同步给服务器。

### 11.2 一个 Session 的作用域

默认一个 Session 对应一个 server definition + 一个 workspace。不要把同一 Session 跨多个无关项目复用，避免 rootUri、workspaceFolders、索引和缓存污染。

若服务器明确支持多 workspace，后续可扩展，但仍必须由一个明确的 workspace ownership model 管理。

### 11.3 didOpen / didChange / didClose

- didOpen 只在服务器 Session 已初始化并且文档 URI 可访问时发送。
- didChange 使用当前服务器协商的 TextDocumentSyncKind。
- 每个文档版本严格单调递增。
- 请求必须绑定文档版本/快照，旧版本结果不得覆盖新版本 UI。
- didClose 在文档关闭、workspace 解绑或 session 停止前发送。
- 服务器重启后重新 didOpen 当前仍打开的文档。

## 12. 安全模型

JSON 是配置数据，不是可信执行脚本。

必须执行：

- 首次启用 PROCESS/AUTO RootFS 命令前展示发行版、后端、executable、参数、工作目录、环境变量差异和配置来源，并由用户确认。
- 默认禁用新导入定义。
- 只允许可信工具链目录中的本地 executable。
- 不通过 shell 执行 command array。
- 限制 JSON 文件大小、嵌套深度、字符串和集合规模。
- 校验 server ID、扩展名、language ID、端口、host、rootMarkers 和超时范围。
- 防止路径遍历、符号链接逃逸和 workspace root 越界。
- 默认禁止公网 socket；loopback 之外必须单独授权。
- 环境变量必须按策略过滤，隐藏敏感值，不写入普通日志。
- 配置文件采用原子写入，避免半写文件被发现器读取。
- SAF 导入只读取用户明确选定的 URI，并对读取大小设置上限。
- 服务器输出作为不可信文本展示，避免把日志解析成命令。
- 服务器发起 WorkspaceEdit 时按 workspace 权限和文档版本校验。

禁止项：

- 不允许 `commandLine.joinToString(" ")` 后传给 shell 执行。
- 不允许自动执行任意下载来的服务器配置。
- 不允许将公网 host 配置静默改为 loopback 后声称连接了原服务。
- 不允许把 `content://` URI伪装为 `file://`。
- 不允许将 WakeLock 或前台服务描述为系统不会回收进程的保证。

## 13. 模块文件职责与实施地图

本设计建议按以下职责增量实现。路径是目标文件地图，不代表文件已经创建。

### 13.1 现有文件

| 路径 | 本次需要审查/扩展的职责 |
|---|---|
| `model/LspServerDefinition.kt` | JSONC 字段校验、兼容策略、连接模型、规范化 |
| `model/LspServerDefinitionStore.kt` | 用户定义读写、原子保存、大小限制、单文件错误隔离 |
| `client/LspServerTransportFactory.kt` | AUTO/PROCESS/SOCKET 策略、Terminal RootFS execution adapter、专用 stdio/socket bridge、超时与安全 |
| `LspServerSessionManager.kt` | 同步启动去重、初始化超时、失败清理和 Session 注册 |
| `LspSessionRegistry.kt` | server ID / language ID 索引和 workspace 作用域 |
| `LspInitializeParamsFactory.kt` | rootUri、workspaceFolders 和初始化参数 |
| `Lsp4jSessionFactory.kt` | 保持 LSP4J 单一协议实现 |

### 13.2 建议新增文件

```text
editor-core/editor-lsp/
  docs/
    JSON_DECLARATIVE_LSP_SERVER_REGISTRATION.md
  src/main/kotlin/com/zerostudio/idea/editor/lsp/
    registration/
      LspServerDefinitionDiscovery.kt
      LspServerDefinitionSource.kt
      LspServerDefinitionMerger.kt
      LspServerResolver.kt
      LspServerRegistrationCoordinator.kt
      LspServerRegistrationDiagnostic.kt
    workspace/
      LspWorkspaceDescriptor.kt
      LspWorkspacePathResolver.kt
      LspWorkspaceUriMapper.kt
      LspWorkspaceMirrorCoordinator.kt
    lifecycle/
      LspServerLifecycleState.kt
      LspServerRestartPolicy.kt
      LspServerProcessMonitor.kt
  src/test/kotlin/com/zerostudio/idea/editor/lsp/
    registration/
      LspServerDefinitionDiscoveryTest.kt
      LspServerDefinitionMergerTest.kt
      LspServerResolverTest.kt
    workspace/
      LspWorkspaceUriMapperTest.kt
      LspWorkspacePathResolverTest.kt
    lifecycle/
      LspServerRegistrationCoordinatorTest.kt
```

Parser 不一定需要独立成多个类；当前 `LspServerDefinition.parse()` 已是 JSONC 入口。建议将解析和校验逻辑逐步拆分为内部组件，但保留一个稳定入口。

### 13.3 与现有 API 的边界

- `LspServerDefinition` 是配置模型，不是运行时 Session。
- `LspServerLaunchSpec` 是启动描述，不负责执行策略。
- `LspTransport` 是字节流通道，不负责 LSP 初始化。
- `LspSession` 是已建立的 LSP4J 会话。
- `LspServerDefinitionStore` 是配置持久化，不负责进程启动。
- `LspServerDefinitionDiscovery` 是来源扫描，不负责修改配置。
- `LspServerResolver` 只返回选定定义和诊断，不启动进程。
- `LspServerRegistrationCoordinator` 编排 resolver、path resolver 和 SessionManager。
- Android SAF、存储权限、Terminal session API、PRoot/proroot/chroot launcher 和前台服务 API 必须留在 Android/Terminal 平台适配层，不要泄漏到纯 Kotlin LSP 模型层。

## 14. 对外调用示意

以下为目标调用形态，用于说明层次；具体 API 名称需在实现时与当前类签名对齐：

```kotlin
// 1. Discover definitions from built-in, global and project sources.
val discovery = definitionDiscovery.discover(
    globalDirectory = globalLspDirectory,
    projectDirectory = projectLspDirectory,
    presetProvider = presetProvider,
)

// 2. Merge definitions using source priority and report conflicts.
val catalog = definitionMerger.merge(discovery)

// 3. Resolve one server for the current workspace/document.
val resolution = serverResolver.resolve(
    catalog = catalog,
    workspace = workspace,
    documentUri = documentUri,
    fileName = fileName,
    languageId = languageId,
)

// 4. Resolve the server-visible workspace path.
val lspWorkspace = workspacePathResolver.resolve(
    workspace = workspace,
    serverDefinition = resolution.definition,
)

// 5. Create initialize parameters and start the existing LSP4J session manager.
val session = sessionManager.start(
    definition = resolution.definition,
    initializeParams = initializeParamsFactory.create(
        definition = resolution.definition,
        workspace = lspWorkspace,
    ),
    eventHandler = eventHandler,
    workingDirectory = lspWorkspace.rootDirectory,
).get()
```

注意：`.get()` 仅用于表达调用关系，不应在 Android 主线程执行。正式实现应使用协程适配器或在 IO dispatcher 调用 CompletableFuture 等待操作。

## 15. UI 管理契约

服务器管理界面至少展示：

- 服务器名称和 ID。
- 语言、扩展名、language ID。
- 配置来源和覆盖状态。
- enabled 状态。
- 连接类型和 executable/host:port 摘要。
- 安装/可执行文件探测状态。
- 当前 Session 状态。
- initialize 耗时、最后错误、退出码（若有）。
- 最近 stderr/log message。
- 当前 workspace 绑定情况。

操作：

- 启用/禁用。
- 导入 JSON 配置。
- 新建配置（从预设复制）。
- 编辑配置。
- 校验配置。
- 测试连接（不打开项目文档）。
- 启动/停止/重启。
- 查看日志。
- 删除用户配置或移除项目覆盖。

UI 不应将“配置存在”显示成“服务器已安装”，也不应将“Socket 连接成功”显示成“LSP 初始化成功”。状态必须区分 DISCOVERED、READY、CONNECTING、INITIALIZING、RUNNING、FAILED。

## 16. 测试矩阵

### 16.1 JSONC 与模型

- 有效 clangd JSON。
- JSON 注释和尾逗号。
- 空文件、非 object root、缺失 connection。
- 不支持的 connection.type。
- command 为空、port 越界、host 空值。
- extensions 含点、大写、空值、重复值。
- languageIds 键规范化。
- enabled 缺省为 false。
- initializeTimeout 非数字、零、负数和溢出。
- initializationOptions 的 object/array/string/number/boolean/null。
- 超过 1 MiB。
- 超深嵌套和超大数组。
- 文件名 ID 非法、正文没有 ID、正文包含伪造 id 字段。

### 16.2 发现与合并

- 三个来源均为空。
- 内置 + 全局 + 项目同 ID 覆盖。
- 不同 ID 声明同一扩展名。
- 一个无效文件不影响同目录其他文件。
- 临时文件不被扫描。
- 目录不可读、文件被并发替换。
- 项目关闭后项目定义不污染其他项目。
- 全局配置更新后多个项目索引刷新。
- 配置保存原子性和并发保存。

### 16.3 连接与 Session

- PROCESS executable 存在/不存在/不可执行。
- PROCESS argv 保持参数边界，不进行 shell 展开。
- stderr 大量输出不阻塞 stdout LSP 消息。
- SOCKET 可连接、拒绝、超时、中断。
- AUTO RootFS executable 命中、后端不可用和显式 SOCKET fallback。
- RootFS 未安装、Terminal session 未就绪、bind mount 权限不足、命令启动失败。
- initialize 成功、失败、超时。
- 重复 start 去重。
- 同 ID 不同 workspace 不串会话。
- stop 时关闭 transport 和进程。
- crash 后 registry 清理和受限重启。
- 服务器重启后重新同步打开文档。

### 16.4 路径映射

- SAF content URI 不直接发给 LSP。
- DIRECT / SHARED_DIRECTORY / MIRROR / UNSUPPORTED。
- 空格、中文、emoji、#、%、非 ASCII 文件名。
- 路径遍历和符号链接逃逸。
- 镜像双向同步和冲突。
- WorkspaceEdit 越界。
- 文件重命名、删除和目录移动。
- stale version 拒绝。
- 服务器无法访问项目路径时阻止启动或明确报告能力降级。

### 16.5 真实设备验证

至少验证：

- Android 版本和 targetSdk 对应的后台启动行为。
- 应用自带 native executable 的 PROCESS。
- PRoot/proroot 后端的 RootFS 命令启动、stdio 隔离和 Socket bridge。
- `/storage/emulated/0/` 的读写、目录枚举、中文路径、重命名、删除和大文件 I/O。
- 编辑器切后台、锁屏、切回后的 Session 状态。
- WakeLock 关闭/开启时的行为差异。
- 不同 OEM ROM 的进程回收情况。

## 17. 性能与资源限制

- 目录扫描和文件读取必须在 IO dispatcher。
- JSON 解析必须有文件大小、深度和集合大小限制。
- 发现结果按文件修改时间/大小/内容摘要做增量缓存，但缓存不是可信来源。
- 文件观察事件防抖。
- 同一个 server ID + workspace 的并发启动必须合并。
- initialize 和 socket connect 都必须有超时。
- stderr/log 采用有界队列和轮转，避免内存无限增长。
- 关闭 Session 时释放 socket、process、executor、listener 和 WakeLock。
- 不在主线程等待进程启动、Socket 连接或 LSP initialize。
- 服务器日志不得无限写入 UI StateFlow。

## 18. 分阶段交付

### P0：JSON 配置契约稳定

- 对齐旧版 LanguageServerSpec 的 JSON 字段。
- 复核当前 LspServerDefinition.parse 的类型校验和兼容行为。
- 完成 JSONC schema 文档和单元测试。
- 明确 filename-as-ID 规则。

验收：配置模型测试通过；错误配置可产生结构化诊断；无外部命令执行。

### P1：配置发现和合并

- 内置预设、全局目录、项目目录。
- SAF 导入。
- 来源优先级和同 ID 覆盖。
- extension 冲突诊断与项目 override。

验收：发现结果确定性；坏配置隔离；项目作用域隔离。

### P2：注册协调和启动

- 定义解析到当前 SessionManager。
- 同 ID/workspace 启动去重。
- 初始化超时、停止和失败清理。
- 配置更新与 Session 重启策略。

验收：Fake transport / Fake LSP server 集成测试通过。

### P3：Workspace Path Bridge

- DIRECT 和 SHARED_DIRECTORY。
- SAF MIRROR。
- URI mapper 和 WorkspaceEdit 权限验证。
- 文件版本和同步顺序。

验收：编辑器、Terminal、LSP 看到同一文件内容；无法映射时明确失败，不发送伪造 URI。

### P4：Terminal RootFS 执行与 Storage Mount Bridge

- 在 `terminal:app` 定义 RootFS 命令执行 API，提供 argv/cwd/env/stdin/stdout/stderr/exitCode/cancel。
- 在 `terminal:app` 构造 Storage Mount Plan，覆盖所有 host 侧实际可访问的共享存储路径；明确 SAF mirror。\n- 审计并按需扩展 `terminal:proot` 的 bind/path translation 实现；同步核对 proroot/chroot 后端能力，不混用参数。\n- 提供不经过交互 PTY 的 LSP 专用 stdio transport，或经过认证的 loopback socket bridge。
- 进程退出检测和恢复。
- 前台服务/WakeLock 策略。

验收：真实 Android 设备验证并记录系统版本、ROM、存储授权状态、RootFS 发行版和执行后端；逐项证明读/写/创建/删除/重命名，而不是只检查路径存在。

### P5：编辑器功能接入

- 当前文档自动匹配服务器。
- didOpen/didChange/didSave/didClose。
- Completion / Hover / Definition / References / Diagnostics 等功能按 ServerCapabilities 路由。
- 管理 UI 和日志面板。

验收：每项功能按服务器 capability gate；不支持能力时禁用 UI 操作。

## 19. 关键决策汇总

1. 配置文件为每服务器一个 JSONC 文件，文件名即 server ID。
2. 本阶段只支持 JSON/JSONC，暂不引入 TOML/YAML/Lua。
3. 配置默认 disabled，启用外部命令需要用户确认。
4. 配置发现和 LSP 进程启动严格分离。
5. 同 ID 来源覆盖按项目 > 全局 > 内置；不做字段级深度合并。
6. 多服务器匹配同一扩展名必须显式解决冲突。
7. AUTO / PROCESS / SOCKET 复用现有 TransportFactory；RootFS 命令通过 Terminal 执行适配层。
8. LSP 协议、JSON-RPC、消息帧和 DTO 统一使用 LSP4J。
9. SAF content URI 不能直接作为 LSP file URI；需要共享路径或镜像。
10. LSP 服务器由 ZeroStudio Terminal 的 PRoot/proroot RootFS 后端执行；chroot 仅在真实 root 与挂载隔离实现通过验证后启用。
11. WakeLock 不能保证进程不被系统回收。
12. 任何“已支持/已完成”状态都必须有源码、测试和设备证据。

## 20. 交接快照

```yaml
project_progress:
  module: ":editor-core:editor-lsp"
  document: "docs/JSON_DECLARATIVE_LSP_SERVER_REGISTRATION.md"
  reference_sources:
    - "docs/Development-Plan/editor/core/lsp/lsp/LanguageServerSpec.kt"
    - "docs/Development-Plan/editor/core/lsp/src/main/kotlin/x/github/module/lsp/LspClientConfig.kt"
    - "docs/Development-Plan/editor/core/lsp/lsp/LanguageServers.kt"
    - "docs/Development-Plan/editor/core/lsp/lsp/ServerConnections.kt"
    - "docs/Development-Plan/editor/core/lsp/lsp/DocumentPaths.kt"
    - "editor-core/editor-lsp/src/main/kotlin/com/zerostudio/idea/editor/lsp/model/LspServerDefinition.kt"
    - "editor-core/editor-lsp/src/main/kotlin/com/zerostudio/idea/editor/lsp/model/LspServerDefinitionStore.kt"
  completed_files:
    - path: "editor-core/editor-lsp/docs/JSON_DECLARATIVE_LSP_SERVER_REGISTRATION.md"
      exported_contracts: "JSONC 配置格式、发现优先级、注册链路、Workspace 路径边界、安全策略、生命周期、测试矩阵和实施阶段"
  pending_files:
    - path: "editor-core/editor-lsp/src/main/kotlin/com/zerostudio/idea/editor/lsp/registration/LspServerDefinitionDiscovery.kt"
      requirement: "扫描内置、全局、项目配置并返回带来源诊断的定义"
    - path: "editor-core/editor-lsp/src/main/kotlin/com/zerostudio/idea/editor/lsp/registration/LspServerDefinitionMerger.kt"
      requirement: "实现项目 > 全局 > 内置的按 ID 覆盖和扩展名冲突"
    - path: "editor-core/editor-lsp/src/main/kotlin/com/zerostudio/idea/editor/lsp/registration/LspServerResolver.kt"
      requirement: "根据 workspace/document/extension/override 选择唯一启用定义"
    - path: "editor-core/editor-lsp/src/main/kotlin/com/zerostudio/idea/editor/lsp/workspace/LspWorkspacePathResolver.kt"
      requirement: "解析服务器可访问的真实工作区目录和路径能力"
    - path: "editor-core/editor-lsp/src/main/kotlin/com/zerostudio/idea/editor/lsp/registration/LspServerRegistrationCoordinator.kt"
      requirement: "协调定义解析、路径解析、InitializeParams 和现有 LspServerSessionManager"
  next_action_trigger: "按本设计从 P0/P1 开始实现 JSON 声明式服务器发现与注册，复用现有 LSP4J 调用链"
```
