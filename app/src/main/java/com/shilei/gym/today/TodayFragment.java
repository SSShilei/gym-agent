package com.shilei.gym.today;

import android.view.View;
import com.shilei.gym.body.Body;
import android.widget.LinearLayout;
import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.navigation.fragment.NavHostFragment;
import com.shilei.gym.Hub;
import com.shilei.gym.R;
import com.shilei.gym.training.Planning;
import com.shilei.gym.training.PlanFill;
import java.util.*;
import java.util.stream.Collectors;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.databinding.FragmentTodayBinding;
import com.shilei.gym.nutrition.Nutrients;
import com.shilei.gym.training.Training;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.ui.TrainingPage;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;


public final class TodayFragment extends TrainingPage {
    private android.widget.TextView countdown;
    @Override public void onViewCreated(@NonNull View view,Bundle saved) {
        super.onViewCreated(view,saved);
        Hub.seconds(this).observe(getViewLifecycleOwner(),this::tick);
    }
    private void tick(Integer seconds) {
        if (countdown==null) return;
        countdown.setVisibility(seconds!=null && seconds>0?View.VISIBLE:View.GONE);
        if (seconds!=null && seconds>0) countdown.setText("休息还剩 "+Hub.clock(seconds));
    }
    @Override public void onDestroyView() {
        countdown=null;
        super.onDestroyView();
    }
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
                false, () -> datePicker(d -> Hub.plan(this,d)));
        Session active = data.active();
        Plan p = data.plan(day);
        List<Session> sessions=Training.history(data).stream().filter(TrainingStats::validSession)
                .filter(w -> day.equals(w.day)).collect(Collectors.toList());
        Session recent=sessions.isEmpty()?null:sessions.get(0);
        boolean locked=Planning.locked(data,day);
        Plan estimate=null;
        try { if (active==null && recent==null && p==null && !locked) estimate=Planning.estimate(data,day); }
        catch (IllegalArgumentException unavailable) { /* The plan screen explains equipment conflicts. */ }
        Plan forecast=estimate;
        countdown=null;
        card(box -> {
            box.setPadding(dp(4),dp(6),dp(4),dp(6));
            LocalDate monday = LocalDate.parse(day).with(java.time.DayOfWeek.MONDAY);
            long days=data.sessions.stream().filter(TrainingStats::validSession).map(w -> w.day)
                    .filter(d -> d.compareTo(monday.toString())>=0 && d.compareTo(monday.plusDays(6).toString())<=0)
                    .distinct().count();
            LinearLayout headline=line(box);
            label(headline,"  本周已练 "+days+" 天",16,true);
            button(headline,"AI 排课",false,() -> Hub.coach(this,"week",null,null));
            LinearLayout strip = line(box);
            for (int i=0;i<7;i++) {
                LocalDate date = monday.plusDays(i);
                String key = date.toString();
                boolean done = data.sessions.stream().anyMatch(w -> w.day.equals(key) && TrainingStats.validSession(w));
                var mark = button(strip,"一二三四五六日".charAt(i) + "\n" + date.getDayOfMonth(),key.equals(day),
                        () -> Hub.plan(this,key));
                mark.setPadding(0,dp(6),0,dp(6));
                mark.setMinHeight(dp(64));
                mark.setContentDescription(key + (done ? " 已练" : data.plan(key)!=null ? " 有计划":
                        Planning.resting(data,key)?" 休息":" 未安排"));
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
            var config=getResources().getConfiguration();
            if (config.screenWidthDp<=340 || config.fontScale>1.2f) hero.art.setVisibility(View.GONE);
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
                        pending==0?"核对本场":"继续训练", () -> go(R.id.workout, active.day, active.id));
                countdown=hero.timer;
                tick(Hub.seconds(this).getValue());
                hero.progress.setVisibility(View.VISIBLE);
                hero.progress.setMax(all);
                hero.progress.setProgress(done);
            } else if (recent!=null) {
                bind(hero,completedPlan?"计划已完成":"今日实绩",sessions.size()+" 场训练已完成",
                        sessions.stream().mapToInt(w -> sum(w.entries,Status.DONE)).sum()+" 组已记录",
                        "查看本次训练",() -> selectSession(sessions,false));
            } else if (p!=null) {
                int groups=p.entries.stream().mapToInt(PlanFill::groupCount).sum();
                bind(hero,"今日计划",p.title!=null?p.title:p.entries.get(0).name,
                        p.entries.size()+" 个动作 · "+groups+" 组 · "+duration(data,p),
                        "开始训练",() -> start(p));
            } else if (forecast!=null) {
                bind(hero,"周期预计",forecast.title==null?"预计训练":forecast.title,
                        forecast.entries.size()+" 个动作 · "+duration(data,forecast),"核对预计安排",() -> Hub.plan(this,day));
            } else {
                bind(hero,isRest?"休息日":"自由安排",isRest?"按自己的节奏":"今天还没排课",
                        "胸、背、肩、腿或自由训练","开始训练",() -> go(R.id.choose,day,null));
            }
        });
        card(box -> {
            var actions = line(box);
            button(actions,p==null?"建立计划":"编辑计划",false,() -> go(R.id.plan,day,null));
            if (recent!=null && active==null)
                button(actions,"再练一场",false,() -> go(R.id.choose,day,null));
            else button(actions,"查看计划",false,() -> Hub.plan(this,day));
            if (active!=null) return;
            if (recent!=null) button(box,"复盘今天的训练",false,() -> selectSession(sessions,true));
            else if (locked) label(box,"今天已开练，自动调整已关闭。仍可手动训练。",14,false);
            else if (p!=null) button(box,"今天时间有限？",false,() -> Hub.coach(this,"duration",day,null));
            else button(box,"训练模板",false,() -> go(R.id.week,day,"templates"));
            if (p!=null && recent==null) button(box,"选择训练",false,() -> go(R.id.choose,day,null));
        });
        card(box -> {
            var actions=line(box);
            label(actions,"今日记录",17,true);
            button(actions,"记一笔",false,this::quick);
            button(box,"饮食日记",false,() -> go(R.id.diary,LocalDate.now().toString(),null));
            label(box,Nutrients.summary(data,day),14,false);
        });
        card(box -> {
            Measurement current=Body.on(data,"体重",day);
            Goal goal=Nutrients.goal(data,day,true);
            var row=line(box);
            label(row,"体重 · "+(current==null?"未记录":kg(current.value)+" kg"),17,true);
            button(row,"身体记录",false,() -> Hub.measure(this,"体重"));
            if (goal!=null && goal.weightGrams!=null)
                label(box,"今日目标 "+kg(goal.weightGrams)+" kg",14,false);
            Body.Average mean=Body.average(data,day);
            if (mean.days()>0) label(box,"七日均重 "+mean.kg().stripTrailingZeros().toPlainString()
                    +" kg · "+mean.days()+" 天有记录",14,false);
        });
    }
    private void selectSession(List<Session> sessions,boolean review) {
        Map<String,Runnable> actions=new LinkedHashMap<>();
        for (Session s:sessions) {
            String title="第 "+(sessions.size()-actions.size())+" 场 · "+s.entries.get(0).name+" · "+sum(s.entries,Status.DONE)+" 组";
            actions.put(title,() -> {
                if (review) Hub.coach(this,"review",s.day,s.id);
                else go(R.id.report,s.day,s.id);
            });
        }
        if(actions.size()==1) actions.values().iterator().next().run();
        else menu("选择训练场次",actions);
    }
    private void quick() {
        Map<String,Runnable> actions=new LinkedHashMap<>();
        actions.put("记一餐",() -> {
            Bundle args=new Bundle();
            args.putString("id","new");
            args.putString("day",LocalDate.now().toString());
            args.putBoolean("quickMeal",true);
            NavHostFragment.findNavController(this).navigate(R.id.diary,args);
        });
        actions.put("记体重",() -> Hub.measure(this,"体重"));
        actions.put("记腰围",() -> Hub.measure(this,"腰围"));
        menu("记一笔",actions);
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
