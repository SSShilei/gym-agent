# Gym Agent V2.2 · 视觉核对

2026-12-13 · 57 组原型与实机画面 · [测试与安装](V22_TEST_REPORT.md) · [独立审查](V22_CODE_REVIEW.md)

左图来自本地 17:41 版 HTML，用 Playwright 在离线 Chrome 运行真实脚本，依次点按可见控件并截图。右图来自独立测试包在 Android 真机上的应用窗口。两侧均显示完整画面，宽度统一到 360 像素。浏览器视口 360 × 740，实机 1080 × 2376、480 dpi，逻辑尺寸 360 × 792 dp。系统栏与手势区带来竖向偏移。PixelCopy 仅捕获目标窗口，弹窗以外的透明区不含背后页面，键盘不在应用窗口内。

原型日期与示例数据固定。Android 从隔离 Room 的合成训练、饮食、测量和问卷经实际业务流程读写。对比关注操作路径、信息密度、字重、视觉层级和状态反馈，不要求日期、场次和数值相等。未在交付 APK 嵌入示例或 WebView。用户授权的原创矢量图按路径与渐变重建，未引用 gym-pro 或待授权角色素材。

## 设计参数与原生实现

| 项目 | HTML 参数 | Android 实现 |
|---|---|---|
| 颜色 | 正文 #233350、说明 #5C6D89、主色 #275DC2、淡蓝 #E5F0FF、粉 #FFE1EE、分隔 #E8EDF6、主操作 #CFE6FF | values/training.xml 和 v22.xml，深色目录覆盖背景、说明、卡片、插图。说明和分隔使用邻近的 #57647F 和 #E2E9F5 增强对比 |
| 字体与留白 | 正文 15px，说明 12–13px，标题 22–25px，训练标题 26–30px。页边距 10–17px，纵向间距 9–12px | 系统中文字体和 sp，首页 24sp，主卡 26–29sp，数字单独加重。大字体内容重新换行并让位给主操作 |
| 主卡与日历 | 130° #D9EAFF → #CCDEFF → #ECE2FF，26px 圆角，插画宽约 51%，成对按钮高 46px | v22_hero 与 v22_equipment。Android XML 对角渐变近似 130°。WeekStrip 复用等宽七格、选择底和状态点 |
| 底栏与触控 | 图标 21px，选中背景约 47 × 29px，12px 文字。按下缩放 0.97，过渡 140–160ms | BottomNavigationView 五标签与原型路径，64dp 最小高度。保留系统触控反馈和动画时长偏好，没有逐帧模拟 CSS 缩放 |
| 弹窗与滚动 | 28px 上圆角，最高 93%，40 × 4px 手柄，主体滚动、底部固定 | Material BottomSheet。详情约 90%，计划和结束核对最高约 93%。文字和按钮适配系统字体与软键盘，安全确认保留原业务边界 |
| 自适应 | 宽 ≤360px 收窄间距，宽 <355px 缩图，矮屏 ≤740–750px 减少留白，训练示范约 105–148px | 参考小屏阈值，按真实可用宽高、字号调整。训练页独立全屏，休息期间移除示范，更多操作折叠 |
| 图表 | 柱图、折线、下方渐变、目标虚线、横向条和能量环 | 原生 View、Canvas 和 Drawable。日期缺口断线，单位分列，估算值不回写训练目标 |

## 逐屏结果

