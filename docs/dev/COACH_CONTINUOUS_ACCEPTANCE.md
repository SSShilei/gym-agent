# Gym Agent 持续教练 P0 开发与验收记录

本轮依据 [持续教练方案第 4.4、4.5、13、14.2 节](proposals/GYM_AGENT_CONTINUOUS_COACH_DESIGN.md)、[9.12 交互细化](proposals/GYM_AGENT_COACH_FOLLOW_UP_912.md) 和 [双层循环补充要求](proposals/GYM_AGENT_DUAL_LOOP_IMPLEMENTATION_PROMPT.md)。测试使用合成训练记录、模拟模型和模拟 SSE 流。未使用真实密钥，未向 DeepSeek 发送请求，未安装或替换个人应用。保留现有版本号和数据库版本。

## 1. 怎样体验一次完整跟进

1. 在教练页通过「本周目标与复查」设置训练天数。一天练多场只累计一个有效训练日。可以单独静音目标。
2. 在周计划中准备一份未来周三的正式计划，包含四个动作。若要体验再次试排，再准备下周三的正式计划。仅有轮换预测时先使用原有排课流程。
3. 在线可从首页直接问“最近练得怎么样”。多天计划需要指定某天时，用「＋ → 引用计划」选周三。核对范围，确认发送。选「仅发问题」不会附带训练资料。离线可从「教练技能 → 调整训练」选择日期并试排 30 分钟。
4. 输入“周三只有半小时，卧推和划船别减”。在单日预览上继续输入“侧平举恢复三组，弯举只留一组”，或点击标题下的日期选择动作并编辑。核对日期、估时、动作组数与本次重点。新要求无法满足时可继续改，或明确恢复上一版。「更多调整」中按条件提供撤回、修改重点和只观察原计划。
5. 「只改」更新当天计划并保存回执。「应用并复查一次」同时保存一次性约定。有修改时也可以选择「只观察原计划」，先核对原计划的重点组数、估时和时间目标，再点「保留原计划，仅复查一次」。返回预览会保留试排。「放弃预览」放弃本次试排。文字同意不触发写入。可在开练前、计划未再变化且仍持有本次原稿时撤销。
6. 周三按原流程开练、记组和结束。训练页显示重点，报告根据训练快照、来源组、实绩和起止时间给出结果。「太赶」「计时不准」只影响解释和重试建议。复查可以暂停、恢复或结束。暂停不会延长期限。
7. 下周在周计划对应日期或教练页查看同一结果。符合条件时点「再试一次」或在对应日期输入“再试一次”。系统按新计划匹配动作并重新试算，保留新计划的重量。再次确认前，下一周零写入。没有可比实绩、没有对应计划、已开练、已符合时限或重点匹配不唯一时，不直接推荐套用。

四周统计以近 28 天内截至昨天的正式计划日作为分母，有有效工作组的训练日作为覆盖依据。同日手练可计入当天有训练，不能据此断言完成了计划。单次复查另按具体训练快照检查。跨周试行不会生成长期偏好。

## 2. 架构与实际分工

| 负责方 | 主要实现 |
|---|---|
| 主 Agent | [CoachFragment](../../app/src/main/java/com/shilei/gym/assistant/CoachFragment.java)、[AssistPanel](../../app/src/main/java/com/shilei/gym/assistant/AssistPanel.java)、[AssistViewModel](../../app/src/main/java/com/shilei/gym/assistant/AssistViewModel.java) 和 AssistSession。集成授权、进度、停止、插话、单日副本、多轮追问、周条件预填、周草案焦点、回执、复查管理、训练与报告入口，完成交叉审查和 Robolectric 回归 |
| 核心子 Agent | [AssistCoordinator](../../agent-core/src/main/java/com/shilei/gym/agent/AssistCoordinator.java)、AssistDecision 与 AgentRunner。限制调用、结构化终态、暂停与恢复、完整轮次压缩、检查点脱敏。补充核心、集成和设备测试 |
| 协议子 Agent | [AssistProtocol](../../app/src/main/java/com/shilei/gym/coach/AssistProtocol.java)、AssistEvidence、DeepSeek 和 Contract。按授权裁剪工具与请求内容、短编号映射、严格字段检查、SSE 配对及用量测试 |
| 业务子 Agent | [CoachFollow](../../app/src/main/java/com/shilei/gym/training/CoachFollow.java)、LocalChanges、WeekPlanner 与 WeekFollowUp。日周共用估时与缩时、场地与版本校验、事务回执、实绩比对、下周重算和 Room 迁移测试 |

