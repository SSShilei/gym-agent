package com.shilei.gym.today;

import android.view.View;
import com.shilei.gym.body.Body;
import android.widget.LinearLayout;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.databinding.FragmentTodayBinding;
import com.shilei.gym.nutrition.Nutrients;
import com.shilei.gym.training.Training;
import com.shilei.gym.stats.TrainingStats;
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
        Session recent = Training.history(data).stream().filter(TrainingStats::validSession).filter(w -> day.equals(w.day)).findFirst().orElse(null);
        card(box -> {
            box.setPadding(dp(4),dp(6),dp(4),dp(6));
            LinearLayout strip = line(box);
            LocalDate monday = LocalDate.parse(day).with(java.time.DayOfWeek.MONDAY);
            for (int i=0;i<7;i++) {
                LocalDate date = monday.plusDays(i);
                String key = date.toString();
                boolean done = data.sessions.stream().anyMatch(w -> w.day.equals(key) && TrainingStats.validSession(w));
                var mark = button(strip,"一二三四五六日".charAt(i) + "\n" + date.getDayOfMonth(),key.equals(day),
                        () -> go(R.id.plan,key,null));
                mark.setPadding(0,dp(6),0,dp(6));
                mark.setMinHeight(dp(64));
                mark.setContentDescription(key + (done ? " 已练" : data.plan(key)!=null ? " 有计划":""));
                if (done || data.plan(key)!=null) {
                    var dot = new android.graphics.drawable.GradientDrawable();
                    dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                    dot.setColor(requireContext().getColor(done ? R.color.pink_text : R.color.pine));
                    dot.setSize(dp(5),dp(5));
                    mark.setCompoundDrawablesWithIntrinsicBounds(null,null,null,dot);
                }
            }
        });
        boolean completedPlan = p!=null && data.sessions.stream().anyMatch(w -> TrainingStats.validSession(w) &&
                w.day.equals(day) && p.id.equals(w.snapshot.id));
        boolean isRest = data.restDays.stream().anyMatch(r -> day.equals(r.day));
        row(frame -> {
            FragmentTodayBinding hero = FragmentTodayBinding.inflate(getLayoutInflater(), frame, false);
            frame.addView(hero.getRoot());
            if (active != null) {
                int done = sum(active.entries, Status.DONE);
                int all = sum(active.entries, null);
                int pending = sum(active.entries, Status.PENDING);
                String next = "核对本场";
                for (Entry e : active.entries) {
                    if (active.focusSetId != null && !e.id.equals(active.focusEntryId)) continue;
                    for (int i = 0; i < e.sets.size(); i++) {
                        SetRow r = e.sets.get(i);
                        if (r.status != Status.PENDING || active.focusSetId != null && !r.id.equals(active.focusSetId)) continue;
                        next = e.name + " · 第 " + (i + 1) + " 组";
                        break;
                    }
                    if (!"核对本场".equals(next)) break;
                }
                String counts = "已记录 " + done + " 组 · 待练 " + pending + " 组";
                bind(hero, "训练中  /  " + active.day, next, counts,
                        "继续训练", () -> go(R.id.workout, active.day, active.id));
                if (active.rest != null) hero.summary.post(new Runnable() {
                    @Override public void run() {
                        if (!hero.summary.isAttachedToWindow() || page == null || data.active() != active) return;
                        int seconds = Training.remaining(active.rest, Training.Time.now(hero.summary.getContext()));
                        String value = seconds > 0 ? counts + "\n休息剩余 " + seconds + " 秒" : counts;
                        hero.summary.setText(value);
                        if (seconds > 0) hero.summary.postDelayed(this, 1000);
                    }
                });
                hero.progress.setVisibility(View.VISIBLE);
                hero.progress.setMax(all);
                hero.progress.setProgress(done);
            } else if (recent != null && (p == null || completedPlan)) {
                bind(hero, "今日实绩", "本次训练已完成", sum(recent.entries, Status.DONE) + " 组    ·    "
                        + Math.max(1, (recent.endedAt - recent.startedAt)/60000) + " 分钟",
                        "查看本次训练", () -> go(R.id.report, day, recent.id));
            } else if (p != null) {
                bind(hero, p.title == null ? "今日计划" : p.title, p.entries.size() + " 个动作    " + sum(p.entries, null) + " 组",
                        duration(data,p), "开始训练", () -> start(p));
            } else {
                bind(hero, isRest ? "今天休息" : "自由安排", isRest ? "按自己的节奏" : "今天练什么？",
                        "胸、背、肩、腿或自由训练", "开始训练", () -> go(R.id.choose, day, null));
            }
        });
        card(box -> {
            var actions = line(box);
            button(actions, p == null ? "建立计划" : "编辑计划", false, () -> go(R.id.plan, day, null));
            button(actions, "安排一周", true, () -> go(R.id.weekly, day, null));
            var shortcuts = line(box);
            button(shortcuts, "AI 教练", false, () -> go(R.id.coach, day, null));
            if (active==null && (p!=null || recent!=null))
                button(shortcuts, "选择训练", false, () -> go(R.id.choose,day,null));
            else button(shortcuts, "训练模板", false, () -> go(R.id.week,day,"templates"));
            if (p != null && active==null && completedPlan)
                button(box, "再练一场", false, () -> start(p));
        });
        card(box -> {
            label(box, "今日饮食", 17, true);
            label(box, Nutrients.summary(data, day), 15, false);
            var actions = line(box);
            button(actions, "饮食日记", false, () -> go(R.id.diary, LocalDate.now().toString(), null));
            button(actions, "记一餐", true, () -> go(R.id.diary, LocalDate.now().toString(), "new"));
        });
        card(box -> {
            var last = Body.history(data,"体重");
            var row = line(box);
            label(row,last.isEmpty() ? "还没记录" : kg(last.get(0).value)+" kg",18,true);
            button(row,"身体记录",false,() -> go(R.id.body,day,null));
            if (!last.isEmpty()) label(box,last.get(0).day + " 最近一次测量",14,false);
            Body.Average mean = Body.average(data, day);
            if (mean.days() > 0) label(box,"七日均重 " + mean.kg().stripTrailingZeros().toPlainString()
                    + " kg · " + mean.days() + " 天有记录",14,false);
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
