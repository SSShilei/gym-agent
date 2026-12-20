# Gym Agent 版本记录

当前正式构建为 **0.2.5**，应用 ID 为 `com.shilei.gym`，versionCode 为 7。历史安装包见 [GitHub Releases](https://github.com/SSShilei/gym-agent/releases)。

仓库为私有，下载需要有访问权限的 GitHub 账号。正式版与调试版使用不同的应用 ID。切换版本前请先阅读[数据迁移和备份限制](docs/dev/V22_TEST_REPORT.md#安装和升级)。

| 设计阶段 | Git 标签 | versionCode | 应用 ID | 验证记录 |
|---|---|---:|---|---|
| 持续教练与计划编辑 | [v0.2.5](https://github.com/SSShilei/gym-agent/tree/v0.2.5) | 7 | com.shilei.gym | [持续教练](docs/dev/COACH_CONTINUOUS_ACCEPTANCE.md) · [计划交互](docs/dev/PLAN_INTERACTION_REVIEW.md) |
| 教练跟进与草案 | [v0.2.4](https://github.com/SSShilei/gym-agent/tree/v0.2.4) | 6 | com.shilei.gym | [0.2.4 验证记录](docs/dev/COACH_024.md) |
| V2.2 教练更新 | [v0.2.3](https://github.com/SSShilei/gym-agent/releases/tag/v0.2.3) | 5 | com.shilei.gym | [教练测试与截图](docs/dev/COACH_023.md) |
| V2.2 正式版 | [v0.2.2](https://github.com/SSShilei/gym-agent/releases/tag/v0.2.2) | 4 | com.shilei.gym | [正式包测试](docs/dev/V22_TEST_REPORT.md) |
| V2 调试版 | [v0.2.0-debug](https://github.com/SSShilei/gym-agent/tree/v0.2.0-debug) | 3 | com.shilei.gym.debug | [历史验收](docs/dev/V2_TEST_REPORT.md) |
| 首版调试版 | [v0.1.0-debug](https://github.com/SSShilei/gym-agent/tree/v0.1.0-debug) | 2 | com.shilei.gym.debug | [首版看板](docs/dev/TASK_BOARD.md) |

## 0.2.5

### AI 教练

- 首页可以直接提问，也可以从教练技能进入训练复盘、近期分析、单日或整周排课、调整训练和下次目标。周排课沿用同一段会话，可接着补充条件、修改草案和核对日期。
- 发送前可选「仅发问题」，也可确认引用的计划和历史范围。「本次对话沿用此范围」默认关闭。开启后只在前台有效，最长 10 分钟，含首次最多 6 条消息。离开前台、扩大范围或主动关闭后需重新确认。
- 可以指定时间和要保留的动作，连续修改预览，再选「只改」或「应用并复查一次」。也可保留原计划，只观察一次。训练报告按实际表现复查，下周重试需要重新确认。
- 本周目标和一次性复查可以独立管理。暂停、恢复和撤销受原授权、时间和计划版本限制。模型只读获准资料，正式写入仍需用户确认。

### 计划与训练

- 周计划「更多」按日期状态最多显示本周计划工作组、编辑当天计划、另存模板和设为休息。排课规则移到模板列表底部。
- 每日计划和模板用动作卡显示摘要。点动作调整组数、重量、次数、时长和休息，支持直接输入、加减按钮、休息预设和逐组微调。添加动作时可连续快速添加，也可先设目标。
- 模板副本独立保存，更新已排日期需要另行确认。训练中调整目标、增组和纠错沿用同一套控件，计划与已完成实绩分开保存。
- 动作库、模板、训练和动作详情使用离线缩略图和示范图，覆盖 60 个内置动作。保留用户自选示范。图集授权和署名见[内容清单](docs/dev/CONTENT_SOURCES.md)。

### 单位与统计

- 训练、器械档位、体重和报告支持公斤与磅，训练中可切换单位。统一训练统计、营养汇总和部分编辑控件。
- 正式版沿用原包名和签名，可从 0.2.4 覆盖升级。调试包、验证包和正式版的数据独立。

## 0.2.4

- 增加教练跟进、限定范围的记忆和训练草案编辑。升级验证与备份范围见[0.2.4 记录](docs/dev/COACH_024.md)。

## 0.2.3

- 修复教练发送消息误开快捷提问。发送键和键盘走同一条对话流程，输入区「＋」打开快捷提问。
- 首页改用直接提问的方式。AI 排课把天数和日期放在一起，原有答案可继续使用。
- 周草案支持按天增删和排序动作、批量改组数、负荷、次数区间和休息。试着输入「周一第1项改成4组」，核对预览后再导入。单日候选也能修改工作组。
- 自由提问逐轮确认，最多引用同会话最近三轮摘录。离线提供本地动作提示，编辑草案和查看图表不消耗模型用量。

## 0.2.2

- 统一今天、计划、AI 教练、历史和身体五个页面。调整训练记录、撤销、结束核对、休息提醒和跨页续练。
- 支持跨页问卷、导入核对、建议逐项采纳、本机复盘和周期下钻。图表不增加模型请求。
- 计划支持逐组与批量调整，修复动作选择面板下拉和清空筛选后的高度恢复。
- 身体页支持趋势点选、同日多次测量、快速更正和独立的腰围目标。

[版本差异](https://github.com/SSShilei/gym-agent/compare/v0.2.0-debug...v0.2.2) · [界面验收](docs/dev/V22_VISUAL.md) · [交互原型源码](docs/dev/proposals/gym-agent-v22.html)

## 0.2.0-debug

加入训练模板、周期轮换、场地器械、进阶建议、持久教练会话和格式 2 备份。完善恢复冲突检查、换日联动、开练锁、仅热身历史兼容与撤销定位。

[版本差异](https://github.com/SSShilei/gym-agent/compare/v0.1.0-debug...v0.2.0-debug) · [迁移说明](docs/dev/V2_DATABASE_MIGRATION.md)

## 0.1.0-debug

建立离线排课、训练与恢复、历史、身体、饮食、备份和可选教练能力。

## 维护约定

- `main` 保存集成结果。功能开发保留在开发分支。以标签定位发布源码，主分支可包含发布后的文档补充。
- [codex/next-assets](https://github.com/SSShilei/gym-agent/tree/codex/next-assets/docs/dev/v2-art) 单独保存下一版候选插画与预览，未接入当前应用。
- 正式标签用 `v<versionName>`。两个旧调试版标签按当时通过验收的提交补建，仅供追溯。已发布的标签和安装包保持不变。
- 更新应用时同步检查 [app/build.gradle](app/build.gradle) 的版本名与递增版本号，重新运行回归、验签并校验下载摘要。文档变更不单独发布 APK。