运行时为单 Agent。单次路径最多 1 次请求，受限路径最多 4 次请求、3 轮、6 次工具，原始期限 45 秒。模型只读工具为训练概览和可比动作实绩。换算、选择、编辑和试排由结构化决策触发本地执行。调用预算、实际请求与缓存统计由宿主管理。手动操作、回执和复查不发模型请求。

沿用 Room v2 的本机记录和 GymRepository.confirm。数据库不新增表，不清库。跟进、目标和回执不进入业务备份。跟进与回执保留至目标训练日的下一周结束。本周目标独立到期。已有周会话、历史会话和长期偏好确认流程继续使用原服务。

### 双层循环覆盖情况

开发过程共用三个子 Agent。运行时仍只有一个教练。短期运行在给出回答、追问或预览时释放运行锁。需要跟进时，正式确认将业务事实交给长期循环。长期循环不保存模型运行标识、工具调用、原始对话、网络授权或剩余额度。

| 主方案 4.5 | 本轮开始时 | 集成后 | 落点及验证 |
|---|---|---|---|
| 1 候选与承诺 | 缺失有修改时只观察原计划的独立入口 | 已有并验证 | 业务子 Agent 增加 CoachFollow.observe，主 Agent 接入差异页。四种选择见 M7。同日旧约定在只改时结束，另选复查会替换，确认前显示影响 |
| 2 最小事实 | 已实现待验证 | 已有并验证 | 约定与回执使用 Room 本机记录。协议子 Agent 绑定本轮只读调用与配对结果，验证旧调用和假复查不可用。仅在受限分析预览明确列出、复查仍可重试时附目标分钟、记录秒数、重点组完成情况 |
| 3 事件重算 | 已实现待验证 | 已有并验证 | CoachFollow.reviews 和 reviewsFor 按相同来源推导。m8WatchLifecycle 反复开库、刷新和纠错，每次核对同一 ID、场次和回执 |
| 4 执行、效果、反馈 | 已有并验证 | 已有并验证 | CoachFollowTest 区分未执行、计时异常、重点未完成、主观太赶。只观察明确标识原计划，不能把结果归因于未采用的删组建议 |
| 5 重新绑定 | 缺失复查指标的独立披露和完整页面验证 | 已有并验证 | 本地试排沿用新重量。放弃后保留原观察。新的发送确认只供本轮使用，取消或完成后回到单次范围。协议在实际输出请求体前再次核对来源 |
| 6 暂停与结束 | 缺失暂停检查点单次消费保护 | 已有并验证 | 核心子 Agent 限制为已完成暂停的检查点，只可恢复一次。主 Agent 展示剩余额度，补测旋转、撤权后本机提交、结束观察及撤销修改 |
| 7 恢复上限 | 已实现待验证 | 已有并验证 | 主 Agent 将待显示回执与 Room 提交 ID 关联，旋转时从业务状态恢复。真机强停两次，重新读取已保存事实。未确认的试排、暂停的网络运行不会跨进程续发 |

## 3. M1～M9 验收

