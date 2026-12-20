package com.shilei.gym.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.shilei.gym.R;
import java.util.Map;

/** Plan menus and editors: the body scrolls independently of the close and save controls. */
final class PlanSheet {
    final BottomSheetDialog sheet;
    final LinearLayout box,footer,pinned;
    final androidx.core.widget.NestedScrollView scroll;

    PlanSheet(TrainingPage page,String title) { this(page,title,false); }

    PlanSheet(TrainingPage page,String title,boolean stableHeight) {
        var c=page.requireContext();
        sheet=page.track(new BottomSheetDialog(c));
        var root=new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        var handle=new View(c);
        handle.setBackground(ViewStyles.round(c,4,c.getColor(R.color.edge)));
        var handleSize=new LinearLayout.LayoutParams(page.dp(40),page.dp(4));
        handleSize.gravity=Gravity.CENTER_HORIZONTAL;
        handleSize.topMargin=page.dp(10);
        root.addView(handle,handleSize);
        var header=page.line(root);
        header.setPadding(page.dp(20),0,page.dp(10),0);
        var heading=page.label(header,title,18,true);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading,true);
        var close=chip(page,header,"",0,R.drawable.plan22_close,sheet::dismiss);
        close.setContentDescription("关闭");
        close.setLayoutParams(new LinearLayout.LayoutParams(page.dp(48),-2));
        close.setIconPadding(0);
        close.setIconTint(ColorStateList.valueOf(c.getColor(R.color.ink)));
        pinned=new LinearLayout(c);
        pinned.setOrientation(LinearLayout.VERTICAL);
        root.addView(pinned,-1,-2);
        scroll=new androidx.core.widget.NestedScrollView(c);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));
        box=new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad=page.dp(c.getResources().getConfiguration().screenWidthDp<=360?13:18);
        box.setPadding(pad,page.dp(4),pad,page.dp(12));
        scroll.addView(box,-1,-2);
        footer=new LinearLayout(c);
        footer.setOrientation(LinearLayout.VERTICAL);
        root.addView(footer,-1,-2);
        footer.setPadding(page.dp(10),0,page.dp(10),page.dp(4));
        if (stableHeight) sheet.setContentView(root,new ViewGroup.LayoutParams(-1,-1));
        else sheet.setContentView(root);
        var behavior=sheet.getBehavior();
        behavior.setSkipCollapsed(true);
        if (stableHeight) {
            // The header owns the dismiss gesture. Pulling the results back to the
            // first row must not drag the container into its intermediate position.
            behavior.setDraggableOnNestedScroll(false);
            behavior.setPeekHeight(c.getResources().getDisplayMetrics().heightPixels);
        }
        behavior.setMaxHeight(Math.round(c.getResources().getDisplayMetrics().heightPixels*.93f));
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        var surface=(View)root.getParent();
        if (stableHeight) {
            // BottomSheetDialog wraps content in a separate, wrap-content FrameLayout.
            // Size that frame too so filtering down to zero rows cannot shrink the sheet.
            var params=surface.getLayoutParams();
            params.height=ViewGroup.LayoutParams.MATCH_PARENT;
            surface.setLayoutParams(params);
        }
        GradientDrawable background=ViewStyles.sheet(c);
        // Material applies its tonal surface when the behavior first attaches.
        // Paint the content too, so light and night palettes match the plan cards.
        root.setBackground(background);
        sheet.setOnShowListener(dialog -> surface.setBackground(
                background.getConstantState().newDrawable().mutate()));
        if (sheet.getWindow()!=null)
            sheet.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    void show() { sheet.show(); }

    static MaterialButton chip(TrainingPage page,LinearLayout box,String text,int color,int icon,Runnable action) {
        var b=page.button(box,text,false,action);
        b.setBackgroundTintList(ColorStateList.valueOf(color==0?Color.TRANSPARENT:b.getContext().getColor(color)));
        b.setTextColor(b.getContext().getColor(R.color.v22_active));
        b.setCornerRadius(page.dp(14));
        b.setTextSize(13);
        b.setLetterSpacing(0);
        b.setIncludeFontPadding(false);
        b.setPadding(page.dp(7),page.dp(5),page.dp(7),page.dp(5));
        b.setMinHeight(page.dp(48));
        b.setMinimumHeight(page.dp(48));
        b.setInsetTop(page.dp(4));
        b.setInsetBottom(page.dp(4));
        if (icon!=0) {
            b.setIconResource(icon);
            b.setIconSize(page.dp(20));
            b.setIconTint(b.getTextColors());
            b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
            b.setIconPadding(page.dp(5));
        }
        return b;
    }

    static MaterialButton primary(TrainingPage page,LinearLayout box,String text,Runnable action) {
        var button=page.button(box,text,true,action);
        button.setBackgroundTintList(ColorStateList.valueOf(button.getContext().getColor(R.color.v22_primary)));
        button.setTextColor(Color.WHITE);
        button.setCornerRadius(page.dp(16));
        button.setLetterSpacing(0);
        button.setMinHeight(page.dp(52));
        button.setMinimumHeight(page.dp(52));
        button.setInsetTop(page.dp(3));
        button.setInsetBottom(page.dp(3));
        return button;
    }

    static void options(TrainingPage page,String title,Map<String,Runnable> actions) {
        var ui=new PlanSheet(page,title);
        actions.forEach((name,action) -> {
            var b=chip(page,ui.box,name,R.color.fog,0,() -> {
                ui.sheet.dismiss();
                action.run();
            });
            b.setMinHeight(page.dp(56));
            b.setTextColor(page.requireContext().getColor(R.color.ink));
            b.setTextSize(15);
            b.setPadding(page.dp(14),page.dp(8),page.dp(10),page.dp(8));
            b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            b.setIconGravity(MaterialButton.ICON_GRAVITY_END);
            b.setIconResource(R.drawable.v22_chevron);
            b.setIconSize(page.dp(18));
            b.setIconTint(ColorStateList.valueOf(page.requireContext().getColor(R.color.v22_nav)));
        });
        ui.show();
    }
}
