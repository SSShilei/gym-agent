# Gym Agent

个人安卓训练、饮食记录与 AI 教练项目。当前是可构建的工程骨架，提供「今天」空状态页。训练记录、数据库业务、教练和餐照流程尚未实现。

## 本地构建

安装 JDK 17、Android SDK Platform 36 和 Build Tools 35.0.0。将 `JAVA_HOME` 指向 JDK 根目录，`ANDROID_HOME` 指向 SDK 根目录，也可以在本地 `local.properties` 配置 `sdk.dir`。首次运行需要下载构建依赖。

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:lintDebug :agent-core:check
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。最低 API 24，编译和目标 API 36。应用 ID 暂定 `com.shilei.gym`，调试包追加 `.debug`。正式签名尚未配置。

## 目录

- [app](app/) 是 Android 应用，采用 Java 17、XML 和 View Binding。
- [agent-core](agent-core/) 是教练逻辑的独立 Java 模块。
- [AGENTS.md](AGENTS.md) 记录架构边界和验证约定。

## 设计资料

[设计方案](docs/dev/TRAINING_AGENT_DESIGN.md) · [开工清单](docs/dev/TRAINING_AGENT_PREFLIGHT.md) · [历史审查报告](docs/dev/TRAINING_AGENT_DESIGN_REVIEW.md)

三份文件原样复制自 `gym-pro/docs/dev/`。文中的 `training-android/` 对应本仓库根目录。引用原仓库的相对链接应在 `gym-pro` 中查看，例如 `../../frontend/` 对应 `gym-pro/frontend/`。环境检查是当时的快照。构建不依赖原仓库。