| 编号 | 已验证的行为 | 主要证据 |
|---|---|---|
| M1 | 换算、选择第二项、改组数各一次模拟调用，按钮零额外调用，拒绝发送保留输入 | AssistPageTest、AssistIntegrationTest、AssistProtocolTest |
| M2 | 同名澄清、否定、插问、复合指令整体校验。换序、场地、日期、版本变化后拒绝旧对象 | AssistIntegrationTest、CoachFollowTest、WeekFollowUpTest |
| M3 | 模拟 SSE 的 2 次 HTTP 请求、1 轮、2 个只读函数，调用 ID 和结果正确配对。单次、普通问答和未绑定条目不能读取越界实绩 | AssistProtocolTest、AssistPageTest |
| M4 | 两次压缩，验证授权内重建、任务隔离、敏感夹具不进入检查点、事件、诊断和备份。原期限、已用请求和工具额度保持，撤权或换库拦截旧结果 | AssistCoordinatorTest、AssistProtocolTest、AssistIntegrationTest、CoachFollowRoomTest |
| M5 | 固定周一到下周复查，另用真机点击训练协助、开练、结束、报告、日历和下周试排。验证两类提交、手动改版、28 分钟、未执行、计时缺失、反馈、暂停、关联场次、纠错、到期和新日期重新确认 | AssistDeviceTest、CoachFollowTest、AssistIntegrationTest、CoachFollowRoomTest |
| M6 | 模拟拒绝、取消和迟到回复。设备验证页面重建、强停后重开同一合成库、旧库升级、事务中断、重复确认、离线训练与记餐 | AssistDeviceTest、AssistPageTest、CoachFollowRoomTest、OfflineFlowTest、V2MigrationTest |
| M7 | 独立基线上，模型交付试排、再回答“好”，均无业务写入。放弃、只改、只观察、应用并复查分别新增 0、0、1、1 个约定，计划版本增量为 0、1、0、1，回执数为 0、1、1、1。事务抛错完整回滚，丢回执后重放取原回执 | AssistPageTest 的四个 m7 用例、CoachFollowRoomTest 的四个 m7 用例、AssistDeviceTest 的只观察用例 |
| M8 | 同一约定在重开、迟到补录、纠错、删除、反馈、暂停、恢复和原期限到期时重新推导。报告、日历和教练的共同事实一致。页面暂停、恢复、结束均不改原计划。补录使用训练服务写入合成记录 | CoachFollowRoomTest.m8WatchLifecycle、AssistDeviceTest、CoachFollowTest |
| M9 | 再试与放弃零请求，保留下周手改的 62.5 kg 和原复查。新分析取消后零请求，确认后从第 1 次开始。对照同一运行在第 2 次请求中暂停，旋转后仅余 2 次请求和 5 次工具，继续从第 3 次开始，截止时间相同。旧快照或重复恢复失败 | AssistDeviceTest、AssistIntegrationTest、AssistPageTest.m9PausedTurnHasOneContinuationAndNoFreshBudget、AssistCoordinatorTest、AssistProtocolTest |

### 第二轮独立交叉审查

三个子 Agent 调换模块，先按最新版设计检查，再修复并补充测试。主 Agent 复核页面之间的跳转、对话对象、授权与真机流程。

| 复核范围 | 发现和处理 |
|---|---|
| 核心子 Agent 复核训练业务 | 加做组、重复来源、完成时间超出场次、场地版本和已改变的硬限制都可能影响结论。补充校验，撤销旧改动不能覆盖较新的复查 |
| 业务子 Agent 复核运行器和协议 | 网络排队期间可能撤权。发送请求体前再次校验授权与来源。收紧暂停检查点、预算一致性和重复调用校验。末两项按来源组比较 |
| 协议子 Agent 复核周排课 | 焦点重选、候选换序、动作移除、切换授权或跨午夜后，旧答案和预填条件可能失效。增加版本、会话、时间和授权检查，未决修改阻止导入 |
| 主 Agent 复核日计划和页面交接 | 同步刷新可能提前建回旧日期的讨论。修正路由顺序，更新单项编辑焦点，追问保留原始限制并在发送前可见。阻止旧按钮继续提交未解决的预览，等待事务时冻结复查 ID，反馈绑定对应场次 |
| 主 Agent 复核持续跟进 | 支持从回执打开对应日期、保留本周原计划并结束复查。多场记录只能关联同日、同计划且有效的场次。更换场次清除旧反馈。缺少下一周正式计划、场地不匹配或已开练时说明原因 |

### 真机页面复现

设备为 Android API 37。只安装独立验证包和它的测试包，核对包名与设备端 APK 摘要。使用 [AssistDeviceTest](../../app/src/androidTest/java/com/shilei/gym/assistant/AssistDeviceTest.java) 的 roundTripThroughWorkoutReportAndNextWeek，实际页面控件接受点击，模型由测试进程注入。测试库与正式应用隔离。

