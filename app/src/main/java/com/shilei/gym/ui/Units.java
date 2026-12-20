package com.shilei.gym.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.EditText;
import android.widget.TextView;
import com.shilei.gym.body.Body;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.Measurement;
import com.shilei.gym.training.MassUnit;
import java.math.BigDecimal;

/** Device preferences only. No reference to the current activity or business dataset. */
public final class Units {
    private Units() {}
    private static volatile MassUnit training = MassUnit.KG, bodyOverride;

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("weight_units", Context.MODE_PRIVATE);
    }
    public static void load(Context context) {
        var p = prefs(context);
        training = MassUnit.valueOf(p.getString("training", "KG"));
        bodyOverride = p.contains("body") ? MassUnit.valueOf(p.getString("body", "KG")) : null;
    }
    static void set(Context context, boolean body, MassUnit unit) {
        prefs(context).edit().putString(body ? "body" : "training", unit == null ? null : unit.name()).apply();
        load(context);
    }
    public static MassUnit training() { return training; }
    public static MassUnit body() { return bodyOverride == null ? training : bodyOverride; }
    static MassUnit session(Context context, String scope) {
        var p=prefs(context);
        return scope != null && scope.equals(p.getString("scope",null))
                ? MassUnit.valueOf(p.getString("session","KG")) : training;
    }
    static void session(Context context, String scope, MassUnit unit) {
        var p=prefs(context);
        if (scope.equals(p.getString("scope",null)) && unit.name().equals(p.getString("session",null))) return;
        p.edit().putString("scope",scope).putString("session",unit.name()).apply();
    }
    public static void clearStaleSession(Context context, String scope) {
        var p=prefs(context);
        if (p.contains("scope") && !java.util.Objects.equals(scope,p.getString("scope",null)))
            p.edit().remove("scope").remove("session").apply();
    }
    static boolean follows() { return bodyOverride == null; }
    public static String symbol(String metric) { return "体重".equals(metric) ? body().toString() : Body.unit(metric); }
    public static BigDecimal display(Measurement m) {
        return "体重".equals(m.metric) ? body().number(m.value) : Body.display(m);
    }
    public static BigDecimal difference(Measurement last, Measurement first) {
        return "体重".equals(last.metric) ? body().number(last.value - first.value) :
                Body.display(last).subtract(Body.display(first));
    }
    static MassUnit unit(EditText input) {
        return input.getTag() instanceof MassUnit u ? u : training;
    }
    static void bind(EditText field, MassUnit unit) { field.setTag(unit); }

    static void toggle(EditText input, TextView control, MassUnit initial, String label) {
        bind(input, initial);
        Runnable refresh = () -> {
            control.setText(input.getContext().getString(R.string.weight_switch,label+" "+unit(input)));
            input.setContentDescription(label + " " + unit(input));
            control.setContentDescription(label + " " + unit(input) + "，切换到 " + unit(input).other());
        };
        refresh.run();
        control.setMinHeight(ViewStyles.dp(input.getContext(),48));
        control.setMinWidth(ViewStyles.dp(input.getContext(),48));
        control.setGravity(android.view.Gravity.CENTER);
        control.setOnClickListener(v -> {
            try {
                MassUnit current = unit(input);
                String raw = input.getText().toString().trim();
                String next = raw.isEmpty() ? "" : current.other().format(current.parse(raw));
                bind(input,current.other());
                refresh.run();
                input.setText(next);
                input.setSelection(input.length());
            } catch (IllegalArgumentException ex) { input.setError(ex.getMessage()); }
        });
    }

    // LocalChanges stores canonical kg summaries for revision checks. Render only its generated load tokens.
    /** Collapse only a complete run of identical changes starting at set one. */
    public static String compactChange(String detail) {
        String[] rows=detail.split("\n");
        int count=0;
        String first=null;
        for(String row:rows) {
            int pos=row.indexOf("组  ");
            if(!row.startsWith("第 ") || pos<0) break;
            if(!row.startsWith("第 "+(count+1)+" 组  "))return detail;
            String values=row.substring(pos+3);
            if(first!=null && !first.equals(values))return detail;
            first=values;
            count++;
        }
        if(count<2)return detail;
        StringBuilder combined=new StringBuilder(count+" 组 · "+first);
        for(int i=count;i<rows.length;i++)combined.append('\n').append(rows[i]);
        return combined.toString();
    }

    public static String changeDetail(String source) {
        if (training == MassUnit.KG) return source;
        var matcher=java.util.regex.Pattern.compile("([0-9]{1,4}(?:\\.[0-9]{1,3})?) kg(?= × )").matcher(source);
        var result=new StringBuffer();
        while (matcher.find()) {
            long grams=new BigDecimal(matcher.group(1)).movePointRight(3).longValueExact();
            matcher.appendReplacement(result,MassUnit.LB.label(grams));
        }
        return matcher.appendTail(result).toString();
    }

    static void calculator(TrainingPage page) {
        calculator(page, null);
    }
    static void calculator(TrainingPage page, EditText destination) {
        Editor dialog = new Editor(page, "重量换算");
        int type = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
        var kg = dialog.field("公斤 kg", "", type);
        var lb = dialog.field("磅 lb", "", type);
        boolean[] writing = {false};
        MassUnit[] source = {MassUnit.KG};
        link(kg, lb, MassUnit.KG, writing, source);
        link(lb, kg, MassUnit.LB, writing, source);
        page.label(dialog.box, "1 lb = 0.45359237 kg · 仅换算，不修改计划和记录", 14, false);
        if (destination == null) {
            dialog.show();
            return;
        }
        MassUnit target = unit(destination);
        (target == MassUnit.KG ? kg : lb).setText(Editor.value(destination));
        dialog.save("填回本组 · " + target, () -> {
            if (!destination.isAttachedToWindow() || unit(destination) != target)
                throw new IllegalArgumentException("本组已更新，请重新打开换算");
            // Parse the edited side directly. Its rounded equivalent is for display only.
            int grams = source[0].parse(Editor.value(source[0] == MassUnit.KG ? kg : lb));
            destination.setText(target.format(grams));
            destination.setSelection(destination.length());
        });
    }
    private static void link(EditText input, EditText output, MassUnit unit, boolean[] writing, MassUnit[] source) {
        TextChanges.after(input, value -> {
            if (writing[0]) return;
            source[0] = unit;
            writing[0] = true;
            try {
                output.setError(null);
                input.setError(null);
                output.setText(value.length() == 0 ? "" : unit.convert(value.toString()));
            } catch (IllegalArgumentException ex) {
                output.setText("");
                input.setError(ex.getMessage());
            } finally { writing[0] = false; }
        });
    }
}
