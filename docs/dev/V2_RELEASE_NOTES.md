# Gym Agent V2 · 0.2.0-debug

> 本页保留 V2.0 的历史记录。新版见 [V2.2 测试和交付](V22_TEST_REPORT.md) 与 [独立审查](V22_CODE_REVIEW.md)。

2026-12-13 · 本地 Debug 交付 · 分支 codex/gym-v2

## 安装包

|项目|核验值|
|---|---|
|默认 APK|app/build/outputs/apk/debug/app-debug.apk|
|交付副本|build/delivery/Gym-Agent-0.2.0-debug.apk|
|应用 ID|com.shilei.gym.debug|
|版本|versionName 0.2.0-debug，versionCode 3|
|适用范围|最低 API 24，目标和编译 API 36|
|字节数|10,513,945|
|SHA-256|C61A595FF001B455E7DF78554E7FCCB7D0C32EF75B7F2BB462CE6D1F87AD20FD|
|签名|本地调试签名，APK Signature Scheme v2 校验通过|
|测试包|app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk，仅供测试|

现有应用须包名和签名相符才可覆盖升级。升级前建议用系统文件选择器保存备份。若签名不同，请保留现有应用与数据，检查原签名。原地升级会保留进行中训练，导出文件则排除活动场次和本机私有内容。恢复是整体替换，确认前核对提示。详见[迁移说明](V2_DATABASE_MIGRATION.md)。

## 本轮功能

- F1、F3、F5　胸、背、肩、腿和「其他」分别记住目标。自由训练从空白开始。支持场地、器械、配片、模板、轮换与周期，按真实实绩和可用档位给出需确认的进阶建议。
- F4　独立全屏训练、动作总览、全表、休息提醒、同名动作撤销、跳过与恢复。单击结束先核对，零有效工作组不写历史。
- F2、F8　按训练归档日统计工作组与分口径容量，展示日历、纪录、估算力量、趋势、里程碑及报告。可记录体重目标、围度、滚动均值和本机私有对比照。
- F6　周计划问卷离线逐题保存。可重开、修改、归档或删除会话，通过结构化追问调整条件、局部重排与解释。明确许可发送后调用模型，确认草案后才写计划。当天开练后教练不能改写训练。
- F7　营养目标、复用餐、食谱、条码、餐照候选与每日记录。缺失营养值保留未知状态。餐照候选需人工核对。新增食物基础参考值来源为 [USDA FoodData Central SR Legacy 2018](https://fdc.nal.usda.gov/download-datasets/)，具体食品以包装或实测输入为准。

## 交付核对

[测试报告与实机截图](V2_TEST_REPORT.md) · [独立审查](V2_CODE_REVIEW.md) · [需求追踪](V2_REQUIREMENTS_TRACEABILITY.md) · [开发看板](V2_TASK_BOARD.md) · [契约](V2_API_CONTRACTS.md) · [开发计划](V2_DEVELOPMENT_PLAN.md) · [正式设计](TRAINING_AGENT_DESIGN_V2.md)

169 项本地测试和 13 项隔离实机测试通过。P0-01、P1-01 至 P1-05 和复核连点问题均已修复。未调用真实模型，未做正式发行签名。实机保留独立的 Gym Agent 验证包及测试包，原有同名 Debug 数据未被覆盖。当前版本使用原创示意图和用户自选媒体，未打包待授权的原型素材。剩余验证范围见测试报告第 5 节。
