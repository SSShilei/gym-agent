# V2 需求追踪

## 0.2.4 连续追问

[验收条件](proposals/GYM_AGENT_V24_COACH_MEMORY_DESIGN.md) · [本轮验证结果和边界](COACH_024.md)

| 编号 | 实现 | 回归用例 |
|---|---|---|
| M01、M02、M04、M07 | DialogueMemory、CoachTask、DeepSeek | CoachTaskTest 的十轮、选项、更正、失效、压缩与预算用例，CoachTest 的请求前缀 |
| M03、M05 | WeekFollowUp、WeekTopic、WeekSurveyReply、WeekDraftEdit | WeekFollowUpTest、WeekSurveyReplyTest、WeekPageTest、WeekProtocolTest |
| M06 | Discussion、CoachFragment | DiscussionTest、CoachDeviceTest.followUpUsesLocalReviewAndCanBeClosed |
| M08、M09、M13 | DailyThreads、ConversationStore、Contract、AgentRunner | ChatPagingTest、CoachTaskTest、CoachTest、WeekSessionsTest、Upgrade22Test |
| M10 | CoachMemory、BackupCodec、WeekPlanner | CoachMemoryTest、WeekProtocolTest |
| M11 | RunMetrics、DialogueStats | DialogueStatsTest、CoachTest |
| M12 | GymDao、ChatViewModel、CoachFragment | ChatPagingTest、WeekPageTest、CoachDeviceTest |

对照[正式设计](TRAINING_AGENT_DESIGN_V2.md)。下列源文件以 app/src/main/java/com/shilei/gym 为根，类名对应同名 Java 文件。纯 Java 问卷和运行器在 agent-core。测试按类名可在 test、sharedTest、androidTest 定位。通过仅表示所列测试已通过，实机范围与缺口以[执行报告](V2_TEST_REPORT.md)为准。

|编号|实现及核对点|验证证据|状态|
|---|---|---|---|
|T01 · F1|training/Progression、Equipment、ui/ProgressionUi，次数优先、负荷档位和证据不足|TrainingV2Test.doubleProgressionAdvancesRepsBeforeWeight、equipmentBoundsAndMissingEvidenceBlockProgression|本地通过|
|T02 · F2|stats/TrainingStats、ui/HistoryFragment、HistoryChart，跨日、递减归属、量纲分开、个人纪录和重算|TrainingStatsTest、GymRepositoryTest、HistoryPageTest|本地通过|
|T03 · F3|training/Planning、ui/ScheduleUi、TemplateSync，轮换、例外、跨日和同步|TrainingV2Test、TemplateSyncTest、WeekSessionsTest.weeklyExceptionsOnlyAdvanceExplicitlyLinkedSlotsInOrder|本地通过|
|T04 · F4|training/Workout、Training、ui/WorkoutFragment、reminder/Reminders，称重幂等、计时、撤销、收起|TrainingTransactionTest、RemindersTest、WorkoutControlsTest、TrainingPageTest、DeviceUiTest、WorkoutDeviceTest|本地通过，实机见下，锁屏及拒绝通知未验|
|T05 · F5|training/Catalog、Equipment、ui/LibraryUi、ExerciseDiagram、media/PrivateMedia，换场地、配片、替换与回退|VenueRegressionTest、TrainingV2Test、TrainingTest、PrivateMediaTest|本地通过，缺图视觉未逐动作实测|
|T06 · F6|WeekSurvey、assistant/WeekSessions、WeekFragment、data/ConversationStore，离线问卷、中断修复及隔离|WeekSurveyTest、WeekPageTest、WeekSessionsTest.offlineResumeIsolationConflictAndArchive|本地通过，问卷未在真机杀进程|
|T07 · F6|assistant/WeekPlanner、coach/WeekProtocol，七天和单日候选约束、锁定、非法输出|WeekProtocolTest、WeekSessionsTest、CoachTest|合成协议通过，未采集云端质量数据|
|T08 · F6|data/ConversationStore、assistant/WeekSessions，关联日期、证据变更、原子提交和回执|WeekSessionsTest、WeekMovePageTest、V2MigrationTest.weekTransactionRollbackReceiptAndStaleDataset|本地及 Room 通过|
|T09 · F6|AgentRunner、assistant/CoachTask、WeekViewModel，权限、流式、工具、检查点与预算|AgentRunnerTest、CoachTest、CoachTaskTest、InsightsTest、WeekSessionsTest|本地合成通过，未发真实请求|
|T10 · F7|nutrition/Nutrition、VisionClient、ui/DiaryFragment、HealthMeals，快照、条码、食谱、缺值和跨日|HealthV2Test、NutritionTest、EanTest、HealthPagesTest、VisionClientTest|本地通过，实物扫码、相机权限及真实识图未验|
|T11 · F8|body/Body、ui/BodyFragment、media/PrivateMedia、stats/TrainingStats，日末测量、滚动均值、照片和报表|BodyTest、HealthV2Test、HealthPagesTest、PrivateMediaTest、TrainingStatsTest|本地通过，实拍和长期负载未验|
|T12 · 全局|data/GymDatabase、GymRepository、backup/BackupCodec、MainActivity，旧库和文件、存储异常、界面适配|V2MigrationTest、OfflineFlowTest、RestoreProtectionTest、PrivateMediaTest、TrainingPageTest|本地及实机升级通过，读屏与物理小屏待验|
|T13 · F3/F4/F5|training/Splits、Workout、ui/ChooseFragment、WorkoutFragment、WorkoutReview、ReportFragment，配置、跳过恢复、结束确认|TrainingV2Test、TrainingPageTest、WorkoutControlsTest、TrainingTest|本地通过，实机核对记录与恢复|
|自由训练|training/Splits、ui/ChooseFragment，其他默认空，跨部位顺序和目标独立保存|TrainingV2Test.freeStartsEmptyAndPersistsCrossMuscleSelectionWithoutChangingCalendar、TrainingPageTest.emptyFreeTabPersistsAndSupportsUndoAndEarlyFinish、RestoreProtectionTest|本地通过|

