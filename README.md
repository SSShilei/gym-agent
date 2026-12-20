# Gym Agent

个人使用的独立 Android 应用。可离线安排训练、逐组记录与恢复、查询历史、手动记餐、记录身体数据，并通过系统文件选择器备份。可选 DeepSeek 教练和餐照识别默认关闭。当前正式构建为 [0.2.6](CHANGELOG.md#026)，支持在[教练对话内查看和选择训练建议](docs/dev/UX_025_DEVICE_REVIEW.md)、[持续跟进](docs/dev/COACH_CONTINUOUS_ACCEPTANCE.md)、[计划和模板编辑](docs/dev/PLAN_INTERACTION_REVIEW.md)、公斤与磅切换和离线动作示范。

[版本记录与下载](CHANGELOG.md) · [原型与 Android 对照图](docs/dev/V22_VISUAL.md) · [交互与验收](docs/dev/TRAINING_AGENT_DESIGN_V2.md) · [审查记录](docs/dev/V22_CODE_REVIEW.md)

## 第一次使用

1. 从今天右上角进入「设置」，核对可用器械、最小重量、步进或固定档位，按需修改热身比例。
2. 在「今天」选择训练或建立计划。胸、背、肩、腿分别保存配置，「其他」从空列表自由组合。开始后按组记录。用「切换动作」查看进度并恢复跳过的组。最近一组可从回执撤销。收起后从「今天」继续，结束须核对并确认。未保存输入在强制停止后可能丢失。
3. 在「历史」查看计划快照和实绩，按场次纠错。在「身体」补录测量。同日趋势取最后一次，详细记录全部保留。
4. 在「今天 → 饮食 → 记一餐」选择食物、输入标签或先留待补项。确认后才计入当天。编辑餐次时可追加或跨日移动。
5. 「AI 教练」里可以直接提问、查看本机统计或点「帮我安排训练」。生成草案后点日期修改动作，也可以输入「周一第1项改成4组」，先核对再导入。
6. 「计划」中点日期范围切周，点动作编辑组目标。顶栏可直接进入「模板」和「动作库」。模板先预览再排课，编辑模板后可单独同步已排日期。动作详情可直接设置目标并加入所选日，「场地与器械」在动作库右上角。「更多」提供本周计划工作组、编辑当天计划、另存模板和设为休息，按当天状态显示。点动作卡可加减组数、重量、次数或时长，也可选休息预设。排课规则在模板列表底部。
7. 在「设置 → 备份与恢复」将明文 JSON 保存到可信位置。仅迁移已保存业务数据及开练日期。进行中和放弃场次详情、会话、私有图片、凭据及待确认任务不导出。恢复是整份替换，先导出原数据并核对变更数量。

## 可选云端功能

在「设置 → 云端功能与教练偏好」输入自己的密钥并启用。模型名可配置，请参照 [DeepSeek 接口说明](https://api-docs.deepseek.com/zh-cn/) 和[图像输入说明](https://api-docs.deepseek.com/zh-cn/guides/vision/)。发送前核对资料范围，云端请求可能产生费用。可以仅发问题，也可主动勾选「本次对话沿用此范围」，同一前台对话最多沿用 10 分钟、含首次最多 6 条。扩大范围或退到后台后需重新确认。关闭功能无法收回已发送的内容。

周计划可离线逐题作答，确认发送后才会生成草案。逐日核对，换日需整体确认。当天首次开练后，教练不能改写当天计划。明确的时间和排除项请用结构化控件指定。长期偏好当前支持每天、工作日或周末的训练时长上限，需独立确认。开练后只支持手动调整本场。体重按任务单独授权。餐照在记餐草稿内选择，识别后核对食物和份量，再确认入账。相册原图和云端处理不受本应用控制。

## 本地构建

安装 JDK 17、Android SDK Platform 36 和 Build Tools 35.0.0。将 `JAVA_HOME` 指向 JDK 根目录，`ANDROID_HOME` 指向 SDK 根目录，也可以在本地 `local.properties` 配置 `sdk.dir`。首次运行需要下载构建依赖。

```powershell
.\gradlew.bat :agent-core:test
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
.\gradlew.bat :app:assembleDebugAndroidTest
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。最低 API 24，编译和目标 API 36。应用 ID 为 `com.shilei.gym`，调试包追加 `.debug`，versionCode 为 8，versionName 为 0.2.6-debug。正式包独立签名，安装与签名维护见[交付说明](docs/dev/V22_TEST_REPORT.md)。在无个人数据的专用测试机上可运行 `.\gradlew.bat :app:connectedDebugAndroidTest`。共享集成用例使用随机命名的独立测试数据库。

## 目录

- [app](app/) 是 Android 应用，采用 Java 17、XML 和 View Binding。
- [agent-core](agent-core/) 是教练逻辑的独立 Java 模块。
- [AGENTS.md](AGENTS.md) 记录架构边界和验证约定。
- [开发计划](docs/dev/V2_DEVELOPMENT_PLAN.md) 记录数据模型、模块边界、分工和验证顺序。
- [内容清单](docs/dev/CONTENT_SOURCES.md) 记录动作说明、离线图集授权及食物参考值来源。

## 设计资料

第二版可查看[产品与技术设计](docs/dev/TRAINING_AGENT_DESIGN_V2.md)和[交互原型](docs/dev/proposals/gym-agent-v22.html)。原型用浏览器打开，仅演示合成场景。当前 APK 的实际交付范围见[验收看板](docs/dev/V2_TASK_BOARD.md)。

[设计方案](docs/dev/TRAINING_AGENT_DESIGN.md) · [开工清单](docs/dev/TRAINING_AGENT_PREFLIGHT.md) · [历史审查报告](docs/dev/TRAINING_AGENT_DESIGN_REVIEW.md)

三份文件原样复制自 `gym-pro/docs/dev/`。文中的 `training-android/` 对应本仓库根目录。引用原仓库的相对链接应在 `gym-pro` 中查看，例如 `../../frontend/` 对应 `gym-pro/frontend/`。环境检查是当时的快照。构建不依赖原仓库。