| 状态 | 核对结论和差异 | 图片 |
|---|---|---|
| 今天 · 待训练 | 同一周条、蓝色主卡、立体哑铃、教练提示和双摘要。按真实排课日与已练日去重，组数和时长按实际计划。 | [并排](v22-compare/today.png) · [实机原图](v22-device/today.png) |
| 今天 · 训练中 | 收起仅退出全屏。主卡显示本场进度、真实焦点和剩余休息时间，隐藏教练提示。 | [并排](v22-compare/today-rest.png) · [实机原图](v22-device/today-rest.png) |
| 今天 · 已完成 | 完成卡换为浅绿渐变，工作组不含热身，递减按父组计。多场先选场次，允许从记一笔再练。 | [并排](v22-compare/today-complete.png) · [实机原图](v22-device/today-complete.png) |
| 周计划 | 顶栏模板与更多、可换周日历、逐动作卡及底部主操作。训练项取当前资料，未提供示范的动作回退器械图。 | [并排](v22-compare/plan.png) · [实机原图](v22-device/plan.png) |
| 从动作库添加 | 贴近原型的圆角动作卡、两级文字和箭头。保留真实动作名称、器械、部位与检索，参数在下一步配置，避免将示例重量当作用户目标。 | [并排](v22-compare/picker.png) · [实机原图](v22-device/picker.png) |
| 编辑动作 | 四行调节控件、休息预设、带入上次与逐组。未改参数时只关闭面板，不保存。 | [并排](v22-compare/edit.png) · [实机原图](v22-device/edit.png) |
| 填充前 | 选 120 秒后只修改当前动作普通工作组的休息。旧重量、次数差异和特殊组均保留。 | [并排](v22-compare/fill.png) · [实机原图](v22-device/fill.png) |
| 填充后 | 整日回读最新计划。撤销再次核对计划与来源版本。 | [并排](v22-compare/filled.png) · [实机原图](v22-device/filled.png) |
| 教练欢迎页 | 机器人、任务卡、快捷标签和固定输入栏。使用真实待确认草案的导入入口，空库不凭空生成计划。 | [并排](v22-compare/coach-welcome-live.png) · [实机原图](v22-device/coach-welcome-live.png) |
| 逐题回答 | 单列选项和进度。题目数量和条件由 WeekSurvey 决定，已答气泡可回改。 | [并排](v22-compare/coach-question.png) · [实机原图](v22-device/coach-question.png) |
| 流式回复 | 显示可见正文和停止按钮。使用模拟 SSE 事件，隐藏推理与协议字段。 | [并排](v22-compare/coach-stream.png) · [实机原图](v22-device/coach-stream.png) |
| 中断 | 展示真实停止状态，不把未完成回复转换成可应用计划。 | [并排](v22-compare/coach-interrupt.png) · [实机原图](v22-device/coach-interrupt.png) |
| 计划卡 | 七日与实际组数、版本及影响范围。纯新增且校验完成可直接确认，其他变更先核对。 | [并排](v22-compare/coach-card.png) · [实机原图](v22-device/coach-card.png) |
| 七日核对 | 七天摘要逐行展开，覆盖、移除与关联改期优先展开。底部确认显示真实影响数量。 | [并排](v22-compare/coach-confirm.png) · [实机原图](v22-device/coach-confirm.png) |
| 导入回执 | 从业务回执回读采用范围、保留项和时间。聊天内容随问卷而变化。 | [并排](v22-compare/coach-receipt.png) · [实机原图](v22-device/coach-receipt.png) |
| 本地建议 | 使用进阶服务的可执行候选，每项展示一条摘要，详细面板保留所有差异。 | [并排](v22-compare/coach-ideas.png) · [实机原图](v22-device/coach-ideas.png) |
| 逐项采纳 | 从零开始选择，两项被勾选。展示实际动作参数及可展开的来源，自动热身变化会占用更多行。 | [并排](v22-compare/coach-choice.png) · [实机原图](v22-device/coach-choice.png) |
| 已处理 | 只读结果分别标注已采纳、未采用，提供查看决定与当前计划。 | [并排](v22-compare/coach-decision.png) · [实机原图](v22-device/coach-decision.png) |
| 四周复盘 | 本机四项摘要和交互式柱图，按日期桶重新计算，不把统计图交给模型。 | [并排](v22-compare/coach-report.png) · [实机原图](v22-device/coach-report.png) |
| 图表依据 | 本例从调整面板打开，标题与返回键保留建议上下文。真实测量仅覆盖七日，四周缺测部分留空。 | [并排](v22-compare/evidence.png) · [实机原图](v22-device/evidence.png) |
| 训练 · 默认 | 全屏默认折叠已完成组和额外操作，目标与实际输入分离，下一动作可切换。 | [并排](v22-compare/training-collapsed.png) · [实机原图](v22-device/training-collapsed.png) |
| 训练 · 更多操作 | 保留全表、替换、组合、配片、热身、跳过等原功能。展开后可滚动，原型的演示按钮不提供。 | [并排](v22-compare/training-expanded.png) · [实机原图](v22-device/training-expanded.png) |
| 训练 · 正常休息 | 收起示范，显示蓝色环形计时、±15 秒、跳过、声音及最近记录。倒计时取真实截止时间。 | [并排](v22-compare/rest-normal.png) · [实机原图](v22-device/rest-normal.png) |
| 训练 · 最后十秒 | 进入莓红提醒状态，仍能撤销。到时不自动记录。 | [并排](v22-compare/rest-ten.png) · [实机原图](v22-device/rest-ten.png) |
| 结束核对 | 展示有效组数和按负荷分类的容量，含逐动作展开明细。零工作组只能返回或放弃。 | [并排](v22-compare/finish-review.png) · [实机原图](v22-device/finish-review.png) |
| 历史 | 近七天与四周可切换、柱形可筛选。点击具体记录进入原有报告与纠错。 | [并排](v22-compare/history.png) · [实机原图](v22-device/history.png) |
| 身体 | 体重与腰围切换、当天与历史记录、均值和目标。体重和腰围目标各自按生效日管理，互不覆盖。 | [并排](v22-compare/body.png) · [实机原图](v22-device/body.png) |
| 腰围 | 目标、当天值、较首日变化和均值均用 cm。保留其他围度入口。更长时段的目标线按生效日分段。 | [并排](v22-compare/waist.png) · [实机原图](v22-device/waist.png) |
| 饮食 | 蓝色能量环、剩余量、宏量营养和餐次列表。整餐快捷录入与详细食物、餐照及条码编辑共存。 | [并排](v22-compare/diary.png) · [实机原图](v22-device/diary.png) |

