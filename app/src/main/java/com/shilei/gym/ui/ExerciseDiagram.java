package com.shilei.gym.ui;

import android.content.Context;
import android.graphics.*;
import android.view.View;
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
        POSES.put("front-raise", new int[][] {STAND,
                {73,13,72,29,71,57,71,76,71,96,83,96,93,30,112,29}});
    }

    static void addTo(LinearLayout box, String id) {
        if (!POSES.containsKey(id)) return;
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
        int dark = 0xff123c35, accent = 0xff328762;
        line(c, 0xffc2daca, 2, 8, 100, 132, 100);
        if (exercise.equals("wall-sit")) line(c, 0xffa1c8b3, 4, 29, 15, 29, 98);
        if (exercise.equals("bench-press")) {
            line(c, 0xffa1c8b3, 6, 8, 72, 82, 72);
            line(c, 0xffa1c8b3, 4, 17, 76, 17, 98);
            line(c, 0xffa1c8b3, 4, 74, 76, 74, 98);
        }
        for (int i = 0; i < 5; i++)
            line(c, dark, i == 1 ? 12 : i == 2 ? 9 : 6, points[2*i], points[2*i+1],
                    points[2*i+2], points[2*i+3]);
        paint.setColor(dark);
        c.drawCircle(points[0], points[1], 8, paint);
        line(c, accent, 6, points[2], points[3], points[12], points[13]);
        line(c, accent, 5, points[12], points[13], points[14], points[15]);
        if (exercise.equals("bench-press") || exercise.equals("dumbbell-curl") || exercise.equals("front-raise")) {
            paint.setColor(dark);
            c.drawCircle(points[14], points[15], exercise.equals("bench-press") ? 12 : 7, paint);
            paint.setColor(0xffc4f573);
            c.drawCircle(points[14], points[15], 3, paint);
        }
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        paint.setColor(0xffedf6ef);
        c.drawRoundRect(0, 0, getWidth(), getHeight(), 24, 24, paint);
        int[][] frames = POSES.get(exercise);
        float width = frames.length == 2 ? 300 : 140;
        float scale = Math.min(getWidth()/width, getHeight()/112f);
        c.translate((getWidth()-width*scale)/2, (getHeight()-108*scale)/2);
        c.scale(scale,scale);
        pose(c, frames[0]);
        if (frames.length == 2) {
            line(c,0xff328762,3,141,54,159,54);
            line(c,0xff328762,3,153,48,159,54);
            line(c,0xff328762,3,153,60,159,54);
            c.translate(160,0);
            pose(c,frames[1]);
        }
    }
}
