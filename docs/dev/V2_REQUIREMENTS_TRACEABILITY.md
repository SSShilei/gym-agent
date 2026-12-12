# V2 需求追踪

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
