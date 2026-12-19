package com.shilei.gym.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import com.shilei.gym.R;
import com.shilei.gym.stats.TrainingStats.Sample;
import java.text.DecimalFormat;
import java.util.List;
import java.util.function.Consumer;

/** One horizontal position per session. Unknown samples break the strength line. */
@android.annotation.SuppressLint("ViewConstructor") // Always built in code with a series and a navigation callback.
final class HistoryChart extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int ink, blue, pink, highlight, accent, grid;
    private final float density;
    private final List<Sample> samples;
    private final Consumer<Sample> open;
    private final boolean strength;
    private final double[] values;
    private final String[] captions;
    private double peak;
    private int selected;

    HistoryChart(Context context, List<Sample> samples, boolean strength, Consumer<Sample> open) {
        super(context);
        this.samples = samples;
        this.strength = strength;
        this.open = open;
        selected = samples.size() - 1;
        ink = context.getColor(R.color.ink);
        blue = context.getColor(R.color.lime);
        pink = context.getColor(R.color.pink_panel);
        highlight = context.getColor(R.color.pink_text);
        accent = context.getColor(R.color.pine);
        grid = context.getColor(R.color.edge);
        density = getResources().getDisplayMetrics().density;
        paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 13,
                getResources().getDisplayMetrics()));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStrokeCap(Paint.Cap.ROUND);
        values = new double[samples.size()];
        captions = new String[samples.size()];
        DecimalFormat format = new DecimalFormat("0.##");
        for (int i = 0; i < samples.size(); i++) {
            Sample s = samples.get(i);
            Double value = strength ? (s.estimate == null ? null : Double.valueOf(s.estimate.kg())) : s.volume.value(s.key);
            if (value == null) {
                values[i] = Double.NaN;
                captions[i] = "—";
            } else {
                if (strength || !s.key.timed() && s.key.load()!=com.shilei.gym.data.Models.Load.BODY)
                    value=Units.training().fromKg(value);
                values[i] = value;
                captions[i] = format.format(value);
                peak = Math.max(peak, value);
            }
        }
        setContentDescription((strength ? "估算力量曲线" : "训练量柱状图") + "，按场次排列。下方可逐次查看原记录。");
        setClickable(true);
    }

    @Override protected void onDraw(Canvas canvas) {
        float step = getWidth() / (float) samples.size();
        float bottom = getHeight() - 8 * density;
        float height = Math.max(1, bottom - paint.getTextSize() - 18 * density);
        float prevY = Float.NaN;
        paint.setStrokeWidth(density);
        paint.setColor(grid);
        for (int line = 0; line < 4; line++) {
            float y = bottom - line * height / 3;
            canvas.drawLine(0, y, getWidth(), y, paint);
        }
        for (int i = 0; i < values.length; i++) {
            float x = step * (i + .5f);
            float y = bottom - (float) (values[i] * height / Math.max(1, peak));
            boolean last = i == selected;
            if (!Float.isNaN(y)) {
                if (strength) {
                    paint.setColor(accent);
                    paint.setStrokeWidth(2 * density);
                    if (!Float.isNaN(prevY)) canvas.drawLine(x - step, prevY, x, y, paint);
                    paint.setColor(last ? highlight : accent);
                    canvas.drawCircle(x, y, last ? 6 * density : 4 * density, paint);
                } else {
                    paint.setColor(last ? pink : blue);
                    canvas.drawRoundRect(x - step * .43f, y, x + step * .43f, bottom,
                            8 * density, 8 * density, paint);
                }
                if (step > paint.measureText(captions[i]) + 4 * density) {
                    paint.setColor(last ? highlight : ink);
                    canvas.drawText(captions[i], x, y - 9 * density, paint);
                }
            }
            prevY = y;
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            selected = Math.max(0, Math.min(samples.size() - 1, (int) (event.getX() * samples.size() / Math.max(1,getWidth()))));
            performClick();
        }
        return true;
    }
    @Override public boolean performClick() {
        super.performClick();
        open.accept(samples.get(selected));
        return true;
    }
}
