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

/** One editable stepper for target, set, progression and schedule sheets. */
final class SheetCounter {
    final TextView title;
    final EditText input;
    final MaterialButton minus,plus;

    static EditText field(TrainingPage page,String label,Integer initial,MassUnit unit,int sizeSp) {
        var c=page.requireContext();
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
        input.setMinHeight(page.dp(48));
        input.setPadding(page.dp(2),page.dp(5),page.dp(2),page.dp(5));
        input.setSingleLine();
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        return input;
    }

    SheetCounter(TrainingPage page,LinearLayout box,String label,Integer value,MassUnit unit,
                 BiConsumer<EditText,Integer> step) {
        LinearLayout line=page.line(box);
        line.setMinimumHeight(page.dp(52));
        title=page.label(line,label,13,false);
        if (unit!=null) {
            title.setTextColor(page.requireContext().getColor(R.color.v22_active));
            title.setMinHeight(page.dp(48));
            title.setGravity(Gravity.CENTER_VERTICAL);
        }
        input=field(page,label,value,unit,22);
        minus=PlanSheet.chip(page,line,"−",R.color.v22_chip,0,() -> step.accept(input,-1));
        line.addView(input,page.dp(unit==null?72:88),-2);
        plus=PlanSheet.chip(page,line,"＋",R.color.v22_chip,0,() -> step.accept(input,1));
        var c=box.getContext();
        var colors=new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
                new int[]{c.getColor(R.color.v22_nav),c.getColor(R.color.v22_active)});
        for (var b:new MaterialButton[]{minus,plus}) {
            b.setTextColor(colors);
            var lp=new LinearLayout.LayoutParams(page.dp(48),-2);
            lp.setMargins(page.dp(1),0,page.dp(1),0);
            b.setLayoutParams(lp);
            b.setPadding(0,0,0,0);
            b.setTextSize(20);
            b.setInsetTop(page.dp(2));
            b.setInsetBottom(page.dp(2));
        }
        describe();
        if (unit!=null) TextChanges.after(input,ignored -> describe());
    }

    private void describe() {
        minus.setContentDescription("减少"+input.getContentDescription());
        plus.setContentDescription("增加"+input.getContentDescription());
    }

    static EditText number(TrainingPage page,LinearLayout box,String label,int initial,int min,int max,int delta) {
        var control=new SheetCounter(page,box,label,initial,null,(input,direction) -> {
            int value=Editor.value(input).isEmpty()?initial:Editor.number(input,min,max);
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
