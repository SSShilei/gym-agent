package com.shilei.gym.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import com.shilei.gym.stats.TrainingStats;
import static com.shilei.gym.ui.ReviewCard.tap;
import static android.view.ViewGroup.LayoutParams.*;
import android.graphics.DashPathEffect;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.lifecycle.*;
import androidx.navigation.fragment.NavHostFragment;
import com.shilei.gym.R;
import com.shilei.gym.data.State;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.stats.EvidenceView;
import com.shilei.gym.stats.EvidenceView.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

/** All details are calculated on-device, never from the text of an answer. */
public final class EvidenceSheet extends LocalSheet {
    private static final int ALL=-1, SEVEN=-2;
    private record Result(EvidenceView full,EvidenceView data,int period) {}

    public static final class Projection extends ViewModel {
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final MutableLiveData<Result> result = new MutableLiveData<>();
        private volatile int requested=Integer.MIN_VALUE;
        private EvidenceView full;
        private final LocalDate today=LocalDate.now();
        boolean hideWeight;

        void load(State state,String id,int period) {
            if (requested==period) return;
            requested=period;
            worker.execute(() -> {
                if (period!=requested) return;
                try {
                    if (full==null) full=EvidenceView.build(state,id,today);
                    EvidenceView data=full;
                    if (period!=ALL && id==null) {
                        var range=period==SEVEN ? TrainingStats.Period.SEVEN.range(today)
                                : ReviewCard.weeks(full).get(period).range();
                        data=EvidenceView.project(state,range,null,today);
                    }
                    if (period==requested) result.postValue(new Result(full,data,period));
                } catch (IllegalArgumentException gone) { result.postValue(null); }
            });
        }
        @Override protected void onCleared() { worker.shutdownNow(); }
    }

    private Projection model;
    private ReviewCard ui;
    private int period;
    private boolean single;

    @Override public void onViewCreated(@NonNull View root, Bundle saved) {
        model=new ViewModelProvider(this).get(Projection.class);
        ui=new ReviewCard(requireContext());
        single=requireArguments().getString("workoutId")!=null;
        period=(saved==null ? requireArguments() : saved).getInt("bucket",ALL);
        if (single || period<SEVEN || period>3) period=ALL;
        if (saved!=null) model.hideWeight=saved.getBoolean("hideWeight");
        clear("正在整理本地统计");
        gym.state().observe(getViewLifecycleOwner(), state -> {
            seen=state;
            if (!state.dataset.equals(requireArguments().getString("dataset"))) {
                clear("数据已切换");
                dismissAllowingStateLoss();
            } else if (valid(state)) {
                model.load(state,requireArguments().getString("workoutId"),period);
            } else unavailable();
        });
        model.result.observe(getViewLifecycleOwner(), result -> {
            if (result==null || seen==null || !valid(seen) || !result.data().dataset().equals(seen.dataset)
                    || result.data().version()!=seen.version) unavailable();
            else if (result.period()==period) render(result);
        });
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        out.putBoolean("hideWeight",model.hideWeight);
        out.putInt("bucket",period);
        super.onSaveInstanceState(out);
    }
    private void unavailable() {
        clear("相关记录已变更");
        label("请返回原页面，重新选择最新的训练记录。",false);
    }
    private boolean current() {
        State latest=gym.state().getValue();
        return isResumed() && latest!=null && valid(latest);
    }
    private void select(int next) {
        if (!current()) return;
        period=next;
        panel.scroll.scrollTo(0,0);
        model.load(seen,null,period);
    }

