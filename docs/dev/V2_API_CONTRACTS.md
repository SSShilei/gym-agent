# V2 集成契约

沿用 State 脱离数据库的快照。后台 GymRepository.write 只接受相同 dataset/version。UI 从 GymViewModel.state 观察，写入后用稳定 ID 重取。公共文件只由主控修改。

- 训练组独占 training 及对应测试。共享类型见 Models。Split.id 使用稳定英文类别，selected 为动作 ID 列表，targets 为各动作目标配置。Template、Schedule、Venue、Favorite、RestDay 由训练服务校验，在 Training.validateBackup 被调用。RestDay 和 Plan 共用日期唯一槽。保持 Training 的旧入口。SetRow.dropId 表示同父组，effortHalf 为原值乘二，RIR 5 以上用 11。Entry.slotId 跨次匹配。Session.frozenProfile、focusEntryId、focusSetId、lastSetId 保存快照和焦点。
- UI 组独占 today、ui 训练和设置页面、主题与相关资源。根页 R.id.today、week、history、body，右上角设置由主控提供。每日编辑仍用 plan，训练选择 choose 对应 ui.ChooseFragment，周历 week 对应 ui.WeekFragment，结束 report 对应 ui.ReportFragment，参数 id 为场次。周教练 weekly 对应 assistant.WeekFragment。主题存 SharedPreferences("appearance") 的 int mode，取 AppCompatDelegate 常量。主控维护导航/底栏/Activity、全局续练，UI 不编辑导航资源。
- 教练组独占 agent-core、coach、assistant 和对应测试，含周教练页。ConversationStore 注入 GymDatabase。read、list、page、edit、delete、applyWeek 在工作线程调用。thread.sequence 是会话 revision，新建 expected=0。每类 Row.payload 为自有 JSON，id 全数据集唯一，消息 sequence=0 时自动分配。应用周计划传最初 State、会话 ID、revision、提交 ID、草案版本和日期集合的摘要，事务回调内在当前 Conversation 重验版本、权限、有效期、时间和锁定，Training.applyPlan 或 restDays 写入并标消费。不写敏感请求及推理。
- 身体饮食组负责 nutrition、body、ui 下 Health、Body、Diary 系列。Goal、Recipe、Barcode 由现有业务校验调用链负责。宏量值按 Food.basis，空值代表未知。
- 统计组负责 stats、ui/HistoryFragment 和新建统计视图。已完成实绩为唯一依据，纠错后重算。
- 主控独占上述之外的公共文件、跨域事务、备份、迁移、集成测试和文档。
