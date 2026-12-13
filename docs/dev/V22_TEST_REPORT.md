# Gym Agent V2.2 测试和交付

2026-12-13 · codex/gym-v2 · 版本 v0.2.2 · 应用代码 32f14f7

[下载签名 APK](https://github.com/SSShilei/gym-agent/releases/download/v0.2.2/Gym-Agent-0.2.2.apk) · [版本记录](https://github.com/SSShilei/gym-agent/releases/tag/v0.2.2) · [原型与实机逐屏核对](V22_VISUAL.md) · [独立复核](V22_CODE_REVIEW.md) · [全部验收编号](V2_REQUIREMENTS_TRACEABILITY.md)

## 安装和升级

- 私有仓库，浏览器需登录有权访问该仓库的 GitHub 账号。正式包 com.shilei.gym，versionName 0.2.2，versionCode 4，最低 API 24，目标 API 36。APK 字节数 8070884，已通过 apksigner v2、v3 验签。
- APK SHA-256 为 `E444471BC315805ED2D861C32C98B468576EB3F2B7CCF191FD87F9CD3EFAE2F9`。签名证书 SHA-256 为 `150bd9ca11e98fb61c01ea31d1de5ee3d3f9c4f6e6e201d7c81d2112064196c1`。
- 正式包和 .debug 为不同应用。旧调试版用户若要迁移，先完成活动训练，再从原应用导出备份，在正式版预览核对后恢复。不要先卸载旧包。恢复是替换操作，备份不含私人照片、密钥、临时草稿和会话。保留旧应用直至核对业务数据和媒体。新备份含腰围目标时需使用 V2.2 或更新的兼容版本。
- 首次签名使用专用 RSA 密钥。密钥库与 Windows DPAPI 加密口令位于当前用户目录的 .android/gym-agent-signing，未加入 Git 或附件。后续使用相同机器和账户运行 tools/v22/sign-release.ps1，不能重新初始化。签名仅本地保管，尚未做异地密钥恢复演练。更换或重装系统前应安全备份签名材料和恢复能力，单独拷贝 DPAPI 文件不足以迁移。

## 最终执行

|项目|结果|范围|
|---|---|---|
|agent-core:test|12/12|Java 17，问卷、运行器、事件与预算|
|app:testDebugUnitTest|198/198|JVM、Robolectric、Room，合计失败 0、错误 0、跳过 0|
|AndroidJUnitRunner|37/37|隔离应用 v22verify，DeviceUiTest 18、CoachDeviceTest 7、Upgrade22Test 2、WorkoutDeviceTest 1、OfflineFlowTest 2、V2MigrationTest 7。共享用例与本地测试重叠|
|Lint|Debug 0 错误、20 条版本提示，Release 未报告问题|依赖版本提示未在本次界面改动中升级|
|构建和安装|Debug、测试 APK、Release 构建通过|正式 APK 独立验签、核对最终清单并在设备启动。全套写入用例只运行于相同源码的隔离验证包|

主控实际使用项目 Wrapper，在工程根目录离线构建。隔离构建先于普通构建，安装前用 aapt 校验验证包名。以下是关键命令，ADB 命令在已选定的单台设备上执行。

```powershell
.\gradlew.bat -I tools/v22/gym-check.gradle :app:assembleDebug :app:assembleDebugAndroidTest --offline
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e workoutShots true com.shilei.gym.v22verify.test/androidx.test.runner.AndroidJUnitRunner
.\gradlew.bat :agent-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease :app:lintRelease --continue --rerun-tasks --offline --console=plain --max-workers=3 -q
.\tools\v22\sign-release.ps1
```

升级用例先在 d2b1f92 版本用同一 init 脚本构建并运行 verify3 的 Upgrade22Test，再覆盖安装新版。没有运行默认 connectedDebugAndroidTest，使用单独 ID 直接跑同一 Android 测试运行器，避免测试流程卸载用户包。临时验证应用及生成文件在验收后清理。

## 设备交互记录

测试设备为授权 Android 17（API 37）手机，1080 × 2376，设备报告物理 560 dpi，当前有效 480 dpi，默认字号 1.0，竖屏 360 × 792 dp。使用浅色为主，320dp 深色和 1.45 倍字号由测试窗口模拟，未改系统全局设置。浏览器通过离线 Chrome 操作 17:41 版原型，视口 360 × 740。Android 通过 ActivityScenario、窗口事件、真实输入法和 PixelCopy，ADB 运行并取回截图。全部使用合成记录。

|操作与预期|实测结果|
|---|---|
|首页空计划与休息分开，切周、导入和计划跳转保持日期|未排课可手动开练，明确休息显示安排训练和选模板。核对返回后不生成训练。|
|今天回答两题，从计划继续，核对导入，选择建议并查看决定|相同会话与答题版本，修改题目会重验。完整流程在生成阶段注入同问卷的已校验合成候选，进入下周一后改 8 次为 9 次，周三仍为 8 次。历史决定可回看。|
|复盘模拟 SSE、停止、键盘、失效建议|正文逐步显示，停止后不可应用半份内容。来源被修改后隐藏提交按钮。输入栏位于 IME 上方。勾选 2/3 后进入依据再返回 20 次仍保留选择，取消至零后禁用，最终只应用两项。|
|计划编辑、训练、历史与复盘贯通|统一 120 秒保留逐组差异，开练记录后收起续练不重置截止时间。核对保存 1 组 60 kg × 8，报告容量 480 kg·次。点击今日柱定位原场次，点击周柱并展开明细。|
|训练页面简化和保护|单入口切换，更多和已完成默认折叠，记录后回执与休息面板取代重复按钮。实测调休、最后十秒、跳过与恢复、撤销回填、连续点击、零工作组放弃、提前结束和横竖屏恢复。|
|动作库手势与搜索|修正前上滑搜索离屏，首次改动后零结果时面板顶部从 166 px 掉到 1700 px。固定容器和搜索，结果独立滚动。短下拉、列表回顶、零结果、清除和 IME 收起后边界复原，选择杠铃卧推仅新增一个条目。|
|身体记录、目标和饮食|体重和腰围分开，目标按生效日。已在实机新增体重 72.4 kg，录入 520 千卡鸡蛋面后首页显示 1,850 千卡，日记剩余 350。验证点选趋势中点与恢复均值、近七日无测量时回看旧记录、带入上次值、步进、同日多条更正、切换上臂围和腰围。|
|进程、升级与适配|Code 3 到 4 保留旧计划、60 kg × 8、第二组焦点、开练日和两个问卷答案。另起进程实际续练。横屏保留输入，恢复竖屏后组 ID 不变。深色窄屏和大字体保留核心操作。|

## 模型与 Token 增量

CoachTest.simulatedHttpExchangeStaysIdenticalWithTwentyLocalProjections 以同一任务和模拟 SSE 驱动实际 HTTP 请求构造，在传输接口内存拦截，校验请求体相同。repeatedLocalProjectionDoesNotGrowReviewMessagesOrSpend 另核对上下文与用量。没有使用真实密钥、发送外网模型请求或记录请求正文。

|固定任务|构造 HTTP|模拟模型请求|工具调用|输入 Token|输出上限|已知输出 Token|未知用量次数|
|---|---:|---:|---:|---:|---:|---:|---:|
|无图表操作|1|1|0|25|1500|10|0|
|本机重复投影 20 次|1|1|0|25|1500|10|0|
|差值|0|0|0|0|0|0|0|

上述值是模拟响应的用量。选择、导入、切页、撤销和回看均沿用本地业务服务，未增加生成 UI 的模型任务。实机 20 次开关与模拟传输对比是分开执行的证据。未对每次点击进行外网抓包，也未实测真实模型计费或节省量。

## V2 保护项复验

|问题|沿用能力与本次补强|通过用例|
|---|---|---|
|P0-01 恢复冲突|沿用事务内校验、会话与私有媒体独立变更证据，复验新增消息、修改答案、等量替换、迟到回调。本轮再修正换库后教练输入草稿回填|V2MigrationTest、RestoreProtectionTest、PrivateMediaTest、WeekPageTest|
|P1-01 换日|关联日成组、幂等与原子回滚。补充跨午夜和时区变化校验|WeekMovePageTest、WeekSessionsTest、PlanDateTest、V2MigrationTest|
|P1-02 开练锁|放弃或删除历史后仍保留开练日期，旧备份保守兼容。实测跨版本续练|TrainingV2Test、V2MigrationTest、Upgrade22Test|
|P1-03 旧热身|旧热身可迁移但不参与进阶。新场次零有效组不能保存|V2MigrationTest、WorkoutControlsTest、TrainingStatsTest|
|P1-04 撤销|按场次、条目、组和版本锁定最近有效记录。同名动作、切换、回填、取消休息与重复点击回归|TrainingPageTest、WorkoutDeviceTest、DeviceUiTest、RemindersTest|
|P1-05 备份范围|原保存配置、自由训练顺序和目标、收藏、周期、轮换、场地器械、食谱条码、体重营养目标与开练日回归。新增腰围目标往返|HealthV2Test、VenueRegressionTest、RestoreProtectionTest、V2MigrationTest|

详细旧版复现见 [V2 验收](V2_TEST_REPORT.md)，新增项见[独立复核](V22_CODE_REVIEW.md)。[功能入口映射](V2_REQUIREMENTS_TRACEABILITY.md)区分自动用例与仍需实机抽查的路径。

## 剩余限制

- 实机矩阵只有一台手机。未完整实测 TalkBack、所有旧版 Android、硬件扫码和实拍、拒绝权限的全部组合、厂商锁屏下声音振动与后台投递。系统省电策略可能影响后台提醒。
- 重建、覆盖安装后的新进程恢复已有证据。未在云端流式传输时触发系统低内存回收，未测试超长会话与大量私有图片压力。会话归档、改名、旧版与清空操作未逐项在真机重做。
- 没有调用真实付费模型，无法据此判断线上输出质量、延迟和真实账单。系统栏、字体、动画、业务数据与安全限制等差异见[逐屏检查](V22_VISUAL.md)。
