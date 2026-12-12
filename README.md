# Gym Agent

个人使用的独立 Android 应用。可离线安排训练、逐组记录与恢复、查询历史、手动记餐、记录身体数据，并通过系统文件选择器备份。可选 DeepSeek 教练和餐照识别默认关闭。当前交付为本地 Debug 试用包，真机和真实模型验收情况见[任务看板](docs/dev/TASK_BOARD.md)。

## 第一次使用

1. 在「设置」核对可用器械、最小重量、步进或固定档位，按需修改热身比例。
2. 打开「今天 → 建立计划 → 添加动作」。点动作名配置重量、目标和热身，点「添加」可连续选动作。开始后按组确认，临时换动作使用「调整本场」。返回只会最小化，退出应用后可从「今天」继续。未确认的输入不保证跨进程保留。
3. 在「历史」查看计划快照和实绩，按场次纠错。在「身体」补录测量。同日趋势取最后一次，详细记录全部保留。
4. 在「今天 → 记一餐」选择食物、输入标签或先留待补项。确认后才计入当天。编辑餐次时可追加或跨日移动。
5. 在「设置 → 备份与恢复」将明文 JSON 保存到可信位置。进行中训练、放弃场次、凭据及待确认任务不导出。恢复是整份替换，先导出原数据并核对变更数量。

## 可选云端功能

在「设置 → 云端功能与教练偏好」输入自己的密钥并启用。模型名可配置，请参照 [DeepSeek 接口说明](https://api-docs.deepseek.com/zh-cn/) 和[图像输入说明](https://api-docs.deepseek.com/zh-cn/guides/vision/)。每次操作需另行确认发送，可能产生费用。关闭功能无法收回已发送的内容。

教练只能在当天首次开练前提交计划供预览。明确的时间和排除项请用结构化控件指定。长期偏好当前支持每天、工作日或周末的训练时长上限，需独立确认。开练后只支持手动调整本场。体重按任务单独授权。餐照在记餐草稿内选择，识别后核对食物和份量，再确认入账。相册原图和云端处理不受本应用控制。

## 本地构建

安装 JDK 17、Android SDK Platform 36 和 Build Tools 35.0.0。将 `JAVA_HOME` 指向 JDK 根目录，`ANDROID_HOME` 指向 SDK 根目录，也可以在本地 `local.properties` 配置 `sdk.dir`。首次运行需要下载构建依赖。

```powershell
.\gradlew.bat :agent-core:test
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
.\gradlew.bat :app:assembleDebugAndroidTest
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。最低 API 24，编译和目标 API 36。应用 ID 为 `com.shilei.gym`，调试包追加 `.debug`，versionCode 为 2。正式签名尚未配置。连接测试机后可运行 `.\gradlew.bat :app:connectedDebugAndroidTest`。共享集成用例使用随机命名的独立测试数据库。

## 目录

- [app](app/) 是 Android 应用，采用 Java 17、XML 和 View Binding。
- [agent-core](agent-core/) 是教练逻辑的独立 Java 模块。
- [AGENTS.md](AGENTS.md) 记录架构边界和验证约定。
- [开发计划](docs/dev/DEVELOPMENT_PLAN.md) 记录数据模型、模块边界、分工和验证顺序。
- [内容清单](docs/dev/CONTENT_SOURCES.md) 记录原创动作说明、示意图与食物参考值来源。

## 设计资料

第二版可查看[产品与技术设计](docs/dev/TRAINING_AGENT_DESIGN_V2.md)和[交互原型](docs/dev/GYM_AGENT_V2_PROTOTYPE.html)。原型用浏览器打开，仅演示合成场景。当前 APK 的实际交付范围见[验收看板](docs/dev/TASK_BOARD.md)。

[设计方案](docs/dev/TRAINING_AGENT_DESIGN.md) · [开工清单](docs/dev/TRAINING_AGENT_PREFLIGHT.md) · [历史审查报告](docs/dev/TRAINING_AGENT_DESIGN_REVIEW.md)

三份文件原样复制自 `gym-pro/docs/dev/`。文中的 `training-android/` 对应本仓库根目录。引用原仓库的相对链接应在 `gym-pro` 中查看，例如 `../../frontend/` 对应 `gym-pro/frontend/`。环境检查是当时的快照。构建不依赖原仓库。