## 12.4 增补场景 01–16

|项|输入动作与验收条件|证据及状态|
|---|---|---|
|01 · P0-01|恢复预览后追加消息，拒绝旧确认。创建和删除会话也要阻断，无变化时成功，旧回调失效|V2MigrationTest.restoreGuardTracksMessageAnswerAndMediaWithoutInvalidatingOwnEvidence、RestoreProtectionTest，本地通过，Room 实机覆盖消息|
|02 · P0-01|不改变行数直接更新答案，业务证据不失效，重开数据库仍保留更新|同一 V2MigrationTest，本地与实机通过|
|03 · P0-01|等量替换图片，确认失败保留新引用和文件，换库成功后拒绝旧媒体回调|PrivateMediaTest.sameCountReplacementRejectsStalePreviewAndPreservesActualFile 本地真文件通过，V2MigrationTest 实机引用通过|
|04 · P1-01|周三移周五，取消或重选任一端联动整项。伪造半边、旧版本或并发开练应回滚，重复确认复用回执|WeekMovePageTest、WeekSessionsTest 中 sourceOnly、destinationOnly、moveDestination、moveToggles 系列，TrainingV2Test 锁日顺延，本地通过|
|05 · P1-02|放弃后再导出和导入，保留当天开练锁、称重及手动训练能力。旧文件跨午夜或时区拒绝|V2MigrationTest、WeekSessionsTest、WorkoutControlsTest、RestoreProtectionTest.legacyMidnightOrZoneChangeRequiresFreshSelection，本地通过|
|06 · P1-02|删除最后一次历史后恢复，教练改写仍锁定，已消费轮换不再推进|WeekSessionsTest.restoredWarmupOnlyAndDeletedHistoryRemainLockedButDoNotUseQuota、TrainingV2Test.backupAfterHistoryDeletionCannotReorderSamePlanTwice，本地通过|
|07 · P1-03|旧库与旧备份含普通和仅热身历史，往返后原值保留，仅普通训练计入统计及进阶|V2MigrationTest、WorkoutControlsTest.legacyWarmupOnlySessionIsVisibleButDoesNotHideEarlierProgressionEvidence，本地及实机迁移通过|
|08 · P1-04|同名 A、B 交替，过期 A 回执无效，最近 B 只撤一次，回填 B 的值与焦点|WorkoutControlsTest、TrainingPageTest.duplicateExercisesKeepDraftRestAndLatestUndoAcrossManualFocus，本地通过|
|09 · P1-04|自动切换后回执指向刚记录的动作，撤销恢复该组及休息归属|TrainingV2Test.undoAfterAutoAdvanceValidatesEntrySetAndRevision、TrainingPageTest，本地通过|
|10 · T13|已记一组后跳过剩余两组，恢复为一组实绩两组待练，原计划不变|TrainingPageTest.zeroRestAndSkipRestoreDoNotCountSkippedGroupsOrTransferDrafts、TrainingV2Test 本地通过，DeviceUiTest.reviewSkipRestoreAndFinishDuringRest 实机验证一组实绩、两组恢复及原计划不变|
|11 · T04|休息时调时、切换、撤销、收起，提前结束核对可返回且不丢输入，确认才保存|WorkoutControlsTest、RemindersTest、TrainingPageTest 本地通过，WorkoutDeviceTest 实机调休与撤销，DeviceUiTest 实机提前结束|
|12 · T04|零工作组退出核对、收起、续练或放弃，不生成空历史，称重保留|TrainingPageTest.reviewCanCancelAbandonOrRejectConcurrentChange、WorkoutControlsTest 本地通过，DeviceUiTest 实机核对零组返回及收起续练|
|13 · T04|快速连点旧按钮及重绘后的新按钮，不重复保存或误跳休息，保护结束仍能记录|TrainingPageTest.doubleTapAcrossRecordAndSkipRestCannotTriggerOppositeAction 本地通过，WorkoutDeviceTest 实机旧按钮连点|
|14 · T04|页面重建保留输入，冷进程重读活动场次，继续到第二组|TrainingPageTest、DeviceUiTest、WorkoutDeviceTest、隔离 UpgradeCheckTest。已验证保存状态重建与进程重启，隔离验证包强制停止后冷启动通过，未诱发系统低内存回收|
|15 · P1-05|收藏、五类选择与顺序、自由目标、两期体重及营养目标、场地器械、模板周期、休息、食谱、条码、预览数量及排除项|RestoreProtectionTest.allSavedChoicesGoalsAndLinkedRecordsSurviveReplacement、V2MigrationTest、VenueRegressionTest，本地通过|
|16 · T12|320dp、深色、1.45 倍字体，重建后输入和到时不自动记录，全表小屏堆叠|TrainingPageTest.recreatedOwnerRestoresLargeTextDraftAndTimerExpiryNeverRecords、WorkoutCopyTest 本地通过，未逐控件验证真机裁切与读屏|