    private LinearLayout block() {
        var group=ui.column();
        group.setPadding(dp(13),dp(13),dp(13),dp(13));
        group.setBackground(ui.fill(ui.paper,17));
        ui.add(panel.content,group,11);
        return group;
    }
    private void tabs() {
        var tabs=ui.row();
        tabs.setPadding(dp(4),dp(4),dp(4),dp(4));
        tabs.setBackground(ui.fill(ui.night ? ui.edge : 0xffe8edf7,16));
        for (int choice : new int[]{ALL,SEVEN}) {
            boolean on=choice==period;
            String label=choice==ALL ? "近四周" : "近 7 天";
            var tab=ui.text(label,14,on ? ui.ink : ui.sub,true);
            tab.setGravity(Gravity.CENTER);
            tab.setMinHeight(dp(36));
            tab.setSelected(on);
            if (on) {
                tab.setBackground(ui.fill(ui.surface,12));
                tab.setElevation(dp(1));
            }
            tap(tab,label,() -> select(choice));
            tabs.addView(tab,ui.flex(0));
        }
        ui.add(panel.content,tabs,5);
    }
    private static String range(EvidenceView view) {
        return view.range().start().substring(5).replace('-','/')+" – "+view.range().end().substring(5).replace('-','/');
    }
    private LinearLayout heading(LinearLayout parent,String title,String note,int gap) {
        var row=ui.row();
        row.addView(ui.text(title,15,ui.ink,true),ui.flex(0));
        row.addView(ui.text(note,12,ui.sub,false));
        ui.add(parent,row,gap);
        return row;
    }
    private void render(Result result) {
        EvidenceView view=result.data();
        boolean fromSuggestions=getParentFragmentManager().findFragmentByTag("panel.suggestions")!=null;
        clear(fromSuggestions ? "建议依据" : "训练复盘");
        if (!single) tabs();
        heading(panel.content,single ? "指定场次 · "+view.range().start() : range(view),"本地训练实绩",11);
        var details=ui.column();
        details.setVisibility(View.GONE);
        ui.metrics(panel.content,view,() -> toggle(details));
        ui.add(panel.content,details,0);
        StringBuilder note=new StringBuilder("总重按重量 × 次数。");
        for (Amount a : view.amounts()) {
            if (a.load()!=Load.TOTAL) note.append(TrainingPage.load(a.load())).append(' ')
                    .append(a.load()==Load.BODY ? a.reps()+" 次" : a.known()==0 ? "未知" : ReviewCard.kg(a.gramReps())+" kg").append("。");
            if (a.missing()>0) note.append(TrainingPage.load(a.load())).append("缺重量，仅部分统计。");
        }
        if (view.seconds()>0) note.append("计时 ").append(view.seconds()).append(" 秒。");
        if (view.knownTimes()!=view.workouts().size()) note.append("时长已知 ").append(view.knownTimes()).append(" 场。");
        if (view.workouts().isEmpty()) note=new StringBuilder("这段时间没有有效工作组。仅热身的训练不参与统计。");
        ui.add(panel.content,ui.text(note.toString(),13,ui.sub,false),12);
        if (!single && period!=SEVEN) {
            var bars=block();
            heading(bars,"每周工作组","点柱形查看当周",0);
            ui.weeks(bars,result.full(),period,n -> select(period==n ? ALL : n));
        }
        if (!single && period<0 && !view.weights().isEmpty()) weight(result);
        if (!view.strength().isEmpty()) strength(view);
        muscles("各部位工作组",view.primary());
        muscles("辅助参与 · 单独统计",view.secondary());
        if (view.workouts().isEmpty()) return;
        for (Workout w : view.workouts()) {
            String name=w.day()+" · "+w.title()+" · "+w.groups()+" 组 · "+
                    (w.duration()==null ? "时长未知" : ReviewCard.displayedMinutes(w.duration()/60000d)+" 分钟");
            link(details,name,() -> open(w.day(),w.id()));
        }
        var facts=block();
        var list=ui.column();
        if (!single) {
            var expand=ui.text("查看 "+view.workouts().size()+" 场训练明细  ﹀",13,ui.blue,true);
            expand.setGravity(Gravity.CENTER_VERTICAL);
            expand.setMinHeight(dp(36));
            tap(expand,"展开或收起训练明细",() -> toggle(list));
            facts.addView(expand,MATCH_PARENT,WRAP_CONTENT);
            list.setVisibility(View.GONE);
        }
        for (Workout w : view.workouts()) {
            var row=heading(list,w.day()+" · "+w.title(),w.groups()+" 组  ›",10);
            row.setMinimumHeight(dp(40));
            tap(row,w.day()+" "+w.title()+"，查看该场实绩",() -> open(w.day(),w.id()));
            for (Entry e : State.require(seen.sessions,w.id()).entries) {
                List<String> sets=new ArrayList<>();
                for (SetRow r : e.sets) if (!r.warmup && r.status==Status.DONE && r.actualCount!=null && r.actualCount>0)
                    sets.add(TrainingPage.amount(e,r.actualGrams,r.actualCount));
                if (!sets.isEmpty()) ui.add(list,ui.text(e.name+" · "+TrainingPage.load(e.load)+" · "+
                        String.join(" / ",sets),13,ui.sub,false),4);
            }
        }
        ui.add(facts,list,0);
        action(fromSuggestions ? "返回建议清单" : "看看计划怎么调",() -> {
            if (!current()) return;
            if (!fromSuggestions) LocalPanels.suggestions(this,null);
            dismiss();
        });
    }
    private void link(LinearLayout parent,String label,Runnable run) {
        var text=ui.text(label,13,ui.blue,false);
        text.setMinHeight(dp(46));
        text.setGravity(Gravity.CENTER_VERTICAL);
        tap(text,label,run);
        ui.add(parent,text,0);
    }
    private static String decimal(double n) { return String.format(Locale.ROOT,"%.1f",n); }
    private static String kg(long grams) {
        return BigDecimal.valueOf(grams,3).stripTrailingZeros().toPlainString();
    }
    private void open(String day,String session) {
        if (seen == null || gym.state().getValue() == null || !valid(gym.state().getValue())) return;
        var host = (NavHostFragment) requireActivity().getSupportFragmentManager().findFragmentById(R.id.nav_host);
        if (host==null || !isResumed()) return;
        Bundle args = new Bundle();
        args.putString("id",session);
        args.putString("day",day);
        dismiss();
        host.getNavController().navigate(R.id.workout,args);
    }
    private static void toggle(View view) { view.setVisibility(view.isShown() ? View.GONE : View.VISIBLE); }
    private void strength(EvidenceView view) {
        var group=block();
        group.addView(ui.text("估算 1RM · kg",15,ui.ink,true));
        ui.add(group,ui.text("普通总重组 · 每场取最高估算值",12,ui.sub,false),4);
        for (Compare c : view.strength()) {
            var row=ui.row();
            var detail=ui.column();
            detail.setVisibility(View.GONE);
            row.setMinimumHeight(dp(44));
            row.addView(ui.text(c.name(),13,ui.ink,true),ui.flex(0));
            var value=c.last()==null ? decimal(c.first().kg()) : decimal(c.first().kg())+" → "+decimal(c.last().kg());
            var change=c.percent()==null ? "基线" : String.format(Locale.ROOT,"%+.1f%%",c.percent());
            row.addView(ui.text(value,13,ui.blue,true));
            row.addView(ui.text("  "+change,12,ui.green,true));
            tap(row,c.name()+" "+value+" "+change+"，查看估算依据",() -> toggle(detail));
            ui.add(group,row,0);
            point(detail,c.first());
            if (c.last()!=null) point(detail,c.last());
            ui.add(group,detail,0);
        }
    }
    private void point(LinearLayout parent,Point point) {
        var ref=point.source();
        var detail=ui.column();
        detail.setVisibility(View.GONE);
        link(parent,ref.day()+" · "+decimal(point.kg())+" kg  ›",() -> toggle(detail));
        link(detail,"动作 "+point.entry()+" · 第 "+ref.position()+" 组 · "+kg(point.grams())+" kg × "
                +point.reps()+" 次\n查看本场实绩",() -> open(ref.day(),ref.sessionId()));
        ui.add(parent,detail,0);
    }
    private void muscles(String title,List<Muscle> items) {
        if (items.isEmpty()) return;
        var group=block();
        group.addView(ui.text(title,15,ui.ink,true));
        for (Muscle row : items) {
            var box=ui.column();
            box.setVisibility(View.GONE);
            ui.muscle(group,row,items.get(0).groups(),() -> {
                if (box.getChildCount()==0) for (Target target : row.targets())
                    link(box,target.day()+" · "+target.name()+" · "+target.groups()+" 组",
                            () -> open(target.day(),target.workoutId()));
                toggle(box);
            });
            ui.add(group,box,0);
        }
    }
    private void weight(Result result) {
        var rows=result.data().weights();
        var group=block();
        if (model.hideWeight) {
            link(group,"本机补充 · 显示体重趋势",() -> { model.hideWeight=false; render(result); });
            return;
        }
        int n=0,first=0,last=0;
        StringBuilder table=new StringBuilder();
        for (Weight w : rows) {
            if (w.grams()!=null) {
                if (n==0) first=w.grams();
                last=w.grams();
                n++;
            }
            table.append(w.day()).append("   ").append(w.grams()==null ? "未测" : kg(w.grams())+" kg");
            if (w.target()!=null) table.append(" · 目标 ").append(kg(w.target())).append(" kg");
            table.append('\n');
        }
        String delta=n>1 ? " · "+(last>first ? "+" : "")+kg(last-first)+" kg" : "";
        var head=ui.row();
        head.addView(ui.text("体重趋势",15,ui.ink,true),ui.flex(0));
        head.addView(ui.text(kg(last)+" kg"+delta,15,ui.blue,true));
        ui.add(group,head,0);
        var privacy=ui.text("本机补充 · "+range(result.data())+" · 未上传 · 隐藏",12,ui.sub,false);
        privacy.setMinHeight(dp(30));
        privacy.setGravity(Gravity.CENTER_VERTICAL);
        tap(privacy,"未发送给教练，点击隐藏体重",() -> { model.hideWeight=true; render(result); });
        ui.add(group,privacy,0);
        var detail=ui.text(table.toString().trim(),13,ui.ink,false);
        detail.setVisibility(View.GONE);
        if (n>1) {
            var chart=new WeightChart(requireContext(),rows,ui);
            tap(chart,"体重趋势，缺测断开，虚线为当日目标。点击查看每日测量与目标",() -> toggle(detail));
            group.addView(chart,MATCH_PARENT,dp(102));
        } else link(group,"查看当日测量与目标",() -> toggle(detail));
        ui.add(group,detail,4);
    }

