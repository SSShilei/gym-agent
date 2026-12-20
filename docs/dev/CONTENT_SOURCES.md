# 内容与授权清单

| 内容 | 版本与出处 | 文件与校验 |
| --- | --- | --- |
| 60 个常用动作 | 内置库 1。本项目自行编写中文名称、别名与简短动作要点 | [Catalog.java](../../app/src/main/java/com/shilei/gym/training/Catalog.java) · UTF-8 LF，9819 字节，SHA-256 `f50bdfb2e6ec3bdf90603fa61fff03784ab618f03ba8e2294cb8e508c6e3c49d` |
| 59 张列表缩略图和 59 张动作示范图 | [GymBells](https://gymbells.gellyfish.dev/) © 2026 Albert Donaire，[CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/)，仅限非商业使用 | [原图版本](https://github.com/gellyfish-ai/gymbells-exercises/tree/24ea56171034fc7f2b5d766c1bb482e523fa2afe/images) · [动作 ID 对照](../../app/src/main/java/com/shilei/gym/ui/ExerciseIcon.java) |
| 通用食物 | 内置库 1。按设计第 2.4 节录入 12 条 USDA FoodData Central SR Legacy 参考值，含烹调状态、FDC ID 和版本；本轮未重新下载完整数据集 | [Nutrition.java](../../app/src/main/java/com/shilei/gym/nutrition/Nutrition.java) · [USDA 数据使用说明](https://fdc.nal.usda.gov/api-guide/) |

列表缩略图和动作示范图均取自 [GymBells 授权图集](https://github.com/gellyfish-ai/gymbells-exercises/blob/24ea56171034fc7f2b5d766c1bb482e523fa2afe/LICENSE)。列表缩略图只选一帧，调整白边、等比缩放并压缩为 192 × 192 JPEG，随 APK 离线使用。`drawable-nodpi/gymbells_<pose>_<frame>.jpg` 对应原图 `images/<pose>/<frame>.png`，将 pose 中的下划线还原为连字符即可。仰卧举腿选用抬腿提髋动作尚未提髋的起始帧。60 个内置动作共用 59 套插图。固定器械辅助引体向上与普通引体向上使用同一张图，反握引体向上使用独立图标。自定义动作默认显示通用器械图标。应用内署名和许可链接位于动作库列表底部。

训练中、动作要点、动作详情和本场替换共用 [默认示范图](../../app/src/main/java/com/shilei/gym/ui/ExerciseDiagram.java)，用户选择的本地图片或视频优先。`drawable-nodpi/gymbells_demo_<pose>.jpg` 将同一姿势的起止两帧等比缩放、并排展示，添加方向箭头后压缩为 864 × 432 JPEG。平板支撑和侧平板支撑使用起始帧，靠墙静蹲使用结束帧，仰卧举腿仅显示未提髋的起始帧，单帧图为 432 × 432 JPEG。

参考项目只用于核对交互、数据含义和回归场景。未将其代码、Gym visual 素材、翻译或品牌标识加入应用。

第二版[交互原型](GYM_AGENT_V2_PROTOTYPE.html)的[训练插画集](v2-art/index.html)包含 18 张 AI 生成的双姿势静态同人插画，角色为《孤独摇滚！》中的伊地知虹夏、山田凉、后藤一里和喜多郁代。未引入 gym-pro 图像或用户照片文件。插画仅供个人原型预览，角色的发布授权尚未确认，含插画的截图也不纳入公开发行素材。动作与器械细节未经专业校核，不作为动作教学依据。

动作名称和要点来自本仓库 Catalog.java。上述 18 项的图片加载失败时回退到原型内绘制的 SVG，其他动作展示器械和文字要点。页面预览图使用合成数据。原型角色插画未接入 Android。

主分支仅收录图册页面源码。18 张角色插画和两张含插画的训练操作预览图在私有分支 [codex/next-assets](https://github.com/SSShilei/gym-agent/tree/codex/next-assets/docs/dev/v2-art) 单独管理，供下一版评估。[V2.2 对照图](V22_VISUAL.md) 使用原生示意和合成记录。
