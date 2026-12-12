package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Original descriptions and stable IDs for library v1. No external media. */
final class Catalog {
    private Catalog() {}

    static Profile defaults() {
        Profile p = new Profile();
        p.id = "default-profile";
        p.warmupPercent.addAll(Arrays.asList(50, 75));
        gear(p, "徒手", 0, 0);
        gear(p, "杠铃", 20000, 2500);
        gear(p, "哑铃", 1000, 1000);
        gear(p, "固定器械", 5000, 5000);
        gear(p, "绳索", 2500, 2500);
        gear(p, "单杠", 0, 0);
        gear(p, "双杠", 0, 0);
        gear(p, "壶铃", 4000, 4000);
        return p;
    }

    private static void gear(Profile p, String name, int min, int step) {
        Gear g = new Gear();
        g.name = name;
        g.minGrams = min;
        g.stepGrams = step;
        p.gear.add(g);
    }

    static List<Exercise> builtIns() {
        List<Exercise> result = new ArrayList<>();
        for (String line : LIBRARY.split("\n")) {
            String[] f = line.split(" ");
            Exercise e = new Exercise();
            e.id = f[0];
            e.name = f[1];
            e.muscle = f[2];
            e.equipment = f[3];
            e.load = Load.valueOf(f[4]);
            e.aliases = f[5];
            e.instructions = f[6];
            e.timed = f.length == 8;
            result.add(e);
        }
        return result;
    }

