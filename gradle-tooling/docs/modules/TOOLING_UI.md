# tooling-ui 模块职责

## 定位
Compose IDE 展示层，呈现工程、脚本、依赖、任务、诊断和运行状态。

## 职责
- 工程导入和 Workspace 浏览。
- 任务树、任务详情、执行控制、输出和进度。
- 依赖树、插件和仓库视图。
- 构建脚本编辑器的 Gradle 语义服务接入。
- 诊断中心、兼容性提示和缓存状态。
- Loading、Empty、Error、Success 四态和可访问性。

## 不负责
不创建 Connector/ProjectConnection；不直接依赖 Gradle Tooling API 或内部 SDK；不持久化 Gradle live objects。

## 依赖
只依赖 facade、tooling-api、tooling-event、tooling-model 和 UI 设计系统。

## 验收
UI 不阻塞主线程；状态来自单向数据流；长操作可取消；大型工程视图按需加载。