1. 构造 12 个已过计划日、10 天有效训练，其中某一星期的 4 场里仅有 1 场完成末两项。发送前切换范围，检查请求数仍为 0。确认后脚本先请求两项工具，再断言返回统计和调用配对。
2. 输入半小时限制并保留卧推和划船，继续要求侧平举恢复三组、弯举只做一组。核对差异和未变的正式计划版本。点「应用并复查一次」。连续测试从回执进入日历。分阶段测试在此强停验证包，重开同一合成库后核对版本、回执和唯一约定，从「查看跟进」进入计划页，开始 10 组训练。
3. 训练中验证重点提示。通过训练服务录入合成组，并在测试库中设置模拟起始时间。点「结束本场」与「保存 10 组并结束」，核对报告中的 28 分钟。没有实际等待 28 分钟或修改系统日期。
4. 从报告返回教练，点「再试一次 · 看差异」。确认试排保持下周的 62.5 kg，放弃后原复查仍在。输入“请深入分析这次复查，下周需要改吗？”，先允许查记录、再保留输入，确认零新增请求。重新选择范围并确认，模拟客户端核对三项复查指标的披露及独立空历史。随后输入“再试一次，先别记成习惯”，单次路径不附这三项数据。此时仍只有一张回执和一个约定，下周计划版本与偏好均未改变。
5. 第二次强停验证包。第三阶段复用同名合成库，在关闭模型的情况下沿周计划的「上次调整复查」回到同一任务。点再试一次，重建 Activity 后仍有预览。点击「只改」后验证下一周版本只增加一次、复查结束、原实绩仍有 10 组。三个阶段分别返回 `OK (1 test)`，同名用例不重复计入回归总数。

真机按设备当天和七天后的日期操作，固定时钟 JVM 和 Room 用例单独覆盖周一修改未来周三、周三实训、下周一复查的日期边界。

## 4. 构建与验证

在仓库根目录使用已有 Android SDK 和 Gradle 缓存。先构建独立验证包并复制到 app/build/coach-verify，再执行普通构建恢复常规产物。

```powershell
.\gradlew.bat :agent-core:test --rerun-tasks -q --offline --console=plain --max-workers=3
.\gradlew.bat :agent-core:test :app:testDebugUnitTest --tests "*Assist*" --tests "*CoachFollow*" -q --offline --console=plain --max-workers=3
.\gradlew.bat :app:testDebugUnitTest --tests "*AssistPageTest" -q --offline --console=plain --max-workers=3
.\gradlew.bat -I tools/v22/gym-check.gradle :app:assembleDebug :app:assembleDebugAndroidTest -q --offline --console=plain --max-workers=3
.\gradlew.bat :agent-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest --continue -q --offline --console=plain --max-workers=3
adb devices -l
git diff --check
```

双层循环集成后，完整 JUnit XML 统计为核心 24 项、应用 335 项，合计 359 项，失败、错误、跳过均为 0。应用测试包含 Robolectric 和 Room。Lint 为 0 错误、4 条 NewerVersionAvailable 提示，涉及 Gson、OkHttp、OkHttp SSE 和 Robolectric。常规 Debug、独立验证及设备测试 APK 均构建成功。

复现时先核对独立包名。每次完整测试使用新的合成库名，三个阶段复用同一库。

```powershell
adb install -r -t app/build/coach-verify/app-debug.apk
adb install -r -t app/build/coach-verify/app-debug-androidTest.apk
$runner = 'com.shilei.gym.v22verify.test/androidx.test.runner.AndroidJUnitRunner'
$case = 'com.shilei.gym.assistant.AssistDeviceTest#roundTripThroughWorkoutReportAndNextWeek'
$token = [guid]::NewGuid().ToString('N')
adb shell am instrument -w -e class $case -e followDb $token -e stage commit $runner
adb shell am force-stop com.shilei.gym.v22verify
adb shell am instrument -w -e class $case -e followDb $token -e stage workout $runner
adb shell am force-stop com.shilei.gym.v22verify
adb shell am instrument -w -e class $case -e followDb $token -e reopen yes $runner
$suite = 'com.shilei.gym.assistant.AssistDeviceTest,com.shilei.gym.training.CoachFollowRoomTest,com.shilei.gym.OfflineFlowTest,com.shilei.gym.V2MigrationTest,com.shilei.gym.assistant.CoachDeviceTest,com.shilei.gym.DeviceUiTest#navigateOfflineSections,com.shilei.gym.DeviceUiTest#measurementAndMealUpdateToday,com.shilei.gym.DeviceUiTest#trainingAcrossRootsAndLastTenSeconds,com.shilei.gym.DeviceUiTest#planToHistoryWithLocalReview'
adb shell am instrument -w -e class $suite $runner
```

