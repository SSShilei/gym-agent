package com.shilei.gym.ui;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.util.stream.Collectors;
import android.view.View;
import android.widget.LinearLayout;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import com.google.android.material.button.MaterialButton;
import androidx.lifecycle.SavedStateHandle;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Typeface;
import com.shilei.gym.R;
import com.shilei.gym.Hub;
import com.shilei.gym.reminder.Reminders;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.databinding.TrainingSetBinding;
import com.shilei.gym.training.*;
import com.shilei.gym.data.State;
import android.widget.EditText;
import android.widget.TextView;
import android.view.Gravity;
import android.text.InputType;
import androidx.navigation.fragment.NavHostFragment;
import java.util.*;
import static com.shilei.gym.training.Training.Time;
import static com.shilei.gym.ui.WorkoutReview.count;

public final class WorkoutFragment extends TrainingPage {
    public static final class Inputs extends androidx.lifecycle.ViewModel {
        final Map<String, String[]> rows = new HashMap<>();
        final Map<String,String> comparisons = new HashMap<>();
        boolean table, logOpen, moreOpen, unitHintShown;
        String openSet;
        private final Set<String> edited=new HashSet<>();
        private String scope;
        private MassUnit unit;
        public Inputs(SavedStateHandle state) {
            Bundle saved=state.get("draft");
            if (saved!=null) {
                scope=saved.getString("scope");
                unit=MassUnit.valueOf(saved.getString("unit","KG"));
                unitHintShown=saved.getBoolean("unitHintShown");
                table=saved.getBoolean("table");
                logOpen=saved.getBoolean("logOpen");
                moreOpen=saved.getBoolean("moreOpen");
                openSet=saved.getString("openSet");
                Bundle fields=saved.getBundle("fields");
                if (fields!=null) for (String id:fields.keySet()) {
                    rows.put(id,fields.getStringArray(id));
                    edited.add(id);
                }
            }
            state.setSavedStateProvider("draft",this::save);
        }
        Bundle save() {
            Bundle draft=new Bundle(), fields=new Bundle();
            draft.putString("scope",scope);
            if (unit!=null) draft.putString("unit",unit.name());
            draft.putBoolean("unitHintShown",unitHintShown);
            draft.putBoolean("table",table);
            draft.putBoolean("logOpen",logOpen);
            draft.putBoolean("moreOpen",moreOpen);
            draft.putString("openSet",openSet);
            // A long table can bind thousands of sets. Save only drafts differing from the snapshot.
            rows.forEach((id,values) -> {
                if (edited.contains(id)) fields.putStringArray(id,values.clone());
            });
            draft.putBundle("fields",fields);
            return draft;
        }
        void bind(State snapshot) {
            Session active=snapshot.active();
            String next=active==null?null:snapshot.dataset+"/"+active.id;
            if (!Objects.equals(next,scope)) {
                rows.clear();
                edited.clear();
                comparisons.clear();
                table=logOpen=moreOpen=unitHintShown=false;
                openSet=null;
                scope=next;
                unit=null;
            }
            Set<String> kept=new HashSet<>();
            if (active!=null) for (Entry e:active.entries) for (SetRow r:e.sets)
                if (r.status==Status.PENDING || Boolean.TRUE.equals(r.withdrawn)) kept.add(key(active,r));
            rows.keySet().retainAll(kept);
            edited.retainAll(kept);
        }
    }
    private Inputs inputs;
    private static String key(Session w, SetRow row) {
        return w.id + "/" + row.id + "/" + row.grams + "/" + row.count;
    }
    private void watch(android.widget.EditText field, String[] values, int index,String key) {
        field.setText(values[index]);
        TextChanges.after(field, value -> { values[index] = value.toString(); inputs.edited.add(key); caption(); });
    }
    private boolean locate = true;

    private record CopySource(Session session,Entry entry,SetRow row) {}

    private static CopySource at(View view,int x,int y,Rect bounds) {
        if (!view.getGlobalVisibleRect(bounds) || !bounds.contains(x,y)) return null;
        if (view instanceof ViewGroup group) {
            for (int i=0;i<group.getChildCount();i++) {
                CopySource source=at(group.getChildAt(i),x,y,bounds);
                if (source!=null) return source;
            }
        }
        return view.getTag() instanceof CopySource source?source:null;
    }

