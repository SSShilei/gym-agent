# 首版实施计划

以设计 v0.9 第 7.1 节为验收依据。基线 cbca126 是未改动工程，最低 API 24、目标 36、Java 17。签名仅使用本机调试配置。参考工程仅只读走查首页、训练、动作替换、最小化和备份往返测试，不引入源文件、翻译或图像。

## 接口和责任

- 主控维护 Gradle、Manifest、MainActivity、activity_main、导航图与底栏菜单、data、backup、security、跨域集成和文档。单 Activity 下四个根目的地 today/history/body/settings，子页 plan/workout/diary/coach/backup/photo。传参 day（ISO 日期）和 id（稳定业务 ID），全屏页隐藏底栏。
- 训练组独占 training 包及同名测试。Training 静态业务方法操作 State，暴露 exercises(State)、profile(State)、validatePlan(State, Plan)、estimateSeconds(State, Plan)、validateBackup(State)。自建动作放 exercises，内置库只读，profile 未配置时取默认。首次开始写 Local，kind 为 started，id 和 day 都为归档日期。
- 饮食组独占 nutrition、body 和对应测试。Nutrition、Body 分别提供 validateBackup(State)，饮食提供 foods(State)。餐照解码与一次性识别在 nutrition，网络和图像不进入 State。由主控提供凭据接口。
- 教练组独占 agent-core/src、app 的 coach 与对应测试。注入模型、工具、事件、时钟、存储，不依赖界面。通过本地待确认提议与主控集成服务交接，工具没有业务写权限。
- 界面组负责 ui、today、其余页面 XML、主题和图标及相关测试。使用主控的 GymViewModel、训练和饮食服务。具体页面随业务接口就绪分批对接。每项变更只由一个所有者修改，跨域需求交主控处理。
- 设计采用深松绿、浅灰绿背景、白卡、青柠强调色。中文明确标注单位，主操作优先，触控区至少 48dp。今天首卡显示建计划、开始、继续或本次结果。训练顶部最小化与结束，组行含目标和实绩，底部休息操作固定。替换弹层提示保留和转移数量。结束确认提示未做组。历史按开始日展示实际结果。教练分别确认计划和偏好，断网可返回手动。

## 数据与事务

Models 为共享 Java 模型。State 是一次读取的脱离数据库的副本，所有命令在工作线程由 GymRepository.write(seen, action) 对新副本执行。界面传稳定 ID，不直接修改已发布对象。任何异常回滚。跨数据集拒绝旧命令，版本冲突先刷新。业务回执单独保留。时间戳为毫秒，时区为 ZoneId，日期为 yyyy-MM-dd，重量整数克，围度毫米，计时秒，饮食定点小数。

Room v1 以 records 的 (kind,id) 为主键，按实体聚合保存单行 JSON，子项有独立 ID，数组顺序为显示顺序。slot 唯一索引保护每日计划、单个器械配置、数据集和进行中场次。work 表事务内同步已完成工作组，供 SQL 取最近 4 场。新库起始版本 1，后续变更需显式迁移及保留数据测试，禁止破坏性回退。备份格式独立版本，采用业务白名单、预览及原子替换。单人规模优先，读取和差异比较为全量，写入只更新变化的聚合。

## 验证顺序

1. 基础编译和 Room 读写，独立工作树分工。
2. 断网建计划、重复动作、换动作、跳过、跨日、恢复、历史纠错与热身取整。备份往返、坏文件、版本冲突和失败回滚。
3. 身体补录与日末趋势，手动餐次 404.2 千卡、份量、缺项、追加与重复确认。
4. 合成 SSE 和工具协议、权限、草案及独立偏好确认，餐照内存处理、取消、检查点与预算。真实模型测试需另获明确授权。扩展实验以硬约束满足率不下降、有效草案率提高至少 5 个百分点、P95 不超过 45 秒、每成功任务 token 不超过单次的 2 倍为初始门槛，未实测不默认扩展。
5. 主控整合，运行 JVM、Robolectric、Lint、Debug 和设备可用性检查，独立复审并修复。设备实测和云端实测单列。
