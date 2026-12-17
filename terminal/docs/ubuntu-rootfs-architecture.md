# Ubuntu RootFS 生命周期架构

## 1. 范围与运行模型

ZeroStudio Terminal 的 Ubuntu 环境是 Android 宿主上的 PRoot 用户空间，不是启动独立 Linux Kernel 的虚拟机。Ubuntu Base 提供发行版根文件系统；Android 内核仍然是宿主内核，进程、文件系统视图和系统调用兼容由 PRoot 与 Android 宿主能力共同承担。

本架构覆盖：

1. 设备 ABI 识别与 Ubuntu Base 发行版解析。
2. PRoot / libtalloc 运行时下载与 SHA-256 校验。
3. Ubuntu Base 下载、官方校验清单解析与归档完整性验证。
4. 安装目录 staging、解包、RootFS 结构校验、备份切换和失败回滚。
5. 首次初始化、共享开发工具链目录准备。
6. 会话环境变量、绑定挂载和交互 Shell 启动。
7. 已安装状态检测、重试和失败恢复。

## 2. 源码职责

| 源码 | 职责 |
|---|---|
| `rootfs/UbuntuRootfsCatalog.kt` | 唯一 ABI 映射、发行版版本表、官方归档 URL、SHA256SUMS URL、本地归档名和 RootFS ID |
| `rootfs/UbuntuRootfsDownloader.kt` | 下载 Ubuntu Base、缓存并解析官方 SHA256SUMS、校验归档并原子落盘 |
| `rootfs/UbuntuRootfsInstaller.kt` | 将统一的安装参数传给初始化脚本，执行安装并验证最终 RootFS |
| `ui/screens/terminal/Rootfs.kt` | 兼容门面；提供应用目录、共享开发目录和环境就绪状态 |
| `ui/screens/downloader/Downloader.kt` | 下载 UI、进度状态、运行时依赖下载、校验和安装任务编排 |
| `ui/screens/terminal/MkSession.kt` | 为会话注入同一 Catalog 生成的 RootFS ID / 归档名和运行环境 |
| `ui/components/TerminalEnvironmentSelector.kt` | 从 Catalog 读取 Ubuntu 版本列表，避免 UI 版本列表与下载器分叉 |
| `assets/init-ubuntu-host.sh` | Ubuntu RootFS 解包、校验、初始化、宿主目录绑定和 Shell 启动 |

## 3. ABI 与 RootFS 身份

ABI 映射只能在 `UbuntuRootfsCatalog` 中维护：

| Android ABI | Ubuntu Base 架构 | 说明 |
|---|---|---|
| `arm64-v8a` | `arm64` | ARM64 Android 设备 |
| `armeabi-v7a` | `armhf` | 32 位 ARM Android 设备 |
| `x86_64` | `amd64` | x86_64 Android / Emulator |

当前不把 Android `x86` 自动映射到 i386：当前 Terminal PRoot 运行时 ABI 表没有 x86 运行时二进制，不能仅因 Ubuntu Base 存在 i386 归档就宣称端到端可运行。

Catalog 为一个版本和 ABI 生成不可分离的一组值：

- 官方归档文件名：`ubuntu-base-<archive-version>-base-<ubuntu-abi>.tar.gz`
- 本地归档文件名：`ubuntu-<settings-version>-<ubuntu-abi>.tar.gz`
- RootFS ID：`ubuntu-<settings-version>-<ubuntu-abi>`
- 下载 URL 和同目录的 `SHA256SUMS` URL

下载器、Rootfs 状态层和会话层都消费同一个 artifact，不再重复拼接 ABI、文件名或 ID。

## 4. 存储布局

设 Android 应用私有目录为 `<app-private>`：

```text
<app-private>/
├── files/
│   ├── proot
│   ├── libtalloc.so.2
│   ├── ubuntu-24.04-arm64.tar.gz
│   └── LinuxSystem/
│       └── ubuntu-24.04-arm64/
│           ├── .zerostudio-rootfs-ready
│           ├── etc/
│           ├── usr/
│           ├── bin -> usr/bin
│           └── ...
├── local/
│   ├── bin/
│   │   ├── proot
│   │   └── init-ubuntu-host
│   └── lib/
└── dev-environment/
    ├── activate.sh
    ├── bin/
    ├── jdk/
    ├── android-sdk/
    ├── rustup/
    ├── cargo/
    ├── gradle/
    └── env.d/
```

Ubuntu RootFS 是按版本和 ABI 隔离的；共享开发工具链位于 RootFS 外部，并通过 `/opt/zerostudio` 绑定挂载，避免每个发行版重复安装 JDK、Android SDK、Rust 和 Gradle。