## V2.2 交互增补

以下为回归定位，测试类涵盖一个或多个子场景。实际执行结果与限制见 [交付报告](V22_TEST_REPORT.md)，图像证据见 [原型与 Android 对照](V22_VISUAL.md)。

| 编号 | 场景 | 核对目标 | 测试与边界 |
|---|---|---|---|
| UX22-01 | 从首页回答两题，收起，切到计划继续，再从教练回看 | 同一 sessionId 和答案，未发请求，切另一会话没有串答 | CoachDeviceTest 跨页按周恢复和 WeekPageTest |
| UX22-02 | 本周有手动计划和已开练日，回改目标天数、器械 | 条件题正确出现，锁定不可选，无效答案重答，旧草案不能提交 | WeekSurvey、WeekSessionsTest、WeekPageTest |
| UX22-03 | 模拟复盘分片、空包、推理字段、usage、正常终止与旋转 | 可见正文逐段更新，只有一条最终消息，无隐藏内容，无重复请求 | CoachTest、CoachDeviceTest 模拟分片及终态 |
| UX22-04 | 计划到一半断流、缺终止、拒绝、工具乱序、超时、取消后迟到 | 不出现半份可写计划，不显示原始 JSON，不自动重试，可手动处理 | CoachTest、WeekProtocolTest、AgentRunner 测试 |
| UX22-05 | 切换账户数据集、撤权、删会话或改来源后旧事件到达 | 旧回调不能更新 UI、落库或恢复授权。切标签不创建额外运行 | CoachTaskTest、WeekSessionsTest、WeekPageTest、V2MigrationTest |
| UX22-06 | 今日确认、周纯新增、已有计划转休息、双击、成功后丢响应再进 | 写入准确且幂等。高影响项有核对、回执可回看。未改偏好、模板、轮换 | CoachDeviceTest、WeekSessionsTest 和回执重入 |
| UX22-07 | 只选换日一端、取消中间日、修改已见计划、另一入口开练、跨午夜 | 联动全部关联日，旧预览失效，事务零部分提交，显示具体冲突 | WeekMovePageTest、PlanDateTest、V2MigrationTest、TrainingV2Test |
| UX22-08 | 建议勾选 2/3，打开详情再返回，取消到零，应用后回看 | 选择稳定、数量真实、无选择不能应用。复盘纯文字不生成可写操作 | DeviceUiTest 20 次查看依据、清零再选两项，LocalChangesTest |
| UX22-09 | 用 §6.2 数据验算，加入同名动作、递减、计时、未知、仅热身、未授权体重 | 统计可追溯，口径分离，缺失正确，模型依据与本机补充明确分栏 | TrainingStatsTest、HistoryPageTest、EvidenceView |
| UX22-10 | 展开证据 20 次、选建议、改答案、旋转、提交、看回执 | 对比基线的 HTTP 和模型请求、工具、输入和输出上限无新增，记录已知与未知用量 | CoachTest 模拟传输与 DeviceUiTest 20 次开关，未用真实模型 |
| UX22-11 | 按 §7.2 样例改单项、统一休息、逐组覆盖、撤销与并发编辑 | 保存选中字段、保留特殊组及 ID，过期撤销被拒绝 | PlanFillTest、PlanFillPageTest、TemplateSyncTest、DeviceUiTest.pickerRestoresFullHeightAfterPullAndFiltering |
| UX22-12 | 从首页开练，快速连点，自动跳到同名第二动作，再撤销 | 只记一次，正确回执，原条目和组恢复，提醒取消，早期记录只可纠错 | WorkoutDeviceTest、WorkoutControlsTest、TrainingPageTest |
| UX22-13 | 休息时 ±15 秒、切动作、收起、切历史、回到训练、跳过或自然到时 | 同一截止时间，提示一次，不误记组，不清输入，核对面板保持 | DeviceUiTest、RemindersTest、TrainingPageTest |
| UX22-14 | 跳过剩余后恢复，零工作组放弃，有效组提前结束，删除最后一次历史再备份恢复 | 跳过可恢复。零组无历史，有效组报告正确，开练锁保留，手动训练可用 | DeviceUiTest、V2MigrationTest、TrainingV2Test |
| UX22-15 | 断网、无密钥、关闭教练、拒绝相机或提醒权限 | 问卷、手动排课、开练、手输条码、记餐与本地统计可用，不出现虚假云端成功 | OfflineFlowTest、HealthPagesTest、WeekPageTest，未逐个手测系统权限弹窗 |
| UX22-16 | 历史选旧场、同日两场、跨期查看四周复盘、修改实绩后重开建议 | 场次 ID 正确，不偷换最近一场，失效卡不可提交，相关图表重算 | HistoryPageTest、LocalChangesTest、CoachTaskTest |
| UX22-17 | 记录体重、腰围和饮食、修改各自目标生效日、复制旧餐、切历史日期 | 今天与选中日期分离，首页即时刷新，旧快照不改，未知不显示成 0 | DeviceUiTest、HealthPagesTest、HealthV2Test、V2MigrationTest |
| UX22-18 | 旧库升级、进程被回收、备份预览后增消息/改答案/等量替换图片 | 旧会话与业务可读，训练恢复，云端不重发，恢复冲突保留原库媒体 | Upgrade22Test、V2MigrationTest、RestoreProtectionTest、PrivateMediaTest |
| UX22-19 | 320dp、常规屏、大字体、深浅主题、读屏、键盘、横竖切换 | 底部操作可触及，图表有文字等价，标题不截断关键数值，无遮挡和误触 | DeviceUiTest、CoachDeviceTest、TrainingPageTest、TemplateSyncTest，未完整实测读屏 |
| UX22-20 | 归档、改名、沿用答案、查看旧版、拒绝、清空历史 | 归档只读，沿用不带授权，清空不删已确认计划，不能从旧消息再次导入 | WeekSessionsTest、WeekPageTest、DailyThreads，未逐项实机验证全部历史操作 |

