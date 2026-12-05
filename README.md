# Digital Modern

这是 [hneemann/Digital](https://github.com/hneemann/Digital) 的现代化跨平台 Fork（基于上游最新 `master` 保持共同 Git 祖先），在保留 Digital 全部数字逻辑仿真、测试、FSM、HDL 导出与 74xx 器件库能力的基础上，加入了全平台现代 UI、触控板/触控屏适配、原生安装包自动化构建以及面向 AI 的 Digital MCP Server。

> 本项目是非官方 fork。Digital 原作者和原项目的版权、许可证（GPL v3）及技术成果归原项目所有。

## 主要改进

- **全平台现代 UI 与实时缩放**：macOS、Windows、Linux 统一采用 FlatLaf 现代样式与系统深浅色自动跟随（Windows 自动匹配微软雅黑 + LCD ClearType 抗锯齿；macOS 支持原生 Vibrancy / Liquid Glass 侧边栏与原生文件对话框）；支持在设置里调节 UI 放大比例并即时生效，已修复高分屏（HiDPI）双重缩放问题。
- **自动整理布局与智能避障布线**：工具栏与编辑菜单新增「自动整理布局」（`CircuitAutoLayout` + `CircuitAutoRouter`），可根据电路逻辑关系自动分层排列元件并避障走线；手动拉线时支持智能避障与 `Space` / `F` 翻转折线方向。
- **高频效率与交互升级**：多标签页工作区、非阻塞内联查找栏（`⌘F`/`Ctrl+F`）、右侧实时属性检查器与电路 I/O 端口概览（`⌘I`/`Ctrl+I`）、侧边栏搜索回车直选与拖拽放置、引脚吸附高亮、画布右键菜单。
- **自动保存与热退出恢复**：未保存电路每 30 秒自动快照至系统 `~/Documents/Digital/autosave/`；未保存直接关闭后再次打开，会自动恢复上次未保存的标签页草稿。
- **触控板与触控屏优化**：macOS 原生 AppKit 双指捏合缩放、双指滑动平移画布、实体鼠标滚轮缩放；工具栏「触控模式」大热区开关，支持手指拖拽预览并松手放元件/连线、画布长按右键菜单与右下角悬浮操作栏。
- **全平台自带 JDK 21 的 Release 包**：GitHub Actions 自动构建并发布 macOS `.dmg`、Windows 原生 `Digital.exe` 便携包、Linux 便携包与通用 JAR。
- **Digital MCP Server**：位于 `mcp/`，支持 AI 自动构建 `.dig` 电路、运行仿真测试并导出 SVG/PNG 预览。

## 下载与运行（推荐）

直接前往本仓库的 **GitHub Releases** 下载对应平台的最新安装包（无需单独安装 Java）：

- **macOS (Apple Silicon)**：`Digital-modern-macos-arm64.dmg` — 打开后将 `Digital.app` 拖入 `Applications`（首次打开若提示未签名，右键 → 打开）。
- **Windows (x64)**：`Digital-modern-windows-x64.zip` — 解压后直接双击 `Digital\Digital.exe`（带原生图标、无黑框）。
- **Linux (x64)**：`Digital-modern-linux-x64.zip` — 解压后运行 `./Digital.sh`。
- **通用便携 JAR（需本机 JDK 21）**：`Digital-modern-portable-jar.zip` — 解压后双击 `Digital.jar` 或运行 `java -jar Digital.jar`。

## 从源码构建与测试

需要 **JDK 21** 与 **Maven 3.9+**：

```bash
# 使用 Maven 构建完整 fat-jar（产出 target/Digital.jar）
mvn -B -DskipTests -Dcheckstyle.skip -Denforcer.skip -Djacoco.skip -Dmaven.javadoc.skip package

# 运行完整 Java 单元测试
mvn test

# 运行现代 UI 无头冒烟测试
./modern/test.sh
```

在 macOS 上也可以使用本地打包脚本。它**只依赖 JDK 21**，不需要 Maven：
依赖 jar 会自动从本地 Maven 缓存（`~/.m2/repository`）或 `modern/lib/` 解析，
`modern/dist/Digital.jar` 是自包含的（类 + 资源 + 全部运行时依赖）。

```bash
./modern/build.sh jar       # 编译全部源码，生成自包含的 modern/dist/Digital.jar
./modern/build.sh app       # 打包 macOS Digital.app（含内置 JDK 21 运行时）
./modern/build.sh portable  # 生成跨平台便携包 Digital-modern.zip
./modern/build.sh vibrancy  # 编译原生 macOS vibrancy + 捏合缩放动态库
./modern/test.sh            # 运行无头冒烟测试（明暗两套外观）
java -jar modern/dist/Digital.jar
```

JDK 按 `JDK21` 环境变量 → `./modern/build.sh deps` 下载的 `.runtime/` →
`/usr/libexec/java_home -v 21` → `PATH` 上的 javac 的顺序自动探测。
`./modern/build.sh deps` 可下载缺失的 JDK 21、Maven 和 GraalVM。

## 目录结构

```text
.
├── pom.xml                  # Maven 构建配置（Java 21 + FlatLaf + JNA）
├── src/
│   ├── main/java/           # Digital 核心与现代 UI/UX 源码
│   ├── main/resources/      # 多语言资源与 Lucide 图标字体
│   ├── main/dig/            # 内置 74xx 器件库（lib/）与示例电路
│   └── test/                # 上游 JUnit 单元测试
├── modern/                  # 打包脚本、原生 macOS 动态库、图标资产与冒烟测试
├── mcp/                     # Digital MCP Server 与测试
└── .github/workflows/       # 全平台自动构建与 Release 工作流
```

## MCP 配置示例

详见 [mcp/README.md](mcp/README.md) 与 [mcp/mcp-config.example.json](mcp/mcp-config.example.json)。核心环境变量指向根目录构建产物 `target/Digital.jar` 或 `modern/dist/Digital.jar`。