本轮真机返回 `OK (36 tests)`，耗时 37.329 秒。其中训练协助 3 项、跟进 Room 7 项、离线流程 2 项、旧库迁移 7 项、原教练页面 13 项、跨页面训练及记餐 4 项。部分共享用例同时运行于 JVM 与设备，两组分开统计。

### 本轮失败与复测

- 首轮定向回归有 1 项 Room 开库失败。缩短 Windows 环境下的测试方法和临时库名后，保留原 WAL 设置，Room 7 项在 JVM 和设备均通过。
- 新增的页面测试最初在授权弹窗切换前点击了旧按钮，换库夹具也没有经过备份预览校验。改为等新弹窗出现并通过 BackupCodec 往返生成合法合成备份。
- 深入验证撤权后本机提交时，发现授权变化没有生命周期切换时会丢失可操作的讨论对象。现同步刷新教练与聊天页授权状态，丢弃旧请求，保留当前日期。断网及撤权分支均验证本机试排、确认与回执。AssistPageTest 全部 13 项通过。

| 产物 | 路径 | 包名 |
|---|---|---|
| 常规 Debug | app/build/outputs/apk/debug/app-debug.apk | com.shilei.gym.debug |
| 隔离验证包 | app/build/coach-verify/app-debug.apk | com.shilei.gym.v22verify |
| 隔离设备测试包 | app/build/coach-verify/app-debug-androidTest.apk | com.shilei.gym.v22verify.test |

## 5. 验收边界与后续工作

- 本轮仅在一台 API 37 真机使用独立包。强停后恢复的是已确认约定，不模拟进程恰好死于网络写入期间。旧库迁移使用合成数据库。尚未实测真实网络切换、系统低内存回收、从历史发布 APK 覆盖升级以及多设备大字体布局。
- 模拟响应验证协议与业务结果。真实模型的理解准确率、延迟、费用和缓存命中率尚无实测数据。后续需另行授权再测。
- 目前在复查允许沿用且目标日唯一时才可向受限分析附加三项复查指标。未执行、超时、只观察等情形继续在本机解释，未实现任意场次的云端分析。未新增专门的补录页面、常驻轮询、跨月多目标托管或后台收费任务。
- 新训练协助的提案、追问和暂停请求只在当前 ViewModel 生命周期保留。旋转可延续，进程终止后不会续费或重发。已确认约定、回执与已保存周草案可重新读取。已提交后的跨进程撤销原稿不保存。
- 周条件预填使用原问卷的顺序校验，必要空项或已有计划冲突仍需核对。训练中的剩余组调整沿用原「调整本场」操作，尚无按剩余分钟自动重排在练场次或跨月自主托管。

## 6. 教练技能与对话连续性补充验收

本节按[持续教练方案第 5.5、8、11.2、14.4 节](proposals/GYM_AGENT_CONTINUOUS_COACH_DESIGN.md)记录新入口。前五节保留上次验收的页面和结果。此轮仍使用原来的单 Agent、业务事务与 Room 表，无新增数据库迁移。模拟客户端记录请求、工具和调用次数。设备仅安装隔离包，不使用真实密钥、训练资料或模型。

### 6.1 入口迁移

| 原任务 | 当前路径 |
|---|---|
| 快捷问题、日常复盘 | 欢迎页保留机器人和三个入口。输入框旁「＋ → 教练技能」列出全部五项，点击先走本机，不把按钮文字发给模型 |
| 缩短时间、进阶 | 「调整训练」内试排、改动作、看差异。「下次怎么练」进入本机建议与决定 |
| 排课、导入 | 「帮我安排训练」选今天、本周、下周或日期。保留手动排课、完整问卷、计划草案与导入 |
| 引用资料 | 「＋」选择计划、记录或计划内动作。点标签移除。记录限本机复盘，发送计划与动作时单独核对本轮范围 |
| 历史与数据管理 | 左上角按本地日期分组和搜索，单击打开，长按管理。左下「目标与复查」看约定，「教练设置」进入模型、授权、偏好、用量、换算、手动编辑和清理 |
| 本机输入 | 有输入且云端已启用时，在训练协助范围或教练设置选择「仅在本机处理输入」。普通问答不随附训练资料 |

### 6.2 验收依据

