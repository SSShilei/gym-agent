package com.shilei.gym.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.DashPathEffect;
import android.graphics.drawable.GradientDrawable;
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
    public static final class Projection extends ViewModel {
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final MutableLiveData<EvidenceView> result = new MutableLiveData<>();
        private boolean requested;
        boolean hideWeight;
        void load(State state,String id) {
            if (requested) return;
            requested = true;
            worker.execute(() -> {
                try { result.postValue(EvidenceView.build(state,id,LocalDate.now())); }
                catch (IllegalArgumentException gone) { result.postValue(null); }
            });
        }
        @Override protected void onCleared() { worker.shutdownNow(); }
    }
    private Projection model;

    @Override public void onViewCreated(@NonNull View root, Bundle saved) {
        model = new ViewModelProvider(this).get(Projection.class);
        if (saved != null) model.hideWeight = saved.getBoolean("hideWeight");
        clear("正在整理本地统计");
        gym.state().observe(getViewLifecycleOwner(), state -> {
            seen = state;
            if (!state.dataset.equals(requireArguments().getString("dataset"))) {
                dismissAllowingStateLoss();
            } else if (valid(state)) {
                model.load(state,requireArguments().getString("workoutId"));
            } else unavailable();
        });
        model.result.observe(getViewLifecycleOwner(), result -> {
            if (result == null || seen == null || !valid(seen) || !result.dataset().equals(seen.dataset)
                    || result.version() != seen.version) unavailable();
            else render(result);
        });
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        out.putBoolean("hideWeight",model.hideWeight);
        super.onSaveInstanceState(out);
    }
    private void unavailable() {
        clear("相关记录已变更");
        label("请返回原页面，重新选择最新的训练记录。",false);
    }

    private void render(EvidenceView view) {
        clear("训练回顾");
        boolean single = requireArguments().getString("workoutId") != null;
        label((single ? "指定场次 · " + view.range().start() :
                view.range().start()+" 至 "+view.range().end())+" · 同期本地统计",false);
        if (view.workouts().isEmpty()) {
            label("还没有有效工作组。仅热身的训练不参与统计。",true);
            return;
        }
        String volume = "无总重组";
        for (Amount amount : view.amounts()) if (amount.load()==Load.TOTAL) volume = format(amount);
        var list = new LinearLayout(requireContext());
        list.setOrientation(LinearLayout.VERTICAL);
        list.setVisibility(View.GONE);
        LinearLayout line = line();
        tile(line,"有效场次  ›",view.workouts().size()+" 场", () -> toggle(list));
        tile(line,"平均时长 · "+view.knownTimes()+" 场",view.averageMinutes()==null ? "未知" :
                decimal(view.averageMinutes())+" 分钟",null);
        line = line();
        tile(line,"总重容量",volume,null);
        tile(line,"有效工作组",view.groups()+" 组",null);
        panel.content.addView(list);
        for (Workout w : view.workouts()) {
            var b = button(w.day()+" · "+w.title()+" · "+w.groups()+" 组 · "+
                    (w.duration()==null ? "时长未知" : decimal(w.duration()/60000d)+" 分钟"),
                    () -> open(w.day(),w.id()));
            panel.content.removeView(b);
            list.addView(b);
        }
        for (Amount a : view.amounts()) if (a.load()!=Load.TOTAL)
            label(TrainingPage.load(a.load())+" · "+format(a),false);
        if (view.seconds()>0) label("计时 · "+view.seconds()+" 秒",false);
        if (!view.weights().isEmpty()) weight(view);
        if (!view.strength().isEmpty()) {
            label("估算力量 · 1RM",true);
            for (Compare c : view.strength()) {
                label(c.name()+" · "+(c.last()==null ? "单场基线" :
                        decimal(c.first().kg())+" → "+decimal(c.last().kg())+" kg"
                        +(c.percent()==null ? "" : "  "+String.format(Locale.ROOT,"%+.1f%%",c.percent()))),true);
                point(c.first());
                if (c.last()!=null) point(c.last());
            }
        }
        muscles("主肌群工作组",view.primary());
        muscles("辅助参与 · 单独统计",view.secondary());
        if (single) {
            Workout w = view.workouts().get(0);
            action("查看该场实绩", () -> open(w.day(),w.id()));
        } else action("返回",this::dismiss);
    }
    private static String decimal(double n) { return String.format(Locale.ROOT,"%.1f",n); }
    private static String kg(long grams) {
        return BigDecimal.valueOf(grams,3).stripTrailingZeros().toPlainString();
    }
    private static String format(Amount a) {
        if (a.load()==Load.BODY) return a.reps()+" 次";
        if (a.known()==0) return "未知";
        return kg(a.gramReps())+" kg·次"+(a.missing()==0 ? "" : " · 部分统计");
    }
    private LinearLayout line() {
        LinearLayout box = new LinearLayout(requireContext());
        panel.content.addView(box,-1,-2);
        return box;
    }
    private void tile(LinearLayout box,String title,String value,Runnable click) {
        TextView v = new TextView(requireContext());
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(6),dp(10),dp(6),dp(10));
        v.setTextSize(15);
        v.setMinHeight(dp(76));
        v.setTextColor(requireContext().getColor(R.color.ink));
        v.setText(android.text.TextUtils.concat(title,"\n",value));
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(14));
        background.setColor(requireContext().getColor(R.color.blue_panel));
        v.setBackground(background);
        if (click!=null) {
            v.setOnClickListener(t -> click.run());
            v.setFocusable(true);
        }
        var params = new LinearLayout.LayoutParams(0,-2,1);
        params.setMargins(dp(3),dp(3),dp(3),dp(3));
        box.addView(v,params);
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
    private void point(Point point) {
        var ref = point.source();
        LinearLayout detail = new LinearLayout(requireContext());
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setVisibility(View.GONE);
        button(ref.day()+" · "+decimal(point.kg())+" kg  ›", () -> toggle(detail));
        panel.content.addView(detail);
        var source = button("动作 "+point.entry()+" · 第 "+ref.position()+" 组 · "+kg(point.grams())+" kg × "
                +point.reps()+" 次\n查看本场实绩", () -> open(ref.day(),ref.sessionId()));
        panel.content.removeView(source);
        detail.addView(source);
    }
    private void muscles(String title,List<Muscle> items) {
        if (items.isEmpty()) return;
        label(title,true);
        for (Muscle row : items) {
            var box = new LinearLayout(requireContext());
            box.setOrientation(LinearLayout.VERTICAL);
            box.setVisibility(View.GONE);
            var filter = label(row.name()+"     "+row.groups()+" 组   ›",false);
            filter.setMinHeight(dp(48));
            filter.setGravity(Gravity.CENTER_VERTICAL);
            filter.setFocusable(true);
            filter.setOnClickListener(v -> {
                if (box.getChildCount()==0) for (Target target : row.targets()) {
                    var b = button(target.day()+" · "+target.name()+" · "+target.groups()+" 组",
                            () -> open(target.day(),target.workoutId()));
                    panel.content.removeView(b);
                    box.addView(b);
                }
                toggle(box);
            });
            ProgressBar chart = new ProgressBar(requireContext(),null,android.R.attr.progressBarStyleHorizontal);
            chart.setMax(items.get(0).groups());
            chart.setProgress(row.groups());
            chart.setProgressTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.pine)));
            chart.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            panel.content.addView(chart,-1,dp(12));
            panel.content.addView(box);
        }
    }
    private void weight(EvidenceView result) {
        var rows = result.weights();
        button("本机补充 · 未发送给教练  "+(model.hideWeight ? "显示体重" : "隐藏体重"), () -> {
            model.hideWeight=!model.hideWeight;
            render(result);
        });
        if (model.hideWeight) return;
        int n=0,first=0,last=0;
        StringBuilder table = new StringBuilder();
        boolean goal=false;
        for (Weight w : rows) {
            if (w.grams()!=null) {
                if (n==0) first=w.grams();
                last=w.grams();
                n++;
            }
            table.append(w.day()).append("   ").append(w.grams()==null ? "未测" : kg(w.grams())+" kg");
            if (w.target()!=null) { table.append(" · 目标 ").append(kg(w.target())).append(" kg"); goal=true; }
            table.append('\n');
        }
        label("体重 · "+kg(first)+(n>1 ? " → "+kg(last) : "")+" kg",true);
        if (n>1) {
            panel.content.addView(new WeightChart(requireContext(),rows),-1,dp(106));
            label("缺测处断开"+(goal ? " · 虚线表示当日生效目标" : ""),false);
        }
        var detail = new TextView(requireContext());
        detail.setText(table.toString().trim());
        detail.setTextColor(requireContext().getColor(R.color.ink));
        detail.setTextSize(15);
        detail.setVisibility(View.GONE);
        button("查看每日测量与目标", () -> toggle(detail));
        panel.content.addView(detail);
    }

    @android.annotation.SuppressLint("ViewConstructor")
    private static final class WeightChart extends View {
        private final List<Weight> rows;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint target = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int low=Integer.MAX_VALUE,high;
        private final float d;
        WeightChart(Context c,List<Weight> rows) {
            super(c);
            this.rows=rows;
            d=getResources().getDisplayMetrics().density;
            line.setColor(c.getColor(R.color.pine));
            line.setStrokeWidth(2*d);
            target.setColor(c.getColor(R.color.pink_text));
            target.setStrokeWidth(1.5f*d);
            target.setPathEffect(new DashPathEffect(new float[]{3*d,2*d},0));
            for (Weight row : rows) {
                include(row.grams());
                include(row.target());
            }
            setContentDescription("体重变化与当日目标，下方可展开每日数字");
        }
        private void include(Integer v) { if (v!=null) { low=Math.min(low,v); high=Math.max(high,v); } }
        private float y(int v) { return high==low ? getHeight()/2f : 8*d+(high-v)*(getHeight()-16*d)/(high-low); }
        @Override protected void onDraw(Canvas c) {
            float step=getWidth()/(float)rows.size();
            for (int i=0;i<rows.size();i++) {
                Weight row=rows.get(i);
                if (row.target()!=null) c.drawLine(step*i,y(row.target()),step*(i+1),y(row.target()),target);
                if (row.grams()==null) continue;
                float x=(i+.5f)*step,value=y(row.grams());
                if (i>0 && rows.get(i-1).grams()!=null) c.drawLine(x-step,y(rows.get(i-1).grams()),x,value,line);
                c.drawCircle(x,value,3*d,line);
            }
        }
    }
}
