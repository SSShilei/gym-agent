# Gym Agent V2 验收报告

> 本页保留 V2.0 的历史记录。新版见 [V2.2 测试和交付](V22_TEST_REPORT.md) 与 [独立审查](V22_CODE_REVIEW.md)。

2026-12-13 · 本地 Debug 交付 · codex/gym-v2 · 应用修复版本 5b5b284，设备回归版本 e5ea3c7

**最终执行结果**　agent-core 12/12，app 157/157，实机 13/13。两组本地 XML 均为 0 失败、0 错误、0 跳过。实机与本地共享 8 项测试，不能把两端数量相加当作独立场景总数。Lint 0 错误、20 条依赖版本提示。APK v2 签名验证通过。详细版本、大小和摘要见[发布说明](V2_RELEASE_NOTES.md)。

## 1. 已有实现、修复和测试

首版为 241bdd7。增补基于开发中版本，db08d87 的恢复冲突问题有独立 Room 复现。先核对并行分支已有保护，再补缺口。以下结果以合并后的版本为准。

|编号|已有能力|本轮修复或补强|实际结果|
|---|---|---|---|
|P0-01|原有业务快照和活动场次检查。并行实现已增加会话保护版本与媒体引用版本|事务内强制检查导入凭据、摘要、日期与时区。消息、答案和会话增删不使自身证据失效。换库成功后才收集旧媒体，旧回调拒绝|V2MigrationTest 重开库核对消息、答案、等量媒体引用与换库通过，本地及实机均通过。RestoreProtectionTest 及 PrivateMediaTest 的本地真实文件替换、拒绝无凭据和内容篡改通过|
|P1-01|已有日期锁、整批事务和提交回执|改期两端联动重建预览，禁止仅来源或仅目标，重验全部约束。交换和顺延整批确认|WeekMovePageTest、WeekSessionsTest、TrainingV2Test 本地通过，V2MigrationTest 原子回滚和回执实机通过|
|P1-02|独立开练标记与格式 2 日期集合已在并行版本落地|旧文件恢复当天保守锁定，跨日或时区重新预览。放弃与删除保留标记和已消费轮换信息|WeekSessionsTest、TrainingV2Test、RestoreProtectionTest 本地通过。V2MigrationTest、UpgradeCheckTest 实机通过|
|P1-03|新场次结束需有效工作组，已有部分旧记录兼容逻辑|旧库和 JSON 中仅热身的合法历史可以原值往返、显示标注，剔除进阶和有效训练统计|V2MigrationTest 旧库及旧文件混合样本本地和实机通过，WorkoutControlsTest、TrainingStatsTest 本地通过|
|P1-04|已有稳定组 ID、计时和显式纠错|全场最近记录绑定场次、条目、组及版本。自动或手动换动作不串组，回填原值与焦点，撤销取消对应休息|TrainingPageTest、WorkoutControlsTest、TrainingV2Test、RemindersTest 本地通过。WorkoutDeviceTest 的调时、重建、撤销及焦点检查实机通过|
|P1-05|原格式含基本训练、饮食、测量和偏好，格式 2 已扩展业务分类|逐项验证五类保存配置、收藏、自由训练顺序目标、两期目标及生效日、场地器械、周期指针、食谱条码及排除项|RestoreProtectionTest、HealthV2Test、VenueRegressionTest 本地通过，V2MigrationTest、OfflineFlowTest 实机通过|
|复核新增 P1|同一记录按钮有防重|记录与跳过休息共用 450 ms 保护，避免重绘的新按钮接收第二击|TrainingPageTest.doubleTapAcrossRecordAndSkipRestCannotTriggerOppositeAction 双向验证通过，实机旧按钮连续点击仅记录一次|

[独立审查](V2_CODE_REVIEW.md)记录其余问题与复核结论。[需求追踪](V2_REQUIREMENTS_TRACEABILITY.md)逐项对应 T01–T13、自由训练与增补 01–16。

## 2. 训练页交互变化

|原交互问题|本次交付|
|---|---|
|数字导航与前后切换重复|顶部收起、场次进度、结束本场。动作名旁统一切换，展开显示已记、待练、跳过与恢复。收起不停止休息|
|示范区挤占操作，计划与实际易混|原生示意图或用户素材，高度随可用空间在 112–156dp 调整。目标单列，实际负荷和次数可调整，主按钮反映实填值|
|撤下剩余组容易被理解为删除实绩|明确显示跳过本动作剩余组数，先核对，保留实绩和原计划，可从总览恢复|
|换动作后撤销对象不明|浅粉回执显示动作和组号，区分同名条目。浅蓝主按钮只记录当前组。休息中显示剩余时间、增减 15 秒和跳过，到时不自动写入|
|结束容易误触|先显示工作组、待练、跳过、动作和分口径容量。可返回。无工作组时只能放弃或返回，有工作组才可保存结束|

