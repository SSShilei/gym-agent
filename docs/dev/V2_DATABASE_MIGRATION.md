# V2 数据升级

Room 1 → 2 保留 records、work 和所有稳定 ID。新增 coach_sessions、coach_answers、coach_messages、coach_runs、week_drafts、week_receipts。消息的 dataset/sessionId/sequence 唯一。移除无法安全续跑的首版 local/coachTask，升级后需重新发起。已有计划、开练标志、进行中训练、计时和确认偏好保留。扩展字段允许为空，不回填未知实绩。原器械配置继续作为默认场地。

备份独立升至格式 2，旧格式 1 读取时填充空分类。排除本地任务、会话、凭据、回执、私有媒体和未完成场次。替换必须无活动训练，在同库事务清理已替换数据集的会话、生成新身份，失败保留原库。

## 保留与排除清单

|用途|迁移规则|
|---|---|
|首版已保存数据|自定义动作、器械配置、日期计划、已完成训练快照与组实绩、身体测量、食物、已确认餐次与偏好|
|新增业务|模板、周期与轮换指针、休息例外、场地与器械、五类训练配置含自由训练顺序及目标、收藏、体重与营养目标及生效日、食谱分份和条码绑定|
|最小开练标记|格式 2 的 startedDays 来自独立开练记录与场次日期。恢复时按日去重重建，放弃、删除最后一场也不解除当天教练锁，不阻挡手动训练|
|格式 1|缺失新分类时按空集合处理。由可证明的场次合并开练日期，额外锁定恢复当天的教练改写。无法推断过去已删除的所有日期。跨日或时区改变需重新预览|
|历史兼容|允许结构合法、仅热身的旧历史往返和展示，保留原值，不填造工作组。有效统计与进阶跳过该场，新训练仍须有工作组才可保存|
|留在本机|私有动作图片、对比照及本地引用，持久教练会话、草案、进行中和放弃场次详情。原地升级与备份替换不同，后者会舍弃本机专属内容|
|不迁移|密钥、发送授权、诊断、回执、缓存、检查点和未保存输入。凭据由本机独立管理，导入文件不能授予云端权限|

## 恢复顺序

1. 导出前读一致快照，白名单编码后再走解码校验。文件是明文 JSON，限制 8 MiB、60,000 个对象。请妥善保管。
2. 选择文件后解析一次，核验结构、引用、计量和分类。预览列明导入数量及本地会话和图片损失。原始 URI 不在确认时重新读取。
3. 业务及媒体引用变化推进 version，会话及检查点另有保护版本。确认时在写事务内重新读取，校验 dataset、version、protection、无活动训练及导入对象的 SHA-256、预览日和时区。摘要用于发现预览后对象变化，不能证明外部文件来源可信。
4. 全部匹配才清除旧会话并写新数据集、重建索引。任何异常回滚。成功后收集旧私有文件，失败可后续重试。旧数据集任务、收藏写入或上传回调不能跨库提交。
5. 升级异常保留原数据库并排查迁移，禁止依赖清库或降级重装。恢复冲突请重新预览。用 V2MigrationTest、OfflineFlowTest、RestoreProtectionTest、PrivateMediaTest 和实机首版覆盖升级核对，详见[测试报告](V2_TEST_REPORT.md)。

## 复现实机升级

[隔离夹具](../../tools/upgrade/gym-upgrade.gradle)通过显式 Gradle 初始化脚本启用，不参与普通构建。使用干净测试设备或新测试用户，先核对没有 com.shilei.gym.v2verify 包。已有该包请换空白测试环境，保留原数据。

1. 在 241bdd7 与集成树分别执行 `.\gradlew.bat -I <集成树下的 tools/upgrade/gym-upgrade.gradle 绝对路径> :app:assembleDebug :app:assembleDebugAndroidTest`。两边使用同一个文件和同一调试证书，分别保留两组产物。用 aapt 核实包名仅为 com.shilei.gym.v2verify 和 com.shilei.gym.v2verify.test。
2. 仅在空白验证环境安装首版隔离包和测试包，运行 UpgradeSeedTest。此用例会写入合成数据，要求首版数据库无计划、训练和餐次。
3. 以 adb install -r -t 原地升级上述两包。运行 UpgradeCheckTest，核对 Room 2、场次、计划、首组实绩、开练日期与休息引用。冷启动页面检查在 90 秒休息到期后执行，确认仍定位第二组。
4. 测试命令为 `adb shell am instrument -w -e class com.shilei.gym.UpgradeCheckTest com.shilei.gym.v2verify.test/androidx.test.runner.AndroidJUnitRunner`，首版改用 UpgradeSeedTest。多设备时用 -s 明确目标。去掉 -e class 参数在 V2 执行整套测试。界面用例需设备解锁。
5. 最终不带 -I 重新构建交付包，确认包名恢复为 com.shilei.gym.debug。不要在含个人记录的设备上运行普通 connectedDebugAndroidTest。
