# Gym Agent V2 开发看板

**0.2.4 教练** · [本地开发及测试记录](COACH_024.md) · [设计与回归清单](proposals/GYM_AGENT_V24_COACH_MEMORY_DESIGN.md)

主控负责复盘和单日接续、用量、集成与验证。上下文、周草案、偏好和分页由并行开发完成。独立审查反馈包含日期继承、硬限制、未决选项、递减组、分页恢复和未知用量。真实服务商命中率与费用待有授权样本后评估。

**0.2.3 教练更新** · 快捷提问、排课问卷、只读对话、周草案与单日候选编辑已通过回归。详见[测试报告和截图](COACH_023.md)。

2026-12-13 · codex/gym-v2 · 首版保护分支 codex/v2-baseline（241bdd7）。主控与最多三名子 Agent 并行。保留原开发分支与未提交的用户资料。

|阶段与所有者|本轮交付|状态和证据|
|---|---|---|
|准备 · 主控|工程、设计和素材核对，首版 Wrapper 构建与 58 项基线测试，接口、Room 模型、文件所有权与 worktree|完成。初始 ADB 无设备，后续接入真机|
|A、B · 训练|分日与自由训练、器械与快照、模板周期、进阶、配片、计时、全场最近一组撤销|合入，含 34f0ad6、7063183、c8442f9|
|A、B · UI|四根导航的页面、专注与全表、单一切换入口、收起、回执、跳过恢复、结束核对、主题|合入，含 386b21b、8a5e1a2。实机页面见[截图](V2_TEST_REPORT.md)|
|B · 统计|容量、次数、力量估算、肌群、里程碑、日历、周期报告和纠错重算|合入，TrainingStatsTest、HistoryPageTest|
|C · 教练|离线问卷、持久会话、周草案、局部改期、撤权、回执、只读工具与预算|合入，含 95cb5eb、0af5e4c。仅合成协议测试|
|D · 饮食身体|目标、食物、食谱、条码、拍照候选、体重趋势与私有对比照|合入，HealthV2Test、HealthPagesTest、PrivateMediaTest|
|E · 主控|公共导航、Room 1→2、备份格式 2、跨域事务、提醒、覆盖升级、截图与构建|合入，含 a025fdf、c2a7bc9、5b5b284、e5ea3c7。签名与包信息见[发布说明](V2_RELEASE_NOTES.md)|
|E · 独立审查|首次审查、六项增补专项检查、连点与恢复二次检查|[复核关闭](V2_CODE_REVIEW.md)，无新增阻断项|

## 验收记录

- [x] 使用增补稿替换旧训练交互要求并更新正式设计、[接口](V2_API_CONTRACTS.md)和[迁移](V2_DATABASE_MIGRATION.md)。
- [x] P0-01、P1-01 至 05 回归及新增连点复核。详见[T01–T13、自由训练与 16 项增补](V2_REQUIREMENTS_TRACEABILITY.md)。
- [x] 169 项本地测试和 13 项隔离包实机测试通过。单独强制停止隔离验证包后冷启动通过。Lint 0 错误，20 条版本提示。
- [x] 本地 HTML 受浏览器策略限制。用户已明确选择以 Android 实机交互和截图作为该项验收依据。
- [x] 默认 Debug 与 AndroidTest APK 构建、签名核对、报告和代码本地保存。

## 保留的验证范围

真实付费模型未获授权。实物扫码、照片实拍、系统低内存回收、通知拒绝与厂商后台投递、TalkBack 全流程、长会话和大图压力仍缺专项证据。320dp 大字体深色已做 Robolectric 交互，真机为 360dp。详细区分见[测试报告](V2_TEST_REPORT.md)。

## V2.2 任务和归属

| 工作包 | 交付 | 验证索引 |
|---|---|---|
| A 主控与视觉 | 统一五根页、设计资源、首页卡、建议、事务、隔离安装和截图 | DeviceUiTest、[视觉对照](V22_VISUAL.md) |
| B 教练 | 问卷、SSE、模型授权、计划卡、回执和历史 | CoachDeviceTest、WeekPageTest、CoachTest |
| C 周历与编辑 | 计划、参数填充、上次、特例与撤销 | PlanFillPageTest、PlanFillTest、TemplateSyncTest |
| D 训练与休息 | 折叠、回执、结束核对、跨页提醒 | WorkoutDeviceTest、TrainingPageTest、RemindersTest |
| E 历史和证据 | 趋势、报告、卡片与本机统计 | TrainingStatsTest、HistoryPageTest |
| F 身体和饮食 | 测量、目标、营养环与快速记录 | HealthPagesTest、HealthV2Test |
| G 独立复核 | 57 组画面与代码审查、风险跟踪 | [审查记录](V22_CODE_REVIEW.md) |