| 项目 | 验证路径与断言 |
|---|---|
| S1 | AssistPageTest 核对五项技能、本机首步、无有效场次、保留输入、无空历史。AssistDeviceTest 使用有效记录和一条到期复查。普通文字沿用确认后的模型入口 |
| S2 | 同名动作依赖数据集、日期、稳定 ID 和版本。撤下动作后旧授权无效，模拟客户端只收到重新确认的投影，未带焦点和本机 ID。AssistProtocolTest 和 DeepSeek 测试复核请求字段、允许工具与普通问答隔离 |
| S3 | CoachOverlays 的搜索、清空、分组、选中、长按及无结果，设备抽屉返回、切换和旧会话恢复。已有导入、设置、换算仍有入口 |
| S4 | 真实页面输入「3 天，主要想增肌」，选 45 分钟，勾选周一、三、五，确认一次。WeekSessionsTest、WeekPageTest 核对回改、旧版本、重复操作和完整问卷，条件收集不写正式计划 |
| S5 | 核对本机样本与云端工具的独立计数。模拟一轮两个工具，检查返回配对、样本数、取消、迟到事件、敏感测试串和重绘。展开详情不再发送 |
| S6 | 设备切历史和计划页、重建 Activity，保留引用、输入和未确认日期。前台运行切页后只消费一次，显式停止和切换受任务归属校验。阅读旧消息时可回到最新 |
| S7 | 预览后记餐，重新构造预览。手改卧推到 65 kg 后旧版失效，显式重排保留手改负荷。单组手改、删组冲突、开练、日期和场地变化另测。应用后立即切页仍能查到一份回执 |
| S8 | 真机 Activity 退后台后首轮不可续调。ForegroundBoundaryTest、DeepSeekForegroundTest、AssistOwnershipTest 检查重试、息屏、锁屏、首次中断、有效暂停和剩余预算。撤权和换库拦截迟到回复。强停后仅从业务状态恢复 |

M1～M4 沿用模拟指令、同名条目、受限工具、压缩和授权隔离回归。M5～M9 复用 9.12、四种提交选择、补录与纠错、暂停、到期、幂等回执和下周再试用例。第 9.12 节另以全新合成库执行第 4 节的三段命令，两次强停隔离进程，逐段核对正式版本、10 个工作组、28 分钟记录和下周单次提交。该用例不重复计入设备总数。

### 6.3 本次命令、产物与已知边界

从根目录执行以下命令。隔离构建后先按第 4 节留存 APK，用 aapt 核对两个包名。安装时只对隔离包执行覆盖安装，再对比设备和本机 APK 的 SHA-256。普通构建最后执行，以恢复常规 Debug 产物。

```powershell
.\gradlew.bat :agent-core:test --rerun-tasks -q --offline --console=plain --max-workers=3
.\gradlew.bat :app:testDebugUnitTest --tests "*AssistPageTest" -q --offline --console=plain --max-workers=3
.\gradlew.bat -I tools/v22/gym-check.gradle :app:assembleDebug :app:assembleDebugAndroidTest -q --offline --console=plain --max-workers=3
# 核实包名并将独立 APK 留存在 app/build/coach-verify 后
adb install -r -t app/build/coach-verify/app-debug.apk
adb install -r -t app/build/coach-verify/app-debug-androidTest.apk
$runner = 'com.shilei.gym.v22verify.test/androidx.test.runner.AndroidJUnitRunner'
$cases = 'com.shilei.gym.assistant.AssistDeviceTest,com.shilei.gym.training.CoachFollowRoomTest,com.shilei.gym.OfflineFlowTest,com.shilei.gym.V2MigrationTest,com.shilei.gym.assistant.CoachDeviceTest,com.shilei.gym.DeviceUiTest#navigateOfflineSections,com.shilei.gym.DeviceUiTest#measurementAndMealUpdateToday,com.shilei.gym.DeviceUiTest#trainingAcrossRootsAndLastTenSeconds,com.shilei.gym.DeviceUiTest#planToHistoryWithLocalReview'
adb shell am instrument -w -e class $cases $runner
adb shell am instrument -w -e class 'com.shilei.gym.assistant.AssistDeviceTest#inlineAndReferenceScreens' -e screens yes $runner
adb shell am instrument -w -e class 'com.shilei.gym.assistant.AssistDeviceTest#roundTripThroughWorkoutReportAndNextWeek' -e screens yes $runner
.\gradlew.bat :agent-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest --continue -q --offline --console=plain --max-workers=3
git diff --check
```