## 5. 下载与完整性验证

下载顺序：

1. 根据设备 ABI 选择 PRoot / libtalloc 运行时资产。
2. 下载运行时资产到 `.part` 文件，使用仓库固定的 SHA-256 值校验。
3. `UbuntuRootfsDownloader` 从 Ubuntu Base 对应发行版目录读取 `SHA256SUMS`，并缓存到 `.checksums/`。
4. 精确匹配归档文件名并提取 64 位 SHA-256。
5. 下载 Ubuntu Base 到 `.part` 文件。
6. 校验 SHA-256；校验失败时删除临时文件并最多重试 3 次。
7. 校验通过后 rename 为正式归档名。

正式归档文件不会在下载完成前暴露。异常退出留下的 `.part` 文件会在下一次任务中清理。

当前实现验证 SHA-256，但尚未验证 `SHA256SUMS.gpg` 的 Ubuntu 签名。若后续需要抵抗镜像站 / TLS 信任链被攻破的场景，应增加 Ubuntu archive signing key 的 GPG 验签步骤。

## 6. 安装事务与恢复

安装器以 `TERMIX_INSTALL_ONLY=1` 调用 `init-ubuntu-host.sh`。脚本在此模式下完成 RootFS 安装与基础初始化后退出，不启动交互 Shell。

安装流程：

1. 检查归档是否存在。
2. 若当前 RootFS marker 和目录结构有效，跳过重复解包。
3. 创建同级 `.installing` staging 目录。
4. 通过 PRoot `--link2symlink` 解包，规避 Android app-private 文件系统对 tar hardlink 的限制。
5. 修复 Ubuntu usr-merge 链接。
6. 将 PRoot 产生的 `.l2s.*` hardlink 转换结果规范化为普通文件副本。
7. 检查 `etc/`、`usr/bin/` 和可执行 Shell。
8. 验证通过后将旧目录移入备份，再激活 staging；若激活或 marker 写入失败，尝试恢复旧目录。
9. 写入 `.zerostudio-rootfs-ready` marker。

staging 校验失败时，旧 RootFS 保留；只有新目录通过校验后才进入切换阶段，切换失败时通过备份目录回滚。安装成功后 Kotlin 层再次检查 marker、目录和 Shell，防止仅凭脚本退出码误报成功。

## 7. 首次初始化与运行

初始化阶段：

- 建立 `tmp`、`root`、`proc`、`sys`、`dev`。
- 设置 DNS、hostname 和 hosts。
- 建立共享开发环境目录与默认 `activate.sh`。
- 不覆盖用户已有的 `activate.sh`。

交互运行阶段：

- PRoot rootfs 指向当前 Catalog RootFS 目录。
- 绑定 Android 的 `/dev`、`/proc`、`/sys`、`/data`、`/sdcard`、`/storage` 和可用系统运行时目录。
- 将共享开发目录绑定到 Ubuntu 内部的 `/opt/zerostudio`。
- 设置 `HOME=/root`、`LANG=C.UTF-8` 和 Ubuntu PATH。
- 通过 guest `/bin/sh` 启动；优先使用 `MkSession` 传入且在 RootFS 中可执行的 `TERMIX_SHELL`，否则回退到 Bash，再回退到 sh。

`MkSession` 只从 Catalog 获取 `TERMIX_ROOTFS_ID` 和 `TERMIX_ROOTFS_ARCHIVE`，不再自己解析 ABI。

## 8. 就绪状态定义

Ubuntu 环境只有同时满足以下条件才算 Ready：

- PRoot 可执行文件存在。
- libtalloc 运行时存在。
- 对应版本与 ABI 的 RootFS 目录存在。
- `.zerostudio-rootfs-ready` marker 存在。
- `etc/` 和 `usr/bin/` 目录存在。
- `/bin/sh` 或 `/usr/bin/sh` 可执行。

仅存在下载归档不等于安装完成；仅存在 RootFS 目录也不等于安装完成。

## 9. 测试重点

`UbuntuRootfsCatalogTest` 覆盖：

- ARM64 -> arm64 映射和版本归档名。
- x86_64 -> amd64 映射。
- 多 ABI 设备按系统 ABI 优先顺序选择。
- 不支持的 ABI 和发行版返回 null。

设备侧验收还需要覆盖：

- 首次安装、重复启动和版本切换。
- 下载中断、校验失败、磁盘空间不足。
- staging 解包失败时保留旧 RootFS。
- Ubuntu 24.04 / 25.10 / 26.04 的 ARM64 启动。
- x86_64 emulator 的 amd64 启动。
- Shell 启动、DNS、共享开发目录和 bind mount。
