package com.shilei.gym.ui;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import com.shilei.gym.R;
import android.widget.LinearLayout;
import java.util.*;

/** Original side-view schematics. Coordinates are in a 140 × 108 panel. */
final class ExerciseDiagram extends View {
    // Head, shoulder, hip, knee, ankle, toe, elbow, hand.
    private static final int[] STAND = {73,13,72,29,71,57,71,76,71,96,83,96,75,47,76,61};
    private static final Map<String,int[][]> POSES = new HashMap<>();
    static {
        POSES.put("air-squat", new int[][] {STAND,
                {72,32,65,46,49,74,79,74,71,96,83,96,86,44,104,43}});
        POSES.put("wall-sit", new int[][] {
                {40,30,38,45,38,74,70,74,70,96,82,96,49,61,64,70}});
        POSES.put("push-up", new int[][] {
                {18,45,34,50,66,63,92,73,117,85,116,96,35,73,34,96},
                {14,69,31,73,66,78,92,82,117,86,116,96,48,85,32,96}});
        POSES.put("plank", new int[][] {
                {21,66,37,70,70,76,94,81,118,86,116,96,37,96,15,96}});
        POSES.put("bridge", new int[][] {
                {15,89,31,91,69,91,92,66,108,96,119,96,49,94,66,96},
                {15,89,31,91,63,74,91,60,92,96,104,96,49,94,66,96}});
        POSES.put("leg-raise", new int[][] {
                {15,89,31,91,68,92,93,87,119,82,125,75,49,94,66,96},
                {15,89,31,91,68,92,70,64,72,37,81,34,49,94,66,96}});
        POSES.put("bench-press", new int[][] {
                {17,62,34,64,73,64,103,67,102,96,114,96,35,43,35,22},
                {17,62,34,64,73,64,103,67,102,96,114,96,51,71,51,51}});
        POSES.put("dumbbell-curl", new int[][] {STAND,
                {73,13,72,29,71,57,71,76,71,96,83,96,75,47,88,30}});
        POSES.put("squat",new int[][] {{73,13,72,29,71,57,71,76,71,96,83,96,60,46,68,27},
                {75,30,65,45,49,74,79,74,71,96,83,96,52,61,61,41}});
        POSES.put("calf-raise",new int[][] {STAND,{73,9,72,25,71,53,71,72,71,90,83,96,75,43,76,57}});
        POSES.put("barbell-row",new int[][] {
                {103,27,92,39,60,58,71,76,70,96,81,96,92,58,92,77},
                {103,27,92,39,60,58,71,76,70,96,81,96,72,31,80,51}});
        POSES.put("deadlift",new int[][] {
                {96,41,85,52,52,70,82,77,76,96,88,96,85,70,85,88}, STAND});
        POSES.put("romanian-deadlift",new int[][] {STAND,
                {105,35,92,44,58,58,72,76,70,96,82,96,91,61,89,78}});
        POSES.put("triceps-extension",new int[][] {
                {68,44,67,59,66,86,87,87,89,97,98,97,63,38,46,51},
                {68,44,67,59,66,86,87,87,89,97,98,97,63,38,63,17}});
        POSES.put("overhead-press",new int[][] {
                {68,44,67,59,66,86,87,87,89,97,98,97,84,73,85,53},
                {68,44,67,59,66,86,87,87,89,97,98,97,72,38,74,17}});
        POSES.put("lat-pulldown",new int[][] {
                {66,38,65,52,62,77,90,77,90,96,102,96,73,32,77,12},
                {58,39,60,54,62,77,90,77,90,96,102,96,66,74,76,55}});
        POSES.put("leg-extension",new int[][] {
                {54,30,54,45,54,73,82,73,82,96,94,96,60,63,59,77},
                {54,30,54,45,54,73,82,73,105,73,105,61,60,63,59,77}});
        POSES.put("lunge",new int[][] {STAND,{78,32,77,47,76,74,103,74,103,96,115,96,78,65,79,80}});
        POSES.put("pushdown",new int[][] {
                {64,13,63,29,62,57,62,76,62,96,74,96,68,47,84,35},
                {64,13,63,29,62,57,62,76,62,96,74,96,68,47,72,66}});
        POSES.put("face-pull",new int[][] {
                {64,13,63,29,62,57,62,76,62,96,74,96,83,26,103,23},
                {64,13,63,29,62,57,62,76,62,96,74,96,54,30,73,15}});
        POSES.put("straight-pulldown",new int[][] {
                {78,23,70,36,52,60,63,77,60,96,72,96,89,27,106,17},
                {78,23,70,36,52,60,63,77,60,96,72,96,72,56,66,75}});
        POSES.put("front-raise", new int[][] {STAND,
                {73,13,72,29,71,57,71,76,71,96,83,96,93,30,112,29}});
    }

