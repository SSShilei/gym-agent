package com.shilei.gym.ui;

import android.graphics.Color;
import android.widget.ImageView;
import android.widget.LinearLayout;
import com.shilei.gym.R;

/** Offline demonstration shown when the user has not selected a local photo or video. */
final class ExerciseDiagram {
    private ExerciseDiagram() {}

    static void addTo(LinearLayout box, String id) {
        var context = box.getContext();
        int demo = ExerciseIcon.artwork(id).demo();
        var image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (demo == 0) {
            image.setImageResource(R.drawable.training_track);
            image.setContentDescription("暂无示范，可查看动作要点");
            image.setBackgroundResource(R.drawable.hero_gradient);
        } else {
            image.setImageResource(demo);
            image.setBackground(ViewStyles.round(context, 16, Color.WHITE));
            image.setClipToOutline(true);
            image.setContentDescription("assisted-pull-up".equals(id)
                    ? "辅助引体向上，借用普通引体向上示意图" : "动作示范");
        }
        box.addView(image, -1, ViewStyles.dp(context, demo == 0 ? 84 : 156));
    }
}
