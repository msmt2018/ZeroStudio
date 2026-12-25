# gradle-compatibility 模块职责

## 定位
Gradle 版本、插件、JDK、Tooling API、AGP、KGP 和操作系统/运行环境兼容性管理。

## 职责
- 管理 Gradle 发行版与 Tooling API client 兼容矩阵。
- 区分 client JVM、Daemon JVM 和任务 Toolchain 的要求。
- 管理 AGP、KGP 和第三方插件支持范围。
- 检查 Android ART、独立 JVM client 和 Terminal Backend 的运行条件。
- 输出规则来源、严重程度、影响功能和可选修复建议。

## 不负责
不自行安装或升级用户工具链；不将未经验证的版本组合标记为兼容。

## 验收
兼容结果可追溯到规则来源和版本；未知组合标记为未验证而非兼容。