    static void addTo(LinearLayout box, String id) {
        if (!POSES.containsKey(id)) {
            android.widget.ImageView placeholder=new android.widget.ImageView(box.getContext());
            placeholder.setImageResource(R.drawable.training_track);
            placeholder.setContentDescription("暂无示范，可查看动作要点");
            placeholder.setBackgroundResource(R.drawable.hero_gradient);
            box.addView(placeholder,-1,Math.round(84*box.getResources().getDisplayMetrics().density));
            return;
        }
        ExerciseDiagram diagram = new ExerciseDiagram(box.getContext(), id);
        box.addView(diagram, -1, Math.round(140 * diagram.getResources().getDisplayMetrics().density));
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String exercise = "air-squat";
    public ExerciseDiagram(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }
    private ExerciseDiagram(Context context, String exercise) {
        this(context);
        this.exercise = exercise;
    }
    private void line(Canvas canvas, int color, float width, float x, float y, float u, float v) {
        paint.setColor(color);
        paint.setStrokeWidth(width);
        canvas.drawLine(x, y, u, v, paint);
    }
    private void pose(Canvas c, int[] points) {
        int dark = getContext().getColor(R.color.ink), accent = getContext().getColor(R.color.pink_text);
        if (exercise.equals("lunge")) {
            line(c,dark,8,points[4],points[5],points==STAND?62:49,points==STAND?76:93);
            line(c,dark,6,points==STAND?62:49,points==STAND?76:93,points==STAND?62:22,96);
        }
        if (exercise.contains("pulldown") || exercise.equals("face-pull") || exercise.equals("pushdown"))
            line(c,getContext().getColor(R.color.pine),2,points[14],points[15],exercise.equals("lat-pulldown")?77:130,4);
        if (exercise.equals("leg-extension") || exercise.equals("lat-pulldown")
                || exercise.equals("overhead-press") || exercise.equals("triceps-extension")) {
            line(c,0xff8196bc,6,37,points[5]+5,79,points[5]+5);
            line(c,0xff8196bc,4,54,points[5]+5,54,99);
        }
        line(c, 0xffa2b6d9, 2, 8, 100, 132, 100);
        if (exercise.equals("wall-sit")) line(c, 0xff8196bc, 4, 29, 15, 29, 98);
        if (exercise.equals("bench-press")) {
            line(c, 0xff8196bc, 6, 8, 72, 82, 72);
            line(c, 0xff8196bc, 4, 17, 76, 17, 98);
            line(c, 0xff8196bc, 4, 74, 76, 74, 98);
        }
        for (int i = 0; i < 5; i++)
            line(c, dark, i == 1 ? 12 : i == 2 ? 9 : 6, points[2*i], points[2*i+1],
                    points[2*i+2], points[2*i+3]);
        paint.setColor(dark);
        c.drawCircle(points[0], points[1], 8, paint);
        line(c, accent, 6, points[2], points[3], points[12], points[13]);
        line(c, accent, 5, points[12], points[13], points[14], points[15]);
        if (Arrays.asList("bench-press","dumbbell-curl","front-raise","overhead-press","squat","deadlift","romanian-deadlift","barbell-row","triceps-extension","lunge").contains(exercise)) {
            paint.setColor(dark);
            c.drawCircle(points[14], points[15], exercise.equals("bench-press") ? 12 : 7, paint);
            paint.setColor(getContext().getColor(R.color.lime));
            c.drawCircle(points[14], points[15], 3, paint);
        }
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        paint.setColor(getContext().getColor(R.color.blue_panel));
        c.drawRoundRect(0, 0, getWidth(), getHeight(), 24, 24, paint);
        int[][] frames = POSES.get(exercise);
        float width = frames.length == 2 ? 300 : 140;
        float scale = Math.min(getWidth()/width, getHeight()/112f);
        c.translate((getWidth()-width*scale)/2, (getHeight()-108*scale)/2);
        c.scale(scale,scale);
        pose(c, frames[0]);
        if (frames.length == 2) {
            line(c,getContext().getColor(R.color.pine),3,141,54,159,54);
            line(c,getContext().getColor(R.color.pine),3,153,48,159,54);
            line(c,getContext().getColor(R.color.pine),3,153,60,159,54);
            c.translate(160,0);
            pose(c,frames[1]);
        }
    }
}
