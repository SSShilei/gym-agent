package com.shilei.gym.ui;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import com.google.android.material.button.MaterialButton;
import com.shilei.gym.R;
import com.shilei.gym.training.MassUnit;
import java.util.function.BiConsumer;
import static com.shilei.gym.ui.ViewStyles.dp;

/** One editable stepper for target, set, progression and schedule sheets. */
public final class SheetCounter {
    final TextView title;
    final EditText input;
    final MaterialButton minus,plus;

    static EditText field(android.content.Context c,String label,Integer initial,MassUnit unit,int sizeSp) {
        var input=new EditText(c);
        input.setSaveEnabled(false);
        input.setSelectAllOnFocus(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | (unit==null?0:InputType.TYPE_NUMBER_FLAG_DECIMAL));
        if (unit!=null) Units.bind(input,unit);
        input.setText(unit==null?String.valueOf(initial):unit.edit(initial));
        input.setHint("—");
        input.setContentDescription(label);
        input.setTextSize(sizeSp);
        input.setGravity(Gravity.CENTER);
        input.setTypeface(Typeface.DEFAULT_BOLD);
        input.setTextColor(c.getColor(R.color.ink));
        input.setBackground(ViewStyles.round(c,11,c.getColor(R.color.fog)));
        input.setMinHeight(dp(c,48));
        input.setPadding(dp(c,2),dp(c,5),dp(c,2),dp(c,5));
        input.setSingleLine();
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        return input;
    }

    SheetCounter(LinearLayout box,String label,Integer value,MassUnit unit,
                 BiConsumer<EditText,Integer> step) {
        var c=box.getContext();
        var line=new LinearLayout(c);
        line.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(line,-1,-2);
        line.setMinimumHeight(dp(c,52));
        title=ViewStyles.text(c,label,13,false,c.getColor(R.color.muted));
        title.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if (unit!=null) {
            title.setTextColor(c.getColor(R.color.v22_active));
            title.setMinHeight(dp(c,48));
            title.setGravity(Gravity.CENTER_VERTICAL);
        }
        input=field(c,label,value,unit,22);
        minus=new MaterialButton(c);
        minus.setText("−");
        minus.setOnClickListener(v->step.accept(input,-1));
        line.addView(minus);
        line.addView(input,dp(c,unit==null?72:88),-2);
        plus=new MaterialButton(c);
        plus.setText("＋");
        plus.setOnClickListener(v->step.accept(input,1));
        line.addView(plus);
        var colors=new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
                new int[]{c.getColor(R.color.v22_nav),c.getColor(R.color.v22_active)});
        for (var b:new MaterialButton[]{minus,plus}) {
            b.setTextColor(colors);
            b.setMinHeight(dp(c,48));
            b.setCornerRadius(dp(c,14));
            b.setBackgroundTintList(ColorStateList.valueOf(c.getColor(R.color.v22_chip)));
            var lp=new LinearLayout.LayoutParams(dp(c,48),-2);
            lp.setMargins(dp(c,1),0,dp(c,1),0);
            b.setLayoutParams(lp);
            b.setPadding(0,0,0,0);
            b.setTextSize(20);
            b.setInsetTop(dp(c,2));
            b.setInsetBottom(dp(c,2));
        }
        describe();
        if (unit!=null) TextChanges.after(input,ignored -> describe());
    }

    private void describe() {
        minus.setContentDescription("减少"+input.getContentDescription());
        plus.setContentDescription("增加"+input.getContentDescription());
    }

    public static EditText number(LinearLayout box,String label,int initial,int min,int max,int delta) {
        var control=new SheetCounter(box,label,initial,null,(input,direction) -> {
            int value;
            try { value=Editor.value(input).isEmpty()?initial:Editor.number(input,min,max); }
            catch(IllegalArgumentException invalid){input.setError(invalid.getMessage());return;}
            input.setText(String.valueOf(Math.min(max,Math.max(min,value+direction*delta))));
        });
        Runnable bounds=() -> {
            String text=Editor.value(control.input);
            control.minus.setEnabled(!String.valueOf(min).equals(text));
            control.plus.setEnabled(!String.valueOf(max).equals(text));
        };
        TextChanges.after(control.input,ignored -> bounds.run());
        bounds.run();
        return control.input;
    }
}
