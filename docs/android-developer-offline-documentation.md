# Android 官方开发文档离线归档与全文检索方案

> 本文定义 ZeroStudio 后续建设 Android 官方开发文档离线库时的资源边界、官方现成资源获取方式、自行归档/生成方式、离线文件布局、SQLite 全文索引设计和完整性验收要求。
>
> 目标不是只保存某一个 API 页面，也不是只下载 AndroidX；目标是尽可能完整地归档 Google/Android 官方公开的 Android 开发资料，并提供无需联网的页面检索和全文搜索能力。

- 文档状态：方案设计
- 主站范围：`https://developer.android.com/`
- 建议归档格式：HTML + ZIP + SQLite FTS5
- 可选导出：PDF、Markdown
- 重要原则：官方现成离线资源优先复用；官方提供生成工具的优先使用官方工具；只有在线页面的内容才自行抓取和离线化。

---

## 1. 目标与范围

### 1.1 主归档范围：Android Developers

以 Android Developers 网站公开可访问的内容为主，不将范围限制为 `/reference/`、AndroidX 或单一产品。

至少需要发现和归档以下内容类别（分类是归档导航，不代表官网只包含这些类别）：

| 分类 | 典型内容 |
|---|---|
| 开发指南 | Android 开发概念、操作指南、最佳实践、架构建议 |
| API Reference | Android Platform、Android SDK、Java/Kotlin API、各类公开库 API |
| AndroidX / Jetpack | Compose、Activity、Fragment、Lifecycle、Navigation、Room、WorkManager、Paging 等 |
| Android Studio | IDE、编辑器、调试、Profiler、设备管理和插件相关文档 |
| SDK / NDK / 工具 | SDK Manager、Platform Tools、Build Tools、ADB、模拟器、NDK、CMake 等 |
| 构建与发布 | Android Gradle Plugin、Gradle 集成、依赖管理、签名、应用发布 |
| 语言与运行时 | Kotlin、Java、协程、ART、JVM 互操作等 Android 开发资料 |
| 设备类别 | 手机、平板、折叠屏、Wear OS、Android TV、Android Auto、Automotive、XR、ChromeOS 等 |
| Google Play | Play Console、应用发布、Play Billing、Play Integrity、Play 服务相关开发资料 |
| UI 与设计 | Compose UI、Material Design、无障碍、窗口尺寸、自适应布局 |
| 图形与媒体 | Graphics、OpenGL/Vulkan、Camera、Media、音视频、动画 |
| 平台能力 | 网络、蓝牙、位置、传感器、存储、权限、通知、后台任务 |
| 安全与隐私 | 应用安全、隐私、身份认证、密钥、数据保护 |
| 测试与性能 | 单元测试、UI 测试、Benchmark、Macrobenchmark、性能分析 |
| 教程与课程 | Codelabs、官方教程、分步实践课程 |
| 示例 | 官方 Sample、示例工程及其必要说明 |
| 版本与迁移 | Android 版本变化、API 变更、弃用说明、迁移指南、发行说明 |
| 历史资料 | 仍公开可访问的旧版指南、旧 API 文档和兼容性资料 |
| 其他公开内容 | Sitemap、导航或链接发现的其他 Android 开发资料 |

### 1.2 API Reference 必须覆盖多个体系

API Reference 不能等同于 AndroidX。至少要分别发现和处理：

1. **Android Platform API**：`android.*`、`dalvik.*`、`java.*` 等 Android SDK 对外 API 页面及其包、类、成员文档。
2. **AndroidX / Jetpack API**：`androidx.*` 全部可发现的公开 API。
3. **Jetpack Compose API**：Compose Runtime、UI、Foundation、Animation、Material、Material 3 等。
4. **Google Play services API**：各独立产品和库的公开参考文档。
5. **Google Play 相关库 API**：例如 Billing、Integrity 等实际公开的 API Reference。
6. **设备和平台 API**：Wear OS、TV、Automotive、XR、跨设备等实际公开的 API。
7. **Native / NDK API**：Android NDK、Native 开发公开参考资料。
8. **构建工具 API**：Android Gradle Plugin 等提供的公开 API 文档。
9. **其他官方公开 API**：以官网导航、Sitemap、产品文档入口实际发现结果为准。
10. **历史与弃用 API**：只要仍然公开可访问，就保留版本、弃用状态和原始来源，不因已弃用而自动删除。