## V2.2 原功能入口

下表把功能入口与验证用例关联。它同时包含代码走查与自动回归，实机直接走通的路径另见[测试报告](V22_TEST_REPORT.md)。

| 原功能 | 新入口 | 对应用例 |
|---|---|---|
| 动作库、收藏、自建动作 | 计划右上角更多 → 动作库 → 收藏，今天 → 设置 → 新建动作。当天列表底部可直接从动作库添加 | DeviceUiTest、TrainingPageTest、VenueRegressionTest |
| 模板、同步、周期和轮换 | 计划 → 模板，计划更多 → 周期排课与轮换、同步模板、另存模板 | TemplateSyncTest、TrainingV2Test、WeekSessionsTest |
| 场地、器械与配片 | 今天 → 设置 → 场地与杠片、器械与可用重量，训练更多操作 | VenueRegressionTest、TrainingV2Test |
| 训练分类、自由训练 | 今天 → 记一笔 → 选择训练，未排课主卡和计划空白日入口 | TrainingV2Test、OfflineFlowTest |
| 进阶、建议和纠错 | 计划更多 → 下次目标，历史 → 具体场次报告，训练已完成组 | LocalChangesTest、WorkoutControlsTest、CoachDeviceTest |
| 全表、组合、热身、备注与恢复 | 训练 → 本组设置与更多训练操作，今天主卡或其他根页续练条 | TrainingPageTest、WorkoutCopyTest、WorkoutDeviceTest、Upgrade22Test |
| 饮食识别、食谱、条码、再吃一次 | 今天 → 饮食 → 记一餐 → 食物、餐照与条码，已记餐次操作 | HealthPagesTest、NutritionTest、EanTest、VisionClientTest |
| 身体、测量、照片和成长 | 身体 → 其他围度、变化趋势、对照两天及私有对比照，历史 → 报告 → 个人纪录与里程碑 | DeviceUiTest、HealthPagesTest、BodyTest、TrainingStatsTest |
| AI 偏好和授权 | 今天 → 设置 → 云端功能与教练偏好，教练会话单独授权 | CoachTaskTest、WeekSessionsTest、HealthPagesTest |
| 备份恢复 | 今天 → 设置 → 备份与恢复 → 选择备份并预览 | RestoreProtectionTest、V2MigrationTest、PrivateMediaTest |