两项截图测试将合成页面写到隔离包私有目录 `files/skills-*.png`。本次导出的首页、加号、抽屉、单选、多选、条件核对和执行详情在构建目录 `app/build/coach-verify/skills/`，未加入版本库。普通 Debug 和隔离包路径沿用第 4 节。

**最终结果**

- JVM 测试核心 29 项、应用 364 项，合计 393 项，JUnit XML 中失败、错误、跳过均为 0。常规 Debug 和独立测试 APK 已构建。Lint 为 0 错误、21 条警告，其中 20 条为工具和依赖版本提示，1 条为计划页 ExerciseIcon 构造函数提示。
- PKC110 真机 API 37 上，隔离包单独执行返回 `OK (41 tests)`。其中训练协助页面 8 项、持续跟进 Room 7 项、离线流程 2 项、迁移 7 项、教练页面 13 项、跨页面 4 项。另跑三段强停验证，每段均为 `OK (1 test)`。中间一轮与其他 UI 测试并行，出现页面等待超时，已中断该轮并在设备空闲时重跑。请避免在同一设备同时运行两套 UI 测试。
- 小屏、1.35 倍字体、深色使用 Robolectric 配置验证，设备覆盖软键盘、返回键、切页、Activity 重建、前后台、撤权与换库。屏幕关闭、系统锁定、重试预算等使用模拟环境检测。未实测物理锁屏解锁、系统低内存强杀、其他尺寸真机、TalkBack 全程操作或真实模型响应。
- 指定计划内动作可作为焦点，任意历史记录引用限本机查看。未确认的输入、引用和暂停运行仅保存在当前进程。计划页并行调整后，周导入测试直接打开本机建议面板，未验证旧计划页菜单「下次目标」按钮。教练侧「下次怎么练」与决定查看保留。

## 7. 首页直接提问和减少重复确认

对应[设计第 8.7、9.12 和 14.5 节](proposals/GYM_AGENT_CONTINUOUS_COACH_DESIGN.md)。以下流程替代先选模式、日期、动作、查询范围再提问的操作。日期不唯一时仍要指定对象。普通问答和受限分析保持隔离。

| 场景 | 验证结果 |
| --- | --- |
| 首页发问 | 首页发送直接出现资料核对面板。默认不勾选沿用。勾选后关闭面板，原文仍在、请求为零、重新打开勾选已清空。 |
| 分析和追问 | 合成模型首轮查两项依据，第二次请求返回答复。详情默认收起。点「时间不够」只填入文字，请求数仍为 2。快捷回复只接受固定的问题类型。 |
| 连续试排 | 勾选沿用后，直接发送 30 分钟限制和两项保留条件，接着补充修改。两次修改各一次模型请求。三条消息总共 4 次请求、2 次查询，正式计划版本未变。 |
| 确认与复查 | 本次应用、只改计划、放弃、更多调整中的只观察分别测试。应用并复查后从训练报告回到下一周，重试仍需新确认。独立验证包中提交、训练、重开分三段执行，段间强停进程。 |
| 失效与上限 | 前台最多 10 分钟、含首次共 6 条。第 7 条、到期、主动关闭、退后台、扩大范围均不能免确认。继续暂停任务仍检查原授权、剩余预算和截止时间。 |

复现使用第 4、6 节的独立安装包和测试类。运行 `AssistDeviceTest#roundTripThroughWorkoutReportAndNextWeek` 时可另加 `-e screens yes`，首发核对、勾选、回答、依据和预览的合成数据截图留在验证包私有目录。

**本轮结果**

- `.\gradlew.bat :agent-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest --continue -q --offline --console=plain --max-workers=3` 成功。核心 29 项、应用 371 项，共 400 项，失败、错误、跳过均为 0。Lint 为 0 错误、20 条工具及依赖版本提示。常规 Debug 包名已核对。
- 独立包按第 4 节构建并校验包名和已安装版本。PKC110 实机回归 `OK (41 tests)`，三次分段恢复均为 `OK (1 test)`。使用合成库和模拟响应，未验证真实模型的措辞、意图准确率与费用。未操作个人安装包。
