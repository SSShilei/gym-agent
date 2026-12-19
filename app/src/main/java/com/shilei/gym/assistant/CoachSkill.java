package com.shilei.gym.assistant;

import java.util.List;
import java.util.Set;

/** Versioned local entry points. A skill never grants network access or supplies a model prompt. */
enum CoachSkill {
    REVIEW("workout_review","上次练得怎么样","review","已结束场次","场次","有效组数与用时","去训练"),
    RECENT("recent_analysis","最近有进步吗","four","近四周","可比场次","训练样本和趋势","查看历史","training_overview"),
    PLAN("training_plan","帮我安排训练","planChoice","单日或周","日期与训练条件","排课草案","手动排课"),
    ADJUST("adjust_workout","调整训练","assist","当日计划或本场","目标日期","调整差异","选择计划","training_overview","entry_history"),
    NEXT("progression","下次怎么练","suggestions","未开练计划","可比动作","进阶依据与目标","选择训练日");

    static final int VERSION=1;
    static final List<CoachSkill> HOME=List.of(REVIEW,PLAN,RECENT);
    final String id,title,route,target,required,deliverable,fallback;
    final Set<String> tools;

    CoachSkill(String id,String title,String route,String target,String required,String deliverable,
               String fallback,String... tools) {
        this.id=id;
        this.title=title;
        this.route=route;
        this.target=target;
        this.required=required;
        this.deliverable=deliverable;
        this.fallback=fallback;
        this.tools=Set.of(tools);
    }
}
