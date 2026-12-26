# 诊断数据模型与 Quick Fix 设计

## 1. 统一诊断实体

建议的逻辑字段：

| 字段 | 含义 |
| --- | --- |
| id | 单次诊断实例标识 |
| fingerprint | 跨运行稳定指纹，用于去重和基线 |
| ruleId | 规则标识；保留原始工具规则 ID |
| sourceId | 诊断来源 Provider/服务器/分析器 |
| analyzerVersion | 产生结果的工具版本 |
| languageId | 语言或文件类型 |
| severity | FATAL、ERROR、WARNING、WEAK_WARNING、INFORMATION、HINT |
| category | syntax、semantic、type、correctness、security、performance、style、configuration 等 |
| message | 面向用户的简短描述 |
| description | 可选详细说明 |
| location | URI、Range、文档版本及位置编码 |
| relatedLocations | 相关文件和范围 |
| evidence | 工具实际提供的证据、代码片段或规则依据 |
| confidence | 来源明确提供时才填写；不得自行伪造 |
| tags | deprecated、unnecessary、unverified 等标准化标签 |
| fixes | 可用修复候选 |
| createdAt | 结果生成时间 |
| inputFingerprint | 分析输入和配置的指纹 |

必须保留原始诊断元数据，统一字段不能导致工具特有信息丢失。

## 2. 坐标与版本

- 内部文档范围必须沿用 Editor Core 的权威文档坐标契约。
- LSP 的 Position 编码按会话协商结果转换，不得假定所有服务器都是 UTF-16。
- 编译器和命令行工具的行列格式需由对应 Provider 明确声明其计数规则。
- 诊断范围必须关联文档 revision；无法确认版本时标记为非版本绑定结果。
- 文件 URI 规范化不得破坏 Android URI、工作区路径和符号链接语义。

## 3. 去重与聚合

不能只按 message 文本去重。候选 fingerprint 应结合规范化 URI、规则 ID、范围、符号/表达式上下文和来源规则映射。不同工具报告同一根因时可以折叠显示，但必须保留各来源及其详情。规则 ID 不同且语义未确认相同，不应强行合并。

## 4. 修复等级

- **A：工具确定性修复**。工具明确提供安全、可验证的 edit，例如格式化或确定性 quick fix。
- **B：ZeroStudio 确定性规则修复**。由经过测试的内建规则产生。
- **C：上下文相关建议**。需要用户确认，应用前展示差异。
- **D：结构/架构级修改**。仅提供建议，不默认自动应用。

服务器提供 Code Action 不代表其必然安全；平台必须检查 edit 范围、文档版本、文件权限和多文件影响。

## 5. Quick Fix 事务流程

1. Provider 产生候选 Fix。
2. Fix Engine 校验来源、目标文件、文档 revision 和前置条件。
3. 将修复转换为 Editor Core 支持的 Workspace Edit/文档事务。
4. 检查多文件冲突及用户并发编辑。
5. 对需要确认的修复展示变更预览。
6. 应用事务并记录可恢复的撤销信息。
7. 对受影响文件重新分析。
8. 验证目标诊断是否消失、是否引入新的高严重级别问题。
9. 验证失败时提供回滚或明确的部分应用状态。

## 6. 原子性与失败处理

优先使用文档层已有事务能力。多文件事务如果无法保证原子性，必须明确记录已应用文件、失败文件和恢复操作；不得宣称原子提交。修复不能绕过文档版本检查或直接写磁盘覆盖未保存内容。

## 7. 抑制与基线

- 抑制规则需包含作用域、原因、创建者/时间和失效条件。
- 支持文件、规则、目录和项目级范围，但避免宽泛忽略掩盖新问题。
- 基线使用稳定 fingerprint；路径或规则变化时提供迁移/失效提示。
- 历史结果与当前诊断分离，不能把旧诊断显示为当前活动问题。
