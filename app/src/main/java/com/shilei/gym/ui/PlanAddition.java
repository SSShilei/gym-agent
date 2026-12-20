package com.shilei.gym.ui;

import com.shilei.gym.data.Models.Entry;
import com.shilei.gym.data.Models.Exercise;
import com.shilei.gym.data.Models.Plan;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Training;
import java.time.Clock;

/** Capture the date and dataset the user saw. Only successful quick adds advance this picker. */
final class PlanAddition {
    private final TrainingPage page;
    private final String day;
    private final PlanDate dates;
    private final Runnable onAdded;
    private State seen;

    PlanAddition(TrainingPage page,Runnable onAdded) {
        this.page=page;
        this.day=page.day;
        this.onAdded=onAdded;
        seen=page.data;
        dates=PlanDate.now();
        dates.check(Clock.systemDefaultZone(),day);
    }

    void pick() {
        Editor.picker(page,"添加动作",this::configure,
                exercise -> append(Training.entry(seen,exercise.id,3,null,exercise.timed?30:10,90),true));
    }

    void configure(Exercise exercise) {
        PlanFillUi.create(page,exercise,PlanFillUi.Destination.PLAN,entry -> append(entry,false));
    }

    private void append(Entry entry,boolean quick) {
        page.gym.write(seen,dates.guard(state -> {
            Plan plan=Training.editPlan(state,day);
            plan.entries.add(entry);
            plan.source="manual";
            Training.applyPlan(state,plan);
        },day),saved -> {
            seen=saved;
            if (page.page==null || !page.isResumed() || !day.equals(page.day)) return;
            if (quick) page.toast("已添加 "+entry.name);
            else onAdded.run();
        });
    }
}
