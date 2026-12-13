package com.shilei.gym.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.*;
import com.shilei.gym.R;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.Load;
import com.shilei.gym.stats.EvidenceView;
import com.shilei.gym.stats.EvidenceView.*;
import com.shilei.gym.stats.TrainingStats;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntConsumer;
import static android.view.ViewGroup.LayoutParams.*;

/** Native widgets shared by chat, suggestions and local drill-down. No model access. */
public final class ReviewCard {
    private final Context context;
    final int ink, sub, blue, green, edge, paper, surface;
    final boolean night, compact;
    ReviewCard(Context context) {
        this.context=context;
        var cfg=context.getResources().getConfiguration();
        night=!context.getResources().getBoolean(R.bool.light_system_bars);
        compact=cfg.screenWidthDp<350 || cfg.fontScale>1.13f;
        ink=context.getColor(R.color.ink);
        sub=context.getColor(R.color.muted);
        blue=context.getColor(R.color.pine);
        edge=context.getColor(R.color.edge);
        green=night ? 0xff81dfcd : 0xff197268;
        paper=night ? context.getColor(R.color.blue_panel) : 0xfff3f6fd;
        surface=context.getColor(R.color.card_surface);
    }

    public static View report(Fragment page, State state, String workoutId) {
        return new ReviewCard(page.requireContext()).bind(page,state,workoutId,true);
    }
    public static View metrics(Fragment page, State state, String workoutId) {
        return new ReviewCard(page.requireContext()).bind(page,state,workoutId,false);
    }