    @android.annotation.SuppressLint("ViewConstructor")
    private static final class WeightChart extends View {
        private final List<Weight> rows;
        private final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint target=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint area=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint white=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path=new Path();
        private int low=Integer.MAX_VALUE,high;
        private final float d;
        private final int muted,orange;
        WeightChart(Context c,List<Weight> rows,ReviewCard ui) {
            super(c);
            this.rows=rows;
            d=getResources().getDisplayMetrics().density;
            muted=ui.sub;
            orange=ui.night ? 0xffffbb7a : 0xff924b20;
            line.setColor(ui.night ? 0xff9ec3ff : 0xff406fe3);
            line.setStrokeWidth(2.6f*d);
            target.setColor(ui.night ? orange : 0xffc77832);
            target.setStrokeWidth(1.6f*d);
            target.setPathEffect(new DashPathEffect(new float[]{6*d,5*d},0));
            label.setTextSize(11*d);
            white.setColor(ui.paper);
            area.setShader(new LinearGradient(0,6*d,0,82*d,0x6b7aa9fa,0x19dbe9ff,Shader.TileMode.CLAMP));
            for (Weight row : rows) {
                include(row.grams());
                include(row.target());
            }
        }
        private void include(Integer v) { if (v!=null) { low=Math.min(low,v); high=Math.max(high,v); } }
        private float y(int v) { return 6*d+(high+200f-v)*72*d/(high-low+400f); }
        @Override protected void onDraw(Canvas c) {
            int count=rows.size();
            float step=(getWidth()-36*d)/(count-1);
            for (int i=0;i<count;i++) {
                Weight row=rows.get(i);
                float x=8*d+i*step;
                if (row.grams()!=null) {
                    float v=y(row.grams());
                    if (i==0 || rows.get(i-1).grams()==null) {
                        path.rewind();
                        path.moveTo(x,82*d);
                    }
                    path.lineTo(x,v);
                    if (i==count-1 || rows.get(i+1).grams()==null) {
                        path.lineTo(x,82*d);
                        path.close();
                        c.drawPath(path,area);
                    }
                }
                if (i%(count>7 ? 7 : 1)==0 || i==count-1) {
                    label.setColor(muted);
                    label.setTextAlign(Paint.Align.CENTER);
                    c.drawText(Integer.toString(Integer.parseInt(row.day().substring(8))),x,98*d,label);
                }
            }
            for (int i=0;i<count;i++) {
                Integer goal=rows.get(i).target();
                if (goal==null) continue;
                int first=i;
                while (i+1<count && goal.equals(rows.get(i+1).target())) i++;
                float y=y(goal);
                c.drawLine(8*d+Math.max(0,first-.5f)*step,y,8*d+Math.min(count-1,i+.5f)*step,y,target);
                if (i==count-1) {
                    label.setColor(orange);
                    label.setTextAlign(Paint.Align.RIGHT);
                    c.drawText("目标 "+kg(goal),getWidth()-3*d,Math.max(12*d,y-5*d),label);
                }
            }
            for (int i=0;i<count;i++) {
                Weight row=rows.get(i);
                if (row.grams()==null) continue;
                float x=8*d+i*step,v=y(row.grams());
                if (i>0 && rows.get(i-1).grams()!=null) c.drawLine(x-step,y(rows.get(i-1).grams()),x,v,line);
            }
            for (int i=0;i<count;i++) {
                Integer grams=rows.get(i).grams();
                if (grams==null) continue;
                float x=8*d+i*step,v=y(grams);
                c.drawCircle(x,v,4*d,line);
                c.drawCircle(x,v,2*d,white);
            }
        }
    }
}
