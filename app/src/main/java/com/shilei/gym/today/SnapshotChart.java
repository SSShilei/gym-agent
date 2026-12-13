package com.shilei.gym.today;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import com.shilei.gym.R;

/** Decorative summary. Missing dates break the trend line. */
@android.annotation.SuppressLint("ViewConstructor") // Bound to immutable chart data in code.
final class SnapshotChart extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line=new Path(), area=new Path();
    private final Integer[] points;
    private final int progress;
    private final float scale;
    SnapshotChart(Context c,int progress,Integer[] points) {
        super(c);
        this.progress=progress;
        this.points=points;
        scale=getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
        if(points==null || h==0) return;
        line.reset();
        area.reset();
        int low=Integer.MAX_VALUE,high=Integer.MIN_VALUE;
        for(Integer n:points) if(n!=null) { low=Math.min(low,n); high=Math.max(high,n); }
        float start=0;
        for(int i=0;i<points.length;i++) {
            if(points[i]==null) continue;
            float x=3*scale+(w-6*scale)*i/(points.length-1);
            float y=high==low?h/2f:5*scale+(h-10*scale)*(high-points[i])/(high-low);
            boolean first=i==0 || points[i-1]==null;
            if(first) { line.moveTo(x,y); start=x; area.moveTo(x,y); }
            else { line.lineTo(x,y); area.lineTo(x,y); }
            if(i==points.length-1 || points[i+1]==null) {
                if(first) line.lineTo(x+scale,y);
                area.lineTo(x,h); area.lineTo(start,h); area.close();
            }
        }
        paint.setShader(new LinearGradient(0,0,0,h,0x774a97ff,0x004a97ff,Shader.TileMode.CLAMP));
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if(points==null) {
            float y=getHeight()/2f,r=3.5f*scale;
            paint.setColor(getContext().getColor(R.color.edge));
            c.drawRoundRect(0,y-r,getWidth(),y+r,r,r,paint);
            paint.setColor(getContext().getColor(R.color.v22_pink));
            c.drawRoundRect(0,y-r,getWidth()*progress/1000f,y+r,r,r,paint);
        } else {
            var shader=paint.getShader();
            paint.setStyle(Paint.Style.FILL);
            c.drawPath(area,paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2*scale);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0xff5189f7);
            c.drawPath(line,paint);
            paint.setShader(shader);
        }
    }
}