    public static final class Computations extends ViewModel {
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        @Override protected void onCleared() { worker.shutdownNow(); }
    }
    private View bind(Fragment page,State state,String workoutId,boolean chart) {
        LinearLayout card=column();
        GymViewModel gym=new ViewModelProvider(page.requireActivity()).get(GymViewModel.class);
        Computations work=new ViewModelProvider(page).get(Computations.class);
        card.addView(text("正在整理本地统计",13,sub,false));
        card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            boolean stale;
            Future<?> task;
            private boolean valid(State current) {
                return current!=null && current.version==state.version && state.dataset.equals(current.dataset);
            }
            private void clear() {
                stale=true;
                card.removeAllViews();
                card.addView(text("相关记录已变更",13,sub,false));
            }
            final androidx.lifecycle.Observer<State> watch = current -> {
                if (!valid(current)) clear();
            };
            @Override public void onViewAttachedToWindow(View v) {
                if (!page.isAdded() || stale || !valid(gym.state().getValue())) { clear(); return; }
                gym.state().observe(page.getViewLifecycleOwner(),watch);
                task=work.worker.submit(() -> {
                    EvidenceView data;
                    try { data=EvidenceView.build(state,workoutId,LocalDate.now()); }
                    catch (IllegalArgumentException invalid) { card.post(this::clear); return; }
                    if (Thread.currentThread().isInterrupted()) return;
                    card.post(() -> {
                        if (stale || !card.isAttachedToWindow() || !page.isAdded()) return;
                        if (!valid(gym.state().getValue())) { clear(); return; }
                        card.removeAllViews();
                        IntConsumer open=week -> {
                            if (stale || !valid(gym.state().getValue()) || !page.isResumed()) return;
                            var owner=page.requireActivity().getSupportFragmentManager();
                            if (owner.isStateSaved() || owner.findFragmentByTag("review-drill")!=null) return;
                            Bundle args=new Bundle();
                            args.putString("dataset",state.dataset);
                            args.putLong("version",state.version);
                            args.putString("workoutId",workoutId);
                            args.putInt("bucket",week);
                            EvidenceSheet sheet=new EvidenceSheet();
                            sheet.setArguments(args);
                            sheet.show(owner,"review-drill");
                        };
                        metrics(card,data,() -> open.accept(-1));
                        if (!chart) return;
                        if (workoutId==null) weeks(card,data,-1,open);
                        else for (Muscle muscle : data.primary())
                            muscle(card,muscle,data.primary().get(0).groups(),() -> open.accept(-1));
                    });
                });
            }
            @Override public void onViewDetachedFromWindow(View v) {
                gym.state().removeObserver(watch);
                if (task!=null) task.cancel(true);
            }
        });
        return card;
    }

    int dp(int value) { return Math.round(context.getResources().getDisplayMetrics().density*value); }
    LinearLayout row() {
        var v=new LinearLayout(context);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    LinearLayout column() {
        var v=row();
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }
    TextView text(String s,int size,int color,boolean bold) {
        var t=new TextView(context);
        t.setIncludeFontPadding(false);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    GradientDrawable fill(int color,int radius) {
        GradientDrawable g=new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }
    void add(LinearLayout parent,View child,int top) {
        var p=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        p.topMargin=dp(top);
        parent.addView(child,p);
    }
    LinearLayout.LayoutParams flex(int left) {
        var p=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);
        p.leftMargin=dp(left);
        return p;
    }
    static String kg(long grams) {
        return NumberFormat.getNumberInstance(Locale.US).format(BigDecimal.valueOf(grams,3));
    }
    static void tap(View v,String description,Runnable action) {
        v.setContentDescription(description);
        v.setFocusable(true);
        v.setOnClickListener(ignored -> action.run());
    }

    /** Round only for display, leaving raw session totals and averages intact. */
    static long displayedMinutes(double minutes) {
        return Math.max(1L, Math.round(minutes));
    }

    void metrics(LinearLayout parent,EvidenceView view,Runnable sessions) {
        LinearLayout grid=row();
        add(parent,grid,12);
        tile(grid,Integer.toString(view.workouts().size()),"训练场次",sessions);
        tile(grid,view.averageMinutes()==null ? "未知" : Long.toString(displayedMinutes(view.averageMinutes())),
                "分钟 / 场",null);
        if (compact) {
            grid=row();
            add(parent,grid,5);
        }
        String total="—";
        for (Amount a : view.amounts()) if (a.load()==Load.TOTAL)
            total=a.known()==0 ? "未知" : kg(a.gramReps());
        tile(grid,total,"总重 kg",null);
        tile(grid,Integer.toString(view.groups()),"工作组",null);
    }
    private void tile(LinearLayout row,String value,String label,Runnable action) {
        var cell=column();
        cell.setBackground(fill(night ? edge : 0xffedf3ff,12));
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(1),dp(9),dp(1),dp(9));
        cell.setMinimumHeight(dp(60));
        int sp=context.getResources().getConfiguration().screenWidthDp<=360 ? 14 : 16;
        TextView n=text(value,sp,night ? ink : 0xff224682,true);
        n.setGravity(Gravity.CENTER);
        cell.addView(n);
        TextView t=text(label,sp==14 ? 10 : 11,sub,false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0,dp(3),0,0);
        cell.addView(t);
        if (action!=null) tap(cell,label+" "+value+"，查看训练明细",action);
        var lp=flex(row.getChildCount()==0 ? 0 : 5);
        lp.height=MATCH_PARENT;
        row.addView(cell,lp);
    }

    void weeks(LinearLayout parent,EvidenceView view,int focus,IntConsumer pick) {
        var chart=row();
        chart.setGravity(Gravity.BOTTOM);
        add(parent,chart,10);
        var bins=weeks(view);
        int peak=Math.max(1,bins.stream().mapToInt(TrainingStats.Bucket::groups).max().orElse(1));
        for (int i=0;i<bins.size();i++) {
            int pos=i;
            var bin=bins.get(i);
            int groups=bin.groups();
            var cell=column();
            cell.setPadding(dp(3),dp(3),dp(3),dp(3));
            cell.setSelected(focus==i);
            if (focus==i) cell.setBackground(fill(night ? edge : 0xffd4e4ff,14));
            cell.setGravity(Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM);
            String label="第 "+(i+1)+" 周";
            tap(cell,label+"，"+bin.range().start()+" 至 "+bin.range().end()+"，"+groups+" 组",() -> pick.accept(pos));
            var value=text(Integer.toString(groups),12,ink,true);
            value.setGravity(Gravity.CENTER);
            cell.addView(value);
            int[] colors=i==3 ? new int[]{0xff3863cf,0xff729ef5} : new int[]{0xff8faaff,0xffc8deff};
            GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,colors);
            float r=dp(8),s=dp(2);
            gradient.setCornerRadii(new float[]{r,r,r,r,s,s,s,s});
            View bar=new View(context);
            bar.setBackground(gradient);
            var lp=new LinearLayout.LayoutParams(MATCH_PARENT,dp(Math.max(3,Math.round(groups*58f/peak))));
            lp.setMargins(dp(8),dp(3),dp(8),dp(3));
            cell.addView(bar,lp);
            var caption=text(label,12,sub,false);
            caption.setGravity(Gravity.CENTER);
            cell.addView(caption);
            chart.addView(cell,flex(i==0 ? 0 : 10));
        }
    }
    static List<TrainingStats.Bucket> weeks(EvidenceView view) {
        var report=new TrainingStats.Report();
        for (Workout w : view.workouts()) report.heat.merge(w.day(),w.groups(),Integer::sum);
        return TrainingStats.buckets(report,LocalDate.parse(view.range().end()),true);
    }

    void muscle(LinearLayout parent,Muscle muscle,int peak,Runnable action) {
        var row=row();
        row.setMinimumHeight(dp(38));
        row.addView(text(muscle.name(),13,ink,false),dp(55),WRAP_CONTENT);
        var track=row();
        track.setBackground(fill(night ? edge : 0xffe4eafa,8));
        track.setWeightSum(peak);
        var filled=new View(context);
        GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xff4678e8,0xff92baff});
        gradient.setCornerRadius(dp(8));
        filled.setBackground(gradient);
        track.addView(filled,new LinearLayout.LayoutParams(0,dp(8),muscle.groups()));
        row.addView(track,flex(0));
        var n=text(Integer.toString(muscle.groups()),13,ink,true);
        n.setGravity(Gravity.END);
        n.setMinWidth(dp(30));
        row.addView(n);
        tap(row,muscle.name()+" "+muscle.groups()+" 组，查看动作",action);
        add(parent,row,0);
    }
}
