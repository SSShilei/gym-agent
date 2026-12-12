package com.shilei.gym.ui;

import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.google.gson.Gson;
import com.shilei.gym.MainActivity;
import com.shilei.gym.R;
import com.shilei.gym.data.GymViewModel;
import com.shilei.gym.data.Models.Portion;
import com.shilei.gym.nutrition.Nutrition;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class HealthPagesTest {
    private com.shilei.gym.data.GymDatabase db;

    @org.junit.Before public void isolatedDatabase() {
        db = androidx.room.Room.inMemoryDatabaseBuilder(org.robolectric.RuntimeEnvironment.getApplication(),
                com.shilei.gym.data.GymDatabase.class).build();
        org.robolectric.util.ReflectionHelpers.setStaticField(
                com.shilei.gym.data.GymDatabase.class, "instance", db);
    }

    @org.junit.After public void releaseDatabase() {
        org.robolectric.util.ReflectionHelpers.setStaticField(
                com.shilei.gym.data.GymDatabase.class, "instance", null);
        db.close();
    }

    @Test public void manualMeasurementPersistsAndShowsTrend() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null);
            int before = gym.state().getValue().measurements.size();
            host(activity).getNavController().navigate(R.id.body);
            View root = activity.getWindow().getDecorView();
            await(() -> find(root, "记录体重") != null);
            find(root, "记录体重").performClick();
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            android.widget.EditText input = firstInput(dialog.getWindow().getDecorView());
            assertNotNull(input);
            input.setText("75.125");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            await(() -> gym.state().getValue().measurements.size() == before + 1);
            assertNotNull(find(root, "变化趋势"));
            assertNotNull(find(root, "75.125 kg"));
        }
    }

    @Test @Config(qualifiers = "w320dp-h640dp")
    public void offlineCloudPhotoAndBackupScreensRemainUsableWithoutAKey() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null);
            View root = activity.getWindow().getDecorView();
            var nav = host(activity).getNavController();
            nav.navigate(R.id.coach);
            await(() -> find(root, "配置云端功能") != null);
            find(root, "配置云端功能").performClick();
            await(() -> find(root, "保存云端设置") != null);
            nav.popBackStack(R.id.today, false);
            nav.navigate(R.id.photo);
            await(() -> find(root, "返回手动记餐") != null);
            assertNull(find(root, "确认发送这张图片"));
            nav.popBackStack();
            nav.navigate(R.id.backup);
            await(() -> find(root, "导出私人记录") != null);
            assertNotNull(find(root, "选择备份并预览"));
            assertEquals(0, gym.state().getValue().version);
        }
    }

    private static android.widget.EditText firstInput(View view) {
        if (view instanceof android.widget.EditText input) return input;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.EditText found = firstInput(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test public void photoDraftRequiresConfirmationAfterRotation() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null);
            NavHostFragment host = host(activity);
            host.getNavController().navigate(R.id.body);
            await(() -> find(activity.getWindow().getDecorView(), "记录体重") != null);
            Bundle args = new Bundle();
            args.putString("day", "2026-02-15");
            args.putString("id", "new");
            host.getNavController().navigate(R.id.diary, args);
            await(() -> find(activity.getWindow().getDecorView(), "餐照识别") != null);
            long original = gym.state().getValue().meals.size();
            Portion p = Nutrition.portion(Nutrition.foods(gym.state().getValue()).get(0),
                    BigDecimal.valueOf(100), "g", true);
            p.method = "photo";
            Bundle result = new Bundle();
            result.putString("portions", new Gson().toJson(Collections.singletonList(p)));
            host.getChildFragmentManager().setFragmentResult("photoCandidates", result);
            await(() -> find(activity.getWindow().getDecorView(), "确认新建餐次") != null);
            assertEquals(original, gym.state().getValue().meals.size());
            controller.recreate();
            View root = controller.get().getWindow().getDecorView();
            await(() -> find(root, "确认新建餐次") != null);
            find(root, "确认新建餐次").performClick();
            assertEquals(original, gym.state().getValue().meals.size());
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            await(() -> gym.state().getValue().meals.size() == original + 1);
            assertEquals(1, Nutrition.total(gym.state().getValue(), "2026-02-15", null).known);
        }
    }

    private static NavHostFragment host(MainActivity activity) {
        return (NavHostFragment) activity.getSupportFragmentManager().findFragmentById(R.id.nav_host);
    }

    private static View find(View view, String label) {
        if (view instanceof TextView t && label.contentEquals(t.getText())) return t;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void await(BooleanSupplier ready) throws InterruptedException {
        for (int i = 0; i < 300; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            if (ready.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("界面状态等待超时");
    }
}