保留全表、实绩纠错、动作替换与添加、加组、热身、RIR/RPE、超级组、递减、备注及计时。浏览器安全策略拒绝本地 HTML，未声称实际操作网页。用户已选择用 Android 实机交互和截图验收这一项。

## 3. 最新 Android 实机截图

API 37，360dp 宽，1080 × 2376。由 WorkoutDeviceTest 对独立测试应用的合成训练窗口执行 PixelCopy，图中不含私人训练、系统通知或相册内容。末轮截图与归档文件 SHA-256 一致。

|待练 · 0/8|第一组完成并进入休息 · 1/8|
|---|---|
|[![待练](v2-device/workout-ready.png)](v2-device/workout-ready.png)|[![回执和休息](v2-device/workout-rest.png)](v2-device/workout-rest.png)|

## 4. 执行与复现

Java 17、Gradle Wrapper 8.14.3、Android SDK 36、Build Tools 35.0.0。先在 241bdd7 验证首版 58 项基线。最终使用常规 Debug 配置强制重跑，不依赖前一次缓存结果。

```powershell
.\gradlew.bat :agent-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest --continue --rerun-tasks --max-workers=3 --offline --console=plain -q
adb devices
adb shell am instrument -w -e workoutShots true com.shilei.gym.v2verify.test/androidx.test.runner.AndroidJUnitRunner
adb shell am force-stop com.shilei.gym.v2verify
adb shell am instrument -w -e class com.shilei.gym.UpgradeCheckTest com.shilei.gym.v2verify.test/androidx.test.runner.AndroidJUnitRunner
apksigner verify --verbose app/build/outputs/apk/debug/app-debug.apk
aapt dump badging app/build/outputs/apk/debug/app-debug.apk
```

设备命令省略实际设备序列号。实机已有同名 Debug 应用，未对其覆盖、卸载或清库。验证包单独使用 .v2verify 后缀与「Gym Agent 验证」标签。首次独立安装首版，合成首组 60 kg × 8 和 90 秒休息，再用相同签名 V2 原地更新。检查 Room 1→2、原计划、3 个动作、开练标记、场次、第一组和计时引用。单独停止验证包后冷启动，点继续，正确显示第二组。安装方法与已保存测试夹具见[迁移说明](V2_DATABASE_MIGRATION.md)。

|实机测试|最终结果|
|---|---|
|DeviceUiTest|3/3。离线四入口与记餐入口，输入和重建、收起与续练，零组返回、记一组、跳两组、总览恢复、休息中保存结束及原计划核对|
|OfflineFlowTest|2/2。离线业务、备份往返、损坏文件|
|V2MigrationTest|6/6。迁移、备份、保护版本、周事务、旧热身历史、配置|
|WorkoutDeviceTest|1/1。连续点击、倒计时调整、重建输入、撤销及截图|
|UpgradeCheckTest|1/1。隔离夹具额外用例，普通 AndroidTest 包不含该类|

前两次设备执行各有 1 项失败，分别为开始按钮和首个导航页定位。已改用控件 ID、页面生命周期及布局就绪判断。锁屏导致另一次前台测试暂停，主控只停止验证包进程，该次中断不计通过。锁屏时 8 项非 UI 测试独立通过。解锁后先完整通过 12 项，追加跳过恢复流程后 13/13，末轮 8.376 秒。软件模拟器未成功启动，不计测试，临时镜像已清理。

Lint 报告位于 app/build/reports/lint-results-debug.html。20 条提示为 AndroidGradlePluginVersion 2 条、GradleDependency 14 条、NewerVersionAvailable 4 条。另有弃用 API 编译提示，首版隔离构建有 SDK 元数据版本提示。单测明细在 agent-core/build/reports/tests/test 与 app/build/reports/tests/testDebugUnitTest。

## 5. 尚未验证与剩余风险

- 云端只使用合成响应与协议测试，未读取真实密钥，未调用付费模型。真实七日计划质量、延迟、消耗、识图准确性未知。离线路径在未配置密钥的隔离包验证，未切断手机网络。
- 320dp、1.45 倍字体和深色使用 Robolectric。未在真实小屏逐控件检查文字裁切，未完整验证 TalkBack、系统拒绝通知、锁屏送达或厂商后台策略。
- 验证了 Activity 重建、保存状态还原与冷进程重读持久场次，未人为制造系统内存回收、重启整机或耗尽真实磁盘。强停后未保存的草稿不能保证恢复。
- 真实相机权限、实物扫码、长会话与大图压力未覆盖。对比照相机入口使用预览分辨率，高清对比可选择本机照片。会话编辑仍会读取整个会话。
- 实机使用隔离包。默认 Debug 包已核对清单和签名，未安装到有个人记录的同包应用。仅供本地试用，没有配置发布签名。
