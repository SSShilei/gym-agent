package com.shilei.gym.ui;

import android.content.Context;
import android.graphics.*;
import android.text.InputType;
import android.view.*;
import android.widget.LinearLayout;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

final class LibraryUi {
    private LibraryUi() {}
    private static final String[] REGIONS={"","胸部","背部","肩部","腿部","臀部","手臂","核心"};
    static void render(WeekFragment page,WeekFragment.Planner filter) {
        List<Exercise> results=Equipment.search(page.data,filter.search,filter.muscle,filter.equipment,filter.favorites,filter.recent);
        page.card(box -> {
            box.setPadding(page.dp(12),page.dp(8),page.dp(12),page.dp(6));
            String gear=filter.equipment.isEmpty()?"全部器械":filter.equipment;
            String query=filter.search.isEmpty()?"搜索动作":filter.search;
            var search=PlanSheet.chip(page,box,query+"  ·  "+gear,R.color.fog,R.drawable.v22_chevron,
                    () -> search(page,filter));
            search.setIconGravity(com.google.android.material.button.MaterialButton.ICON_GRAVITY_END);
            search.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            search.setPadding(page.dp(12),0,page.dp(10),0);
            search.setTextSize(14);
            var tabs=page.line(box);
            filter(page,tabs,"收藏",filter.favorites,() -> filter.favorites=!filter.favorites);
            filter(page,tabs,"最近",filter.recent,() -> filter.recent=!filter.recent);
            filter(page,tabs,"肌群图",filter.map,() -> filter.map=!filter.map);
            if (filter.map) {
                page.label(box,"正面与背面 · 点选目标肌群",14,false);
                box.addView(new Regions(page.requireContext(),filter.muscle,m -> { filter.muscle=m; page.top(); }),-1,page.dp(220));
            }
            for(int i=0;i<2;i++) {
                var line=page.line(box);
                for(int j=0;j<4;j++) {
                    String region=REGIONS[4*i+j];
                    filter(page,line,region.isEmpty()?"全部":region,region.equals(filter.muscle),() -> filter.muscle=region);
                }
            }
            var status=page.line(box);
            page.label(status,results.isEmpty()?"暂无匹配动作":"共 "+results.size()+" 个动作",13,false);
            if (filter.favorites || filter.recent || !filter.search.isEmpty() || !filter.equipment.isEmpty() || !filter.muscle.isEmpty())
                PlanSheet.chip(page,status,"重置筛选",0,0,() -> {
                    filter.favorites=filter.recent=false;
                    filter.search=filter.muscle=filter.equipment="";
                    page.top();
                }).setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        });
        for(Exercise exercise:results) page.card(box -> {
            var row=ExerciseRow.card(page,box);
            var name=ExerciseRow.label(page,row,exercise.id,exercise.name,exercise.muscle+" · "+exercise.equipment);
            ExerciseRow.click(page,row,name,false,() -> details(page,exercise));
            boolean fav=page.data.favorites.stream().anyMatch(f -> exercise.id.equals(f.exerciseId));
            var toggle=PlanSheet.chip(page,row,fav?"已收藏":"收藏",fav?R.color.pink_panel:R.color.v22_chip,0,
                    () -> page.gym.write(page.data,s -> Equipment.favorite(s,exercise.id)));
            if (fav) toggle.setTextColor(page.requireContext().getColor(R.color.pink_text));
            toggle.setContentDescription((fav?"取消收藏":"收藏")+exercise.name);
            toggle.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        });
        page.row(frame -> {
            var context=frame.getContext();
            var credit=ViewStyles.text(context,"",12,false,context.getColor(R.color.muted));
            credit.setText(R.string.gymbells_credit);
            credit.setLinkTextColor(context.getColor(R.color.v22_active));
            credit.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            credit.setPadding(page.dp(12),page.dp(8),page.dp(12),page.dp(16));
            frame.addView(credit,-1,-2);
        });
    }

    private static void filter(WeekFragment page,LinearLayout row,String text,boolean selected,Runnable change) {
        var chip=PlanSheet.chip(page,row,text,selected?R.color.v22_chip:0,0,() -> {
            change.run();
            page.top();
        });
        chip.setSelected(selected);
        chip.setTextColor(page.requireContext().getColor(selected?R.color.v22_active:R.color.muted));
    }

    private static void search(WeekFragment page,WeekFragment.Planner filter) {
        Editor ui=new Editor(page,new PlanSheet(page,"筛选动作"));
        var name=ui.field("名称或别名",filter.search,InputType.TYPE_CLASS_TEXT);
        var equipment=new ArrayList<String>();
        equipment.add("全部器械");
        for (Gear gear:Training.profile(page.data).gear) if(gear.enabled) equipment.add(gear.name);
        var selector=ui.choice(ui.box,equipment);
        selector.setSelection(Math.max(0,equipment.indexOf(filter.equipment)));
        ui.save("应用筛选",() -> {
            filter.search=Editor.value(name);
            filter.equipment=selector.getSelectedItemPosition()==0?"":selector.getSelectedItem().toString();
            page.top();
        });
    }

