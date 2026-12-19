package com.shilei.gym.ui;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.shilei.gym.R;
import com.shilei.gym.training.MassUnit;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.databinding.FragmentTrainingPageBinding;
import com.shilei.gym.databinding.TrainingCardBinding;
import com.shilei.gym.training.*;
import com.shilei.gym.body.Body;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;

/** Lifecycle-scoped list for training, plan and history cards. */
public abstract class TrainingPage extends Fragment {
    protected FragmentTrainingPageBinding page;
    protected GymViewModel gym;
    protected State data;
    protected String day;
    protected String id;
    private final List<Dialog> dialogs = new ArrayList<>();
    private final List<Consumer<FrameLayout>> rows = new ArrayList<>();
    private Cards cards;
    private final com.shilei.gym.media.MediaPicker media = new com.shilei.gym.media.MediaPicker(this);

    final void demonstration(LinearLayout parent,String exerciseId,boolean editable) {
        if (!media.show(parent,exerciseId,editable)) ExerciseDiagram.addTo(parent,exerciseId);
    }

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup parent, Bundle saved) {
        page = FragmentTrainingPageBinding.inflate(inflater, parent, false);
        gym = new ViewModelProvider(requireActivity()).get(GymViewModel.class);
        if (day == null) {
            Bundle args = saved == null ? getArguments() : saved;
            day = args == null ? null : args.getString("day");
            id = args == null ? null : args.getString("id");
            if (day == null) day = LocalDate.now().toString();
        }
        page.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        cards = new Cards();
        cards.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        page.list.setItemAnimator(null);
        page.list.setAdapter(cards);
        page.closePage.setOnClickListener(v -> back());
        return page.getRoot();
    }

    @Override public void onViewCreated(@NonNull View view, Bundle saved) {
        gym.state().observe(getViewLifecycleOwner(), snapshot -> {
            data = snapshot;
            redraw();
        });
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("day", day);
        out.putString("id", id);
    }

    protected final void dismissEditors() {
        for (Dialog dialog : new ArrayList<>(dialogs)) dialog.dismiss();
        dialogs.clear();
    }

    @Override public void onDestroyView() {
        dismissEditors();
        page.list.setAdapter(null);
        rows.clear();
        cards = null;
        page = null;
        data = null;
        super.onDestroyView();
    }

    protected abstract void render();

    protected final void redraw() {
        if (page == null || data == null) return;
        page.top.removeViews(2, page.top.getChildCount() - 2);
        int previousSize = rows.size();
        page.actions.removeAllViews();
        page.actions.setVisibility(View.GONE);
        rows.clear();
        render();
        int shared = Math.min(previousSize,rows.size());
        if (shared > 0) cards.notifyItemRangeChanged(0, shared);
        if (previousSize > shared) cards.notifyItemRangeRemoved(shared, previousSize - shared);
        if (rows.size() > shared) cards.notifyItemRangeInserted(shared, rows.size() - shared);
    }

    protected void title(String value, boolean back) {
        page.pageTitle.setText(value);
        page.pageTitle.setTextSize(back ? 20 : 26);
        page.closePage.setVisibility(back ? View.VISIBLE : View.GONE);
    }

    protected void back() { NavHostFragment.findNavController(this).popBackStack(); }
    protected void go(int destination, String date, String record) {
        if (page == null || !isResumed()) return;
        Bundle args = new Bundle();
        args.putString("day", date);
        args.putString("id", record);
        NavHostFragment.findNavController(this).navigate(destination, args);
    }
    protected void start(Plan p) {
        if (!LocalDate.now().toString().equals(p.day)) {
            redraw();
            toast("日期已经变化，请核对今天的计划");
            return;
        }
        begin(p,null);
    }

    protected final void begin(Plan plan,String split) {
        if (data.active()!=null) {
            go(R.id.workout,data.active().day,data.active().id);
            return;
        }
        State seen=data;
        if (split == null && Planning.earlyRotation(seen, plan) != null) {
            Map<String, Runnable> choices = new LinkedHashMap<>();
            choices.put("仅练今天，保留原队列", () -> prepare(seen, plan, null, false));
            choices.put("完成后从所练槽位的下一项继续", () -> prepare(seen, plan, null, true));
            menu("提前训练，是否重排轮换？", choices);
        } else prepare(seen, plan, split, false);
    }

    private void prepare(State seen, Plan plan, String split, boolean reorder) {
        String today=LocalDate.now().toString();
        Consumer<Integer> launch=weight -> {
            Training.Time now=Training.Time.now(requireContext());
            if (!today.equals(LocalDate.now().toString())) { toast("日期已变化，请重新确认"); return; }
            gym.write(seen,s -> {
                if (split==null) Training.start(s,plan,now,weight,reorder);
                else Splits.start(s,split,now,weight);
            },s -> {
                if (s.active()!=null) go(R.id.workout,s.active().day,s.active().id);
            });
        };
        if (!requireContext().getSharedPreferences("appearance",0).getBoolean("weigh",false)
                || !Workout.needsWeight(seen,today)) {
            launch.accept(null);
            return;
        }
        Editor editor=new Editor(this,"开练前称重");
        var values=Body.history(data,"体重");
        Measurement last=values.stream().filter(m -> m.day.compareTo(today)<=0).findFirst().orElse(null);
        MassUnit body = Units.body();
        label(editor.box,last==null ? "仅保存在本机" : last.day+"  ·  上次 "+body.label(last.value)+"，仅供参考",15,false);
        EditText value=editor.weight("体重",null,body);
        var controls=line(editor.box);
        for (int delta : new int[]{-1,1}) button(controls,delta<0 ? "− 0.1":"＋ 0.1",false,() -> {
            var unit=Units.unit(value);
            BigDecimal current=Editor.value(value).isEmpty() ? null : unit.decimal(Editor.value(value));
            if (current==null && last!=null) current=unit.number(last.value);
            if (current==null) { toast("请先填写体重"); return; }
            var next=current.add(BigDecimal.valueOf(delta,1));
            if (next.signum()>0) value.setText(next.stripTrailingZeros().toPlainString());
        });
        button(editor.box,"跳过，直接开练",false,() -> { editor.sheet.dismiss(); launch.accept(null); });
        button(editor.box,"更换训练",false,() -> {
            editor.sheet.dismiss();
            if (split==null) go(R.id.choose,today,null);
        });
        editor.save("保存并开练",() -> {
            Integer weight=Editor.grams(value);
            if (weight==null || weight<=0) throw new IllegalArgumentException("请输入体重或选择跳过");
            launch.accept(weight);
        });
    }

    protected final void top() {
        redraw();
        if (page!=null) page.list.scrollToPosition(0);
    }

    protected final MaterialButton soft(LinearLayout target,String text,Runnable run) {
        var b=button(target,text,true,run);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.pink_panel)));
        b.setTextColor(requireContext().getColor(R.color.pink_text));
        return b;
    }

    protected void row(Consumer<FrameLayout> create) { rows.add(create); }
    protected void card(Consumer<LinearLayout> create) {
        row(frame -> {
            TrainingCardBinding view = TrainingCardBinding.inflate(getLayoutInflater(), frame, false);
            create.accept(view.content);
            frame.addView(view.getRoot());
        });
    }
    protected void moveRow(int from, int to) {
        rows.add(to, rows.remove(from));
        cards.notifyItemMoved(from, to);
    }
    protected void datePicker(Consumer<String> selected) {
        LocalDate d = LocalDate.parse(day);
        track(new DatePickerDialog(requireContext(), (view, y, m, date) ->
                selected.accept(LocalDate.of(y, m + 1, date).toString()), d.getYear(), d.getMonthValue()-1,
                d.getDayOfMonth())).show();
    }

    protected int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    protected TextView label(LinearLayout target, String value, int size, boolean strong) {
        TextView text = new TextView(requireContext());
        text.setText(value);
        text.setTextColor(requireContext().getColor(strong ? R.color.ink : R.color.muted));
        text.setTextSize(size);
        text.setLineSpacing(dp(2), 1);
        if (strong) text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setPadding(0, dp(3), 0, dp(4));
        add(target, text);
        return text;
    }
    protected void add(LinearLayout target, View view) {
        if (target.getOrientation() == LinearLayout.HORIZONTAL && target != page.top)
            target.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
        else target.addView(view, target == page.top ? -2 : -1, -2);
    }
    protected LinearLayout line(LinearLayout parent) {
        LinearLayout box = new LinearLayout(requireContext());
        box.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(box, -1, -2);
        return box;
    }
    protected MaterialButton button(LinearLayout box, String text, boolean primary, Runnable click) {
        int attr = primary ? com.google.android.material.R.attr.materialButtonStyle
                : androidx.appcompat.R.attr.borderlessButtonStyle;
        MaterialButton b = new MaterialButton(requireContext(), null, attr);
        b.setText(text);
        b.setTextSize(14);
        b.setPadding(dp(8), dp(6), dp(8), dp(6));
        b.setMinWidth(dp(48));
        b.setMinimumWidth(dp(48));
        b.setMinHeight(dp(48));
        b.setOnClickListener(v -> perform(click));
        if (box == page.actions) box.setVisibility(View.VISIBLE);
        add(box, b);
        return b;
    }
    protected void toast(String value) {
        if (page != null) Toast.makeText(requireContext(), value, Toast.LENGTH_SHORT).show();
    }
    protected <D extends Dialog> D track(D dialog) {
        dialogs.add(dialog);
        dialog.setOnDismissListener(d -> dialogs.remove(dialog));
        return dialog;
    }
    private void perform(Runnable action) {
        if (page == null) return;
        try { action.run(); } catch (IllegalArgumentException ex) { toast(ex.getMessage()); }
    }
    protected void confirm(String title, String body, String accept, Runnable run) {
        track(new MaterialAlertDialogBuilder(requireContext()).setTitle(title).setMessage(body)
                .setNegativeButton("取消", null).setPositiveButton(accept, (d,i) -> perform(run)).create()).show();
    }
    protected final void optionsSheet(String title,Map<String,Runnable> choices) {
        PlanSheet.options(this,title,choices);
    }
    protected void menu(String title, Map<String,Runnable> choices) {
        String[] names = choices.keySet().toArray(new String[0]);
        track(new MaterialAlertDialogBuilder(requireContext()).setTitle(title)
                .setItems(names, (d,i) -> perform(choices.get(names[i]))).create()).show();
    }

    protected static String load(Load type) {
        return switch (type) {
            case TOTAL -> "总重";
            case EACH -> "单手";
            case EXTRA -> "额外负重";
            case ASSISTED -> "辅助重量";
            case BODY -> "自重";
        };
    }
    protected MassUnit editorUnit() { return Units.training(); }
    protected static String amount(Entry e, Integer grams, int count) {
        return amount(e,grams,count,Units.training());
    }
    protected static String amount(Entry e, Integer grams, int count, MassUnit unit) {
        String weight = e.load == Load.BODY ? "" : (grams == null ? "— " + unit : unit.label(grams)) + " × ";
        return weight + count + (e.timed ? " 秒" : " 次");
    }
    protected static int sum(List<Entry> entries, Status status) {
        int n = 0;
        for (Entry e : entries) for (SetRow r : e.sets) if (status == null || r.status == status) n++;
        return n;
    }
    protected static String duration(State state, Plan p) {
        try { return "约 " + ((Training.estimateSeconds(state, p) + 59) / 60) + " 分钟"; }
        catch (IllegalArgumentException e) { return e.getMessage(); }
    }
    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(FrameLayout frame) { super(frame); }
    }
    private final class Cards extends RecyclerView.Adapter<Holder> {
        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            FrameLayout frame = new FrameLayout(parent.getContext());
            frame.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
            return new Holder(frame);
        }
        @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
            FrameLayout frame = (FrameLayout) holder.itemView;
            frame.removeAllViews();
            rows.get(position).accept(frame);
        }
        @Override public int getItemCount() { return rows.size(); }
    }
}
