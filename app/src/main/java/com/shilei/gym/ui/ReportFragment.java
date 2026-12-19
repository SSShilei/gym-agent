package com.shilei.gym.ui;

import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.Training;
import com.shilei.gym.stats.TrainingStats;
import java.util.*;
import java.util.stream.Collectors;

public final class ReportFragment extends TrainingPage {
    @Override protected void render() {
        title("训练报告",true);
        Session w=data.sessions.stream().filter(s -> s.id.equals(id) && s.phase==Phase.COMPLETED).findFirst().orElse(null);
        if (w==null) { card(box -> label(box,"这份记录已删除或数据集已更换",16,false)); return; }
        List<Session> history=Training.history(data);
        int groups = TrainingStats.completedGroups(w);
        card(box -> {
            box.setBackgroundResource(R.drawable.hero_gradient);
            label(box,w.day+"  ·  "+(w.snapshot.title==null?"本场记录":w.snapshot.title),15,false);
            label(box,groups == 0 ? "仅热身" : "完成 "+groups+" 个工作组",27,true);
            if (groups == 0) label(box,"保留原始记录，不计入训练统计或进阶。",14,false);
            label(box,"含热身和递减子组共 "+sum(w.entries,Status.DONE)+" 组实绩",14,false);
            label(box,"跳过 "+sum(w.entries,Status.SKIPPED)+" 组  ·  "+(w.startedAt<=0 || w.endedAt<w.startedAt?"时长未知":
                    ReviewCard.displayedMinutes((w.endedAt-w.startedAt)/60000d)+" 分钟"),16,false);
            if(w.note!=null) label(box,w.note,15,false);
        });
        for(var review:com.shilei.gym.training.CoachFollow.reviewsFor(data,w.day,java.time.Clock.systemDefaultZone())) {
            if(!w.id.equals(review.sessionId()))continue;
            card(box->{
                label(box,"调整复查 · 仅本机",16,true);
                label(box,review.summary(),14,false);
                button(box,"查看跟进或反馈",false,()->com.shilei.gym.Hub.coach(this,"assist",review.nextDay(),null));
            });
        }
        card(box -> {
            button(box,"查看本次训练",true,() -> go(R.id.workout,w.day,w.id));
            var actions=line(box);
            if (groups > 0) button(actions,"下次目标",false,() -> ProgressionUi.next(this,w));
            button(actions,"另存模板",false,() -> TemplateUi.copy(this,w.snapshot,w));
            if (groups > 0)
                button(box,"复盘本场",false,() -> com.shilei.gym.Hub.coach(this,"review",w.day,w.id));
        });
        for (Entry e:w.entries) {
            List<SetRow> rows=e.sets.stream().filter(TrainingStats::validWorkSet).collect(Collectors.toList());
            if (rows.isEmpty()) continue;
            List<SetRow> previous=WorkoutFragment.previous(history,w,e);
            card(box -> {
                label(box,e.name+"  ·  "+load(e.load),18,true);
                label(box,rows.stream().map(r -> amount(e,r.actualGrams,r.actualCount)).collect(Collectors.joining("  /  ")),16,true);
                var volume = TrainingStats.volume(e);
                if (e.timed || e.load == Load.BODY) {
                    label(box,"累计 "+(e.timed ? volume.seconds+" 秒" : volume.reps+" 次"),15,false);
                } else if (volume.known == 0) {
                    label(box,"缺重量，容量未知",15,false);
                } else {
                    label(box,(volume.missing > 0 ? "部分统计 · " : "")+load(e.load)+"容量  "+
                            Units.training().label(volume.gramReps)+"·次",15,false);
                }
                if(previous.isEmpty()) label(box,WorkoutFragment.matches(history,w,e).size()>1
                        ? "上次有多项可比实绩，请在训练详情中选择" : "首次可比记录",14,false);
                else {
                    label(box,"上次  "+previous.stream().map(r -> amount(e,r.actualGrams,r.actualCount)).collect(Collectors.joining(" / ")),
                            14,false).setTextColor(requireContext().getColor(R.color.pink_text));
                    if (e.timed || e.load!=Load.ASSISTED && e.load!=Load.BODY) {
                        int best=history.stream().filter(p -> p.endedAt<=w.startedAt && !p.id.equals(w.id))
                                .flatMap(p -> p.entries.stream()).filter(x -> x.load==e.load && x.timed==e.timed && x.exerciseId.equals(e.exerciseId))
                                .flatMap(x -> x.sets.stream()).filter(r -> !r.warmup && r.status==Status.DONE && (e.timed || r.actualGrams!=null))
                                .mapToInt(r -> e.timed?r.actualCount:r.actualGrams).max().orElse(-1);
                        if (best>=0 && rows.stream().anyMatch(r -> e.timed?r.actualCount>best:r.actualGrams!=null && r.actualGrams>best))
                            label(box,e.timed?"刷新最长时间纪录":"刷新重量纪录",16,true);
                    }
                }
            });
        }
        button(page.actions,"看历史",true,() -> go(R.id.history,w.day,w.id));
    }
}
