# 首版开发与验收看板

截至 2026-12-13，Debug 试用包已安装，Android 17 真机的 4 项仪器测试通过。真实模型、其他系统版本和完整发布条件仍需验证。

## 开发进度

| 设计 v0.9 验收项 | 已实现与已验证 | 待实测或限制 |
| --- | --- | --- |
| 基线、架构与隔离 | 原工程 cbca126 无测试源。公共基础 6e7c3d9，导航及状态 8103af1。四个 codex/gym-* 工作树分两批开发，主控维护数据库、Gradle、Manifest 和导航 | 旧工程没有业务库，本次首次建立 Room v1，已导出结构。后续变更必须补迁移及保留数据测试 |
| 一、离线训练 | 训练 ed38d8a，界面 ad6a083。60 个动作、9 个原创示意、器械、日期计划、复制、拖动、训练快照、实绩、倒计时、本场调整、历史。点击用例覆盖建计划、重复动作、调整、最小化续练、结束与回看 | 已覆盖合成时钟跨日、重开 Room 和界面重建。仍需真机断网、杀进程、锁屏、设备重启与改系统时钟验证。只保证回到前台时按时钟恢复，无后台闹钟 |
| 二、热身、身体与备份 | 热身下限、档位去重和手改保护，体重及围度同日多次、日末趋势，备份版本 1。共享用例验证再次打开数据库、备份往返、损坏文件、预览冲突与回滚 | 需跨机文件往返、系统迁移排除、覆盖安装、设备密钥失效、个人长期数据量与低内存验证 |
| 三、手动饮食 | 业务 d261747，界面 8d244be。12 条参考食物、自建、包装与整份、估算、待补、跨日移动和幂等追加。404.2 千卡示例与页面确认通过 | 食物值按设计表录入，未逐项重新下载 USDA 全量库或做品牌覆盖率实测 |
| 四、教练 | 运行器 692245f，主控集成凭据、授权、SQL、预览、确认和反馈。合成响应覆盖 SSE 分片、异常、撤权、参数、冲突、旧回执和独立偏好 | 从未使用真实密钥或调用真实模型。偏好限时长上限，范围为每天、工作日或周末。自动替换限相同计量，新负荷留空待填。复杂自由文本不能替代硬限制控件 |
| 五、餐照 | CameraX 内存拍摄、Photo Picker、裁剪旋转、确认后一次请求、本地匹配、修订并独立确认。合成候选经页面重建后仍需确认入账 | 尚未实机拍摄、验证拒权、检查原图与应用缓存残留、测量峰值内存或比较真实识别与称重结果 |
| 六、有限 ReAct | 手选单次或分步查证。默认 3 工具轮、6 调用、4 请求、45 秒。合成测试覆盖完整工具往返压缩、恢复、超额、取消、迟到分片、配置切换与回退 | 真实模型的 1500 token 长计划、偏好准确率、缓存命中、P95、单次与扩展配置质量和成本对照未执行。未启用扩展预算 |

## 合并后的实际结果

环境为 Windows、JDK 17.0.12、Gradle Wrapper 8.14.3、AGP 8.13.0、SDK Platform 36、Build Tools 35.0.0。会话中临时指定本机 ANDROID_HOME，工程不依赖本机绝对路径。

~~~powershell
.\gradlew.bat :agent-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest --offline --rerun-tasks --continue --console=plain
.\gradlew.bat :app:connectedDebugAndroidTest -q
~~~

- 第一条命令成功，91 个任务执行。JUnit 报告共 58 项，0 失败、0 错误、0 跳过。核心 10 项，应用 48 项。应用包括训练 10、身体 2、饮食 5、视觉协议 4、教练协议 9、草案集成 5、Room 5、跨模块 2、训练 UI 3、身体饮食与工具 UI 3。涉及 Android 的本地用例运行于 Robolectric API 34。
- Lint 为 0 错误、9 警告，均为 Gradle、AGP 或依赖可更新提示。构建另有 Gradle 和旧系统兼容 API 的弃用提示。调试 APK 和设备测试 APK 均已构建。应用包位于 app/build/outputs/apk/debug/app-debug.apk。apksigner verify --verbose 验证 v2 签名成功，aapt dump badging 确认 com.shilei.gym.debug、versionCode 2、API 24 至目标 36。业务权限为相机和联网。
- 首次执行第二条命令时没有连接设备。接入手机后使用已安装的调试包和独立测试包，直接运行 AndroidJUnitRunner，结果见下节。
- 独立代码审查与复验已完成。修复过大单行记录、凭据操作乱序、导入条目 ID 校验、旧偏好覆盖、旧任务误清理、恢复后预算与工具 ID、休息编辑丢输入、逐条修复禁用器械、跨午夜日期、弹窗生命周期与旧版导航栏对比度。测试使用合成记录和固定响应。未修改参考项目。

## 2026-12-13 真机回归

Android 17（API 37），1080 × 2376，逻辑密度 480 dpi。主应用 0.1.0-debug，versionCode 2。独立安装应用和测试包后执行以下命令。运行器会重启应用进程，进行中的未提交输入可能丢失，应先退出编辑。

~~~powershell
adb shell am instrument -w -e class com.shilei.gym.OfflineFlowTest,com.shilei.gym.DeviceUiTest com.shilei.gym.debug.test/androidx.test.runner.AndroidJUnitRunner
adb shell am start -W -n com.shilei.gym.debug/com.shilei.gym.MainActivity
.\gradlew.bat :agent-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest --offline --rerun-tasks --continue -q
~~~

- 真机返回 OK (4 tests)，耗时 6.171 秒。两项共享用例在随机命名的 Room 测试库上验证重复动作替换、重新打开数据库、合成跨日与重启时钟、重复确认、餐次、测量、备份往返及损坏文件拒绝。
- 新增两项真机页面用例。启动 Activity 前注入内存 Room 库，切换四个底栏入口并打开记餐入口。用合成计划开练、编辑重量和次数、完成一组，重建 Activity、最小化、继续，核对场次 ID 和休息对应的组 ID。未向正常业务库添加测试记录。
- 测试后正常首页冷启动成功，单次 TotalTime 为 393 毫秒，原有计划入口可见。本地 58 项全部通过，两项共享用例在本地和手机各运行一次。Lint 为 0 错误、9 条版本更新提示。
- 本轮没有切换系统网络、锁屏、重启设备、强制回收训练中进程或调用真实模型。页面用例通过 View 点击和赋值执行，未测试实体触控、输入法遮挡或相机实拍。

## 交付检查

1. 用设备检查并排安装、覆盖升级、飞行模式、窄屏大字体、中文输入法、应用退后台与进程回收。对照[开工清单](TRAINING_AGENT_PREFLIGHT.md)做完整训练和一整天饮食回归。
2. 用独立的测试数据集核对备份跨设备恢复、超限拒绝、授权撤回与系统自动备份排除。密钥、回执、餐照和任务不得进入导出文件。
3. 用户明确授权真实模型测试后，使用合成事实运行设计第 7.1 节对照并记录模型、耗时、有效草案率、未知用量、错误原因和成本。未达到门槛时保留现有默认策略。正式签名和发布另行处理。
