package com.shilei.gym.ui;

import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Gravity;
import com.shilei.gym.Hub;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.Session;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.stats.TrainingStats.*;
import com.shilei.gym.training.Training;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class HistoryOverview {
    private final HistoryFragment page;
    private final HistoryModel model;

    HistoryOverview(HistoryFragment page, HistoryModel model) {
        this.page = page;
        this.model = model;
    }

    void show(HistoryModel.Data result) {
        Report report = result.current();
        Range selected = result.buckets().stream().map(Bucket::range)
                .filter(r -> r.start().equals(model.filter)).findFirst().orElse(null);
        if (selected == null) model.filter = null;
        page.card(box -> {
            var tabs = page.line(box);
            for (boolean byWeek : new boolean[]{false,true})
                page.button(tabs,byWeek ? "近 4 周" : "近 7 天",model.four==byWeek,() -> {
                    model.four=byWeek;
                    model.filter=null;
                    page.top();
                });
            var stats = page.line(box);
            String time = report.sessions==report.unknownDurations ? "未知" :
                    Long.toString(report.millis/60000);
            for (String metric : new String[]{report.sessions+"\n训练次数",report.groups+"\n工作组",time+"\n训练分钟"})
                page.label(stats,metric,16,true).setGravity(Gravity.CENTER);
            if (report.unknownDurations>0) page.label(box,report.unknownDurations+" 场时长未知，未计入时长",14,false);
            bars(box,result.buckets());
            page.label(box,"工作组数 · 再次点击柱形可取消筛选",14,false);
        });
        List<Session> visible = Training.history(page.data);
        Range scope = selected == null ? result.range() : selected;
        visible.removeIf(w -> !scope.contains(w.day));
        page.card(box -> {
            var head=page.line(box);
            page.label(head,selected==null ? "训练记录" : scope.start().equals(scope.end()) ? scope.start() :
                    scope.start().substring(5)+" 至 "+scope.end().substring(5),17,true);
            if (selected!=null) page.button(head,"全部记录",false,() -> { model.filter=null; page.redraw(); });
            else page.button(head,"查看本机四周统计",false,() -> LocalPanels.evidence(page,null));
            if (visible.isEmpty()) page.label(box,"这段时间没有训练记录",15,false);
        });
        for (Session w : visible) page.card(box -> {
            int count=w.entries.stream().mapToInt(e -> TrainingStats.groups(e,false)).sum();
            String title = w.snapshot==null || w.snapshot.title==null ? "训练" : w.snapshot.title;
            String time = Instant.ofEpochMilli(w.startedAt).atZone(ZoneId.of(w.zone))
                    .format(DateTimeFormatter.ofPattern("HH:mm",Locale.CHINA));
            page.label(box,w.day+"  "+time+" · "+title,17,true);
            String summary=count==0 ? "仅热身" : count+" 个工作组";
            page.label(box,summary+" · "+(w.startedAt<=0 || w.endedAt<w.startedAt ? "时长未知" :
                    HistoryFragment.duration(w.endedAt-w.startedAt)),14,false);
            var row=page.line(box);
            page.button(row,"训练报告",true,() -> page.go(R.id.report,w.day,w.id));
            page.button(row,"实绩与纠错",false,() -> page.go(R.id.workout,w.day,w.id));
            if (count>0) page.button(box,"复盘这场 · "+w.day+" "+time,false,() -> Hub.coach(page,"review",w.day,w.id));
        });
    }

    private void bars(LinearLayout parent,List<Bucket> values) {
        HorizontalScrollView scroller=new HorizontalScrollView(page.requireContext());
        scroller.setFillViewport(true);
        LinearLayout strip=new LinearLayout(page.requireContext());
        strip.setGravity(Gravity.BOTTOM);
        scroller.addView(strip,-2,-2);
        parent.addView(scroller,-1,-2);
        int peak=Math.max(1,values.stream().mapToInt(Bucket::groups).max().orElse(1));
        int index=0;
        for (Bucket bucket : values) {
            String start=bucket.range().start();
            boolean selected=start.equals(model.filter);
            LinearLayout cell=new LinearLayout(page.requireContext());
            cell.setGravity(Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM);
            cell.setOrientation(LinearLayout.VERTICAL);
            var params = new LinearLayout.LayoutParams(page.dp(48),-2,1);
            strip.addView(cell,params);
            cell.setFocusable(true);
            cell.setSelected(selected);
            cell.setContentDescription(start+(model.four ? " 至 "+bucket.range().end() : "")+
                    "，"+bucket.groups()+" 个工作组"+(selected ? "，已筛选" : ""));
            cell.setOnClickListener(v -> { model.filter=selected ? null : start; page.redraw(); });
            var count=page.label(cell,Integer.toString(bucket.groups()),14,true);
            count.setGravity(Gravity.CENTER);
            count.setPadding(0,page.dp(4),0,page.dp(4));
            count.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            GradientDrawable bar=new GradientDrawable();
            bar.setCornerRadius(page.dp(6));
            bar.setColor(page.requireContext().getColor(selected ? R.color.pink_text : R.color.pine));
            bar.setAlpha(selected ? 255 : 150);
            View column=new View(page.requireContext());
            column.setBackground(bar);
            cell.addView(column,page.dp(model.four ? 42 : 28),page.dp(3+Math.round(62f*bucket.groups()/peak)));
            var caption=page.label(cell,model.four ? "第 "+(++index)+" 周" : start.substring(8),14,selected);
            caption.setGravity(Gravity.CENTER);
            caption.setPadding(0,page.dp(4),0,page.dp(4));
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        scroller.post(() -> scroller.fullScroll(View.FOCUS_RIGHT));
    }
}
