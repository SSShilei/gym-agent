package com.shilei.gym.today;

import android.view.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.widget.TextView;
import android.widget.ImageView;
import com.shilei.gym.ui.WeekStrip;
import com.shilei.gym.body.Body;
import android.widget.LinearLayout;
import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.navigation.fragment.NavHostFragment;
import com.shilei.gym.Hub;
import com.shilei.gym.R;
import com.shilei.gym.ui.ViewStyles;
import com.shilei.gym.ui.Units;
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
        if (seconds!=null && seconds>0) countdown.setText(getString(R.string.v22_remaining,Hub.clock(seconds)));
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
        page.pageTitle.setVisibility(View.GONE);
        LinearLayout header=new LinearLayout(requireContext());
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(2),0,0,0);
        header.addView(type("今天",24,true),-2,-2);
        header.setContentDescription("今天，选择日期查看计划");
        header.addView(type(LocalDate.now().format(DateTimeFormatter.ofPattern("M 月 d 日 · EEEE", Locale.CHINA)),12,false),-2,-2);
        header.setOnClickListener(v -> datePicker(d -> Hub.plan(this,d)));
        page.top.addView(header,new LinearLayout.LayoutParams(0,-2,1));
        int margin=getResources().getConfiguration().screenWidthDp<=360?dp(10):getResources().getDimensionPixelSize(R.dimen.v22_gutter);
        page.list.setPadding(margin,0,margin,dp(10));
        var settings = com.shilei.gym.databinding.TodaySettingsBinding.inflate(getLayoutInflater(),page.top,true);
        settings.getRoot().setOnClickListener(v -> go(R.id.settings,null,null));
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
        card(box -> WeekStrip.bind(box,data,day,null,null,
                () -> Hub.coach(this,"week",null,null),key -> Hub.plan(this,key)));
        boolean completedPlan = p!=null && data.sessions.stream().anyMatch(w -> TrainingStats.validSession(w) &&
                w.day.equals(day) && p.id.equals(w.snapshot.id));
        boolean isRest = data.restDays.stream().anyMatch(r -> day.equals(r.day));
        row(frame -> {
            FragmentTodayBinding hero = FragmentTodayBinding.inflate(getLayoutInflater(), frame, false);
            frame.addView(hero.getRoot());
            var config=getResources().getConfiguration();
            boolean large=config.fontScale>1.20f;
            if(large) {
                hero.art.setVisibility(View.GONE);
                hero.pair.setOrientation(LinearLayout.VERTICAL);
                for(int i=0;i<hero.pair.getChildCount();i++)
                    hero.pair.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
            } else if (config.screenWidthDp>360 && config.screenHeightDp>750) {
                hero.art.getLayoutParams().height=dp(140);
                hero.headline.setTextSize(29);
            }
            hero.eyebrow.setBackground(ViewStyles.round(requireContext(),18,color(R.color.card_surface)));
            boolean complete=recent!=null && active==null;
            icon(hero.eyebrow,complete?R.drawable.v22_check:R.drawable.v22_dumbbell,15,color(R.color.pine));
            hero.primary.setIconResource(complete?R.drawable.v22_chart:R.drawable.v22_play);
            hero.secondary.setText(p==null && active==null && recent==null ? "建立计划" : "查看计划");
            hero.secondary.setOnClickListener(v -> {
                if(p==null && active==null && recent==null) go(R.id.plan,day,null);
                else Hub.plan(this,day);
            });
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
                String title=active.snapshot.title;
                bind(hero, "训练中"+(day.equals(active.day)?"":" · "+active.day),
                        title==null?"本场训练":title,done+" / "+all+" 组"+(pending>0?" · "+next:""),
                        pending==0?"核对本场":"继续训练", () -> go(R.id.workout, active.day, active.id));
                hero.timer.setBackground(ViewStyles.round(requireContext(),11,0xff214ea9));
                countdown=hero.timer;
                tick(Hub.seconds(this).getValue());
            } else if (recent!=null) {
                GradientDrawable done=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                        new int[]{color(R.color.v22_done),color(R.color.blue_panel)});
                done.setCornerRadius(dp(26));
                hero.getRoot().setBackground(done);
                int valid=sessions.stream().mapToInt(TrainingStats::completedGroups).sum();
                bind(hero,completedPlan?"今日已完成":"今日实绩",
                        sessions.size()==1 && recent.snapshot.title!=null?recent.snapshot.title:sessions.size()+" 场已完成",
                        valid+" 个有效工作组\n已收录至训练历史","查看报告",() -> selectSession(sessions,false));
            } else if (p!=null) {
                int groups=p.entries.stream().mapToInt(PlanFill::groupCount).sum();
                bind(hero,"今日训练",p.title!=null?p.title:p.entries.get(0).name,
                        p.entries.size()+" 个动作 · "+groups+" 组\n"+duration(data,p).replace("约 ","预计 "),
                        "开始训练",() -> start(p));
            } else if (forecast!=null) {
                bind(hero,"周期预计",forecast.title==null?"预计训练":forecast.title,
                        forecast.entries.size()+" 个动作 · "+duration(data,forecast),"核对预计安排",() -> Hub.plan(this,day));
            } else if (isRest) {
                hero.primary.setIcon(null);
                hero.secondary.setText("选模板");
                hero.secondary.setOnClickListener(v -> go(R.id.week,day,"templates"));
                bind(hero,"今日休息","休息","休息一下，保持节奏\n下次训练可在计划中查看",
                        "安排训练",() -> Hub.plan(this,day));
            } else {
                bind(hero,"自由安排","今天还没排课",
                        "胸、背、肩、腿或自由训练","开始训练",() -> go(R.id.choose,day,null));
            }
        });
        if (active==null) {
            if (recent!=null) prompt("复盘今天的训练","查看每个动作的完成情况",() -> selectSession(sessions,true));
            else if (locked) prompt("今天已开练，自动调整已关闭","仍可手动选择训练",() -> go(R.id.choose,day,null));
            else if (p!=null) prompt("今天时间有限？","预览适合今天的训练时长",() -> com.shilei.gym.ui.LocalPanels.duration(this,day));
            else if (isRest) prompt("复盘最近四周","查看训练趋势和实绩",() -> Hub.coach(this,"four",null,null));
            else prompt("训练模板","挑选一套适合今天的训练",() -> go(R.id.week,day,"templates"));
        }
        row(frame -> {
            LinearLayout section=new LinearLayout(requireContext());
            section.setGravity(Gravity.CENTER_VERTICAL);
            section.setOrientation(LinearLayout.VERTICAL);
            LinearLayout heading=line(section);
            heading.addView(type("今日记录",16,true),new LinearLayout.LayoutParams(0,-2,1));
            TextView quick=type("记一笔",13,true);
            quick.setGravity(Gravity.CENTER);
            quick.setMinHeight(dp(48));
            quick.setTextColor(color(R.color.pine));
            icon(quick,R.drawable.v22_plus,20,color(R.color.pine));
            quick.setOnClickListener(v -> quick());
            heading.addView(quick,-2,-2);
            LinearLayout tiles=line(section);
            boolean stack=getResources().getConfiguration().fontScale>1.2f;
            if(stack) tiles.setOrientation(LinearLayout.VERTICAL);
            var energy=Nutrients.day(data,day).values().get(Nutrients.Metric.ENERGY);
            var target=Nutrients.Metric.ENERGY.target(Nutrients.goal(data,day,false));
            String intake=energy.known()==0?"未记录":(energy.approximate()?"约 ":"")+
                    formatEnergy(energy.sum());
            tile(tiles,"饮食",intake,energy.known()==0?"":"千卡",
                    (energy.missing()>0?"待补 "+energy.missing()+" 项 · ":"")+(target==null?"设置目标":"目标 "+formatEnergy(target)+" 千卡"),
                    new SnapshotChart(requireContext(),energy.progress(target),null),() -> go(R.id.diary,day,null));
            View space=new View(requireContext());
            tiles.addView(space,dp(10),dp(10));
            var weight=Body.on(data,"体重",day);
            Body.Average mean=Body.average(data,day);
            Integer[] week=new Integer[7];
            for(int i=0;i<7;i++) {
                Measurement m=Body.on(data,"体重",LocalDate.parse(day).minusDays(6-i).toString());
                if(m!=null) week[i]=m.value;
            }
            tile(tiles,"体重",weight==null?"未记录":Units.body().format(weight.value),weight==null?"":Units.body().toString(),
                    mean.days()>0?"7 日均值 "+Units.body().mean(mean.totalGrams(),mean.days())+" "+Units.body():"记录今天的体重",
                    new SnapshotChart(requireContext(),0,week),() -> Hub.measure(this,null));
            frame.addView(section,-1,-2);
        });
    }

    private static String formatEnergy(java.math.BigDecimal value) {
        return new java.text.DecimalFormat("#,##0.#",java.text.DecimalFormatSymbols.getInstance(Locale.CHINA)).format(value);
    }
    private int color(int id) { return requireContext().getColor(id); }
    private TextView type(String text,int size,boolean bold) {
        TextView label=ViewStyles.text(requireContext(),text,size,bold,color(bold?R.color.ink:R.color.muted));
        label.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        return label;
    }
    private void icon(TextView text,int id,int size,int tint) {
        var drawable=Objects.requireNonNull(androidx.appcompat.content.res.AppCompatResources.getDrawable(requireContext(),id)).mutate();
        drawable.setTint(tint);
        drawable.setBounds(0,0,dp(size),dp(size));
        text.setCompoundDrawablesRelative(drawable,null,null,null);
        text.setCompoundDrawablePadding(dp(4));
    }
    private ImageView art(int id,int size) {
        ImageView image=new ImageView(requireContext());
        image.setImageResource(id);
        image.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
    }
    private void prompt(String title,String subtitle,Runnable open) {
        row(frame -> {
            LinearLayout box=new LinearLayout(requireContext());
            box.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{color(R.color.v22_prompt),color(R.color.card_surface)});
            bg.setCornerRadius(dp(19));
            bg.setStroke(dp(1),color(R.color.pink_panel));
            box.setBackground(bg);
            box.setPadding(dp(12),dp(10),dp(10),dp(10));
            box.setMinimumHeight(dp(66));
            box.addView(art(R.drawable.v22_robot,44));
            LinearLayout info=new LinearLayout(requireContext());
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(12),0,0,0);
            var text=type(title,14,true);
            text.setPadding(0,0,0,dp(3));
            info.addView(text);
            info.addView(type(subtitle,12,false));
            box.addView(info,new LinearLayout.LayoutParams(0,-2,1));
            box.addView(art(R.drawable.v22_chevron,18));
            box.setOnClickListener(v -> open.run());
            frame.addView(box,-1,-2);
        });
    }
    private void tile(LinearLayout parent,String title,String value,String unit,String foot,View chart,Runnable open) {
        boolean food=title.equals("饮食");
        LinearLayout tile=new LinearLayout(requireContext());
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(12),dp(12),dp(12),dp(12));
        tile.setBackground(ViewStyles.round(requireContext(),20,color(R.color.card_surface)));
        tile.setOnClickListener(v -> open.run());
        LinearLayout header=line(tile);
        var name=type(title,15,true);
        icon(name,food?R.drawable.v22_food:R.drawable.v22_scale,16,color(food?R.color.pink_text:R.color.pine));
        header.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(art(R.drawable.v22_chevron,17));
        LinearLayout measure=line(tile);
        measure.setGravity(Gravity.BOTTOM);
        measure.setPadding(0,dp(6),0,dp(4));
        if (value.length()>7) measure.setOrientation(LinearLayout.VERTICAL);
        var reading=type(value,value.length()>6?18:23,true);
        reading.setTypeface(Typeface.create("sans-serif-black",Typeface.NORMAL));
        measure.addView(reading,-2,-2);
        measure.addView(type(" "+unit,12,false),-2,-2);
        tile.addView(chart,-1,dp(30));
        var caption=type(foot,12,false);
        caption.setPadding(0,dp(6),0,0);
        tile.addView(caption);
        add(parent,tile);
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
        else optionsSheet("选择训练场次",actions);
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
        if(data.active()==null) actions.put(Training.history(data).stream().anyMatch(w -> day.equals(w.day) &&
                TrainingStats.validSession(w))?"再练一场":"选择训练",() -> go(R.id.choose,day,null));
        optionsSheet("记一笔",actions);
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
