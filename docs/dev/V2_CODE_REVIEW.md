# V2 独立代码审查与修复记录

> 本页保留 V2.0 的历史记录。新版见 [V2.2 测试和交付](V22_TEST_REPORT.md) 与 [独立审查](V22_CODE_REVIEW.md)。

主控整理未参与主要功能实现的审查 Agent 的静态复核意见。首轮基于 `406f9e9`，增补审查基于 `c2a7bc9`，最后复核 `5b5b284`。审查 Agent 未运行测试，以下执行证据来自主控的[测试报告](V2_TEST_REPORT.md)。

## 独立审查发现与处理

|风险|修复与验证|
|---|---|
|场地器械不完整可能令旧配置无法切换或导出|缺省器械视为禁用，保留库存及冻结场次。VenueRegressionTest|
|旧证据工具跨库读取、跨日时区变化仍可确认|GymRepository.recent 在同一事务检查来源。教练、周计划和解释路径检查快照，WeekViewModel 动态读取设备时区。GymRepositoryTest、WeekSessionsTest|
|器械禁用时页面可能崩溃|TrainingPage 和周页面给出配置入口。TrainingPageTest.unavailableForecastOffersSettingsInsteadOfCrashing|
|历史删除后轮换可能再次消费，或手工休息与私人计划被候选覆盖|计划保留 rotationConsumed，只有明确关联并匹配顺序才推进。CoachTask 限制替换范围。TrainingV2Test、CoachTaskTest|
|周训练计数与调课约束不一致|排除无工作组、放弃及不符合分化要求的自由训练，重新核实目标日期的器械与排除项。WeekSessionsTest|
|会话证据删除、撤权中断和恢复|纠错或删除在业务事务内清理失效依赖，保留已提交结果。打开会话修复中断，检查点按任务隔离。WeekSessionsTest、CoachTaskTest|
|前台观察者暂停时可能漏同步计时|提交后在后台同步提醒，使用计时身份剔除过期任务。RemindersTest。系统通知投递仍需锁屏验证|
|新增 P1，记录和跳过休息重绘后可互相误触|独立审查在 c2a7bc9 指出。5b5b284 共用 450 ms 保护，TrainingPageTest.doubleTapAcrossRecordAndSkipRestCannotTriggerOppositeAction 通过，复核关闭。e5ea3c7 再次核对保护时间过后仍在休息、按钮未被替换|
|恢复校验仅在页面强制，仓库接受无凭据对象|5b5b284 事务内强制核验，旧测试改用真实校验过的空备份。RestoreProtectionTest 通过，复核关闭|

## 增补逐项复核

- P0-01 已修复。分别检查持久会话的独立保护版本、业务版本、预览内容校验、确认事务、成功后清理与旧任务隔离。未发现新的数据丢失路径。
- P1-01 已修复。两端联动、依赖日期、来源目标、开练锁及提交回执均有校验。
- P1-02 已修复。开练日期独立持久化，备份保留最小日期，旧文件当天保守锁定。
- P1-03 已修复。允许旧热身记录并保留结构校验，新场次保存仍须有有效工作组。
- P1-04 已修复。回执同时绑定场次、动作条目、组和版本。旧入口不能跨组生效，取消相应休息。
- P1-05 已修复。分类配置、收藏、目标日期、周期轮换、器械和餐食按白名单保存，私有数据隔离。
- 训练页核对了单一切换入口、记录回执、休息、跳过恢复和结束核对。增补的具体用例见[追踪表](V2_REQUIREMENTS_TRACEABILITY.md)。

## 风险边界

保留 Java 17、Views、Fragment、单 Activity 与独立 agent-core。Room 事务、备份迁移、后台写入、过期事件、媒体生命周期、授权和持久化隔离为重点。未调用真实模型，未读取或提交用户密钥。仅使用项目原创示意图及用户本机选择资源。APK 包内清单未发现原型 HTML 或 v2-art 目录。

会话消息已分页且写入采用差量，编辑时仍需载入整个会话。长会话性能、图片高负载内存、厂商后台限制、全量无障碍和真实云端网络异常未经专项实测。静态复核未发现新增阻断问题，不能替代上述验证。
