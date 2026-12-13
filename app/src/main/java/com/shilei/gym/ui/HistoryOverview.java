package com.shilei.gym.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import com.shilei.gym.Hub;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.Session;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.stats.TrainingStats.*;
import com.shilei.gym.training.Training;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Local summary, a selectable date histogram and individually recycled session rows. */
final class HistoryOverview {
    private final HistoryFragment page;
    private final HistoryModel model;
    private final Context context;
    private final int ink, muted, accent, surface, edge;
    private final boolean night, compact;

    HistoryOverview(HistoryFragment page, HistoryModel model) {
        this.page = page;
        this.model = model;
        context = page.requireContext();
        ink = context.getColor(R.color.ink);
        muted = context.getColor(R.color.muted);
        accent = context.getColor(R.color.pine);
        surface = context.getColor(R.color.card_surface);
        edge = context.getColor(R.color.edge);
        night = !context.getResources().getBoolean(R.bool.light_system_bars);
        var config = context.getResources().getConfiguration();
        compact = config.screenWidthDp < 350 || config.fontScale > 1.15f;
    }

    private int dp(int n) { return page.dp(n); }
    private LinearLayout box(boolean horizontal) {
        var group = new LinearLayout(context);
        group.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        group.setGravity(Gravity.CENTER_VERTICAL);
        return group;
    }
    private static LinearLayout.LayoutParams stretch() {
        return new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
    }
    private TextView text(String label, int sp, boolean bold) {
        TextView view = new TextView(context);
        view.setIncludeFontPadding(false);
        view.setText(label);
        view.setTextColor(bold ? ink : muted);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setTextSize(sp);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }
    private ImageView icon(int drawable) {
        ImageView view = new ImageView(context);
        view.setImageResource(drawable);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }
    private GradientDrawable fill(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }
    private void tap(View target, String description, Runnable action) {
        target.setFocusable(true);
        target.setContentDescription(description);
        target.setOnClickListener(v -> {
            if (page.isResumed()) action.run();
        });
        target.setForeground(new RippleDrawable(ColorStateList.valueOf(
                ColorUtils.setAlphaComponent(accent,30)),null,fill(ink,14)));
    }
    private void attach(FrameLayout frame, View content, int bottom) {
        var layout = new FrameLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        layout.bottomMargin = dp(bottom);
        frame.addView(content,layout);
    }

    void header() {
        LinearLayout top = page.page.top;
        LinearLayout titles = box(false);
        titles.setPadding(dp(5),dp(5),0,dp(5));
        TextView heading = text("历史",compact ? 23 : 25,true);
        ViewCompat.setAccessibilityHeading(heading,true);
        titles.addView(heading);
        TextView sub = text("训练趋势与实绩",13,false);
        sub.setPadding(0,dp(2),0,0);
        titles.addView(sub);
        top.addView(titles,stretch());
        FrameLayout action = new FrameLayout(context);
        ImageView sparkle = icon(R.drawable.v22_sparkle);
        sparkle.setPadding(dp(10),dp(10),dp(10),dp(10));
        GradientDrawable ring = fill(surface,22);
        ring.setStroke(dp(1),edge);
        sparkle.setBackground(ring);
        action.addView(sparkle,new FrameLayout.LayoutParams(dp(42),dp(42),Gravity.CENTER));
        top.addView(action,dp(48),dp(48));
        tap(action,"教练分析最近四周",() -> Hub.coach(page,"four",null,null));
    }

    void show(HistoryModel.Data result) {
        Range selected = result.buckets().stream().map(Bucket::range)
                .filter(r -> r.start().equals(model.filter)).findFirst().orElse(null);
        if (selected == null) model.filter = null;
        page.row(frame -> attach(frame,segments(),12));
        page.row(frame -> attach(frame,summary(result),12));
        Range scope = selected == null ? result.range() : selected;
        List<Session> visible = Training.history(page.data);
        visible.removeIf(w -> !scope.contains(w.day));
        Session latest = visible.stream().filter(TrainingStats::validSession).findFirst().orElse(null);
        if (latest != null) page.row(frame -> attach(frame,review(latest,selected != null),9));
        page.row(frame -> {
            LinearLayout head = box(true);
            String name = selected==null ? "训练记录" : scope.start().equals(scope.end()) ? scope.start() :
                    scope.start().substring(5)+" 至 "+scope.end().substring(5);
            TextView label = text(name,16,true);
            ViewCompat.setAccessibilityHeading(label,true);
            head.addView(label,stretch());
            TextView count = text(selected==null ? visible.size()+" 场" : "全部记录",13,false);
            count.setMinHeight(dp(selected==null ? 29 : 48));
            if (selected!=null) {
                count.setTextColor(accent);
                tap(count,"取消筛选，查看全部记录",() -> { model.filter=null; page.redraw(); });
            }
            head.addView(count);
            attach(frame,head,8);
        });
        if (visible.isEmpty()) page.card(box -> {
            page.label(box,"这段时间没有训练记录",16,true);
            if (selected==null) page.button(box,"去计划页",true,
                    () -> Hub.plan(page,LocalDate.now().toString()));
            else page.label(box,"再点选中的柱形，回看整个区间。",14,false);
        });
        for (int i=0; i<visible.size(); i++) {
            Session w=visible.get(i);
            boolean first=i==0,last=i==visible.size()-1;
            page.row(frame -> attach(frame,record(w,first,last),last ? 12 : 0));
        }
        if (!model.shortcuts) page.row(frame -> {
            TextView tools=text("日历、动作及训练报告  ›",14,true);
            tools.setTextColor(accent);
            tools.setMinHeight(dp(48));
            tools.setGravity(Gravity.CENTER);
            tap(tools,"历史工具与四周复盘",() -> { model.shortcuts=true; page.top(); });
            attach(frame,tools,12);
        });
    }

