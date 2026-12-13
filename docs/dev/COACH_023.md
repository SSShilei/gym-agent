# Gym Agent 0.2.3 · 教练对话与计划调整

2026-12-13 · Android versionCode 5 · [下载签名 APK](https://github.com/SSShilei/gym-agent/releases/download/v0.2.3/Gym-Agent-0.2.3.apk) · [交互原型](proposals/gym-agent-v22.html#coach) · [需求追踪](V2_REQUIREMENTS_TRACEABILITY.md)

沿用 0.2.2 正式包名和签名。仓库为私有，下载需已登录并有访问权限。可直接覆盖旧正式版。签名材料不在仓库中，签名维护见[上一版说明](V22_TEST_REPORT.md)。

## 这次可以怎样用

1. 点「帮我安排一周训练」，默认下周，点蓝色答案能改。目标天数和可练日同页选择。标准问卷仍为 8 题，已有计划冲突时才问第 9 题。
2. 点日期修改动作，或在待确认周草案里输入「周一第1项改成4组」「周一休息改成90秒」。本机先打开预览，更新草案后再核对导入。输入「为什么这样安排」可以查看目标、各天工作组数与预计时长。
3. 输入自由问题后，只有加号打开快捷提问。离线会保留原问题并提供本地动作要点或今日安排。开启云端后，每轮先核对问题和最近最多三轮同会话摘录。一次确认最多一次只读请求。问卷、图表、手改和核对均不调用模型。

## 构建与回归

| 检查 | 实际结果 |
|---|---|
| JVM 与 Robolectric | agent-core 12，app 213，全部通过，零跳过 |
| Android Lint | Release 未发现问题。Debug 零错误，20 条 Gradle 插件与依赖更新提醒 |
| 安装与升级 | 使用独立验证包 com.shilei.gym.v22verify。旧 versionCode 3 合成训练和会话准备测试通过。升级至 5 后保留业务数据、会话与训练焦点。没有覆盖个人应用 |
| Android 真机 | 41 项全部通过，含 11 项教练测试。验证发送按钮、键盘、加号、新建和历史、改答案、恢复、导入、截断与撤销等。周一由 3 组、60 秒改成 4 组、120 秒，确认前计划为空，导入后周三仍为 3 组、60 秒 |
| HTML | 离线 Chrome 通过可见控件运行，覆盖键盘和按钮、问题重编、模拟停止、问卷、添加前的计划查看、组数及休息编辑、日期交换和确认导入 |
| 包校验 | 8,107,748 字节，apksigner v2、v3 通过，证书与 0.2.2 相同。APK SHA-256 为 `BC078099B0F1104509BEEA13467C90F28A74E413DBE99F2E58428977F89851FC` |

### 复现命令

```powershell
.\gradlew.bat :agent-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest --continue :app:assembleRelease :app:lintRelease --rerun-tasks --offline --console=plain --max-workers=3
.\gradlew.bat -I tools/v22/gym-check.gradle :app:assembleDebug :app:assembleDebugAndroidTest --offline
adb shell am instrument -w -e workoutShots true com.shilei.gym.v22verify.test/androidx.test.runner.AndroidJUnitRunner
node tools/v22/prototype.cjs nav:2 new blank type:卧推时如何保持稳定？给点动作建议 send blank @coach-free example draft:0 @coach-day draftEdit:0:0 seconds:120 @coach-sets fill expect:已更新草案 @coach-revised close type:周一第1项改成4组 enter @coach-prefill fill confirmPlan expect:已导入 @coach-saved reset nav:2 new todayplan limit:45 draftEdit:0:0 seconds:120 @coach-daily-edit fill confirmPlan expect:已应用 reset nav:2 new type:进阶记录怎么看？ enter retype:0 send demoReply:1 stopFlow expect:已停止生成 reset nav:2 example draft:0 swap:0 changeDay:0:1 applyPlan confirmPlan expect:已导入 reset nav:2 example type:周一休息改成90秒 send setDraftRest:120 saveRest:0 confirmPlan expect:已导入 reset nav:2 @coach-welcome-live survey @coach-question pick:1 @coach-experience pick:1 @coach-dates dayCount:2 pick:1 pick:3 pick:4 pick:5 pick:6 answer pick:1 pick:0 pick:1 pick:2 pick:3 answer pick:2 pick:0 answer generate @coach-generated draft:0 expect:编辑第 close fastImport expect:已导入
.\tools\v22\compare.ps1 -CoachUpdate
.\tools\v22\sign-release.ps1
```

构建分两次执行，安装时仅使用带独立包名的 APK 和对应测试包。升级用例依赖先用旧版本的 verify3 写入合成记录。对照脚本使用原型截图和从独立包 files 目录导出的同名窗口截图。签名脚本使用已有密钥。

## 实机截图

所有用户数据均为合成记录。弹窗使用 PixelCopy 单独截取，透明区域在部分查看器里会显示为黑色。原型采用示例课表，日期、动作、时长等内容与实机用例不同。

| 场景 | Android | 同宽对照 |
|---|---|---|
| 教练首页 | [窗口原图](coach-023/coach-welcome-live.png) | [HTML 与 Android](coach-023/coach-welcome-live-pair.png) |
| 训练目标 | [窗口原图](coach-023/coach-question.png) | [HTML 与 Android](coach-023/coach-question-pair.png) |
| 训练经验 | [窗口原图](coach-023/coach-history-resume.png) | [HTML 与 Android](coach-023/coach-history-resume-pair.png) |
| 目标天数与可练日 | [窗口原图](coach-023/coach-dates.png) | [HTML 与 Android](coach-023/coach-dates-pair.png) |
| 本地提问 | [窗口原图](coach-023/coach-free.png) | [HTML 与 Android](coach-023/coach-free-pair.png) |
| 历史重开与追问 | [窗口原图](coach-023/coach-follow-up.png) | 仅实机 |
| 周草案动作 | [窗口原图](coach-023/coach-day.png) | [HTML 与 Android](coach-023/coach-day-pair.png) |
| 调整休息时间 | [窗口原图](coach-023/coach-sets.png) | [HTML 与 Android](coach-023/coach-sets-pair.png) |
| 按问题预填组数 | [窗口原图](coach-023/coach-prefill.png) | [HTML 与 Android](coach-023/coach-prefill-pair.png) |
| 修改回执 | [窗口原图](coach-023/coach-revised.png) | 仅实机 |
| 单日候选调整 | [窗口原图](coach-023/coach-daily-edit.png) | [HTML 与 Android](coach-023/coach-daily-edit-pair.png) |

## 独立审查和限制

- 复核确认已修复本地校验取消丢失草案、切换会话携带上次未发文字、「这周」定位到下周、原型绕过器械排除和换日部分提交。增加事务内原版本检查。已有会话的输入按 ID 隔离，新建会话为空。
- 未接入真实模型、未测试服务商账户或计费。请求体字段与流式响应采用模拟测试。实机通过合成回复验证完成、历史重开和继续追问，单日编辑从合成候选直接进入。未验证真实云端从确认到返回的整条链路。
- 自由问答不读取个人训练历史。需要结合实绩时使用复盘入口。草案只为明确的日期、动作全名或序号及单一参数预填。无会话 ID 的离线问题切换会话后不保留，授权或数据集变化时清空待发文字。
- 未改变 Room 结构或备份格式。0.2.2 正式包覆盖安装未在个人应用上执行。
