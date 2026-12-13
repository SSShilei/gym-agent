# Gym Agent 版本记录

[下载 Android 正式版 0.2.3](https://github.com/SSShilei/gym-agent/releases/download/v0.2.3/Gym-Agent-0.2.3.apk) · [GitHub Releases](https://github.com/SSShilei/gym-agent/releases)

仓库为私有，下载需要有访问权限的 GitHub 账号。正式版与调试版使用不同的应用 ID。切换版本前请先阅读[数据迁移和备份限制](docs/dev/V22_TEST_REPORT.md#安装和升级)。

| 设计阶段 | Git 标签 | versionCode | 应用 ID | 验证记录 |
|---|---|---:|---|---|
| V2.2 教练更新 | [v0.2.3](https://github.com/SSShilei/gym-agent/releases/tag/v0.2.3) | 5 | com.shilei.gym | [教练测试与截图](docs/dev/COACH_023.md) |
| V2.2 正式版 | [v0.2.2](https://github.com/SSShilei/gym-agent/releases/tag/v0.2.2) | 4 | com.shilei.gym | [正式包测试](docs/dev/V22_TEST_REPORT.md) |
| V2 调试版 | [v0.2.0-debug](https://github.com/SSShilei/gym-agent/tree/v0.2.0-debug) | 3 | com.shilei.gym.debug | [历史验收](docs/dev/V2_TEST_REPORT.md) |
| 首版调试版 | [v0.1.0-debug](https://github.com/SSShilei/gym-agent/tree/v0.1.0-debug) | 2 | com.shilei.gym.debug | [首版看板](docs/dev/TASK_BOARD.md) |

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