    private LinearLayout segments() {
        LinearLayout strip = box(true);
        strip.setPadding(dp(4),dp(4),dp(4),dp(4));
        strip.setBackground(fill(night ? edge : 0xffe8edf7,16));
        for (boolean weeks : new boolean[]{false,true}) {
            boolean selected = model.four == weeks;
            String title = weeks ? "近 4 周" : "近 7 天";
            TextView option = text(title,14,true);
            option.setGravity(Gravity.CENTER);
            option.setTextColor(selected ? ink : muted);
            option.setMinHeight(dp(36));
            option.setSelected(selected);
            if (selected) {
                option.setBackground(fill(surface,12));
                option.setElevation(dp(1));
            }
            tap(option,title,() -> {
                if (model.four == weeks) return;
                model.four=weeks;
                model.filter=null;
                page.top();
            });
            strip.addView(option,stretch());
        }
        return strip;
    }

    private LinearLayout summary(HistoryModel.Data result) {
        Report report = result.current();
        LinearLayout panel = box(false);
        panel.setBackground(fill(surface,21));
        panel.setPadding(dp(15),dp(17),dp(15),dp(16));
        LinearLayout metrics = box(true);
        metric(metrics, Integer.toString(report.sessions),"训练次数");
        metric(metrics, Integer.toString(report.groups),"工作组");
        String minutes = report.sessions==report.unknownDurations ? "未知" : Long.toString(ReviewCard.displayedMinutes(report.millis/60000d));
        metric(metrics,minutes,"训练分钟");
        panel.addView(metrics,MATCH_PARENT,WRAP_CONTENT);
        if (report.unknownDurations>0)
            panel.addView(text(report.unknownDurations+" 场时长未知，未计入时长",13,false));
        bars(panel,result.buckets());
        panel.addView(text(model.filter==null ? "工作组数 · 点柱形查看对应训练" : "再次点击选中柱形可取消筛选",13,false));
        return panel;
    }

    private void metric(LinearLayout parent,String value,String label) {
        LinearLayout metric = box(false);
        TextView number = text(value,compact ? 18 : 21,true);
        number.setFontFeatureSettings("tnum");
        number.setGravity(Gravity.CENTER);
        metric.addView(number,MATCH_PARENT,WRAP_CONTENT);
        TextView title=text(label,12,false);
        title.setPadding(0,dp(6),0,dp(4));
        title.setGravity(Gravity.CENTER);
        metric.addView(title,MATCH_PARENT,WRAP_CONTENT);
        parent.addView(metric,stretch());
    }

    private void bars(LinearLayout parent,List<Bucket> values) {
        LinearLayout strip = box(true);
        strip.setPadding(0,dp(16),0,dp(6));
        strip.setGravity(Gravity.BOTTOM);
        int peak=Math.max(1,values.stream().mapToInt(Bucket::groups).max().orElse(1));
        int index=0;
        for (Bucket bucket : values) {
            String start = bucket.range().start();
            boolean selected = start.equals(model.filter);
            String date = model.four ? "第 "+(++index)+" 周" : Integer.toString(Integer.parseInt(start.substring(8)));
            LinearLayout cell=box(false);
            cell.setSelected(selected);
            cell.setGravity(Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM);
            cell.setMinimumHeight(dp(123));
            String description = start+(model.four ? " 至 "+bucket.range().end() : "")+
                    "，"+bucket.groups()+" 个工作组"+(selected ? "，已筛选" : "");
            tap(cell,description,() -> { model.filter=selected ? null : start; page.redraw(); });
            int count = bucket.groups();
            TextView value=text(count>0 ? Integer.toString(count) : "",12,true);
            value.setPadding(0,0,0,dp(4));
            value.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            cell.addView(value);
            int color = selected ? (night ? 0xffb4d4ff : 0xff477ada) : (night ? 0xff5678ae : 0xffb9d4ff);
            View column=new View(context);
            column.setBackground(fill(color,7));
            int height = Math.max(4,Math.round(72f*count/peak));
            var shape = new LinearLayout.LayoutParams(model.four ? dp(36) : MATCH_PARENT,dp(height));
            shape.setMargins(dp(4),0,dp(4),0);
            cell.addView(column,shape);
            TextView caption=text(date,13,selected);
            caption.setPadding(0,dp(4),0,0);
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            cell.addView(caption);
            strip.addView(cell,stretch());
        }
        parent.addView(strip,MATCH_PARENT,WRAP_CONTENT);
    }

