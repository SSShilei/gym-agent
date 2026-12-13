# 内容与授权清单

| 内容 | 版本与出处 | 文件与校验 |
| --- | --- | --- |
| 60 个常用动作 | 内置库 1。本项目自行编写中文名称、别名与简短动作要点 | [Catalog.java](../../app/src/main/java/com/shilei/gym/training/Catalog.java) · UTF-8 LF，9819 字节，SHA-256 `f50bdfb2e6ec3bdf90603fa61fff03784ab618f03ba8e2294cb8e508c6e3c49d` |
| 9 个动作静态示意 | 本项目自行定义关节坐标及 Canvas 绘制逻辑，未引入外部图片、视频和翻译 | [ExerciseDiagram.java](../../app/src/main/java/com/shilei/gym/ui/ExerciseDiagram.java) · UTF-8 LF，4739 字节，SHA-256 `d259ef3d0cf994f485629e51d1b5a2ea556d7b454e04e7a7efab790afc7df107` |
| 通用食物 | 内置库 1。按设计第 2.4 节录入 12 条 USDA FoodData Central SR Legacy 参考值，含烹调状态、FDC ID 和版本；本轮未重新下载完整数据集 | [Nutrition.java](../../app/src/main/java/com/shilei/gym/nutrition/Nutrition.java) · [USDA 数据使用说明](https://fdc.nal.usda.gov/api-guide/) |

示意图覆盖徒手深蹲、靠墙静蹲、俯卧撑、平板支撑、臀桥、仰卧举腿、杠铃卧推、哑铃弯举和哑铃前平举。示意图在设置内的动作详情、选动作配置和本场替换中按内置 ID 查找。其余动作展示文字说明。示意图为简化侧视图。

参考项目只用于核对交互、数据含义和回归场景。未将其代码、Gym visual 素材、翻译或品牌标识加入应用。

第二版[交互原型](GYM_AGENT_V2_PROTOTYPE.html)的[训练插画集](v2-art/index.html)包含 18 张 AI 生成的双姿势静态同人插画，角色为《孤独摇滚！》中的伊地知虹夏、山田凉、后藤一里和喜多郁代。未引入 gym-pro 图像或用户照片文件。插画仅供个人原型预览，角色的发布授权尚未确认，含插画的截图也不纳入公开发行素材。动作与器械细节未经专业校核，不作为动作教学依据。

动作名称和要点来自本仓库 Catalog.java。上述 18 项的图片加载失败时回退到原型内绘制的 SVG，其他动作展示器械和文字要点。页面预览图使用合成数据。原型插画未接入 Android，首版的 9 个 Canvas 示意不变。

主分支仅收录图册页面源码。18 张角色插画和两张含插画的训练操作预览图在私有分支 [codex/next-assets](https://github.com/SSShilei/gym-agent/tree/codex/next-assets/docs/dev/v2-art) 单独管理，供下一版评估。当前 APK 和 [V2.2 对照图](V22_VISUAL.md) 使用原生示意和合成记录。