API 的包名、类名、方法签名、字段、属性、构造器、继承关系、API Level/版本、弃用状态等应尽可能结构化提取；不能只把 API 页面当作普通文章。

### 1.3 扩展官方站点：单独管理，不混淆主站完整性

部分 Android 官方资料托管在独立站点。建议作为扩展数据集单独归档，不能把它们误报为已包含在 developer.android.com 主站镜像中。

| 站点 | 典型资料 | 建议边界 |
|---|---|---|
| [Android Open Source Project](https://source.android.com/) | AOSP 架构、平台构建、兼容性、系统开发指南 | 扩展档 |
| [Android Git repositories](https://android.googlesource.com/) | Android 源码、源码内文档、构建文件 | 按需选取；源码仓库不等同于网页文档 |
| [Kotlin](https://kotlinlang.org/docs/home.html) | Kotlin 语言、标准库、协程相关文档 | 独立语言文档集 |
| [Google Developers](https://developers.google.com/) | Google 其他产品/服务 API | 仅纳入 Android 开发实际依赖的产品范围 |
| [Firebase](https://firebase.google.com/docs) | Firebase Android SDK 和产品文档 | 独立产品文档集 |

扩展站点应有独立的 source、scope、manifest 和完整性统计。不要将第三方网站、非官方教程或搜索引擎缓存混入“Google 官方文档”统计。

---

## 2. 官方现成离线资源与自行生成资源

不能假设 Google 提供一个覆盖整个 developer.android.com 的统一离线 ZIP 或统一全文搜索数据库。应按资源逐项核实。

### 2.1 可直接获取或通过官方工具安装的资源

#### Android SDK Documentation

- 官方 SDK 文档入口：[Android SDK](https://developer.android.com/tools)。
- 可在 Android Studio 的 SDK Manager 中检查当前 SDK 仓库是否提供文档相关包。
- 命令行可用 `sdkmanager --list` 检查当前仓库实际可用的包；不要假设每个 SDK/渠道/版本都一定提供 Documentation 包。
- 安装后检查 SDK 根目录下是否存在 `docs/`、`index.html` 等文档文件。
- 该资源属于 SDK 文档，不等于 developer.android.com 全站镜像，也不能据此推断 AndroidX、Play services、Codelabs 等都已离线。

注意：SDK Platform（例如 `android.jar`）是编译接口/平台包，不是完整 API 网页文档。API 元数据、`android.jar`、源码注释和 Reference HTML 是不同类型的资源，必须分别标注。

#### 其他官方下载资源

对于 NDK、命令行工具、模拟器、SDK Platform、示例工程等，应使用其官方发布渠道或 SDK Manager。它们可能是开发工具、源码或示例，不应误分类为“离线文档包”。

每个资源都应记录：
- 官方下载页面或 SDK 包 ID；
- 实际版本和下载时间；
- 是否为文档、源码、工具、示例或 API 元数据；
- 是否包含可离线阅读的 HTML；
- 许可和再分发限制。

### 2.2 官方提供源码/工具，需要自行构建

#### AndroidX / Jetpack API Reference

官方源码仓库：

- [AndroidX Frameworks Support](https://android.googlesource.com/platform/frameworks/support/)
- [AndroidX 文档入门说明](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/docs/onboarding.md)

AndroidX 使用 Dackka 等文档生成基础设施从源码和 API 签名生成 Kotlin/Java API 文档。官方仓库的文档构建任务和离线化脚本可能随分支调整，必须以所检出分支的文档说明、Gradle 任务和脚本为准。

建议操作顺序：

```bash
git clone https://android.googlesource.com/platform/frameworks/support
cd support

# 先确认当前分支实际提供的文档任务
./gradlew tasks --all

# 阅读仓库 docs/onboarding.md 与文档构建说明
# 再执行该分支说明的 docs / zipDocs 等任务
```

某些 AndroidX 分支提供 `docs`、`zipDocs` 等任务以及离线化脚本；不能把任务名、脚本路径和输出路径硬编码为对所有分支永久有效。执行前应检查当前 checkout 的实际文件和任务定义。若生成 ZIP，应把它作为 AndroidX API 数据源之一，再纳入统一 manifest 和搜索数据库。

**边界：** AndroidX 生成结果不包含整个 Android Platform API，也不包含 Android Developers 所有指南、Android Studio、Google Play、Codelabs 等网页。

### 2.3 通常需要自行归档的在线内容

没有找到覆盖整个 developer.android.com 的官方统一全站离线包。对没有官方离线发行包的公开网页，应通过 Sitemap/链接发现、网页抓取、资源下载和离线化流程生成本地镜像。

典型范围包括：
- Guides、Develop、Training、Studio、Tools 等公开指南；
- 大部分教程、Codelabs 和最佳实践；
- 未包含在已安装 SDK 文档中的 API Reference；
- Google Play、设备类别和平台指南；
- 发行说明、迁移说明和历史网页。

在正式实施时应再次检查目标页面是否提供官方导出、下载、源码或离线包，避免重复抓取已有资源。

---

## 3. 页面发现与抓取策略

### 3.1 发现优先级

推荐使用多来源发现，不能只靠从首页递归点击链接：

1. 获取 `developer.android.com` 官方 Sitemap 及其子 Sitemap。
2. 解析官网导航、产品入口、API Reference 索引和包索引。
3. 从已发现页面继续解析站内链接。
4. 对 API Reference 单独建立包、类、成员发现流程。
5. 处理分页、版本切换、重定向、规范 URL（canonical）和语言版本。
6. 将扩展官方站点的 Sitemap 和页面索引放入独立数据集。

第三方 Sitemap 收集项目可以作为覆盖率交叉检查工具，但不能替代 Google 官方 Sitemap，也不能把第三方统计的链接数量当成当前官网的完整页面数量。

### 3.2 URL 与页面分类

每个发现的 URL 应记录：
- 原始 URL、规范 URL、最终重定向 URL；
- 标题、页面类型、所属产品/分类；
- 来源 Sitemap、发现父页面和发现时间；
- 语言、版本、API Level（可获得时）；
- HTTP 状态、Content-Type、抓取状态；
- 页面是否有可抓取正文、是否需要 JavaScript；
- 页面与资源的本地相对路径；
- 许可/再分发备注。

规范化 URL 时不得破坏具有实际意义的版本、语言或 API 参数。对 URL 去重应使用规范 URL 和内容指纹双重策略，保留别名和重定向关系。

### 3.3 下载与页面渲染

推荐分层工具：

| 工具 | 适用任务 |
|---|---|
| Wget | 静态站点、受限 URL 范围、资源和链接镜像 |
| HTTrack | 传统静态网站镜像 |
| Playwright / Chromium | 必须执行 JavaScript 才能呈现正文的页面 |
| Python + BeautifulSoup / lxml | HTML 解析、链接发现、正文抽取、离线链接改写 |
| Dackka | AndroidX 等源码驱动的 API 文档生成 |
| Chromium PDF | 将完成离线化的页面批量打印为 PDF |

注意事项：
- 不应对整个域名无限制递归下载。
- 采用域名白名单、路径范围、并发上限、请求间隔和重试退避。
- 尊重网站服务条款、robots 规则、版权声明和速率限制。
- 不绕过登录、访问控制、验证码或付费限制。
- 不把 Google Analytics、广告、在线评论等非必要第三方跟踪资源作为离线内容依赖。
- 处理页面动态加载、懒加载图片、代码标签、导航栏、版本选择器和锚点。
- 保留页面原始来源 URL 与抓取时间。
- 对无法抓取或无法渲染的页面记录原因，不要静默丢弃。

---

## 4. 推荐离线发行包结构

推荐先生成一个可解压目录，再压缩成 ZIP。不要把数据库和页面资源拆成互不关联的下载物。

```text
Android-Developer-Offline/
├── index.html
├── README.md
├── manifest.json
├── pages.jsonl
├── api-index.json
├── versions.json
├── search.sqlite
├── documents/
│   ├── developer.android.com/
│   │   ├── guides/
│   │   ├── reference/
│   │   ├── studio/
│   │   ├── tools/
│   │   └── ...
│   ├── source.android.com/          # 可选扩展数据集
│   ├── kotlinlang.org/              # 可选扩展数据集
│   └── ...
├── assets/
│   ├── css/
│   ├── js/
│   ├── images/
│   └── fonts/
├── samples/
├── pdf/                             # 可选
├── markdown/                        # 可选
├── reports/
│   ├── download-errors.jsonl
│   ├── missing-pages.jsonl
│   ├── broken-links.jsonl
│   └── integrity-report.json
└── licenses/
    └── source-licenses/
```

### 4.1 核心文件

| 文件 | 职责 |
|---|---|
| `index.html` | 本地文档首页、分类导航和搜索 UI |
| `manifest.json` | 数据集版本、来源范围、构建时间、统计和校验信息 |
| `pages.jsonl` | 每页一行 JSON，便于流式读取和增量更新 |
| `api-index.json` | API 包、类、成员、签名、版本和页面映射 |
| `versions.json` | Android、SDK、AGP、AndroidX 和产品文档版本 |
| `search.sqlite` | 页面、正文、API 符号和全文检索数据库 |
| `documents/` | 本地 HTML 和其相对资源 |
| `reports/` | 下载错误、缺页、坏链接和完整性报告 |

### 4.2 ZIP 分发

建议同时提供：
- 完整 ZIP：HTML、资源、SQLite 数据库、manifest 和报告；
- 可选轻量 ZIP：只包含 HTML、必要资源和精简索引；
- 可选 PDF 包：按章节或产品拆分，避免生成一个超大 PDF；
- 可选 Markdown 导出：用于代码审查、文本检索或 AI 工具导入。

ZIP 内所有链接应使用相对路径；解压到任意目录后都能打开。若浏览器安全策略不允许通过 `file://` 使用某些脚本能力，应提供本地只读 HTTP 服务启动方式，并在 README 中说明。不要依赖外部 CDN、在线字体、远程脚本或网络搜索服务。

---

## 5. 全文搜索数据库：SQLite FTS5

### 5.1 为什么选择 SQLite FTS5

SQLite 是嵌入式单文件数据库，适合随 ZIP 一起分发：
- 不需要单独部署数据库服务器；
- Android、Linux、Windows 和 macOS 都有成熟的 SQLite 支持；
- FTS5 提供全文索引、短语查询、前缀查询、BM25 相关性排序和摘要能力；
- 可以将页面元数据、API 结构和全文索引放在同一数据库；
- 数据库可通过事务更新，并能在打包前执行完整性检查。

建议把 SQLite FTS5 作为主搜索索引，JSONL 文件作为便于检查、迁移和重新建库的交换格式。

### 5.2 建议数据表

| 表 | 主要字段/职责 |
|---|---|
| `sources` | source_id、站点、官方来源、范围、许可说明 |
| `pages` | page_id、source_id、canonical_url、title、local_path、type、language、version、status |
| `page_content` | page_id、正文、代码文本、摘要、抽取版本 |
| `page_links` | source_page_id、target_page_id/URL、anchor、link_type |
| `assets` | asset_id、source_url、local_path、MIME、size、sha256 |
| `api_packages` | package_id、名称、生态、版本、页面 ID |
| `api_classes` | class_id、package_id、名称、全限定名、类型、页面 ID |
| `api_members` | member_id、class_id、名称、签名、类型、可见性、弃用状态、页面 ID |
| `versions` | 产品、版本、API Level、发布日期、支持状态 |
| `crawl_jobs` | URL、状态、尝试次数、HTTP 状态、错误、时间 |
| `page_fts` | 页面标题、正文、摘要和代码的 FTS5 索引 |
| `api_fts` | 包名、类名、成员名、签名和 API 说明的 FTS5 索引 |

### 5.3 FTS5 索引示例

以下是数据库设计示意，实际建库时需按目标 SQLite 版本和 tokenizer 可用性验证：

```sql
CREATE VIRTUAL TABLE page_fts USING fts5(
    title,
    headings,
    body,
    code,
    content='',
    tokenize='unicode61'
);

CREATE VIRTUAL TABLE api_fts USING fts5(
    package_name,
    qualified_name,
    member_name,
    signature,
    description,
    tokenize='unicode61'
);
```

页面表与 FTS 表应通过稳定的 `page_id` 关联；可选择外部内容表 + contentless/contentless-delete FTS5 方案，或普通 FTS5 表。选择前应验证目标 SQLite 版本支持情况，并实现一致的插入、更新、删除流程。

查询示例：

```sql
-- 页面标题、正文或代码搜索
SELECT page_id, title
FROM page_fts
WHERE page_fts MATCH 'pointer event'
ORDER BY rank
LIMIT 50;

-- API 类/成员名称和签名搜索
SELECT rowid, qualified_name, member_name, signature
FROM api_fts
WHERE api_fts MATCH 'PointerEventType OR pointerInput'
ORDER BY rank
LIMIT 50;
```

注意：以上为示意 SQL。正式实现应增加 page_id 映射、过滤条件、摘要生成和参数化查询；不要将用户输入直接拼接为 SQL。

### 5.4 搜索功能要求

- 全文检索：标题、章节标题、正文、代码块。
- API 符号检索：包名、全限定类名、接口、方法、构造器、字段、属性和签名。
- 精确检索：支持完整限定名和精确签名。
- 前缀检索：适用于类名、方法名和包名补全。
- 过滤：站点、产品分类、语言、Android 版本、API Level、库版本、文档类型、弃用状态。
- 相关性：标题和 API 名称权重高于正文普通命中；支持 BM25。
- 结果摘要：展示命中词附近的上下文。
- 页面跳转：搜索结果必须映射到本地 HTML 路径和锚点。
- 代码搜索：代码块单独保留，不能在 HTML 清洗时删除。
- 中英文：保留原始语言文本；对中文分词需评估自定义 tokenizer 或预处理策略，不能假设默认 `unicode61` 能提供理想中文词语分词。
- 增量更新：按 URL、内容 hash 和抽取器版本识别变化，只重抓/重建变化页面。
- 数据库重建：从保存的页面内容和 manifest 可重新生成索引，不应让数据库成为唯一内容副本。

---

## 6. API Reference 的结构化索引

API 页面必须同时保留原始 HTML 和结构化符号索引。

### 6.1 建议提取字段

**Package**
- package name；
- 所属产品/库；
- 文档版本；
- package overview 页面。

**Class / Interface / Enum / Annotation / Object**
- 全限定名；
- 声明类型；
- 泛型参数；
- 父类和接口；
- 可见性；
- 注释和说明；
- 页面 URL、锚点；
- 引入版本和弃用状态（可获得时）。

**Member**
- 名称；
- 完整签名；
- 返回类型；
- 参数名称和类型；
- 泛型信息；
- 可见性和修饰符；
- 引入/移除版本；
- Deprecated/Experimental 等状态；
- 说明、参数说明、返回值说明和异常说明；
- 对应页面与锚点。

### 6.2 Android Platform API 的特别要求

Android Platform API 必须按 Android 版本/API Level 关联。不能只拿最新页面覆盖旧版本，也不能把 `android.jar` 当作完整 Reference。

建议将以下数据区分保存：
- 官方 Reference HTML；
- SDK Platform 的 `android.jar`；
- API signature / API lint 等结构化元数据（在官方源码或 SDK 中可获得时）；
- Android 版本和 API Level；
- API 引入、弃用、移除信息。

这些数据可以互相校验，但来源类型必须分别标记。

### 6.3 AndroidX 与其他库 API

AndroidX 的 Dackka 输出可作为 AndroidX API 的重要来源。Google Play services、Billing、其他 SDK 或独立产品的 API 文档应按其实际官方发布方式处理，不能假定都由 AndroidX 的 Dackka 生成。

---

## 7. 离线 HTML 与 PDF 处理

### HTML

- 保留正文、标题层级、代码示例、表格、图片、API 声明和锚点。
- 下载页面依赖的必要 CSS、JS、字体和图片。
- 将站内链接改写为相对本地路径。
- 保留外部链接原 URL，并在离线 UI 中标识为外部链接。
- 清理跟踪、广告和不必要的在线依赖，但不要误删文档正文或示例。
- 页面中保留“原始来源”和“抓取时间”。
- 对动态页面优先保存渲染后 DOM，同时尽可能保留原始 HTML 响应作为审计副本。
- 不应把所有页面强行合并成一个巨大 HTML 文件。

### PDF

PDF 是辅助格式，不应作为唯一归档格式：
- 适合打印、标注和长期阅读；
- 不适合完整保留交互导航、代码复制体验和页面链接；
- API 类/成员数量巨大，按类、包或产品拆分；
- 记录生成时间和源 HTML 版本；
- 对代码块、表格、长签名和深色主题进行渲染检查。

---

## 8. 版权、许可和再分发

“公开可访问”不等于“可以不受限制地重新分发”。

在下载和公开发布 ZIP 前：
1. 检查每个来源站点的服务条款、版权声明和适用许可。
2. 区分 Google 文档正文、开源项目文档、第三方 SDK 文档、图片、字体和示例代码的许可。
3. 保留原始作者、版权声明、许可文本和来源链接。
4. 对许可不明确或不允许再分发的内容，只保留允许的本地使用索引/元数据，或仅提供下载脚本让用户从官方源获取。
5. 不移除版权、商标、归属和许可声明。
6. 不绕过访问控制、登录、付费墙或技术限制。
7. 对公开发布的离线包提供来源清单和许可报告。

建议 manifest 中每个 source/page 都可以关联许可状态：`redistributable`、`local-use-only`、`metadata-only`、`unknown-review-required`。未知许可不得默认标记为可公开再分发。

---

## 9. 完整性、版本和增量更新

### 9.1 必须生成的报告

- 发现 URL 总数；
- 去重后的规范 URL 数；
- 成功下载页面数；
- 成功渲染页面数；
- 页面正文抽取成功数；
- 资源下载成功/失败数；
- API package/class/member 结构化数量；
- 重定向、重复页面、软 404 数；
- 缺失页面和失败原因；
- 站内坏链接数量；
- 外部链接数量；
- 数据库记录数和 FTS 索引记录数；
- 每个来源站点/分类/版本的覆盖率。

不能仅以 ZIP 大小或下载文件数量宣称“完整”。完整性必须基于发现清单、抓取状态、页面解析和链接验证报告。

### 9.2 增量更新

每次更新应：
1. 重新获取 Sitemap 和入口索引。
2. 比较 URL 集合，识别新增、删除、重定向和变化页面。
3. 对候选页面执行条件请求或内容 hash 比较。
4. 只重新下载发生变化的页面和资源。
5. 更新页面正文、API 索引和 FTS5。
6. 对失效 URL 保留历史记录和最后成功版本。
7. 生成新 manifest 和差异报告。
8. 保留上一个可用发行包，避免更新失败破坏旧包。

建议使用 `source_version`、`crawl_timestamp`、`content_sha256`、`extractor_version` 和 `index_schema_version` 记录可追溯信息。

---

## 10. 建议的实施阶段

### Phase 1：官方现成资源盘点
- 检查 SDK Manager 当前实际可安装的文档包。
- 收集各 SDK Platform 和官方工具版本信息。
- 检查 AndroidX 当前分支的文档构建说明、Gradle 任务和离线化脚本。
- 输出官方现成资源清单，记录版本、下载地址和限制。

### Phase 2：全站发现清单
- 获取 developer.android.com 官方 Sitemap。
- 解析子 Sitemap 和公开页面。
- 解析 API Reference 的平台 API、AndroidX 和其他产品入口。
- 生成去重后的 URL 清单和分类统计。
- 建立失败重试和限速机制。

### Phase 3：网页归档
- 按站点/产品/路径分批抓取。
- 静态 HTML 优先使用普通 HTTP 抓取。
- 动态页面使用浏览器渲染。
- 下载必要资源并离线化链接。
- 保留原始 URL、页面内容和抓取日志。

### Phase 4：API 结构化
- 解析 Platform API Reference。
- 纳入 AndroidX 官方生成的 API Reference。
- 分别接入 Google Play services 和其他独立 SDK 的官方 API 文档。
- 生成 package/class/member 索引和版本关联。

### Phase 5：SQLite 搜索和离线浏览
- 设计并迁移 SQLite schema。
- 构建 FTS5 页面和 API 索引。
- 实现本地搜索入口、过滤器、摘要和页面跳转。
- 确保解压后不依赖网络服务。

### Phase 6：验证和发行
- 执行完整性、坏链接、搜索质量和离线可用性检查。
- 生成 manifest、许可报告和覆盖率报告。
- 生成 ZIP；按需生成 PDF/Markdown。
- 发布前核对每个来源的再分发许可。

---

## 11. 推荐的最终交付物

| 交付物 | 说明 |
|---|---|
| `Android-Developer-Offline.zip` | 主站离线 HTML、资源、SQLite、manifest 和报告 |
| `Android-Developer-Offline-Extended.zip` | 可选扩展官方站点数据集，独立许可和来源统计 |
| `Android-Developer-Offline-PDF.zip` | 可选分章节 PDF |
| `Android-Developer-Offline-MD.zip` | 可选 Markdown 文本导出 |
| `source-catalog.json` | 官方现成包、源码生成器、在线站点的来源目录 |
| `download-manifest.json` | URL、版本、hash、下载状态和许可状态 |
| `search.sqlite` | SQLite FTS5 全文和 API 符号检索数据库 |
| `coverage-report.html` | 页面发现、抓取、解析和链接完整性报告 |

## 12. 官方入口与工具

### Android Developers
- [Android Developers](https://developer.android.com/)
- [Develop Android](https://developer.android.com/develop)
- [Android API Reference](https://developer.android.com/reference)
- [Android Platform API Reference](https://developer.android.com/reference/android)
- [AndroidX API Reference](https://developer.android.com/reference/androidx)
- [Android Studio](https://developer.android.com/studio)
- [Android SDK tools](https://developer.android.com/tools)
- [Android platform releases](https://developer.android.com/tools/releases/platforms)
- [Android Codelabs](https://developer.android.com/courses)

### 官方源码和文档生成
- [AndroidX source repository](https://android.googlesource.com/platform/frameworks/support/)
- [AndroidX documentation onboarding](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/docs/onboarding.md)
- [Android Open Source Project](https://source.android.com/)
- [Android source repositories](https://android.googlesource.com/)

### 抓取、解析和离线化工具
- [Wget](https://www.gnu.org/software/wget/)
- [HTTrack](https://www.httrack.com/)
- [Playwright](https://playwright.dev/)
- [Beautiful Soup](https://www.crummy.com/software/BeautifulSoup/)
- [SQLite FTS5](https://www.sqlite.org/fts5.html)
- [SQLite](https://www.sqlite.org/)

---

## 13. 结论

最终方案应采用“官方资源复用 + 官方工具生成 + 在线页面归档 + 统一检索数据库”的混合模式：

- SDK Manager 实际提供的离线文档包直接安装和归档；
- AndroidX 使用对应源码分支提供的官方文档生成流程；
- Android Platform API 与 AndroidX 分开收集，不能互相替代；
- 其他 Google/Android 官方产品 API Reference 按各自文档系统单独发现和处理；
- developer.android.com 的 Guides、Tools、Studio、Training、设备平台、Play、Codelabs 等在线资料通过 Sitemap 和页面链接发现；
- 最终用 HTML 保存可读内容，用 SQLite FTS5 建立全文搜索和 API 符号检索，用 ZIP 统一分发；
- 通过 manifest、版本记录、许可清单和覆盖率报告证明归档范围与实际完成情况。

**“完整”必须是可度量的：以某次抓取时官方公开 Sitemap、导航入口和 API 索引所发现的 URL 集合为基线，逐页报告成功、失败、跳过和许可受限情况。不得把未检查的页面、未下载的独立站点或未验证的 SDK 包宣称为已完整离线。**