    private static String title(Session session) {
        if (session.snapshot!=null && session.snapshot.title!=null && !session.snapshot.title.trim().isEmpty())
            return session.snapshot.title;
        return session.entries.isEmpty() ? "训练" : session.entries.get(0).name;
    }
    private static int groups(Session w) {
        return w.entries.stream().mapToInt(e -> TrainingStats.groups(e,false)).sum();
    }
    private static String when(Session w) {
        String day=LocalDate.parse(w.day).format(DateTimeFormatter.ofPattern("M 月 d 日",Locale.CHINA));
        if (w.zone==null || w.startedAt<=0) return day;
        return day+" · "+Instant.ofEpochMilli(w.startedAt).atZone(ZoneId.of(w.zone))
                .format(DateTimeFormatter.ofPattern("HH:mm",Locale.CHINA));
    }
    private LinearLayout caption(String name,String detail,int gap) {
        LinearLayout labels=box(false);
        labels.setPadding(dp(gap),0,dp(6),0);
        labels.addView(text(name,15,true));
        TextView sub=text(detail,12,false);
        sub.setPadding(0,dp(3),0,0);
        labels.addView(sub);
        return labels;
    }
    private View review(Session w,boolean filtered) {
        LinearLayout bar=box(true);
        int pad=compact ? 9 : 11;
        bar.setPadding(dp(pad+2),dp(pad),dp(pad+2),dp(pad));
        int color = night ? 0xff382c47 : 0xfffff1f7;
        var gradient = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{color,surface,surface});
        gradient.setStroke(dp(1),night ? 0xff654563 : 0xfff3e2f0);
        gradient.setCornerRadius(dp(19));
        bar.setBackground(gradient);
        bar.setMinimumHeight(dp(70));
        int bot=dp(compact ? 40 : 48);
        bar.addView(icon(R.drawable.v22_robot),bot,bot);
        String prompt=filtered ? "复盘这场 · "+when(w) : "复盘上次训练";
        String detail=title(w)+" · "+groups(w)+" 个工作组";
        bar.addView(caption(prompt,detail,compact ? 7 : 12),stretch());
        bar.addView(icon(R.drawable.v22_chevron),dp(18),dp(18));
        tap(bar,prompt+"，"+detail+"，"+when(w),() -> Hub.coach(page,"review",w.day,w.id));
        return bar;
    }

    private View record(Session w,boolean first,boolean last) {
        LinearLayout wrap=box(false);
        float top=first ? dp(20) : 0, bottom=last ? dp(20) : 0;
        GradientDrawable shape=fill(surface,0);
        shape.setCornerRadii(new float[]{top,top,top,top,bottom,bottom,bottom,bottom});
        wrap.setBackground(shape);
        wrap.setPadding(dp(13),first ? dp(3) : 0,dp(13),last ? dp(3) : 0);
        if (!first) {
            View divider=new View(context);
            divider.setBackgroundColor(edge);
            wrap.addView(divider,MATCH_PARENT,Math.max(1,dp(1)));
        }
        LinearLayout row=box(true);
        row.setPadding(0,dp(12),0,dp(12));
        ImageView badge=icon(R.drawable.v22_dumbbell);
        badge.setBackground(fill(context.getColor(R.color.blue_panel),14));
        badge.setPadding(dp(10),dp(10),dp(10),dp(10));
        row.addView(badge,dp(40),dp(40));
        int count=groups(w);
        String work=count==0 ? "仅热身" : count+" 组";
        String time=w.startedAt<=0 || w.endedAt<w.startedAt ? "时长未知" :
                ReviewCard.displayedMinutes((w.endedAt-w.startedAt)/60000d)+" 分钟";
        String date=LocalDate.parse(w.day).format(DateTimeFormatter.ofPattern("M 月 d 日",Locale.CHINA));
        row.addView(caption(title(w),date+" · "+work+" · "+time,11),stretch());
        row.addView(icon(R.drawable.v22_chevron),dp(18),dp(18));
        tap(row,title(w)+"，"+when(w)+"，"+work+"，"+time+"，查看训练报告",
                () -> page.go(R.id.report,w.day,w.id));
        wrap.addView(row,MATCH_PARENT,WRAP_CONTENT);
        return wrap;
    }
}