    private static void details(WeekFragment page,Exercise x) {
        PlanSheet ui=new PlanSheet(page,x.name);
        var tags=page.line(ui.box);
        for (String attribute:new String[]{x.muscle,x.equipment,TrainingPage.load(x.load),x.timed?"计时":"计次"}) {
            var tag=page.label(tags,attribute,13,true);
            tag.setGravity(Gravity.CENTER);
            tag.setBackground(ViewStyles.round(page.requireContext(),12,page.requireContext().getColor(R.color.v22_chip)));
            tag.setTextColor(page.requireContext().getColor(R.color.pine));
            ((LinearLayout.LayoutParams)tag.getLayoutParams()).setMarginEnd(page.dp(5));
        }
        tags.setPadding(0,0,0,page.dp(12));
        page.demonstration(ui.box,x.id,false);
        var heading=page.line(ui.box);
        page.label(heading,"动作要点",16,true);
        PlanSheet.chip(page,heading,"管理示范",0,0,() -> {
            var media=new PlanSheet(page,"本地示范 · "+x.name);
            page.demonstration(media.box,x.id,true);
            media.show();
        }).setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        var instructions=page.label(ui.box,x.instructions,15,false);
        instructions.setLineSpacing(page.dp(4),1);
        var history=page.line(ui.box);
        page.label(history,"最近工作组",16,true);
        PlanSheet.chip(page,history,"查看动作趋势",0,R.drawable.v22_chart,() -> {
            ui.sheet.dismiss();
            page.go(R.id.history,page.day,"exercise/"+x.id);
        }).setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        int seen=0;
        for(Session session:Training.history(page.data)) {
            var sets=session.entries.stream().filter(e -> e.exerciseId.equals(x.id) && e.load==x.load && e.timed==x.timed)
                    .flatMap(e -> e.sets.stream().filter(r -> !r.warmup && r.status==Status.DONE)
                            .map(r -> TrainingPage.amount(e,r.actualGrams,r.actualCount))).collect(Collectors.toList());
            if(sets.isEmpty()) continue;
            var summary=new java.util.StringJoiner(" · ");
            for(int i=0;i<sets.size();){
                int end=i+1;
                while(end<sets.size() && sets.get(end).equals(sets.get(i)))end++;
                summary.add(sets.get(i)+(end-i==1?"":" × "+(end-i)+" 组"));
                i=end;
            }
            var row=PlanSheet.chip(page,ui.box,session.day+"\n"+summary,R.color.fog,0,() -> {
                ui.sheet.dismiss();
                page.go(R.id.workout,session.day,session.id);
            });
            row.setGravity(android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL);
            row.setTextColor(page.requireContext().getColor(R.color.ink));
            row.setPadding(page.dp(12),page.dp(10),page.dp(12),page.dp(10));
            if (++seen==4) break;
        }
        if (seen==0) page.label(ui.box,"暂无同口径实绩",15,false);
        Entry origin=Training.entry(page.data,x.id,1,null,1,0);
        String options=Equipment.alternatives(page.data,origin,Collections.emptySet()).stream()
                .filter(e -> e.muscle.equals(x.muscle)).limit(3).map(e -> e.name).collect(Collectors.joining("、"));
        if (!options.isEmpty()) {
            page.label(ui.box,"同部位替代动作",16,true).setPadding(0,page.dp(16),0,page.dp(6));
            page.label(ui.box,options,14,false);
        }
        if (java.time.LocalDate.parse(page.day).isBefore(java.time.LocalDate.now()))
            page.label(ui.footer,"过去的日期只读，请返回更换日期",14,false);
        else PlanSheet.primary(page,ui.footer,"设置目标 · 加入 "+page.day,() -> {
            page.configure(x);
            ui.sheet.dismiss();
        });
        ui.show();
    }

    /** Front and back share region ids with the keyboard-accessible text filters. */
    private static final class Regions extends View {
        private final String active;
        private final Consumer<String> choose;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Map<RectF,String> areas=new LinkedHashMap<>();
        private float scale,dx,dy;
        Regions(Context context,String active,Consumer<String> choose) {
            super(context);
            this.active=active;
            this.choose=choose;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setClickable(true);
            layoutRegions();
        }
        private void area(String id,int x,int y,int width,int height) {
            areas.put(new RectF(x,y,x+width,y+height),id);
        }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            scale=Math.min(getWidth()/228f,getHeight()/203f);
            dx=(getWidth()-228*scale)/2; dy=(getHeight()-203*scale)/2;
            c.translate(dx,dy); c.scale(scale,scale);
            paint.setColor(getContext().getColor(R.color.ink));
            c.drawCircle(55,16,14,paint);
            c.drawCircle(173,16,14,paint);
            for (var entry:areas.entrySet()) {
                boolean match=active.equals(entry.getValue());
                paint.setColor(getContext().getColor(match?R.color.pink_text:R.color.pine));
                paint.setAlpha(match?255:144);
                c.drawRoundRect(entry.getKey(),7,7,paint);
            }
        }
        private void layoutRegions() {
            for(int mid:new int[]{55,173}) {
                area("肩部",mid-36,35,72,14);
                area(mid==55?"胸部":"背部",mid-19,51,38,25);
                area(mid==55?"核心":"背部",mid-17,78,34,25);
                area(mid==55?"核心":"臀部",mid-20,105,40,20);
                for(int sign:new int[]{-1,1}) {
                    int arm=mid+sign*31-8;
                    area("手臂",arm,51,16,36);
                    area("手臂",arm+sign*6,88,14,32);
                    area("腿部",mid+sign*11-10,127,20,34);
                    area("腿部",mid+sign*11-8,163,16,35);
                }
            }
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if(event.getAction()==MotionEvent.ACTION_UP && scale>0) {
                performClick();
                for(var entry:areas.entrySet()) if (entry.getKey().contains((event.getX()-dx)/scale,(event.getY()-dy)/scale)) {
                    choose.accept(entry.getValue()); break;
                }
            }
            return true;
        }
        @Override public boolean performClick() { super.performClick(); return true; }
    }
}