## 补充验证

下表进一步核对原生流程。空计划与失效建议使用原型最接近的状态作参照，具体区别见表内说明。

| 状态 | 核对结论和差异 | 图片 |
|---|---|---|
| 今天 · 训练中 | 收起未休息的场次，显示已完成数、当前动作和组号。 | [并排](v22-compare/today-active.png) · [实机原图](v22-device/today-active.png) |
| 今天 · 明确休息日 | 主操作安排训练，次操作选模板，记一笔仍能手动训练。 | [并排](v22-compare/today-rest-day.png) · [实机原图](v22-device/today-rest-day.png) |
| 今天 · 未排课 | 原型共用无动作画面。实机区分空计划与明确休息，空计划保留开始训练和建立计划。 | [并排](v22-compare/today-empty.png) · [实机原图](v22-device/today-empty.png) |
| 训练 · 撤销 | 回到原组，输入恢复为本次实际 9 次，计划仍为 8 次。 | [并排](v22-compare/training-undo.png) · [实机原图](v22-device/training-undo.png) |
| 计划 · 逐组微调 | 编辑第 2 组，滚动至受影响的输入框，保存时保留其他两组。 | [并排](v22-compare/plan-each.png) · [实机原图](v22-device/plan-each.png) |
| 计划 · 统一休息 | 选择 120 秒。列出实际工作组数和不修改的例外。 | [并排](v22-compare/plan-rest.png) · [实机原图](v22-device/plan-rest.png) |
| 历史 · 按日筛选 | 点击当天柱，列表仅保留当天记录，可取消。 | [并排](v22-compare/history-day.png) · [实机原图](v22-device/history-day.png) |
| 历史 · 场次报告 | 沿用可回退的报告页，支持纠错、建议和复盘，原型使用弹窗。 | [并排](v22-compare/history-report.png) · [实机原图](v22-device/history-report.png) |
| 历史 · 四周统计 | 由历史打开，保留本地体重、目标、分负荷统计与明细。 | [并排](v22-compare/history-review.png) · [实机原图](v22-device/history-review.png) |
| 历史 · 周筛选 | 点第四根柱子，仅显示最后一周。 | [并排](v22-compare/history-week.png) · [实机原图](v22-device/history-week.png) |
| 历史 · 查看实绩 | 展开明细后定位刚结束的训练，显示当时 60 kg × 8 次。 | [并排](v22-compare/history-details.png) · [实机原图](v22-device/history-details.png) |
| 身体 · 修改目标 | 保留生效日期，测试将 70 kg 调为 70.5 kg。 | [并排](v22-compare/body-goal.png) · [实机原图](v22-device/body-goal.png) |
| 身体 · 录入测量 | 实机可以更改日期和时刻，原型仅改数值。 | [并排](v22-compare/body-measure.png) · [实机原图](v22-device/body-measure.png) |
| 饮食 · 整餐录入 | 输入鸡蛋面及宏量，保留选择餐次、详细编辑和餐照条码。 | [并排](v22-compare/diary-add.png) · [实机原图](v22-device/diary-add.png) |
| 饮食 · 新增后 | 共 4 餐 1,850 千卡，目标 2,200，剩余 350。按本地餐次排序。 | [并排](v22-compare/diary-saved.png) · [实机原图](v22-device/diary-saved.png) |
| 今天 · 摘要刷新 | 从日记返回同时显示新增后的 1,850 千卡和实测 72.4 kg。 | [并排](v22-compare/today-updated.png) · [实机原图](v22-device/today-updated.png) |
| 教练 · 未选择 | 0/3 时禁用应用，选择依据来自本地进阶规则。 | [并排](v22-compare/coach-choice-empty.png) · [实机原图](v22-device/coach-choice-empty.png) |
| 教练 · 第三周 | 点第三周，选择状态和统计时间范围随之更新。 | [并排](v22-compare/coach-week-drill.png) · [实机原图](v22-device/coach-week-drill.png) |
| 教练 · 展开明细 | 展开后定位选中周记录，仅计算可核对的三场训练。 | [并排](v22-compare/coach-week-details.png) · [实机原图](v22-device/coach-week-details.png) |
| 教练 · 七天复盘 | 切换为七日，清空周筛选。无可用体重证据时不画示例折线。 | [并排](v22-compare/coach-review-seven.png) · [实机原图](v22-device/coach-review-seven.png) |
| 教练 · 历史会话 | 显示真实会话的版本和状态，合成样本为一份可续答问卷。 | [并排](v22-compare/coach-history.png) · [实机原图](v22-device/coach-history.png) |
| 教练 · 历史续答 | 点击历史记录继续第 3 题，问题由原有条件问卷决定。 | [并排](v22-compare/coach-history-resume.png) · [实机原图](v22-device/coach-history-resume.png) |
| 教练 · 历史决定 | 回看三项处理结果，未选择项不变，底部可返回对应计划。 | [并排](v22-compare/coach-reopened-decision.png) · [实机原图](v22-device/coach-reopened-decision.png) |
| 教练 · 导入后查看计划 | 查看已写入的下周一，计划按该次问卷与已校验候选展示。 | [并排](v22-compare/coach-import-plan.png) · [实机原图](v22-device/coach-import-plan.png) |
| 计划 · 下周建议 | 只选下周一俯卧撑的次数，其他日期不受影响。 | [并排](v22-compare/coach-future-selection.png) · [实机原图](v22-device/coach-future-selection.png) |
| 计划 · 下周决定 | 回看当时决定，点击查看当前计划仍返回下周一。 | [并排](v22-compare/coach-future-decision.png) · [实机原图](v22-device/coach-future-decision.png) |
| 教练 · 停止生成 | 点停止后呈现取消状态，不生成业务候选。 | [并排](v22-compare/coach-stopped.png) · [实机原图](v22-device/coach-stopped.png) |
| 教练 · 失效保护 | 原型仅示范有效建议。实机在来源被改后移除提交入口，说明失效原因并返回计划。 | [并排](v22-compare/coach-expired.png) · [实机原图](v22-device/coach-expired.png) |