    // id, name, muscle, equipment, load basis, alias, description, optional time flag
    private static final String LIBRARY = """
            bench-press 杠铃卧推 胸部 杠铃 TOTAL 平板卧推 仰卧踏稳双脚，横杆下落至胸前，再垂直推回。
            incline-bench 上斜杠铃卧推 胸部 杠铃 TOTAL 上斜推胸 靠紧斜凳，将横杆移至上胸前方，再沿原路推高。
            dumbbell-bench 哑铃卧推 胸部 哑铃 EACH 平板推胸 两手各持一只哑铃，落至胸侧后同时推起。
            incline-dumbbell 上斜哑铃卧推 胸部 哑铃 EACH 上胸推举 背靠斜凳，哑铃从上胸两侧推向上方。
            dumbbell-fly 仰卧哑铃飞鸟 胸部 哑铃 EACH 平板飞鸟 微屈双肘，两臂向两侧展开，再画弧合拢。
            chest-press 坐姿推胸 胸部 固定器械 TOTAL 器械卧推 把手调至胸部高度，贴住靠垫向前推，再缓慢复位。
            pec-deck 蝴蝶机夹胸 胸部 固定器械 TOTAL 器械飞鸟 双臂支住两侧垫子，向胸前合拢并控制回程。
            push-up 俯卧撑 胸部 徒手 BODY 掌上压 双手撑地，躯干随屈肘整体下沉，再推离地面。
            dip 双杠臂屈伸 胸部 双杠 EXTRA 撑双杠 双手支撑身体，屈肘下降后把身体撑回高位。
            pull-up 引体向上 背部 单杠 EXTRA 正握引体 正握横杆，双肘向下靠近身体，将胸口拉向横杆。
            chin-up 反握引体向上 背部 单杠 EXTRA 反手引体 掌心朝自己握杆，屈肘拉高身体，再控制下降。
            assisted-pull-up 辅助引体向上 背部 固定器械 ASSISTED 助力引体 膝盖置于支撑垫上，向上拉起身体，记录器械助力值。
            lat-pulldown 高位下拉 背部 绳索 TOTAL 宽握下拉 坐稳并固定双腿，肘部向下拉，将长杆带至上胸前。
            cable-row 坐姿划船 背部 绳索 TOTAL 低位划船 双脚抵住踏板，将手柄拉向腹部，回程时双臂伸展。
            barbell-row 杠铃划船 背部 杠铃 TOTAL 俯身划船 屈髋前倾，维持躯干角度，将杠铃拉向下腹。
            dumbbell-row 单臂哑铃划船 背部 哑铃 EACH 单手划船 一手扶凳，另一侧肘沿躯干向后拉，换边重复。
            machine-row 器械划船 背部 固定器械 TOTAL 胸托划船 胸部贴住支撑垫，双手拉动把手，肘部向后移动。
            straight-pulldown 直臂下压 背部 绳索 TOTAL 直臂下拉 肘角保持稳定，把高位拉杆沿弧线带到大腿前方。
            deadlift 传统硬拉 背部 杠铃 TOTAL 杠铃硬拉 双手在膝外握杆，蹬地伸髋把杆贴腿拉起，随后放回。
            back-extension 俯身挺身 背部 徒手 BODY 山羊挺身 髋部支在垫边，向下折叠后抬起躯干至身体成直线。
            squat 杠铃深蹲 腿部 杠铃 TOTAL 后蹲 将杠铃稳定在上背，屈髋屈膝下蹲，再用脚掌推地站起。
            front-squat 杠铃前蹲 腿部 杠铃 TOTAL 颈前深蹲 杠铃置于肩前，肘部抬高，保持躯干稳定完成蹲起。
            air-squat 徒手深蹲 腿部 徒手 BODY 自重蹲 双脚站稳，臀部向后下方移动，再伸膝伸髋站直。
            goblet-squat 高脚杯深蹲 腿部 壶铃 TOTAL 杯式深蹲 双手把壶铃抱在胸前，屈膝下降后起身。
            leg-press 腿举 腿部 固定器械 TOTAL 倒蹬 背部贴紧靠垫，用双脚推开踏板，控制回落。
            hack-squat 哈克深蹲 腿部 固定器械 TOTAL 斜板深蹲 双肩抵住垫子，沿滑轨下蹲后蹬起。
            leg-extension 坐姿腿屈伸 腿部 固定器械 TOTAL 伸膝 小腿前侧靠住滚垫，伸直膝盖，慢慢放下。
            leg-curl 俯卧腿弯举 腿部 固定器械 TOTAL 俯卧屈膝 脚踝后方抵住滚垫，屈膝把滚垫带向臀部。
            seated-leg-curl 坐姿腿弯举 腿部 固定器械 TOTAL 坐姿屈膝 大腿固定在垫下，以膝关节为轴将滚垫向下拉。
            lunge 哑铃弓步蹲 腿部 哑铃 EACH 箭步蹲 双手提铃，一脚向前迈出，屈膝下沉后推回。
            split-squat 保加利亚分腿蹲 腿部 哑铃 EACH 后脚抬高蹲 后脚搭在凳上，前腿承重下蹲并站起，两边分别完成。
            calf-raise 站姿提踵 腿部 徒手 BODY 踮脚 双脚前掌着地，抬高脚跟并停顿，再控制下降。
            seated-calf 坐姿提踵 腿部 固定器械 TOTAL 坐姿小腿训练 前脚掌踩在踏板上，抬起脚跟顶高膝上垫。
            wall-sit 靠墙静蹲 腿部 徒手 BODY 靠墙蹲 背贴墙面下降至可保持的位置，双脚踩实，按秒记录。 time
            hip-thrust 杠铃臀推 臀部 杠铃 TOTAL 负重臀推 上背靠凳，杠铃固定在髋前，伸髋抬高骨盆后落下。
            bridge 臀桥 臀部 徒手 BODY 仰卧臀桥 仰卧屈膝踩地，抬髋至躯干和大腿成一直线。
            romanian-deadlift 罗马尼亚硬拉 臀部 杠铃 TOTAL RDL 微屈膝，臀部向后移动，杠铃沿腿下放后伸髋站起。
            kettlebell-swing 壶铃摆动 臀部 壶铃 TOTAL 壶铃摇摆 双手握住壶铃，以屈髋和伸髋带动壶铃前后摆动。
            hip-abduction 坐姿髋外展 臀部 固定器械 TOTAL 坐姿开合腿 双腿外侧抵住挡垫，向外打开再缓慢靠拢。
            kickback 绳索后踢腿 臀部 绳索 TOTAL 站姿后摆腿 脚踝连接低位绳索，站稳后向身后伸髋，再换腿。
            overhead-press 杠铃推举 肩部 杠铃 TOTAL 站姿肩推 杠铃从肩前推过头顶，身体保持稳定，再落回肩前。
            shoulder-press 哑铃推举 肩部 哑铃 EACH 坐姿肩推 两手持铃举至肩侧，同时向上推举，再缓慢还原。
            machine-shoulder 器械推肩 肩部 固定器械 TOTAL 固定肩推 背靠坐垫，从肩部高度向上推把手，再沿轨道回落。
            lateral-raise 哑铃侧平举 肩部 哑铃 EACH 侧举 两臂稍弯，向身体两侧抬高至肩部附近再放下。
            front-raise 哑铃前平举 肩部 哑铃 EACH 前举 两手在大腿前持铃，向正前方举到肩高。
            rear-fly 俯身反向飞鸟 肩部 哑铃 EACH 俯身侧平举 身体前倾，哑铃垂于胸下，双臂向两侧展开。
            face-pull 绳索面拉 肩部 绳索 TOTAL 高位面拉 双手拉绳向面部靠近，绳端分别移至脸的两侧。
            curl 杠铃弯举 手臂 杠铃 TOTAL 二头弯举 反握杠铃，上臂贴近身体，屈肘把杠铃提起。
            dumbbell-curl 哑铃弯举 手臂 哑铃 EACH 交替弯举 肘部靠近躯干，交替将哑铃举向同侧肩膀。
            hammer-curl 锤式弯举 手臂 哑铃 EACH 对握弯举 两手掌心相对，以肘部为轴把哑铃向上提起。
            cable-curl 绳索弯举 手臂 绳索 TOTAL 低位弯举 面对低位滑轮，握紧把手屈肘上拉，回程维持控制。
            pushdown 绳索下压 手臂 绳索 TOTAL 三头下压 上臂固定在身体两侧，向下伸肘拉开绳端。
            triceps-extension 哑铃颈后臂屈伸 手臂 哑铃 TOTAL 过顶臂屈伸 双手托住一只哑铃，保持上臂靠近耳侧，伸肘举起。
            plank 平板支撑 核心 徒手 BODY 前臂支撑 前臂和脚尖支撑地面，躯干保持平直，按秒记录。 time
            side-plank 侧平板支撑 核心 徒手 BODY 侧桥 单侧前臂撑地，抬起髋部，保持侧身直线后换边。 time
            crunch 卷腹 核心 徒手 BODY 仰卧卷腹 屈膝仰卧，收紧腹部把肩胛抬离地面，再慢慢放下。
            leg-raise 仰卧举腿 核心 徒手 BODY 仰卧抬腿 仰卧，双腿向上抬起，再有控制地放回低位。
            hanging-knee 悬垂举膝 核心 单杠 BODY 悬垂提膝 双手悬挂横杆，弯曲双膝向腹部提起，控制回落。
            dead-bug 死虫式 核心 徒手 BODY 交替伸展 仰卧抬起四肢，对侧手脚同时伸远，再交替进行。
            mountain-climber 登山跑 核心 徒手 BODY 登山者 双手撑地，双膝交替向胸前移动，按秒记录。 time
            """;
}
