package com.shilei.gym.today;

import android.view.View;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.databinding.FragmentTodayBinding;
import com.shilei.gym.nutrition.Nutrition;
import com.shilei.gym.training.Training;
import com.shilei.gym.ui.TrainingPage;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class TodayFragment extends TrainingPage {
    private final Runnable updateDay = new Runnable() {
        @Override public void run() {
            if (page == null) return;
            if (!LocalDate.now().toString().equals(day)) redraw();
            page.getRoot().postDelayed(this, 30000);
        }
    };
    @Override public void onResume() {
        super.onResume();
        updateDay.run();
    }
    @Override public void onPause() {
        page.getRoot().removeCallbacks(updateDay);
        super.onPause();
    }

    @Override protected void render() {
        day = LocalDate.now().toString();
        title("今天", false);
        button(page.top, LocalDate.now().format(DateTimeFormatter.ofPattern("M 月 d 日  E", Locale.CHINA)),
                false, () -> datePicker(d -> go(R.id.plan, d, null)));
        Session active = data.active();
        Plan p = data.plan(day);
        Session recent = Training.history(data).stream().filter(w -> day.equals(w.day)).findFirst().orElse(null);
        row(frame -> {
            FragmentTodayBinding hero = FragmentTodayBinding.inflate(getLayoutInflater(), frame, false);
            frame.addView(hero.getRoot());
            if (active != null) {
                int done = sum(active.entries, Status.DONE);
                int all = sum(active.entries, null);
                int pending = sum(active.entries, Status.PENDING);
                String next = active.entries.stream().filter(e -> e.sets.stream().anyMatch(r -> r.status == Status.PENDING))
                        .map(e -> e.name).findFirst().orElse("本场待结束");
                bind(hero, "训练中  /  " + active.day, next, "已完成 " + done + " 组    ·    待做 " + pending + " 组",
                        "继续训练", () -> go(R.id.workout, active.day, active.id));
                hero.progress.setVisibility(View.VISIBLE);
                hero.progress.setMax(all);
                hero.progress.setProgress(all - pending);
            } else if (recent != null) {
                bind(hero, "今日实绩", "本次训练已完成", sum(recent.entries, Status.DONE) + " 组    ·    "
                        + Math.max(1, (recent.endedAt - recent.startedAt)/60000) + " 分钟",
                        "查看本次训练", () -> go(R.id.workout, day, recent.id));
            } else if (p != null) {
                bind(hero, "今日计划", p.entries.size() + " 个动作    " + sum(p.entries, null) + " 组",
                        duration(data,p), "开始训练", () -> start(p));
            } else {
                bind(hero, "今日计划", "安排今天的训练", "从动作库开始，或沿用上次训练的目标。",
                        "建立计划", () -> go(R.id.plan, day, null));
            }
        });
        card(box -> {
            label(box, "训练安排", 19, true);
            if (p != null) {
                for (Entry e : p.entries) label(box, e.name + "    ·    " + e.sets.size() + " 组", 15, false);
                if (active == null && recent != null) button(box, "再练一场", true, () -> start(p));
            }
            var actions = line(box);
            button(actions, p == null ? "每日计划" : "编辑计划", false, () -> go(R.id.plan, day, null));
            button(actions, "AI 教练", false, () -> go(R.id.coach, day, null));
        });
        card(box -> {
            label(box, "今日饮食", 19, true);
            label(box, Nutrition.total(data, day, null).label(), 22, true);
            var actions = line(box);
            button(actions, "饮食日记", false, () -> go(R.id.diary, LocalDate.now().toString(), null));
            button(actions, "记一餐", true, () -> go(R.id.diary, LocalDate.now().toString(), "new"));
        });
    }
    private void bind(FragmentTodayBinding view, String eyebrow, String headline, String subtitle,
                      String action, Runnable click) {
        view.eyebrow.setText(eyebrow);
        view.headline.setText(headline);
        view.summary.setText(subtitle);
        view.primary.setText(action);
        view.primary.setOnClickListener(v -> click.run());
    }
}