## 0.2.3 教练增补

| 场景 | 预期 | 验证 |
|---|---|---|
| C23-01 自由提问 | 空白禁发，加号开菜单，发送和键盘输入原话，离线可重编 | CoachDeviceTest.freeTextNeverOpensQuickQuestions、CoachTaskTest.naturalQuestionsAreNotCapturedByShortcutKeywords |
| C23-02 会话和授权 | 同会话限定上下文，流式停止不丢下一条输入，新建后不带入其他会话 | CoachTest.dialogueUsesOneStreamingReadOnlyRequestWithoutExtraToolsOrBusinessPayload、WeekPageTest、CoachTaskTest |
| C23-03 周计划编辑 | 指令仅预填，选择日期、修改、核对再导入，联动日期和同名动作不可误改 | DraftInstructionTest、WeekSessionsTest、CoachDeviceTest.reviseDraftBeforeImport |
| C23-04 单日编辑 | 修改工作组和休息不影响原计划，撤销操作和销毁页面保留原候选 | CoachDeviceTest.dailyPreviewCanBeRevisedOffline、CoachTaskTest.dailyTargetsStayLocalUntilRecheckedAndConfirmed、CoachTaskTest.cancellationAndTeardownKeepTheLastDailyPreview |
| C23-05 快捷提问与问卷 | 首页与手输同一问题走同一任务，保留日期、原选项值和已填答案 | CoachTaskTest.shortcutLabelsAndTypedQuestionsReachTheSameTask、CoachDeviceTest.historyResumeAndStopStream、Upgrade22Test |
| C23-06 问答续接 | 仅完整问答入库。重开后短追问不误进时长表单 | CoachDeviceTest.syntheticReplyReopensWithItsOwnFollowUp |

[验证结果与实机截图](COACH_023.md)