## 补充状态

[动作库下拉恢复](v22-device/picker-restored.png) · [动作筛选](v22-device/picker-filter.png) · [搜索键盘](v22-device/picker-keyboard.png) · [动作配置](v22-device/picker-configure.png)

[横屏训练](v22-device/landscape.png) · [320dp 深色首页](v22-device/dark-320.png) · [深色训练](v22-device/dark-training.png) · [1.45 倍首页](v22-device/large-today.png) · [1.45 倍训练](v22-device/large-training.png) · [教练输入和键盘](v22-device/coach-keyboard.png) · [跨页继续问卷](v22-device/coach-cross.png) · [修改回答](v22-device/coach-edit.png) · [空选择禁用](v22-device/choices-empty.png) · [本地回执](v22-device/decision.png) · [跨页休息](v22-device/history-resume.png) · [训练报告](v22-device/workout-report.png)

### 身体页专项

[点选趋势](v22-device/body-point.png) · [同日多次](v22-device/body-same-day.png) · [直接更正](v22-device/body-correct.png) · [目标虚线](v22-device/body-extended.png) · [围度切换](v22-device/body-metrics.png) · [无测量样本](v22-device/body-other.png) · [窄屏深色](v22-device/body-compact.png) · [大字体](v22-device/body-large.png)

趋势默认显示七日均值。点选图表显示最近实测点的日期和读数，再点同一点恢复。测量列表保留每条记录，同日多次附时间。记录、调整目标和纠错共用数字调节区，保留键入原精度、日期、时刻和明确确认。其他围度以底部选项打开，照片默认收起。

## 代表画面

![今天 · 待训练](v22-compare/today.png)

![计划卡](v22-compare/coach-card.png)

![七日核对](v22-compare/coach-confirm.png)

![逐项采纳](v22-compare/coach-choice.png)

![训练 · 默认](v22-compare/training-collapsed.png)

![训练 · 正常休息](v22-compare/rest-normal.png)

![身体](v22-compare/body.png)
