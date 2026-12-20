package com.shilei.gym.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.View;
import android.widget.ImageView;
import androidx.annotation.DrawableRes;
import com.shilei.gym.R;

/** Each stable exercise ID selects both its list thumbnail and its full demonstration. */
final class ExerciseIcon {
    private static final Artwork FALLBACK = new Artwork(R.drawable.v22_dumbbell, 0);

    private ExerciseIcon() {}

    static ImageView create(Context context, String id) {
        ImageView icon = new ImageView(context);
        int image = resource(id);
        boolean fallback = image == R.drawable.v22_dumbbell;
        icon.setBackground(ViewStyles.round(context, 12, fallback ? context.getColor(R.color.blue_panel) : Color.WHITE));
        icon.setClipToOutline(true);
        icon.setScaleType(fallback ? ImageView.ScaleType.CENTER_INSIDE : ImageView.ScaleType.FIT_CENTER);
        icon.setImageResource(image);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return icon;
    }

    // GymBells (CC BY-NC 4.0). Filenames identify the source pose and frame, see CONTENT_SOURCES.md.
    record Artwork(@DrawableRes int icon, @DrawableRes int demo) {}

    @DrawableRes
    static int resource(String id) { return artwork(id).icon(); }

    static Artwork artwork(String id) {
        if (id == null) return FALLBACK;
        return switch (id) {
            case "bench-press" -> new Artwork(R.drawable.gymbells_barbell_bench_press_start,
                    R.drawable.gymbells_demo_barbell_bench_press);
            case "incline-bench" -> new Artwork(R.drawable.gymbells_barbell_incline_bench_press_start,
                    R.drawable.gymbells_demo_barbell_incline_bench_press);
            case "dumbbell-bench" -> new Artwork(R.drawable.gymbells_dumbbell_bench_press_start,
                    R.drawable.gymbells_demo_dumbbell_bench_press);
            case "incline-dumbbell" -> new Artwork(R.drawable.gymbells_incline_dumbbell_press_start,
                    R.drawable.gymbells_demo_incline_dumbbell_press);
            case "dumbbell-fly" -> new Artwork(R.drawable.gymbells_dumbbell_flyes_start,
                    R.drawable.gymbells_demo_dumbbell_flyes);
            case "chest-press" -> new Artwork(R.drawable.gymbells_leverage_chest_press_start,
                    R.drawable.gymbells_demo_leverage_chest_press);
            case "pec-deck" -> new Artwork(R.drawable.gymbells_butterfly_start,
                    R.drawable.gymbells_demo_butterfly);
            case "push-up" -> new Artwork(R.drawable.gymbells_pushups_start,
                    R.drawable.gymbells_demo_pushups);
            case "dip" -> new Artwork(R.drawable.gymbells_chest_dip_end,
                    R.drawable.gymbells_demo_chest_dip);
            case "pull-up", "assisted-pull-up" -> new Artwork(R.drawable.gymbells_pull_up_end,
                    R.drawable.gymbells_demo_pull_up);
            case "chin-up" -> new Artwork(R.drawable.gymbells_chin_up_end,
                    R.drawable.gymbells_demo_chin_up);
            case "lat-pulldown" -> new Artwork(R.drawable.gymbells_wide_grip_lat_pulldown_end,
                    R.drawable.gymbells_demo_wide_grip_lat_pulldown);
            case "cable-row" -> new Artwork(R.drawable.gymbells_seated_cable_row_v_bar_end,
                    R.drawable.gymbells_demo_seated_cable_row_v_bar);
            case "barbell-row" -> new Artwork(R.drawable.gymbells_bent_over_barbell_row_end,
                    R.drawable.gymbells_demo_bent_over_barbell_row);
            case "dumbbell-row" -> new Artwork(R.drawable.gymbells_kneeling_dumbbell_row_end,
                    R.drawable.gymbells_demo_kneeling_dumbbell_row);
            case "machine-row" -> new Artwork(R.drawable.gymbells_leverage_iso_row_start,
                    R.drawable.gymbells_demo_leverage_iso_row);
            case "straight-pulldown" -> new Artwork(R.drawable.gymbells_straight_arm_pulldown_end,
                    R.drawable.gymbells_demo_straight_arm_pulldown);
            case "deadlift" -> new Artwork(R.drawable.gymbells_barbell_deadlift_start,
                    R.drawable.gymbells_demo_barbell_deadlift);
            case "back-extension" -> new Artwork(R.drawable.gymbells_hyperextension_start,
                    R.drawable.gymbells_demo_hyperextension);
            case "squat" -> new Artwork(R.drawable.gymbells_barbell_back_squat_end,
                    R.drawable.gymbells_demo_barbell_back_squat);
            case "front-squat" -> new Artwork(R.drawable.gymbells_front_barbell_squat_end,
                    R.drawable.gymbells_demo_front_barbell_squat);
            case "air-squat" -> new Artwork(R.drawable.gymbells_bodyweight_squat_end,
                    R.drawable.gymbells_demo_bodyweight_squat);
            case "goblet-squat" -> new Artwork(R.drawable.gymbells_goblet_squat_end,
                    R.drawable.gymbells_demo_goblet_squat);
            case "leg-press" -> new Artwork(R.drawable.gymbells_leg_press_end,
                    R.drawable.gymbells_demo_leg_press);
            case "hack-squat" -> new Artwork(R.drawable.gymbells_hack_squat_end,
                    R.drawable.gymbells_demo_hack_squat);
            case "leg-extension" -> new Artwork(R.drawable.gymbells_leg_extension_end,
                    R.drawable.gymbells_demo_leg_extension);
            case "leg-curl" -> new Artwork(R.drawable.gymbells_lying_leg_curl_end,
                    R.drawable.gymbells_demo_lying_leg_curl);
            case "seated-leg-curl" -> new Artwork(R.drawable.gymbells_seated_leg_curl_start,
                    R.drawable.gymbells_demo_seated_leg_curl);
            case "lunge" -> new Artwork(R.drawable.gymbells_dumbbell_lunge_end,
                    R.drawable.gymbells_demo_dumbbell_lunge);
            case "split-squat" -> new Artwork(R.drawable.gymbells_dumbbell_bulgarian_split_squat_end,
                    R.drawable.gymbells_demo_dumbbell_bulgarian_split_squat);
            case "calf-raise" -> new Artwork(R.drawable.gymbells_bodyweight_calf_raise_end,
                    R.drawable.gymbells_demo_bodyweight_calf_raise);
            case "seated-calf" -> new Artwork(R.drawable.gymbells_seated_calf_raise_end,
                    R.drawable.gymbells_demo_seated_calf_raise);
            case "wall-sit" -> new Artwork(R.drawable.gymbells_wall_sit_end,
                    R.drawable.gymbells_demo_wall_sit);
            case "hip-thrust" -> new Artwork(R.drawable.gymbells_barbell_hip_thrust_end,
                    R.drawable.gymbells_demo_barbell_hip_thrust);
            case "bridge" -> new Artwork(R.drawable.gymbells_glute_bridge_end,
                    R.drawable.gymbells_demo_glute_bridge);
            case "romanian-deadlift" -> new Artwork(R.drawable.gymbells_romanian_deadlift_end,
                    R.drawable.gymbells_demo_romanian_deadlift);
            case "kettlebell-swing" -> new Artwork(R.drawable.gymbells_kettlebell_swing_end,
                    R.drawable.gymbells_demo_kettlebell_swing);
            case "hip-abduction" -> new Artwork(R.drawable.gymbells_thigh_abductor_end,
                    R.drawable.gymbells_demo_thigh_abductor);
            case "kickback" -> new Artwork(R.drawable.gymbells_one_legged_cable_kickback_end,
                    R.drawable.gymbells_demo_one_legged_cable_kickback);
            case "overhead-press" -> new Artwork(R.drawable.gymbells_standing_military_press_end,
                    R.drawable.gymbells_demo_standing_military_press);
            case "shoulder-press" -> new Artwork(R.drawable.gymbells_seated_dumbbell_press_start,
                    R.drawable.gymbells_demo_seated_dumbbell_press);
            case "machine-shoulder" -> new Artwork(R.drawable.gymbells_machine_shoulder_press_start,
                    R.drawable.gymbells_demo_machine_shoulder_press);
            case "lateral-raise" -> new Artwork(R.drawable.gymbells_dumbbell_lateral_raise_end,
                    R.drawable.gymbells_demo_dumbbell_lateral_raise);
            case "front-raise" -> new Artwork(R.drawable.gymbells_front_dumbbell_raise_end,
                    R.drawable.gymbells_demo_front_dumbbell_raise);
            case "rear-fly" -> new Artwork(R.drawable.gymbells_reverse_flyes_end,
                    R.drawable.gymbells_demo_reverse_flyes);
            case "face-pull" -> new Artwork(R.drawable.gymbells_face_pull_end,
                    R.drawable.gymbells_demo_face_pull);
            case "curl" -> new Artwork(R.drawable.gymbells_barbell_curl_end,
                    R.drawable.gymbells_demo_barbell_curl);
            case "dumbbell-curl" -> new Artwork(R.drawable.gymbells_dumbbell_alternate_bicep_curl_end,
                    R.drawable.gymbells_demo_dumbbell_alternate_bicep_curl);
            case "hammer-curl" -> new Artwork(R.drawable.gymbells_hammer_curl_end,
                    R.drawable.gymbells_demo_hammer_curl);
            case "cable-curl" -> new Artwork(R.drawable.gymbells_standing_cable_curl_end,
                    R.drawable.gymbells_demo_standing_cable_curl);
            case "pushdown" -> new Artwork(R.drawable.gymbells_triceps_pushdown_rope_end,
                    R.drawable.gymbells_demo_triceps_pushdown_rope);
            case "triceps-extension" -> new Artwork(R.drawable.gymbells_seated_dumbbell_overhead_extension_end,
                    R.drawable.gymbells_demo_seated_dumbbell_overhead_extension);
            case "plank" -> new Artwork(R.drawable.gymbells_plank_start,
                    R.drawable.gymbells_demo_plank);
            case "side-plank" -> new Artwork(R.drawable.gymbells_side_bridge_start,
                    R.drawable.gymbells_demo_side_bridge);
            case "crunch" -> new Artwork(R.drawable.gymbells_crunches_end,
                    R.drawable.gymbells_demo_crunches);
            case "leg-raise" -> new Artwork(R.drawable.gymbells_leg_raise_hip_lift_start,
                    R.drawable.gymbells_demo_leg_raise_hip_lift);
            case "hanging-knee" -> new Artwork(R.drawable.gymbells_hanging_knee_raise_end,
                    R.drawable.gymbells_demo_hanging_knee_raise);
            case "dead-bug" -> new Artwork(R.drawable.gymbells_dead_bug_end,
                    R.drawable.gymbells_demo_dead_bug);
            case "mountain-climber" -> new Artwork(R.drawable.gymbells_mountain_climbers_end,
                    R.drawable.gymbells_demo_mountain_climbers);
            default -> FALLBACK;
        };
    }
}
