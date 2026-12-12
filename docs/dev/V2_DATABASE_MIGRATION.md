# V2 数据升级

Room 1 → 2 保留 records、work 和所有稳定 ID。新增 coach_sessions、coach_answers、coach_messages、coach_runs、week_drafts、week_receipts。消息的 dataset/sessionId/sequence 唯一。移除无法安全续跑的首版 local/coachTask，升级后需重新发起。已有计划、开练标志、进行中训练、计时和确认偏好保留。扩展字段允许为空，不回填未知实绩。原器械配置继续作为默认场地。

备份独立升至格式 2，旧格式 1 读取时填充空分类。排除本地任务、会话、凭据、回执、私有媒体和未完成场次。替换必须无活动训练，在同库事务清理已替换数据集的会话、生成新身份，失败保留原库。
