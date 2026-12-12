package com.shilei.gym.ui;

import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.nutrition.Nutrition;
import com.shilei.gym.training.Training;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class HistoryFragment extends TrainingPage {
    @Override protected void render() {
        title("历史",false);
        button(page.top,id == null ? "选日期" : "全部日期",false,() -> {
            if (id == null) datePicker(date -> { day = date; id = "filter"; redraw(); });
            else { id = null; redraw(); }
            page.list.scrollToPosition(0);
        });
        Map<String,List<Session>> days = new TreeMap<>(Comparator.reverseOrder());
        for (Session s : Training.history(data)) days.computeIfAbsent(s.day,d -> new ArrayList<>()).add(s);
        for (Meal meal : data.meals) days.computeIfAbsent(meal.day,d -> new ArrayList<>());
        if (id != null) days.computeIfAbsent(day,d -> new ArrayList<>());
        if (days.isEmpty()) card(box -> {
            label(box,"还没有历史记录",20,true);
            label(box,"完成一场训练或记下第一餐后，可在这里按天回看。",15,false);
            button(box,"查看每日计划",false,() -> go(R.id.plan,day,null));
        });
        for (var group : days.entrySet()) {
            String date = group.getKey();
            if (id != null && !date.equals(day)) continue;
            card(box -> {
                label(box,date,20,true);
                if (group.getValue().isEmpty()) label(box,"当日没有已完成的训练",14,false);
                for (Session w : group.getValue()) {
                    String time = Instant.ofEpochMilli(w.startedAt).atZone(ZoneId.of(w.zone))
                            .format(DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA));
                    String summary = time + "    " + sum(w.entries,Status.DONE) + " 组    ·    "
                            + Math.max(1,(w.endedAt-w.startedAt)/60000) + " 分钟";
                    label(box,summary,16,true);
                    StringJoiner names = new StringJoiner("、");
                    for (Entry e : w.entries) if (e.sets.stream().anyMatch(r -> r.status == Status.DONE))
                        names.add(e.name);
                    label(box,names.toString(),14,false);
                    button(box,"查看实绩与纠错",false,() -> go(R.id.workout,date,w.id));
                }
                label(box,"已记录饮食    " + Nutrition.total(data,date,null).label(),15,true);
                var actions = line(box);
                button(actions,"饮食日记",false,() -> go(R.id.diary,date,null));
                button(actions,"每日计划",false,() -> go(R.id.plan,date,null));
            });
        }
    }
}
