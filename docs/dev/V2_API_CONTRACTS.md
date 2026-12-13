# V2 集成契约

## 0.2.4 教练

- DialogueMemory.select 以完整问答、已覆盖轮数、当前问题、日期、时区和最终序列化输入估算器为参数，返回不可修改的历史窗口、摘要、覆盖边界和估算。CoachTask 保存授权快照，DailyThreads 在开始和写入时检查来源。自由聊天没有工具，用户确认一次最多请求一次。
- 周草案候选按会话序号、版本、日期、条目和有序动作 ID 验证。WeekProtocol.Day.excluded 只包含当日禁用的候选短 ID。响应必须同时满足时长、器械、部位和排除限制。
- ChatViewModel 的历史页每次显示 12 轮，额外读取 1 轮判断是否还有更早记录。多页读取要求会话版本和授权不变，发送准备在工作线程重读完整来源。
- RunMetrics.DIALOGUE 与复盘分组。命中率只取 hit 和 miss 均完整的样本，首字和总耗时以毫秒表示。无个人文本、业务 ID 或会话 ID。

沿用 State 脱离数据库的快照。后台 GymRepository.write 只接受相同 dataset/version。UI 从 GymViewModel.state 观察，写入后用稳定 ID 重取。公共文件只由主控修改。

- 训练组独占 training 及对应测试。共享类型见 Models。Split.id 使用稳定英文类别，selected 为动作 ID 列表，targets 为各动作目标配置。Template、Schedule、Venue、Favorite、RestDay 由训练服务校验，在 Training.validateBackup 被调用。RestDay 和 Plan 共用日期唯一槽。保持 Training 的旧入口。SetRow.dropId 表示同父组，effortHalf 为原值乘二，RIR 5 以上用 11。Entry.slotId 跨次匹配。Session.frozenProfile、focusEntryId、focusSetId、lastSetId 保存快照和焦点。
- UI 组独占 today、ui 训练和设置页面、主题与相关资源。根页 R.id.today、week、coach、history、body，设置从今天右上角进入。每日编辑仍用 plan，训练选择 choose 对应 ui.ChooseFragment，周历 week 对应 ui.WeekFragment，结束 report 对应 ui.ReportFragment，参数 id 为场次。周教练 weekly 对应 assistant.WeekFragment。主题存 SharedPreferences("appearance") 的 int mode，取 AppCompatDelegate 常量。主控维护导航/底栏/Activity、全局续练，UI 不编辑导航资源。
- 教练组独占 agent-core、coach、assistant 和对应测试，含周教练页。ConversationStore 注入 GymDatabase。read、list、page、edit、delete、applyWeek 在工作线程调用。thread.sequence 是会话 revision，新建 expected=0。每类 Row.payload 为自有 JSON，id 全数据集唯一，消息 sequence=0 时自动分配。应用周计划传最初 State、会话 ID、revision、提交 ID、草案版本和日期集合的摘要，事务回调内在当前 Conversation 重验版本、权限、有效期、时间和锁定，Training.applyPlan 或 restDays 写入并标消费。不写敏感请求及推理。
- 身体饮食组负责 nutrition、body、ui 下 Health、Body、Diary 系列。Goal、Recipe、Barcode 由现有业务校验调用链负责。宏量值按 Food.basis，空值代表未知。
- 统计组负责 stats、ui/HistoryFragment 和新建统计视图。已完成实绩为唯一依据，纠错后重算。
- 主控独占上述之外的公共文件、跨域事务、备份、迁移、集成测试和文档。

## 集成后的不变量

|边界|调用约定|失败语义|
|---|---|---|
|业务与会话|GymRepository 事务读取最新 State，写业务需 dataset 和 version 一致。ConversationStore 对每次持久会话创建、修改、删除在同一事务推进 protection。读工具 recent 校验调用时的证据版本。检查点按运行 ID 隔离|普通会话落库不使自身业务证据失效。撤权或换库后拒绝旧工具与迟到结果。诊断只保留限量的匿名摘要|
|备份|BackupCodec.decode 严格校验后附加 transient importSeal。GymRepository.replace 在事务中核对数据集、业务与保护版本、活动场次、日期、时区和导入摘要。只接收原预览对象|缺验证、跨日、同数量替换或任何不符均中止，保留原库和文件。成功后才清理旧目录|
|训练|Workout 以 session.id、entry.id、set.id 与 revision 定位回执，撤销重验 lastSetId。焦点切换和调休按新版本重新绑定。输入按数据集、场次、组分离。记录和跳过休息共用 450 ms 保护|同名不串组，旧回执不生效。只恢复本场主动跳过的待练组。结束核对时重验当前版本，无工作组只能返回或放弃|
|计时|同次启动优先使用 elapsedRealtime，重启或时钟异常走时间校验。提交后同步提醒，按场次、组与计时身份判断是否过期|倒计时只切换操作，不提交下一组。收起不停表，撤销对应组、结束或无待练时取消关联提醒|
|周计划|WeekPlanner 和 WeekSessions 对改期变更联动来源、目标及关联日期，取消与重新选择都产生新预览。提交时验证日历、约束、器械、开练锁和源版本。手工交换与顺延以 Planning 的整批差异提交|半项拒绝，冲突整笔回滚。相同提交返回原回执。已使用轮换槽标记随计划保留，删除历史不重复推进|
|成长与营养|TrainingStats 按归档日和实绩重算。仅热身旧记录可查看，过滤有效次数、容量和进阶。餐次确认及目标采用快照与生效日|未知值保留为空。删除或纠错历史时清除失效的会话依赖，保留已应用计划|

授权和数据备份分别处理。云端问卷发送、计划写入、长期偏好和餐次确认相互独立。原型图、凭据、未确认任务、会话和私有媒体均不得进入导出对象。

## V2.2 增量

| 入口 | 输入和校验 | 回传 |
|---|---|---|
| Hub.coach、plan、measure | FragmentResult 只传任务、来源、周一或日期、会话、场次、草案等稳定标识。根页重新选中不给模型发事件 | 在目标视图生命周期消费，跨页用同一 Activity 的秒数和仓库快照 |
| DailyThreads、WeekSessions | 今日会话识别 taskKind 与 payloadVersion，周会话沿用其版本。结束状态可回看，流式分片不按每帧落库 | 仅回答可见正文及最小终态。业务回执独立，切库、撤权、超时或来源改变后拒绝迟到结果 |
| PlanFill | 按日、版本、动作与组 ID 提交本次修改字段集，校验批量范围、例外和目标 | 新版本与有限撤销。旧撤销不能覆盖后续改动 |
| LocalChanges、DecisionSheet | 预览含数据集、业务版本、日历日、时区、计划及来源版本。提交时从事务快照重算，只收条目 ID 选择集。缩时整份确认 | 本地 targetDecision 回执。拒绝只推进 protection，采纳通过 confirm，成功回读后分发 coach22.decision 的 day 和 commitId |
| EvidenceView、ReviewCard | 只读投影，分离总重、单手、自重、辅助及计时。按日期桶与场次 ID 下钻 | 只交给 Android View。体重等本地补充不进入模型输入或诊断 |
| Nutrients.saveGoal | 同一条目标只允许体重、腰围、营养三者之一。体重按克，腰围按毫米 | 分别返回指定日期有效的最近目标。同类同日覆盖并推进版本，其他类别不变 |
| 实训与提醒 | 场次、条目、组 ID、版本及原休息截止时间 | 回执只针对本场最后有效记录。收起和切页不创建新倒计时。自然结束不产生实绩 |
