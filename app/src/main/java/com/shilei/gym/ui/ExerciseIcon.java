package com.shilei.gym.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.ImageView;
import com.shilei.gym.R;

/** Original 100-unit thumbnails. Similar movements share a pose and vary their apparatus. */
final class ExerciseIcon extends View {
    private static final int NAVY=0xff263e65, BLUE=0xff4d83e1, SKIN=0xffe8a58a,
            STEEL=0xff7891b9, PAD=0xff425d85, SHADE=0xffbe7668;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String id;

    static View create(Context context,String id) {
        View icon;
        if (id==null) icon=new ExerciseIcon(context);
        else if (id.equals("bench-press") || id.equals("dumbbell-bench") ||
                id.equals("incline-bench") || id.equals("incline-dumbbell")) {
            ImageView bench=new ImageView(context);
            bench.setImageResource(id.startsWith("incline-")?R.drawable.plan22_incline:R.drawable.plan22_bench);
            bench.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            icon=bench;
        } else icon=new ExerciseIcon(context,id);
        icon.setBackground(ViewStyles.round(context,15,context.getColor(R.color.blue_panel)));
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return icon;
    }

    // A generic barbell is also available to the layout preview without an exercise ID.
    public ExerciseIcon(Context context) { this(context,""); }

    private ExerciseIcon(Context context,String id) {
        super(context);
        this.id=id;
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    private void line(Canvas c,int color,int width,int x,int y,int u,int v) {
        paint.setColor(color);
        paint.setStrokeWidth(width);
        c.drawLine(x,y,u,v,paint);
    }

    private void disc(Canvas c,int color,int x,int y,int radius) {
        paint.setColor(color);
        c.drawCircle(x,y,radius,paint);
    }

    private void body(Canvas c,int headX,int headY,int shoulderX,int shoulderY,int hipX,int hipY) {
        line(c,SHADE,7,headX,headY,shoulderX,shoulderY);
        disc(c,SKIN,headX,headY,8);
        line(c,NAVY,7,headX-5,headY-4,headX+3,headY-5);
        line(c,NAVY,5,headX-6,headY-4,headX-6,headY+1);
        line(c,BLUE,16,shoulderX,shoulderY,hipX,hipY);
        disc(c,NAVY,hipX,hipY,8);
    }

    private void arm(Canvas c,int x,int y,int elbowX,int elbowY,int handX,int handY) {
        line(c,SKIN,7,x,y,elbowX,elbowY);
        line(c,SKIN,6,elbowX,elbowY,handX,handY);
        line(c,0xff346bd1,9,x,y,(2*x+elbowX)/3,(2*y+elbowY)/3);
    }

    private void leg(Canvas c,int x,int y,int kneeX,int kneeY,int footX,int footY) {
        line(c,NAVY,11,x,y,kneeX,kneeY);
        line(c,NAVY,8,kneeX,kneeY,footX,footY);
        line(c,BLUE,6,footX-1,footY,footX+7,footY);
    }

    private void bar(Canvas c,int x,int y,int half) {
        int size=half<14?5:9;
        line(c,PAD,4,x-half-4,y,x+half+4,y);
        line(c,NAVY,6,x-half,y-size,x-half,y+size);
        line(c,NAVY,6,x+half,y-size,x+half,y+size);
    }

    private void seat(Canvas c,int x,int y) {
        line(c,STEEL,5,x,y,x,89);
        line(c,PAD,7,x-13,y,x+16,y);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        c.save();
        c.scale(getWidth()/100f,getHeight()/100f);
        paint.setColor(0xffb5ccef);
        c.drawOval(9,86,91,94,paint);
        switch (id) {
            case "dumbbell-fly" -> {
                seat(c,46,67);
                body(c,21,54,34,54,58,57);
                leg(c,58,57,78,60,76,86);
                arm(c,35,54,27,35,13,26);
                arm(c,35,54,52,41,63,24);
                bar(c,13,25,6); bar(c,63,23,6);
            }
            case "push-up","mountain-climber","plank","side-plank" -> {
                boolean plank=id.endsWith("plank");
                int y=plank?61:50;
                body(c,83,y-6,69,y,45,65);
                leg(c,45,65,26,75,10,86);
                if (id.equals("mountain-climber")) leg(c,45,65,57,77,34,84);
                if (id.equals("side-plank")) arm(c,68,y,66,40,66,20);
                arm(c,69,y,plank?69:57,plank?86:67,plank?85:70,86);
            }
            case "chest-press","pec-deck","machine-row","cable-row","leg-extension","seated-leg-curl","seated-calf","wall-sit" -> {
                boolean wall=id.equals("wall-sit");
                boolean row=id.endsWith("row");
                if (!wall) seat(c,35,64);
                if (!row) line(c,wall?STEEL:PAD,6,20,20,20,wall?90:64);
                body(c,35,18,34,33,35,56);
                if (id.equals("leg-extension")) {
                    leg(c,35,56,61,57,86,49);
                    disc(c,PAD,82,56,6);
                } else leg(c,35,56,61,57,id.equals("seated-leg-curl")?47:61,86);
                if (row) {
                    line(c,STEEL,3,53,48,88,id.equals("cable-row")?71:48);
                    line(c,PAD,6,88,33,88,87);
                    arm(c,34,33,19,49,53,48);
                    line(c,NAVY,5,53,41,53,54);
                } else if (id.equals("chest-press") || id.equals("pec-deck")) {
                    line(c,STEEL,5,54,11,75,35);
                    arm(c,34,33,54,id.equals("pec-deck")?48:34,74,34);
                    line(c,NAVY,6,74,27,74,43);
                } else {
                    arm(c,34,33,41,50,55,54);
                    if (id.equals("seated-leg-curl")) disc(c,PAD,57,76,6);
                    if (id.equals("seated-calf")) line(c,PAD,7,51,49,71,49);
                }
            }
            case "pull-up","chin-up","assisted-pull-up","hanging-knee","lat-pulldown" -> {
                boolean down=id.equals("lat-pulldown");
                if (down) {
                    seat(c,48,69);
                    line(c,STEEL,3,50,5,50,22);
                    leg(c,50,62,69,64,69,86);
                } else if (id.equals("hanging-knee")) leg(c,50,56,75,49,76,73);
                else {
                    if (id.equals("assisted-pull-up")) seat(c,49,79);
                    leg(c,50,56,53,72,37,86);
                }
                int y=down?39:33;
                body(c,50,y-14,50,y,50,down?62:56);
                int grip=id.equals("chin-up")?14:28;
                for (int side=-1;side<=1;side+=2)
                    arm(c,50+side*5,y,50+side*22,y+5,50+side*grip,down?22:10);
                line(c,NAVY,5,13,down?22:10,87,down?22:10);
            }
            case "squat","front-squat","air-squat","goblet-squat","hack-squat" -> {
                if (id.equals("hack-squat")) line(c,PAD,7,13,81,47,11);
                body(c,53,23,47,37,31,59);
                leg(c,31,59,60,61,51,86);
                if (id.equals("air-squat")) arm(c,47,37,66,36,85,33);
                else if (id.equals("goblet-squat")) {
                    arm(c,47,37,55,53,66,35);
                    disc(c,NAVY,67,39,9);
                } else {
                    arm(c,47,37,57,49,63,32);
                    bar(c,id.equals("front-squat")?61:43,33,24);
                }
            }
            case "lunge","split-squat" -> {
                if (id.equals("split-squat")) seat(c,19,69);
                body(c,51,17,49,32,45,57);
                leg(c,45,57,34,80,13,id.equals("lunge")?84:62);
                leg(c,45,57,71,60,70,86);
                arm(c,49,32,52,48,54,66);
                bar(c,54,66,8);
            }
            case "leg-press" -> {
                line(c,PAD,8,13,46,41,81);
                line(c,STEEL,4,34,90,89,35);
                body(c,20,36,29,49,47,70);
                leg(c,47,70,57,45,77,29);
                arm(c,29,49,27,65,43,71);
                line(c,NAVY,8,65,16,90,41);
            }
            case "deadlift","romanian-deadlift","barbell-row","dumbbell-row","back-extension","rear-fly","leg-curl" -> {
                boolean curl=id.equals("leg-curl");
                boolean pull=id.endsWith("row");
                boolean support=curl || id.equals("dumbbell-row");
                if (support) {
                    seat(c,48,62);
                    line(c,PAD,6,26,62,82,62);
                }
                body(c,74,34,61,40,32,51);
                if (curl) {
                    leg(c,32,51,14,53,22,27);
                    disc(c,PAD,17,30,6);
                } else leg(c,32,51,id.equals("deadlift")?51:39,67,35,86);
                if (id.equals("rear-fly")) {
                    arm(c,61,40,38,29,18,21); bar(c,18,21,6);
                    arm(c,61,40,78,47,87,61); bar(c,87,61,6);
                } else if (pull) {
                    arm(c,61,40,40,31,51,54);
                    bar(c,51,54,id.equals("dumbbell-row")?8:23);
                } else if (curl || id.equals("back-extension")) {
                    arm(c,61,40,64,56,77,49);
                    if (!curl) line(c,PAD,7,17,88,41,58);
                } else {
                    int y=id.equals("deadlift")?78:66;
                    arm(c,61,40,62,55,63,y);
                    bar(c,63,y,23);
                }
            }
            case "bridge","hip-thrust","crunch","dead-bug","leg-raise" -> {
                boolean lift=id.equals("hip-thrust");
                boolean bug=id.equals("dead-bug");
                boolean bridge=id.equals("bridge") || lift;
                if (lift) seat(c,23,63);
                int shoulder=lift?53:id.equals("crunch")?68:79;
                int hip=bridge?52:79;
                body(c,14,shoulder-5,27,shoulder,53,hip);
                if (id.equals("leg-raise")) leg(c,53,hip,65,55,77,30);
                else if (bug) {
                    leg(c,53,hip,74,67,87,51);
                    leg(c,53,hip,53,53,77,53);
                } else leg(c,53,hip,73,53,80,86);
                if (bug || id.equals("crunch")) arm(c,27,shoulder,30,shoulder-19,39,shoulder-35);
                else arm(c,27,shoulder,36,shoulder+5,48,hip);
                if (lift) bar(c,54,46,19);
            }
            case "dip" -> {
                line(c,STEEL,5,31,51,31,89); line(c,STEEL,5,69,51,69,89);
                body(c,56,16,52,31,46,56);
                leg(c,46,56,54,73,34,85);
                arm(c,52,31,31,31,38,51);
                line(c,PAD,6,21,51,46,51); line(c,PAD,6,61,51,81,51);
            }
            case "lateral-raise","shoulder-press","machine-shoulder","overhead-press","hip-abduction" -> {
                boolean raise=id.equals("lateral-raise");
                boolean hips=id.equals("hip-abduction");
                boolean seated=!raise && !id.equals("overhead-press");
                if (seated) seat(c,50,69);
                body(c,50,23,50,38,50,61);
                for (int side=-1;side<=1;side+=2) {
                    leg(c,50,61,50+side*(hips?23:12),71,50+side*(hips?24:14),86);
                    if (hips) arm(c,50+side*5,38,50+side*12,51,50+side*20,60);
                    else {
                        int x=50+side*(raise?36:23), y=raise?35:16;
                        arm(c,50+side*6,38,50+side*23,39,x,y);
                        if (id.equals("machine-shoulder")) line(c,PAD,6,x,y,x+side*13,41);
                        else if (!id.equals("overhead-press")) bar(c,x,y,6);
                    }
                }
                if (id.equals("overhead-press")) bar(c,50,12,34);
            }
            case "curl","hammer-curl","dumbbell-curl","cable-curl","triceps-extension","pushdown",
                    "face-pull","straight-pulldown","front-raise","kettlebell-swing","calf-raise","kickback" -> {
                boolean kick=id.equals("kickback");
                body(c,45,17,42,31,38,57);
                leg(c,38,57,43,72,39,id.equals("calf-raise")?80:86);
                if (kick) {
                    leg(c,38,57,23,66,10,76);
                    line(c,STEEL,3,10,76,88,83);
                }
                switch (id) {
                    case "triceps-extension" -> { arm(c,42,31,30,11,19,29); bar(c,19,29,7); }
                    case "face-pull" -> { arm(c,42,31,24,26,58,22); line(c,PAD,4,58,22,89,14); }
                    case "straight-pulldown","pushdown" -> {
                        boolean straight=id.equals("straight-pulldown");
                        arm(c,42,31,straight?59:44,48,65,straight?65:53);
                        line(c,STEEL,3,65,straight?65:53,87,10);
                        disc(c,PAD,87,10,6);
                    }
                    case "front-raise","kettlebell-swing" -> {
                        arm(c,42,31,61,32,79,32);
                        if (id.equals("front-raise")) bar(c,79,32,7);
                        else disc(c,NAVY,79,40,9);
                    }
                    case "calf-raise","kickback" -> {
                        arm(c,42,31,62,39,78,28);
                        line(c,STEEL,5,79,13,79,89);
                        if (!kick) line(c,PAD,7,38,86,58,86);
                    }
                    default -> {
                        arm(c,42,31,47,52,66,37);
                        if (id.equals("cable-curl")) line(c,PAD,4,66,37,86,86);
                        else if (id.equals("hammer-curl")) line(c,NAVY,10,66,30,66,44);
                        else bar(c,66,37,id.equals("curl")?22:8);
                    }
                }
            }
            default -> bar(c,50,50,24);
        }
        c.restore();
    }
}
