# Gym Agent 开发约定

适用于本仓库所有模块。与用户沟通使用简体中文，代码标识符使用英文。修改前检查 `git status --short`，保留已有工作，避免顺手修改无关文件。

## 项目与资料

- 仓库根目录就是 Android Gradle 工程。设计文档里的 `training-android/` 在本仓库指根目录，勿再套一层目录。
- 先读 [产品与技术设计](docs/dev/TRAINING_AGENT_DESIGN.md) 对应章节和 [开工验证清单](docs/dev/TRAINING_AGENT_PREFLIGHT.md)。[v0.6 审查意见](docs/dev/TRAINING_AGENT_DESIGN_REVIEW.md) 仅供追溯。当前 v0.9 已确定使用 Java 17。
- `gym-pro` 仅供参考交互和测试场景。保持本仓库独立构建。原文中通往 `frontend/`、`NOTICE.md` 的引用属于源仓库。不得把未经授权的素材、翻译或代码带入本项目。

## 工程边界

- `:app` 负责 Android Views、XML、Material Components、单 Activity、Fragment 与 Navigation。界面通过 View Binding 访问视图，Fragment 绑定不得超出视图生命周期。状态由 ViewModel 和 LiveData 管理。
- 按训练、历史、身体、饮食、教练、备份等功能组织代码。Repository 封装 Room 和外部服务，数据库和网络操作离开主线程。Room 使用 Java 注解处理。持久化结构变动需提供迁移和保留原数据的测试。
- `:agent-core` 是纯 Java 17 库，只允许 `:app` 依赖它。模型客户端、只读工具、事件、时钟和检查点存储通过接口注入。核心不引入 Android SDK 或 Room。
- 使用项目 Gradle Wrapper，依赖版本统一放在 `gradle/libs.versions.toml`。保持 debug 和 release 应用 ID 独立。只在具体功能需要时添加依赖。

## 必须保持的行为

- 断网、无密钥、关闭 AI 时仍可手工训练与记餐。计划、实训快照、已完成组和待确认草案分开管理，按稳定 ID 定位。替换动作保留已完成实绩。重复确认、恢复和并发编辑要有事务与幂等保护。
- 教练只能读授权范围内的证据、提出候选。用户分别确认计划、长期偏好和餐次后，业务服务才可写入。撤权、超时和取消要拦截迟到事件。压缩与恢复不得扩大权限或重置预算。
- 不提交个人路径、签名材料、API Key、真实训练数据、餐照、请求体或诊断原文。测试使用合成记录和模拟响应。使用真实模型需用户明确授权。
- 备份和迁移遵循设计第 6 节。不要把清库、重新安装或删除用户记录当作升级方案。

## 验证

在仓库根目录运行与改动相关的命令。

```powershell
.\gradlew.bat :agent-core:test
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

核心逻辑优先用 JVM 测试。界面、存储或恢复行为变更时按开工清单补充相应设备验证。交付时说明改动、实际执行的命令及未验证项，区分构建成功、无测试源和测试通过。
