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
    private static final String[] REGIONS={"胸部","背部","肩部","腿部","臀部","手臂","核心",""};
    static void render(WeekFragment page,WeekFragment.Planner filter) {
        List<Exercise> results=Equipment.search(page.data,filter.search,filter.muscle,filter.equipment,filter.favorites,filter.recent);
        page.card(box -> {
            var tabs=page.line(box);
            page.button(tabs,"收藏",filter.favorites,() -> { filter.favorites=!filter.favorites; page.top(); });
            page.button(tabs,"最近",filter.recent,() -> { filter.recent=!filter.recent; page.top(); });
            page.button(tabs,"肌群图",filter.map,() -> { filter.map=!filter.map; page.top(); });
            if (filter.map) {
                page.label(box,"正面与背面 · 点选目标肌群",14,false);
                box.addView(new Regions(page.requireContext(),filter.muscle,m -> { filter.muscle=m; page.top(); }),-1,page.dp(220));
            }
            for(int i=0;i<2;i++) {
                var line=page.line(box);
                for(int j=0;j<4;j++) {
                    String region=REGIONS[4*i+j];
                    var b=page.button(line,region.isEmpty()?"全部":region,region.equals(filter.muscle),
                            () -> { filter.muscle=region; page.top(); });
                    b.setPadding(0,0,0,0);
                }
            }
            page.button(box,"搜索与器械  ·  "+(filter.equipment.isEmpty()?"全部器械":filter.equipment)+"  "+filter.search,
                    false,() -> {
                Editor ui=new Editor(page,"筛选动作");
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
            });
            page.label(box,results.isEmpty()?"无匹配动作，请检查筛选或器械设置。":"可用 "+results.size()+" 项",14,false);
        });
        for(Exercise exercise:results) page.card(box -> {
            box.setPadding(page.dp(12),page.dp(8),page.dp(10),page.dp(8));
            var row=page.line(box);
            var name=page.label(row,exercise.name+"\n"+exercise.muscle+" · "+exercise.equipment,15,true);
            name.setMinHeight(page.dp(54));
            name.setOnClickListener(v -> details(page,exercise));
            boolean fav=page.data.favorites.stream().anyMatch(f -> exercise.id.equals(f.exerciseId));
            page.button(row,fav?"已收藏":"收藏",fav,() -> page.gym.write(page.data,s -> Equipment.favorite(s,exercise.id)))
                    .setLayoutParams(new LinearLayout.LayoutParams(page.dp(84),-2));
        });
    }
    private static void details(WeekFragment page,Exercise x) {
        Editor ui=new Editor(page,x.name);
        page.demonstration(ui.box,x.id,true);
        page.label(ui.box,x.muscle+" · "+x.equipment+" · "+TrainingPage.load(x.load),15,true);
        page.label(ui.box,x.instructions,16,false);
        page.button(ui.box,"查看动作趋势",false,() -> {
            ui.sheet.dismiss();
            page.go(R.id.history,page.day,"exercise/"+x.id);
        });
        page.label(ui.box,"最近工作组",17,true);
        int seen=0;
        for(Session session:Training.history(page.data)) {
            String list=session.entries.stream().filter(e -> e.exerciseId.equals(x.id) && e.load==x.load && e.timed==x.timed)
                    .flatMap(e -> e.sets.stream().filter(r -> !r.warmup && r.status==Status.DONE)
                            .map(r -> TrainingPage.amount(e,r.actualGrams,r.actualCount))).collect(Collectors.joining(" · "));
            if(list.isEmpty()) continue;
            page.button(ui.box,session.day+"  "+list,false,() -> { ui.sheet.dismiss(); page.go(R.id.workout,session.day,session.id); });
            if (++seen==4) break;
        }
        if (seen==0) page.label(ui.box,"暂无同口径实绩",15,false);
        Entry origin=Training.entry(page.data,x.id,1,null,1,0);
        String options=Equipment.alternatives(page.data,origin,Collections.emptySet()).stream()
                .filter(e -> e.muscle.equals(x.muscle)).limit(3).map(e -> e.name).collect(Collectors.joining("、"));
        if (!options.isEmpty()) page.label(ui.box,"可替代  ·  "+options,15,false);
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