    /** Intercept only intentional horizontal swipes. Typing and vertical scrolling stay native. */
    @Override public void onViewCreated(@NonNull View view,Bundle saved) {
        super.onViewCreated(view,saved);
        Hub.seconds(this).observe(getViewLifecycleOwner(), ignored -> updateRest());
        page.list.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
            private final Rect bounds=new Rect();
            private float x,y;
            private CopySource candidate;

            @Override public boolean onInterceptTouchEvent(@NonNull RecyclerView list,@NonNull MotionEvent event) {
                switch(event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        x=event.getRawX();
                        y=event.getRawY();
                        candidate=at(list,(int)x,(int)y,bounds);
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        if (candidate==null) break;
                        float dx=Math.abs(event.getRawX()-x),dy=Math.abs(event.getRawY()-y);
                        if (dy>dp(24) || list.getScrollState()!=RecyclerView.SCROLL_STATE_IDLE) candidate=null;
                        else if (dx>=dp(64)) {
                            CopySource source=candidate;
                            candidate=null;
                            copy(source);
                            return true;
                        }
                    }
                    default -> candidate=null;
                }
                return false;
            }
        });
    }

    static SetRow copyTarget(SetRow source,boolean actual) {
        if (actual && source.status!=Status.DONE) throw new IllegalArgumentException("请先完成此组");
        return Training.target(actual?source.actualGrams:source.grams,actual?source.actualCount:source.count,
                source.restSeconds,source.warmup);
    }

    private void copy(CopySource source) {
        State seen=data;
        if (page==null || seen==null || seen.active()!=source.session()) {
            toast("训练记录已变化，请重新选择");
            return;
        }
        Entry e=source.entry();
        SetRow r=source.row();
        Editor ui=new Editor(this,e.name+" · 复制一组");
        label(ui.box,"新增待做"+(r.warmup?"热身组":"工作组")+"，沿用 "+r.restSeconds+" 秒休息。不会重复记入实绩。",15,false);
        for (boolean actual:new boolean[]{false,true}) {
            if (actual && r.status!=Status.DONE) continue;
            SetRow next=copyTarget(r,actual);
            String text=(actual?"实绩作为目标":"复制目标")+" · "+sessionAmount(e,next.grams,next.count);
            button(ui.box,text,actual || r.status!=Status.DONE,() -> {
                ui.sheet.dismiss();
                gym.write(seen,s -> Training.addSet(s,source.session().id,e.id,next),saved -> toast("已新增一组待做目标"));
            });
        }
        button(ui.box,"返回训练",false,ui.sheet::dismiss);
        ui.show();
    }

    private void copyAction(LinearLayout box,CopySource source) {
        var copy=button(box,"复制此组",false,() -> copy(source));
        copy.setContentDescription(source.entry().name+" · "+(source.row().warmup?"热身组":"工作组")+" · 复制此组");
        copy.setTag(source);
    }

    private boolean stacked() {
        var config=getResources().getConfiguration();
        return config.screenWidthDp<=360 || config.fontScale>1.2f;
    }
    private String visibleDataset;
    private long visibleVersion;
    private boolean waiting, saving;
    private static final long ACTION_GUARD_MS = 450;
    private long blockUntil;
    private Entry focused;
    private SetRow target;
    private MaterialButton primary;
    private View demonstrationPanel;
    private boolean lastSeconds;
    private boolean compactWidth() { return getResources().getConfiguration().screenWidthDp<=360; }
    private int gutter() { return dp(compactWidth()?10:15); }
    // The shared clock drives all pages. Re-check our visible session on navigation or a write.
    private void updateRest() {
        if (page==null || data==null || primary==null) return;
        Session w=data.active();
        if (w==null || !w.id.equals(id)) return;
        Time now=Time.now(requireContext());
        int left=Training.remaining(w.rest,now);
        boolean rest=left>0 && (target!=null || next(w,focused)!=null);
        if (rest) {
            boolean skew=Workout.checkClock(w.rest,now);
            boolean near=!skew && left<=10;
            if (!waiting || near!=lastSeconds) {
                lastSeconds=near;
                page.rest.setBackgroundResource(near?R.drawable.workout_rest_near:R.drawable.workout_rest_panel);
            }
            int phase=skew?R.string.rest_check:left<=10?R.string.rest_prepare:R.string.rest_phase;
            String label=getString(phase);
            if (!label.contentEquals(page.restPhase.getText())) page.restPhase.setText(label);
            page.clock.setText(Hub.clock(left));
            page.clock.setContentDescription(getString(R.string.rest_clock_read,left/60,left%60));
            page.restRing.setMax(w.rest.seconds);
            page.restRing.setProgressCompat(left,false);
            page.clock.setClickable(skew);
            if (!waiting) updateSound();
        }
        waiting=rest;
        if (demonstrationPanel!=null) demonstrationPanel.setVisibility(rest?View.GONE:View.VISIBLE);
        page.rest.setVisibility(rest?View.VISIBLE:View.GONE);
        page.workoutPrimary.setVisibility(rest?View.GONE:View.VISIBLE);
        primary.setVisibility(rest?View.GONE:View.VISIBLE);
        page.restComplete.setVisibility(!rest && w.rest!=null && target!=null?View.VISIBLE:View.GONE);
    }
    private void updateSound() {
        boolean voice=Reminders.sound(requireContext());
        String label=getString(voice?R.string.rest_voice_on:R.string.rest_voice_off);
        boolean denied=Reminders.notificationsBlocked(requireContext());
        page.restSound.setIconResource(voice?R.drawable.workout_sound:R.drawable.workout_mute);
        page.restSound.setText(denied?label+"\n"+getString(R.string.rest_voice_denied):label);
        page.restSound.setContentDescription(getString(R.string.rest_voice_toggle,page.restSound.getText()));
    }
    @Override public void onResume() {
        super.onResume();
        updateRest();
        if (waiting) updateSound();
    }
    @Override public void onDestroyView() {
        demonstrationPanel=null;
        primary=null;
        focused=null;
        target=null;
        super.onDestroyView();
    }
    private boolean valid(Session session) {
        if (page==null || saving || data==null || session!=data.active()) {
            toast("训练已变化，请重新核对");
            return false;
        }
        return true;
    }
    private void minimize() {
        NavHostFragment.findNavController(this).navigate(R.id.today,null,new androidx.navigation.NavOptions.Builder()
                .setPopUpTo(R.id.today,false).setLaunchSingleTop(true).build());
    }
    @Override protected void render() {
        if (!data.dataset.equals(visibleDataset) || data.version!=visibleVersion) {
            dismissEditors();
            visibleDataset=data.dataset;
            visibleVersion=data.version;
        }
        page.restComplete.setVisibility(View.GONE);
        page.rest.setVisibility(View.GONE);
        page.workoutPrimary.removeAllViews();
        page.workoutPrimary.setVisibility(View.GONE);
        page.workoutProgress.setVisibility(View.GONE);
        page.pageTitle.setVisibility(View.VISIBLE);
        demonstrationPanel=null;
        primary=null;
        waiting=saving=false;
        Session current = data.sessions.stream().filter(w -> w.id.equals(id)).findFirst().orElse(null);
        inputs = new androidx.lifecycle.ViewModelProvider(requireActivity()).get(Inputs.class);
        inputs.bind(data);
        if (inputs.unit==null) inputs.unit=Units.session(requireContext(),inputs.scope);
        if (current == null || current.phase == Phase.ABANDONED) {
            title("训练已结束",true);
            return;
        }
        boolean active = current.phase == Phase.ACTIVE;
        title(active ? "训练中" : "训练详情",true);
        int done = sum(current.entries,Status.DONE);
        int pending = sum(current.entries,Status.PENDING);
        if (active) {
            Units.session(requireContext(),inputs.scope,inputs.unit);
            page.closePage.setVisibility(View.GONE);
            page.pageTitle.setVisibility(View.GONE);
            page.top.setPadding(dp(8),dp(3),dp(8),dp(3));
            page.top.setMinimumHeight(dp(54));
            page.list.setPadding(gutter(),0,gutter(),dp(10));
            page.workoutPrimary.setPadding(gutter(),dp(6),gutter(),dp(10));
            int navSize=compactWidth()?13:14;
            var minimize=button(page.top,getString(R.string.set_minimize),false,this::minimize);
            minimize.setTextSize(navSize);
            minimize.setTextColor(color(R.color.v22_active));
            var progress=label(page.top,"本场 "+done+"/"+sum(current.entries,null)+" 组",navSize,false);
            progress.setTextColor(color(R.color.ink));
            progress.setGravity(Gravity.CENTER);
            progress.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            var end=button(page.top,"结束本场",false,() -> end(current));
            end.setTextSize(navSize);
            end.setTextColor(color(R.color.pink_text));
            page.workoutProgress.setMax(sum(current.entries,null));
            page.workoutProgress.setProgress(done);
            page.workoutProgress.setVisibility(View.VISIBLE);
            focused=current.entries.stream().filter(e -> e.id.equals(current.focusEntryId)).findFirst()
                    .orElseGet(() -> current.entries.stream().filter(e -> e.sets.stream().anyMatch(r -> r.status==Status.PENDING))
                            .findFirst().orElse(current.entries.get(current.entries.size()-1)));
            target=focused.sets.stream().filter(r -> r.id.equals(current.focusSetId) && r.status==Status.PENDING)
                    .findFirst().orElseGet(() -> focused.sets.stream().filter(r -> r.status==Status.PENDING)
                            .findFirst().orElse(null));
            footer(current);
            for(var review:com.shilei.gym.training.CoachFollow.reviewsFor(data,current.day,java.time.Clock.systemDefaultZone())) {
                if(!review.ready() && review.day().equals(current.day)){
                    card(box->label(box,review.summary(),14,false));
                    break;
                }
            }
            if (!inputs.table) {
                focusPage(current,focused,target);
                return;
            }
        } else {
            button(page.top,"删除",false,() -> confirm("删除本场训练？",
                    "实绩会从历史与相关统计中移除。","删除",() ->
                        gym.write(data,s -> Training.deleteHistory(s,id),s -> { if (page != null) back(); })));
        }
        card(box -> {
            label(box,current.day + "    ·    " + done + " 组已完成",18,true);
            label(box,active ? pending + " 组待做    ·    调整只影响本场" :
                    "实际 " + Math.max(1, (current.endedAt-current.startedAt)/60000) + " 分钟    ·    计划版本 "
                            + current.snapshot.revision,14,false);
            if (active) {
                label(box,"左右滑动组标题或点「复制此组」增加待练组。选择要记录的组后，在底部确认。",14,false);
                button(box,"本场重量 · "+editorUnit()+" ⇄ "+editorUnit().other(),false,() -> switchUnit(current));
                button(box,"返回专注",false,() -> { inputs.table=false; top(); });
            }
            if (!active) button(box,"查看开练时的计划",false,() -> original(current.snapshot));
        });
        List<Session> past = Training.history(data);
        int index = 1, next = -1;
        for (Entry e : current.entries) {
            List<Entry> sources=matches(past,current,e);
            List<SetRow> previous=selected(sources,e);
            card(box -> {
                label(box,e.name,19,true);
                label(box,e.equipment + "    ·    " + load(e.load),14,false);
                comparison(box,sources,e);
                if (active) {
                    var actions = line(box);
                    button(actions,"调整本场",false,() -> adjust(e));
                    button(actions,"＋ 增组",false,() -> addSet(e,false));
                    button(actions,"专注此项",false,() -> focus(current,e));
                    if (withdrawn(e)) restoreButton(box,current,e);
                }
            });
            index++;
            int header = index - 1, work = 0;
            for (SetRow r : e.sets) {
                if (next < 0 && r==target) next = index - header <= 2 ? header : index;
                int ordinal = r.warmup ? 0 : ++work;
                SetRow last = ordinal > 0 && ordinal <= previous.size() ? previous.get(ordinal-1) : null;
                card(box -> {
                    set(box,e,r,ordinal,last,sources.size()>1 && previous.isEmpty());
                    if (active) {
                        CopySource source=new CopySource(current,e,r);
                        box.setTag(source);
                        copyAction(box,source);
                    }
                });
                index++;
            }
        }
        if (!active) return;
        if (locate && next > 1) {
            LinearLayoutManager layout = (LinearLayoutManager) page.list.getLayoutManager();
            if (layout != null) layout.scrollToPositionWithOffset(next,0);
        }
        locate = false;
    }

    /** Source rows from repeated exercises in one session must not be flattened into one list. */
    static List<Entry> matches(List<Session> past,Session current,Entry target) {
        String slot=target.slotId!=null?target.slotId:target.sourceId;
        for (Session w:past) {
            if (w.endedAt>current.startedAt || w.id.equals(current.id)) continue;
            List<Entry> found=new ArrayList<>(),same=new ArrayList<>();
            for(Entry e:w.entries) {
                if (!target.exerciseId.equals(e.exerciseId) || target.load!=e.load || target.timed!=e.timed) continue;
                if (e.sets.stream().noneMatch(r -> r.status==Status.DONE && !r.warmup)) continue;
                found.add(e);
                if (slot!=null && slot.equals(e.slotId!=null?e.slotId:e.sourceId)) same.add(e);
            }
            if(!found.isEmpty()) return same.isEmpty()?found:same;
        }
        return Collections.emptyList();
    }

    private static List<SetRow> completed(Entry source) {
        return source.sets.stream().filter(r -> r.status==Status.DONE && !r.warmup).collect(Collectors.toList());
    }

    static List<SetRow> previous(List<Session> past,Session current,Entry target) {
        List<Entry> sources=matches(past,current,target);
        return sources.size()==1?completed(sources.get(0)):Collections.emptyList();
    }

    private List<SetRow> selected(List<Entry> sources,Entry target) {
        if (sources.size()==1) return completed(sources.get(0));
        String chosen=inputs.comparisons.get(target.id);
        for (Entry e:sources) if (e.id.equals(chosen)) return completed(e);
        return Collections.emptyList();
    }

    private void comparison(LinearLayout box,List<Entry> sources,Entry target) {
        if (sources.size()<2) return;
        List<SetRow> rows=selected(sources,target);
        if (!rows.isEmpty()) {
            label(box,"上次  "+rows.stream().map(r -> sessionAmount(target,r.actualGrams,r.actualCount))
                    .collect(Collectors.joining(" / ")),14,false);
        }
        soft(box,rows.isEmpty()?"上次有多项记录 · 选择对比":"更换对比记录",() -> {
            Editor ui=new Editor(this,"选择上次实绩 · "+target.name);
            for (Entry e:sources) {
                String label="第 "+(sources.indexOf(e)+1)+" 项  ·  "+completed(e).stream()
                        .map(r -> sessionAmount(e,r.actualGrams,r.actualCount)).collect(Collectors.joining(" / "));
                button(ui.box,label,e.id.equals(inputs.comparisons.get(target.id)),() -> {
                    inputs.comparisons.put(target.id,e.id);
                    ui.sheet.dismiss();
                    redraw();
                });
            }
            ui.show();
        });
    }
    private void set(LinearLayout box, Entry e, SetRow r, int number, SetRow previous,boolean ambiguous) {
        String group = number == 0 ? "热身" : "第 " + number + " 组";
        TextView heading=label(box, e.name+"  ·  "+group+(r.dropId!=null?"  递减组":e.supersetId!=null?"  超级组":""),16,true);
        if (data.active()!=null && id.equals(data.active().id)) heading.setTag(new CopySource(data.active(),e,r));
        if (r.note!=null && !r.note.isEmpty()) label(box,r.note,14,false);
        label(box,"目标  " + sessionAmount(e,r.grams,r.count) + "    ·    休 " + r.restSeconds + " 秒",14,false);
        if (r.status == Status.SKIPPED) {
            label(box,Boolean.TRUE.equals(r.withdrawn)?"已撤下":"已跳过",15,false);
        } else if (r.status == Status.DONE) {
            if (r.effortScale!=null) label(box,effort(r.effortScale,r.effortHalf),14,false);
            var line = line(box);
            label(line, "实绩  " + sessionAmount(e,r.actualGrams,r.actualCount),16,true)
                    .setTextColor(requireContext().getColor(R.color.accent_green));
            button(line,"纠错",false,() -> PlanFillUi.correct(this,e,r, edit ->
                    gym.write(data,s -> Training.correct(s,id,r.id,edit.row().grams,edit.row().count))))
                    .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        } else {
            if (!r.warmup) label(box, ambiguous?"上次  请选择对比记录":previous == null ? "上次  暂无可比记录" :
                    "上次  " + sessionAmount(e,previous.actualGrams,previous.actualCount),14,false).setTextColor(requireContext().getColor(R.color.pink_text));
            TrainingSetBinding b = TrainingSetBinding.inflate(getLayoutInflater(),box,true);
            if (e.load == Load.BODY) b.weightField.setVisibility(View.GONE);
            b.weightField.setHint(getString(R.string.set_grams,editorUnit()));
            Units.bind(b.weight,editorUnit());
            b.countField.setHint(e.timed ? R.string.set_seconds : R.string.set_reps);
            Session w=data.active();
            String[] values=values(w,r);
            if (stacked()) {
                b.getRoot().setOrientation(LinearLayout.VERTICAL);
                b.weightField.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
                b.countField.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
                b.confirmSet.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
            }
            watch(b.weight, values, 0,key(w,r));
            watch(b.count, values, 1,key(w,r));
            View.OnFocusChangeListener focus = (view, hasFocus) -> {
                if (hasFocus) view.postDelayed(() -> view.requestRectangleOnScreen(
                        new Rect(0,0,view.getWidth(),view.getHeight()),false),300);
            };
            b.weight.setOnFocusChangeListener(focus);
            b.count.setOnFocusChangeListener(focus);
            b.confirmSet.setText(r==target?"当前组":"选中此组");
            b.confirmSet.setEnabled(r!=target);
            b.confirmSet.setOnClickListener(v -> {
                if (valid(w)) {
                    saving=true;
                    locate=true;
                    gym.write(data,s -> Workout.focus(s,id,e.id,r.id));
                }
            });
            extras(box,w,e,r,previous,values,b.weight,b.count,group);
        }
    }
    private void extras(LinearLayout box,Session w,Entry e,SetRow r,SetRow previous,String[] values,
                        EditText weight,EditText count,String group) {
        var extras=line(box);
        if (previous!=null) button(extras,"带入上次",false,() -> {
            Runnable fill=() -> {
                if (weight!=null) weight.setText(editorUnit().edit(previous.actualGrams));
                count.setText(String.valueOf(previous.actualCount));
            };
            if (!values[0].equals(editorUnit().edit(r.grams)) || !values[1].equals(String.valueOf(r.count)))
                confirm("替换已填实绩？","只更新输入框，确认完成后才记录。","带入",fill);
            else fill.run();
        });
        if (!r.warmup) button(extras,values[2]==null?"RIR / RPE":effort(values[2],Integer.parseInt(values[3])),
                false,() -> { inputs.edited.add(key(w,r)); selectEffort(values); });
        button(extras,"组备注",false,() -> note(r.id,r.note));
        var actions = line(box);
        button(actions,"改目标",false,() -> PlanFillUi.single(this,e,r,"确认目标", edit ->
                gym.write(data,s -> Training.editSet(s,id,r.id,edit.row(),edit.recalculate()))));
        if (e.sets.size()>1) soft(box,"移除此组",() -> {
            State seen = data;
            confirm("移除待做组？",e.name+" · "+group+"。原计划和已完成实绩会保留。","移除",
                    () -> gym.write(seen,s -> Workout.removePending(s,id,e.id,r.id)));
        });
        button(actions,"跳过此组",false,() -> {
            locate = true;
            gym.write(data, s -> Training.skip(s,id,r.id));
        });
    }
    private void adjust(Entry e) {
        State seen=data;
        Map<String,Runnable> actions = new LinkedHashMap<>();
        int moving = (int)e.sets.stream().filter(r -> !r.warmup && r.status == Status.PENDING).count();
        if (moving > 0) actions.put("替换剩余工作组",() -> Editor.picker(this,"选择替代动作",x -> {
            Editor ui = new Editor(this,"换为" + x.name);
            demonstration(ui.box,x.id,false);
            label(ui.box,x.instructions,15,false);
            int kept = (int)e.sets.stream().filter(r -> r.status == Status.DONE).count();
            label(ui.box,"保留 " + kept + " 组实绩，转移 " + moving + " 个待做工作组。旧热身待做组将跳过，新负荷留空。",15,true);
            var count = ui.count(x.timed ? "重新确认秒数" : "重新确认次数",x.timed ? 30 : 10,1,x.timed ? 86400 : 10000);
            ui.save("确认替换",() -> {
                int n = Editor.number(count,1,x.timed ? 86400 : 10000);
                locate = true;
                gym.write(seen,s -> Training.swap(s,id,e.id,x.id,n));
            });
        },null,e));
        if (moving > 0) actions.put("查看备选与教练解释", () ->
                com.shilei.gym.assistant.Insights.alternatives(this, data, e));
        actions.put("增加热身组",() -> addSet(e,true));
        if (!inputs.table) actions.put("增加工作组",() -> addSet(e,false));
        Session w=data.active();
        int i=w.entries.indexOf(e);
        if (i>0) actions.put("上移",() -> gym.write(data,s -> Workout.move(s,id,e.id,i-1)));
        if (i+1<w.entries.size()) actions.put("下移",() -> gym.write(data,s -> Workout.move(s,id,e.id,i+1)));
        if (inputs.table) {
            actions.put("添加动作",this::appendExercise);
            actions.put("本场备注",() -> note(null,w.note));
            if (count(e,Status.PENDING)>0) actions.put(skipText(e),() -> remove(w,e));
        }
        optionsSheet(e.name,actions);
    }
    private void addSet(Entry e, boolean warmup) {
        SetRow last = e.sets.get(e.sets.size()-1);
        SetRow value = Training.target(warmup ? null : last.grams,last.count,last.restSeconds,warmup);
        PlanFillUi.single(this,e,value,warmup?"添加热身组":"添加工作组", edit ->
                gym.write(data,s -> Training.addSet(s,id,e.id,edit.row())));
    }
    private void adjustRest(Session w,int delta) {
        Time now=Time.now(requireContext());
        int remaining=Training.remaining(w.rest,now);
        if (!valid(w) || !waiting || remaining==0) return;
        // A double tap can hit a different View when skip and record swap places.
        if (remaining+delta<=0) {
            long tap=android.os.SystemClock.uptimeMillis();
            if (tap<blockUntil) return;
            blockUntil=tap+ACTION_GUARD_MS;
        }
        saving=true;
        gym.write(data,s -> Training.adjustRest(s,id,delta,now));
    }
    private void end(Session w) {
        if (!valid(w)) return;
        State seen=data;
        int done=sum(w.entries,Status.DONE), pending=sum(w.entries,Status.PENDING);
        int work=TrainingStats.completedGroups(w);
        var dialog=track(new com.google.android.material.bottomsheet.BottomSheetDialog(requireContext()));
        var ui=com.shilei.gym.databinding.WorkoutEndBinding.inflate(getLayoutInflater());
        ui.close.setOnClickListener(v -> dialog.dismiss());
        ui.heading.setText(work>0?"核对本场训练":"还没有记录工作组");
        androidx.core.view.ViewCompat.setAccessibilityHeading(ui.heading,true);
        var box=ui.content;
        label(box,"已完成 "+work+" 个工作组",21,true);
        label(box,"待练 "+pending+" 组 · 已跳过 "+sum(w.entries,Status.SKIPPED)+" 组"
                +(done>work?" · 热身 "+(done-work)+" 组":""),13,false);
        for (Entry e:w.entries) {
            var line=line(box);
            line.setMinimumHeight(dp(33));
            String title=identity(w,e);
            label(line,title,14,true);
            var summary=label(line,"完成 "+count(e,Status.DONE)+" / "+e.sets.size()+" 组",13,false);
            summary.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            if (work>0 && count(e,Status.PENDING)>0) {
                var skipped=label(box,"将跳过 "+WorkoutReview.skipped(e),13,false);
                // Show exact indices for ambiguous duplicate names or mixed skipped/unfinished groups.
                if (title.equals(e.name) && count(e,Status.SKIPPED)==0) skipped.setVisibility(View.GONE);
                summary.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,
                        skipped.getVisibility()==View.VISIBLE?R.drawable.workout_up:R.drawable.workout_down,0);
                androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(summary,summary.getTextColors());
                line.setMinimumHeight(dp(48));
                line.setContentDescription(title+" · "+summary.getText()+" · 查看待跳过的组");
                line.setOnClickListener(v -> {
                    boolean expand=skipped.getVisibility()!=View.VISIBLE;
                    skipped.setVisibility(expand?View.VISIBLE:View.GONE);
                    summary.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,
                            expand?R.drawable.workout_up:R.drawable.workout_down,0);
                });
            }
        }
        var divider=new View(requireContext());
        divider.setBackgroundColor(color(R.color.edge));
        box.addView(divider,-1,dp(1));
        gap(divider,5);
        if (work>0) {
            var performed=w.entries.stream().filter(e -> e.sets.stream().anyMatch(TrainingStats::validWorkSet)).collect(Collectors.toList());
            for (Entry e:performed) {
                String prefix=performed.size()>1?identity(w,e)+" · ":"";
                label(box,prefix+WorkoutReview.summary(e,editorUnit()),14,false).setTextColor(color(R.color.ink));
            }
        }
        label(box,work>0?"只保存已完成的 "+done+" 组实绩，其余待练组记为跳过。":
                "放弃后不生成训练历史，已保存的称重会保留。",13,false);
        var back=button(ui.buttons,"返回训练",false,dialog::dismiss);
        tint(back,R.color.fog,R.color.pine);
        Runnable submit=() -> {
            if (!dialog.isShowing()) return;
            dialog.dismiss();
            if (valid(w)) {
                saving=true;
                finish(seen,work>0);
            }
        };
        var finish=work>0?button(ui.buttons,"保存 "+done+" 组并结束",true,submit):
                soft(ui.buttons,"放弃本场",submit);
        if (work>0) main(finish);
        gap(finish,6);
        dialog.setContentView(ui.getRoot());
        var behavior=dialog.getBehavior();
        behavior.setSkipCollapsed(true);
        if (page.getRoot().getHeight()>0) behavior.setMaxHeight(Math.round(page.getRoot().getHeight()*.93f));
        behavior.setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
        var shape=ViewStyles.sheet(requireContext());
        dialog.setOnShowListener(d -> ((View)ui.getRoot().getParent()).setBackground(shape));
        dialog.show();
    }
    private void finish(State seen,boolean complete) {
        Time now = Time.now(requireContext());
        gym.write(seen,s -> {
            if (complete) Training.finish(s,id,true,now);
            else Training.abandon(s,id,now);
        }, s -> {
            if (page == null || !isResumed()) return;
            if (complete) {
                android.os.Bundle args=new android.os.Bundle();
                args.putString("id",id);
                NavHostFragment.findNavController(this).navigate(R.id.report,args,new androidx.navigation.NavOptions.Builder()
                        .setPopUpTo(R.id.workout,true).build());
            } else minimize();
        });
    }
    @Override protected MassUnit editorUnit() {
        return inputs!=null && inputs.unit!=null && data.active()!=null && data.active().id.equals(id)
                ? inputs.unit : Units.training();
    }

    private String sessionAmount(Entry entry,Integer grams,int count) {
        return amount(entry,grams,count,editorUnit());
    }

    private void switchUnit(Session session) {
        if (!valid(session)) return;
        MassUnit old=editorUnit(), next=old.other();
        // Validate every row first. A partially typed number must not leave a mixed-unit table.
        Map<String[],String> converted=new IdentityHashMap<>();
        try {
            for (var row:inputs.rows.values()) if (!row[0].isEmpty())
                converted.put(row,next.format(old.parse(row[0])));
        } catch (IllegalArgumentException invalid) {
            toast("请先完成重量输入，再切换单位");
            return;
        }
        converted.forEach((row,text) -> row[0]=text);
        inputs.unit=next;
        Units.session(requireContext(),inputs.scope,next);
        redraw();
        if (!inputs.unitHintShown && Units.training()!=next) {
            inputs.unitHintShown=true;
            var hint=com.google.android.material.snackbar.Snackbar.make(page.getRoot(),
                    "仅本场使用 "+next,com.google.android.material.snackbar.Snackbar.LENGTH_LONG);
            hint.setAnchorView(page.workoutPrimary);
            hint.setAction("设为默认",v -> {
                if (page!=null && editorUnit()==next && valid(session)) {
                    Units.set(requireContext(),false,next);
                    toast("训练默认单位已设为 "+next);
                }
            });
            hint.show();
        }
    }

    private String[] values(Session session,SetRow row) {
        return inputs.rows.computeIfAbsent(key(session,row),ignore ->
                new String[]{editorUnit().edit(row.grams),String.valueOf(row.count),null,null});
    }
    private void complete(Session session,SetRow row) {
        if (!valid(session) || row!=target || waiting || Training.remaining(session.rest,Time.now(requireContext()))>0
                || android.os.SystemClock.uptimeMillis()<blockUntil) return;
        String[] values=values(session,row);
        Integer grams=values[0].isEmpty()?null:editorUnit().parse(values[0]);
        int count;
        try { count=Integer.parseInt(values[1]); }
        catch (NumberFormatException invalid) { toast("请输入有效次数或秒数"); return; }
        new WindowInsetsControllerCompat(requireActivity().getWindow(),page.getRoot()).hide(WindowInsetsCompat.Type.ime());
        Time now=Time.now(requireContext());
        String scale=values[2];
        Integer effort=scale==null?null:Integer.valueOf(values[3]);
        locate=true;
        saving=true;
        primary.setEnabled(false);
        blockUntil=android.os.SystemClock.uptimeMillis()+ACTION_GUARD_MS;
        gym.write(data,s -> Training.complete(s,id,row.id,grams,count,now,scale,effort));
    }
    private void step(Session w,Entry e,EditText field,int direction) {
        Integer grams=Equipment.step(w.frozenProfile==null?Training.profile(data):w.frozenProfile,
                e.equipment,Editor.grams(field),direction);
        if (grams==null) toast("没有可用档位，可手动输入");
        else field.setText(editorUnit().edit(grams));
    }

    static String effort(String scale,int half) {
        return scale+" "+(scale.equals("RIR") && half==11?"5 以上":half%2==0?String.valueOf(half/2):(half/2)+".5");
    }
    private void selectEffort(String[] values) {
        Map<String,Runnable> choices=new LinkedHashMap<>();
        choices.put("略过",() -> { values[2]=values[3]=null; redraw(); });
        for (String scale:new String[]{"RIR","RPE"}) for (int n=scale.equals("RIR")?0:2;n<=(scale.equals("RIR")?11:20);n++) {
            if ("RIR".equals(scale) && n%2!=0 && n!=11) continue;
            int half=n;
            choices.put(effort(scale,half),() -> { values[2]=scale; values[3]=String.valueOf(half); redraw(); });
        }
        optionsSheet("RIR 剩余次数 · RPE 用力程度",choices);
    }
    private void note(String set,String old) {
        Editor editor=new Editor(this,set==null?"本场备注":"组备注");
        EditText field=editor.field("仅自己可见",old,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        editor.save("保存",() -> {
            String text=Editor.value(field);
            gym.write(data,s -> Workout.note(s,id,set,text));
        });
    }
    private int color(int res) { return requireContext().getColor(res); }
    private void round(View box,int res,int radius) {
        box.setBackground(ViewStyles.round(requireContext(),radius,color(res)));
        box.setClipToOutline(true);
    }
    private void tint(MaterialButton button,int background,int text) {
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setCornerRadius(dp(15));
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color(background)));
        button.setTextColor(color(text));
    }
    private void main(MaterialButton button) {
        button.setTextSize(17);
        button.setMinHeight(dp(51));
        tint(button,R.color.lime,R.color.ink);
    }
    private LinearLayout column(LinearLayout parent) {
        var result=new LinearLayout(requireContext());
        result.setOrientation(LinearLayout.VERTICAL);
        add(parent,result);
        return result;
    }
    private void footer(Session w) {
        page.actions.setOrientation(LinearLayout.VERTICAL);
        if (w.lastSetId!=null) undoBanner(w);
        page.workoutPrimary.setVisibility(View.VISIBLE);
        Entry current=focused;
        SetRow row=target;
        Entry next=next(w,current);
        String text=next==null?"核对本场":"继续练 · "+next.name;
        primary=button(page.workoutPrimary,text,true,() -> {
            if (row!=null) complete(w,row);
            else if (next==null) end(w);
            else focus(w,next);
        });
        main(primary);
        if (row!=null) {
            primary.setId(R.id.record_set);
            caption();
        }
        tint(page.skipRest,R.color.workout_skip,R.color.workout_ink);
        page.skipRest.setOnClickListener(v -> adjustRest(w,-3600));
        page.restSound.setOnClickListener(v -> {
            Reminders.toggleSound(requireContext(),data);
            updateSound();
        });
        page.restSound.setOnLongClickListener(v -> {
            Reminders.settings(this);
            return true;
        });
        boolean narrow=getResources().getConfiguration().screenWidthDp<=320 ||
                getResources().getConfiguration().fontScale>1.2f;
        page.restRing.setIndicatorSize(dp(narrow?42:compactWidth()?58:70));
        page.rest.setClipToOutline(true);
        page.clock.setTextSize(narrow?27:compactWidth()?36:42);
        page.clock.setTypeface(Typeface.create("sans-serif-black",Typeface.NORMAL));
        page.restSound.setTextSize(11);
        page.restSound.setMinWidth(dp(48));
        tint(page.restSound,R.color.workout_adjust,android.R.color.white);
        for (MaterialButton b:new MaterialButton[]{page.minus,page.plus,page.skipRest}) {
            b.setTextSize(compactWidth()?13:14);
            b.setTypeface(Typeface.DEFAULT_BOLD);
        }
        page.clock.setOnClickListener(v -> {
            if(Workout.checkClock(w.rest,Time.now(requireContext())))
                confirm("系统时间已变化","剩余时间仅供参考。确认结束当前休息？","结束休息",() -> adjustRest(w,-3600));
        });
        for (MaterialButton b:new MaterialButton[]{page.minus,page.plus})
            tint(b,R.color.workout_adjust,android.R.color.white);
        page.minus.setOnClickListener(v -> adjustRest(w,-15));
        page.plus.setOnClickListener(v -> adjustRest(w,15));
        updateRest();
    }
    private String amountLabel(Entry e,String weight,String count) {
        String prefix=switch(e.load) {
            case BODY -> "自重";
            case TOTAL -> "";
            default -> load(e.load)+" ";
        };
        return prefix+(e.load==Load.BODY?"":(weight.isEmpty()?"—":weight)+" "+editorUnit())+" × "+
                (count.isEmpty()?"—":count)+(e.timed?" 秒":" 次");
    }
    private void caption() {
        if (page==null || primary==null || target==null || data.active()==null) return;
        String[] drafts=values(data.active(),target);
        String name="记录第 "+(focused.sets.indexOf(target)+1)+" 组"+(target.warmup?"（热身）":"");
        String amount=amountLabel(focused,drafts[0],drafts[1]);
        var caption=new android.text.SpannableString(name+"    "+amount);
        caption.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),name.length(),caption.length(),0);
        if (inputs.table) caption=new android.text.SpannableString(identity(data.active(),focused)+" · "+caption);
        primary.setText(caption);
        primary.setContentDescription(inputs.table?caption:identity(data.active(),focused)+" · "+caption);
    }
    private static String identity(Session w,Entry e) {
        return w.entries.stream().filter(x -> e.name.equals(x.name)).count()==1?e.name:
                "动作 "+(w.entries.indexOf(e)+1)+" · "+e.name;
    }
    private static Entry next(Session w,Entry current) {
        int n=w.entries.size();
        for (int i=1;i<n;i++) {
            Entry candidate=w.entries.get((w.entries.indexOf(current)+i)%n);
            if (count(candidate,Status.PENDING)>0) return candidate;
        }
        return null;
    }
    private EditText stepper(LinearLayout box,Session w,Entry e,SetRow r,boolean weight) {
        String unit=weight?(e.load==Load.TOTAL?"重量":load(e.load))+" "+editorUnit():e.timed?"时间 秒":"次数";
        String object=identity(w,e)+" 第 "+(e.sets.indexOf(r)+1)+" 组 ";
        boolean wide=getResources().getConfiguration().fontScale>1.22;

        var row=line(box);
        row.setPadding(0,dp(4),0,dp(4));
        var caption=label(wide?box:row,unit,wide?14:13,false);
        if (wide) {
            box.removeView(caption);
            box.addView(caption,box.indexOfChild(row));
        }
        if (weight) {
            caption.setText(getString(R.string.weight_switch,unit));
            caption.setMinHeight(dp(48));
            caption.setGravity(Gravity.CENTER_VERTICAL);
            caption.setTextColor(color(R.color.v22_active));
            caption.setContentDescription("本场"+unit+"，切换到 "+editorUnit().other());
            caption.setOnClickListener(v -> switchUnit(w));
        }
        EditText input=new androidx.appcompat.widget.AppCompatEditText(requireContext());
        input.setBackground(null);
        input.setGravity(Gravity.CENTER);
        input.setInputType(InputType.TYPE_CLASS_NUMBER|(weight?InputType.TYPE_NUMBER_FLAG_DECIMAL:0));
        input.setSingleLine(true);
        input.setTextSize(compactWidth()?28:32);
        input.setIncludeFontPadding(false);
        input.setPadding(0,0,0,0);
        input.setTypeface(Typeface.create("sans-serif-black",Typeface.NORMAL));
        input.setTextColor(color(R.color.ink));
        input.setSaveEnabled(false);
        input.setSelectAllOnFocus(true);
        input.setMinHeight(dp(48));
        input.setId(weight?R.id.weight:R.id.count);
        input.setContentDescription(object+unit);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(weight?9:5)});
        if (weight) Units.bind(input,editorUnit());
        watch(input,values(w,r),weight?0:1,key(w,r));
        input.setOnFocusChangeListener((v,hasFocus) -> {
            if (hasFocus) v.postDelayed(() -> v.requestRectangleOnScreen(new Rect(0,0,v.getWidth(),v.getHeight()),false),300);
        });
        for (int dir:new int[]{-1,1}) {
            var action=button(row,dir<0?"−":"＋",false,() -> {
                if (weight) step(w,e,input,dir);
                else {
                    int max=e.timed?86400:10000;
                    int value=Editor.value(input).isEmpty()?0:Editor.number(input,0,max);
                    input.setText(String.valueOf(Math.min(max,Math.max(1,value+dir*(e.timed?5:1)))));
                }
            });
            action.setContentDescription(object+(dir<0?"减少":"增加")+unit);
            action.setTextSize(22);
            action.setPadding(0,0,0,0);
            tint(action,R.color.v22_chip,R.color.v22_active);
            action.setLayoutParams(new LinearLayout.LayoutParams(dp(48),-2));
            if (dir<0) row.addView(input,new LinearLayout.LayoutParams(wide?0:dp(compactWidth()?82:98),-2,wide?1:0));
        }
        return input;
    }
    private void gap(View view,int size) {
        ((ViewGroup.MarginLayoutParams)view.getLayoutParams()).topMargin=dp(size);
    }

    /** Keep the full movement and any user media available through the detail sheet. */
    private void preview(LinearLayout box,Entry entry,Runnable detail) {
        var panel=new android.widget.FrameLayout(requireContext());
        int height=compactWidth()?105:getResources().getConfiguration().screenHeightDp<=740?108:148;
        box.addView(panel,-1,dp(height));
        gap(panel,8);
        demonstrationPanel=panel;
        panel.setVisibility(waiting?View.GONE:View.VISIBLE);
        GradientDrawable background=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{color(R.color.blue_panel),color(R.color.v22_chip),color(R.color.v22_prompt)});
        background.setCornerRadius(dp(20));
        panel.setBackground(background);
        panel.setClipToOutline(true);
        boolean privateArt=data.local("media","exercise/"+entry.exerciseId)!=null;
        if (!privateArt && "bench-press".equals(entry.exerciseId)) {
            var image=new android.widget.ImageView(requireContext());
            image.setImageResource(R.drawable.workout_bench);
            panel.addView(image,-1,-1);
        } else {
            var picture=new LinearLayout(requireContext());
            picture.setOrientation(LinearLayout.VERTICAL);
            panel.addView(picture,-1,-1);
            demonstration(picture,entry.exerciseId,false);
            if (picture.getChildCount()>0) picture.getChildAt(0).getLayoutParams().height=-1;
        }
        panel.setContentDescription(entry.name+" · 查看完整示范");
        panel.setOnClickListener(v -> detail.run());
        var tips=ViewStyles.text(requireContext(),"查看要点 ›",12,true,color(R.color.v22_active));
        round(tips,R.color.card_surface,16);
        tips.setPadding(dp(10),dp(5),dp(10),dp(5));
        var layout=new android.widget.FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.BOTTOM);
        layout.setMargins(0,0,dp(8),dp(7));
        panel.addView(tips,layout);
        if (privateArt) tips.setOnClickListener(v -> detail.run());
    }

    private void focusPage(Session w,Entry e,SetRow r) {
        int pos=w.entries.indexOf(e);
        Exercise exercise=Training.exercises(data).stream().filter(x -> x.id.equals(e.exerciseId)).findFirst().orElse(null);
        String tip=exercise==null || exercise.instructions.isEmpty()?"暂无动作要点":exercise.instructions;
        Runnable detail=() -> {
            Editor ui=new Editor(this,e.name);
            demonstration(ui.box,e.exerciseId,false);
            label(ui.box,exercise==null?e.equipment:exercise.muscle+" · "+e.equipment,14,false);
            label(ui.box,tip,16,false);
            button(ui.box,"返回训练",false,ui.sheet::dismiss);
            ui.show();
        };
        row(frame -> {
            LinearLayout box=new LinearLayout(requireContext());
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(0,dp(8),0,0);
            frame.addView(box,-1,-2);
            var top=line(box);
            var heading=column(top);
            var indexLabel=label(heading,"动作 "+(pos+1)+" / "+w.entries.size(),13,false);
            indexLabel.setPadding(0,0,0,0);
            indexLabel.setIncludeFontPadding(false);
            var exerciseTitle=label(heading,e.name,21,true);
            exerciseTitle.setIncludeFontPadding(false);
            exerciseTitle.setPadding(0,dp(2),0,0);
            var change=button(top,w.entries.size()>1?"切换动作":"动作详情",false,() -> overview(w));
            change.setId(R.id.switch_exercise);
            change.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            tint(change,R.color.v22_chip,R.color.v22_active);
            change.setTextSize(13);
            preview(box,e,detail);
            var card=column(box);
            gap(card,6);
            round(card,R.color.card_surface,20);
            card.setPadding(dp(14),dp(8),dp(14),dp(6));
            if (r!=null) {
                var title=line(card);
                String group="第 "+(e.sets.indexOf(r)+1)+" / "+e.sets.size()+" 组";
                var headingText=label(title,group,17,true);
                headingText.setTag(new CopySource(w,e,r));
                if (!stacked()) headingText.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
                label(title,r.restSeconds==0?"不计时":"休息 "+r.restSeconds+" 秒",14,false).setGravity(Gravity.END);
                var sources=matches(Training.history(data),w,e);
                var last=selected(sources,e);
                int index=(int)e.sets.subList(0,e.sets.indexOf(r)).stream().filter(x -> !x.warmup).count();
                SetRow previous=!r.warmup && index<last.size()?last.get(index):null;
                String goal="目标 "+amountLabel(e,editorUnit().edit(r.grams),String.valueOf(r.count));
                if (previous!=null && sources.size()==1) {
                    String actual="上次 "+sessionAmount(e,previous.actualGrams,previous.actualCount);
                    goal+=(goal.length()+actual.length()>30 || getResources().getConfiguration().fontScale>1.1f?"\n":"   ")+actual;
                }
                label(card,goal,13,false);
                var divider=new View(requireContext());
                divider.setBackgroundColor(color(R.color.edge));
                card.addView(divider,-1,dp(1));
                gap(divider,6);
                comparison(card,sources,e);
                if (r.warmup || r.dropId!=null || e.supersetId!=null)
                    label(card,(r.warmup?"热身组":r.dropId!=null?"递减组":"超级组"),14,false);
                if (r.note!=null && !r.note.isEmpty()) label(card,r.note,14,false);
                String[] draft=values(w,r);
                if (draft[2]!=null) label(card,effort(draft[2],Integer.parseInt(draft[3])),14,false);
                EditText weight=e.load==Load.BODY?null:stepper(card,w,e,r,true);
                if (weight!=null) {
                    TextView conversion=label(card,"",13,false);
                    conversion.setGravity(Gravity.CENTER);
                    MassUnit unit=editorUnit();
                    Runnable refresh=() -> {
                        String equivalent="";
                        try { equivalent="≈ "+unit.convert(Editor.value(weight))+" "+unit.other(); }
                        catch (IllegalArgumentException incomplete) { /* Leave partial input untouched. */ }
                        conversion.setText(equivalent);
                        conversion.setVisibility(equivalent.isEmpty()?View.GONE:View.VISIBLE);
                    };
                    TextChanges.after(weight,ignored -> refresh.run());
                    refresh.run();
                }
                EditText count=stepper(card,w,e,r,false);
                var tools=line(card);
                var addRow=button(tools,"＋ 增组",false,() -> addSet(e,false));
                addRow.setTextColor(color(R.color.v22_active));
                addRow.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                fold(tools,card,"本组设置",r.id.equals(inputs.openSet),open -> inputs.openSet=open?r.id:null,settings -> {
                    copyToNext(settings,w,e,r);
                    copyAction(settings,new CopySource(w,e,r));
                    button(settings,"增加热身组",false,() -> addSet(e,true));
                    extras(settings,w,e,r,previous,draft,weight,count,group);
                    if (weight!=null) button(settings,"重量换算",false,() -> Units.calculator(this,weight));
                    if ("杠铃".equals(e.equipment) && weight!=null) EquipmentUi.plates(this,settings,weight);
                });
            } else {
                label(card,withdrawn(e)?"已跳过剩余组":"该动作已完成",16,true);
                if (withdrawn(e)) restoreButton(card,w,e);
                button(card,"＋ 增组",false,() -> addSet(e,false));
            }
            Entry next=next(w,e);
            if (next!=null) {
                var upcoming=line(box);
                round(upcoming,R.color.card_surface,20);
                gap(upcoming,6);
                upcoming.setMinimumHeight(dp(51));
                upcoming.setPadding(dp(15),0,dp(12),0);
                label(upcoming,"下一动作",13,false).setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
                label(upcoming,identity(w,next),14,true).setGravity(Gravity.CENTER);
                var arrow=new android.widget.ImageView(requireContext());
                arrow.setImageResource(R.drawable.v22_chevron);
                upcoming.addView(arrow,dp(18),dp(18));
                upcoming.setContentDescription("下一动作 "+identity(w,next)+" · 待练 "+count(next,Status.PENDING)+" 组");
                upcoming.setOnClickListener(v -> focus(w,next));
            }
            int done=sum(w.entries,Status.DONE);
            if (done>0) fold(box,box,"已完成 "+done+" 组",inputs.logOpen,open -> inputs.logOpen=open,log -> {
                for (Entry entry:w.entries) for (SetRow row:entry.sets) {
                    if (row.status!=Status.DONE) continue;
                    var source=new CopySource(w,entry,row);
                    int number=entry.sets.indexOf(row)+1;
                    String name=identity(w,entry)+" · 第 "+number+" 组"+(row.warmup?"（热身）":"");
                    label(log,name+"    "+sessionAmount(entry,row.actualGrams,row.actualCount),15,true).setTag(source);
                    var actions=line(log);
                    copyAction(actions,source);
                    var correct=button(actions,"纠错",false,() -> PlanFillUi.correct(this,entry,row,edit ->
                            gym.write(data,s -> Training.correct(s,id,row.id,edit.row().grams,edit.row().count))));
                    correct.setContentDescription(name+" · 纠错");
                }
            });
            fold(box,box,"更多训练操作",inputs.moreOpen,open -> inputs.moreOpen=open,options -> {
                var links=line(options);
                button(links,"全表",false,() -> { inputs.table=true; top(); });
                button(links,"调整本场",false,() -> adjust(e));
                button(options,"添加动作",false,this::appendExercise);
                if (r!=null) {
                    button(options,"调整本组目标",false,() -> PlanFillUi.single(this,e,r,"确认目标",edit ->
                            gym.write(data,s -> Training.editSet(s,id,r.id,edit.row(),edit.recalculate()))));
                    button(options,skipText(e),false,() -> remove(w,e)).setId(R.id.skip_remaining);
                }
                combinations(options,w,e,r,pos);
                if (w.note!=null) label(options,w.note,14,false);
                button(options,"本场备注",false,() -> note(null,w.note));
                button(options,"休息结束提醒",false,() -> Reminders.settings(this));
                compactActions(options);
            });
        });
        if (locate) page.list.scrollToPosition(0);
        locate=false;
    }
    /** Keep all tools reachable without a full-height stack of individual buttons. */
    private void compactActions(LinearLayout options) {
        List<View> actions=new ArrayList<>();
        while (options.getChildCount()>0) {
            View v=options.getChildAt(0);
            options.removeViewAt(0);
            if (v instanceof LinearLayout row) {
                while (row.getChildCount()>0) {
                    actions.add(row.getChildAt(0));
                    row.removeViewAt(0);
                }
            } else actions.add(v);
        }
        var config=getResources().getConfiguration();
        int columns=config.fontScale>1.25f?1:config.screenWidthDp>=360?3:2;
        int used=columns;
        LinearLayout row=options;
        for (View action:actions) {
            if (!(action instanceof MaterialButton b)) {
                options.addView(action,-1,-2);
                used=columns;
                continue;
            }
            int span=Math.min(columns,b.getText().length()>7?2:1);
            if(used+span>columns) {
                row=line(options);
                row.setWeightSum(columns);
                used=0;
            }
            b.setTextSize(13);
            b.setPadding(dp(4),dp(6),dp(4),dp(6));
            tint(b,R.color.fog,R.color.pine);
            var lp=new LinearLayout.LayoutParams(0,-2,span);
            lp.setMargins(dp(3),dp(3),dp(3),dp(3));
            row.addView(b,lp);
            used+=span;
        }
    }
    private void fold(LinearLayout header,LinearLayout parent,String name,boolean expanded,
                      java.util.function.Consumer<Boolean> changed,java.util.function.Consumer<LinearLayout> build) {
        var panel=new LinearLayout(requireContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(10),dp(6),dp(10),dp(8));
        round(panel,R.color.card_surface,16);
        MaterialButton toggle=button(header,name,false,() -> {});
        if (header==parent) {
            toggle.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            toggle.setPadding(dp(16),dp(6),dp(14),dp(6));
            toggle.setTextSize(14);
            tint(toggle,waiting?R.color.fog:R.color.card_surface,R.color.ink);
            toggle.setCornerRadius(dp(20));
            gap(toggle,6);
        } else {
            toggle.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            toggle.setTextColor(color(R.color.v22_active));
        }
        add(parent,panel);
        java.util.function.Consumer<Boolean> display=open -> {
            if (open && panel.getChildCount()==0) build.accept(panel);
            panel.setVisibility(open?View.VISIBLE:View.GONE);
            toggle.setContentDescription(name+(open?" · 已展开，点按收起":" · 已收起，点按展开"));
            toggle.setIconResource(open?R.drawable.workout_up:header==parent?R.drawable.workout_down:R.drawable.v22_chevron);
            toggle.setIconTint(android.content.res.ColorStateList.valueOf(color(R.color.outline)));
            toggle.setIconGravity(MaterialButton.ICON_GRAVITY_END);
            toggle.setIconSize(dp(17));
        };
        display.accept(expanded);
        toggle.setOnClickListener(v -> {
            boolean open=panel.getVisibility()!=View.VISIBLE;
            changed.accept(open);
            display.accept(open);
            if (open) panel.post(() -> panel.requestRectangleOnScreen(
                    new Rect(0,0,panel.getWidth(),Math.min(panel.getHeight(),dp(100))),false));
        });
    }
    /** Copy the current numeric draft only. Never copy a performed status, effort or a private note. */
    private void copyToNext(LinearLayout panel,Session w,Entry e,SetRow source) {
        if (source.warmup || source.dropId!=null) return;
        SetRow nextRow=e.sets.stream().skip(e.sets.indexOf(source)+1L)
                .filter(r -> r.status==Status.PENDING && !r.warmup && r.dropId==null).findFirst().orElse(null);
        if (nextRow==null) return;
        button(panel,"复制到下一组",false,() -> {
            if (!valid(w)) return;
            String[] draft=values(w,source).clone();
            if (!draft[0].isEmpty()) editorUnit().parse(draft[0]);
            int n;
            try { n=Integer.parseInt(draft[1]); }
            catch (NumberFormatException error) { throw new IllegalArgumentException("请填写本组次数或时长"); }
            if (n<1 || n>(e.timed?86400:10000)) throw new IllegalArgumentException("请核对本组次数或时长");
            String number="第 "+(e.sets.indexOf(nextRow)+1)+" 组";
            confirm("复制到"+number+"？",identity(w,e)+" · "+amountLabel(e,draft[0],draft[1])+
                    "。只替换该组输入，不改目标或实绩。","复制",() -> {
                if (!valid(w)) return;
                String[] dest=values(w,nextRow);
                dest[0]=draft[0];
                dest[1]=draft[1];
                inputs.edited.add(key(w,nextRow));
                toast("已填入"+number+"，训练时再确认");
            });
        });
    }
    private void appendExercise() {
        Editor.picker(this,"本场添加",x -> PlanFillUi.create(this,x,PlanFillUi.Destination.SESSION,
                entry -> gym.write(data,s -> Workout.addEntry(s,id,entry))),null);
    }
    private void combinations(LinearLayout box,Session w,Entry e,SetRow r,int pos) {
        State seen=data;
        boolean pending=e.sets.stream().noneMatch(row -> !row.warmup && row.status!=Status.PENDING);
        if (e.supersetId!=null && pending)
            button(box,"解除超级组",false,() -> gym.write(seen,s -> Workout.pair(s,id,e.id,null)));
        else if (pending && pos+1<w.entries.size() && w.entries.get(pos+1).supersetId==null) {
            Entry other=w.entries.get(pos+1);
            button(box,"与下一动作组成超级组",false,() -> confirm("组成超级组？",
                    identity(w,e)+" 和 "+identity(w,other)+" 将交替训练，每轮结束后再休息。原计划保持不变。",
                    "确认组合",() -> gym.write(seen,s -> Workout.pair(s,id,e.id,other.id))));
        }
        if (r==null || r.warmup) return;
        button(box,"增加递减段",false,() -> PlanFillUi.single(this,e,Training.target(r.grams,r.count,r.restSeconds,false),
                "添加递减段",edit -> gym.write(seen,s -> Workout.addDrop(s,id,e.id,r.id,edit.row()))));
        if (r.dropId!=null) button(box,"拆分递减组",false,() ->
                gym.write(seen,s -> Workout.splitDrop(s,id,e.id,r.id)));
    }
    private void focus(Session w,Entry next) {
        if (!valid(w)) return;
        saving=true;
        inputs.table=false;
        locate=true;
        gym.write(data,s -> Workout.focus(s,id,next.id));
    }
    private static boolean withdrawn(Entry e) {
        return e.sets.stream().anyMatch(r -> Boolean.TRUE.equals(r.withdrawn));
    }
    private void overview(Session w) {
        Editor ui=new Editor(this,w.entries.size()>1?"切换动作":"动作详情");
        label(ui.box,"切换时保留本组输入和休息计时。",14,false);
        for (Entry e:w.entries) {
            var item=stacked()?ui.box:line(ui.box);
            var row=button(item,(w.entries.indexOf(e)+1)+" · "+e.name+"\n"+WorkoutReview.counts(e),false,() -> {
                ui.sheet.dismiss();
                focus(w,e);
            });
            row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            if (e==focused) tint(row,R.color.blue_panel,R.color.ink);
            if (withdrawn(e)) restoreButton(item,w,e).setOnClickListener(v -> {
                ui.sheet.dismiss();
                restore(w,e);
            });
        }
        button(ui.box,"查看全表",false,() -> { ui.sheet.dismiss(); inputs.table=true; top(); });
        button(ui.box,"返回训练",false,ui.sheet::dismiss);
        ui.show();
    }
    private MaterialButton restoreButton(LinearLayout box,Session w,Entry e) {
        long rows=e.sets.stream().filter(r -> Boolean.TRUE.equals(r.withdrawn) && r.status==Status.SKIPPED).count();
        var button=button(box,"恢复 "+rows+" 组",false,() -> restore(w,e));
        if (box.getOrientation()==LinearLayout.HORIZONTAL) button.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        button.setContentDescription(identity(w,e)+" · 恢复 "+rows+" 组");
        return button;
    }
    private void restore(Session w,Entry e) {
        if (!valid(w)) return;
        saving=true;
        locate=true;
        gym.write(data,s -> Workout.restore(s,id,e.id));
    }
    private void undoBanner(Session w) {
        if (!Objects.equals(w.undoRevision,w.revision)) return;
        for (Entry e:w.entries) for (SetRow r:e.sets) if (r.id.equals(w.lastSetId) && r.status==Status.DONE) {
            page.actions.setVisibility(View.VISIBLE);
            page.actions.setPadding(gutter(),dp(6),gutter(),dp(6));
            var receipt=line(page.actions);
            round(receipt,R.color.pink_panel,14);
            receipt.setPadding(dp(10),0,dp(4),0);
            String name=identity(w,e)+" 第 "+(e.sets.indexOf(r)+1)+" 组";
            var message=label(receipt,"已记录 · "+name,13,false);
            message.setMaxLines(3);
            message.setEllipsize(android.text.TextUtils.TruncateAt.END);
            message.setTextColor(color(R.color.pink_text));
            message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            var undo=button(receipt,"撤销记录",false,() -> {
                if (!valid(w)) return;
                saving=true;
                locate=true;
                gym.write(data,s -> Workout.undo(s,id,e.id,r.id,w.revision),s -> {
                    if(s.active()==null || !w.id.equals(s.active().id)) return;
                    inputs.edited.add(key(w,r));
                    inputs.rows.put(key(w,r),new String[]{editorUnit().edit(r.actualGrams),String.valueOf(r.actualCount),r.effortScale,
                            r.effortHalf==null?null:r.effortHalf.toString()});
                    redraw();
                });
            });
            undo.setTextSize(13);
            undo.setId(R.id.undo_record);
            undo.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            undo.setTextColor(color(R.color.pink_text));
            undo.setContentDescription("撤销记录 · "+name);
            return;
        }
    }
    private static String skipText(Entry e) {
        return "跳过本动作剩余 "+count(e,Status.PENDING)+" 组";
    }
    private void remove(Session w,Entry e) {
        if (!valid(w)) return;
        int left=count(e,Status.PENDING);
        Editor ui=new Editor(this,"跳过"+identity(w,e)+"剩余 "+left+" 组？");
        label(ui.box,"已记录的 "+count(e,Status.DONE)+" 组会保留。只跳过本场剩余 "+left+
                " 组，不修改计划。本场结束前可在「"+(w.entries.size()>1?"切换动作":"动作详情")+"」中恢复。",16,false);
        var actions=line(ui.box);
        button(actions,"返回训练",false,ui.sheet::dismiss);
        soft(actions,"跳过 "+left+" 组",() -> {
            if (!ui.sheet.isShowing() || !valid(w)) return;
            ui.sheet.dismiss();
            saving=true;
            locate=true;
            gym.write(data,s -> Workout.withdraw(s,id,e.id));
        });
        ui.show();
    }
    private void original(Plan p) {
        Editor ui = new Editor(this, p.day + " · 原计划");
        for (Entry e : p.entries) {
            label(ui.box,e.name,17,true);
            for (SetRow r : e.sets) label(ui.box,(r.warmup ? "热身  " : "工作  ")
                    + sessionAmount(e,r.grams,r.count) + "    休 " + r.restSeconds + " 秒",14,false);
        }
        ui.show();
    }
}
