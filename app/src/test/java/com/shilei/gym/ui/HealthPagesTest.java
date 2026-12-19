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

    @Test public void finalMeasurementDayHasItsOwnGoalSegment() {
        assertEquals(0f,BodyFragment.goalBoundary(10,10,10),0f);
        assertEquals(0.5f,BodyFragment.goalBoundary(11,10,11),0f);
        assertEquals(0.75f,BodyFragment.goalBoundary(12,10,12),0f);
        assertEquals(1f,BodyFragment.goalBoundary(13,10,12),0f);
    }

    @Test public void waistGoalSheetSavesCentimetersWithoutChangingWeight() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null);
            host(activity).getNavController().navigate(R.id.body);
            View root = activity.getWindow().getDecorView();
            await(() -> find(root, "腰围") != null);
            find(root,"腰围").performClick();
            await(() -> find(root,"＋  记录今天的腰围") != null);
            find(root,"设置目标 ›").performClick();
            View sheet = ShadowDialog.getLatestDialog().getWindow().getDecorView();
            firstInput(sheet).setText("80.5");
            find(sheet,"保存").performClick();
            await(() -> find(root,"目标 80.5 cm ›") != null);
            assertEquals(Integer.valueOf(805),gym.state().getValue().goals.get(0).waistMillimeters);
            find(root,"体重").performClick();
            await(() -> find(root,"设置目标 ›") != null);
        }
    }

    @Test @Config(qualifiers="w320dp-h700dp-night")
    public void independentBodyUnitConvertsPoundsAndLeavesWaistAlone() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity=controller.get();
            var gym=new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue()!=null);
            var root=activity.getWindow().getDecorView();
            var nav=host(activity).getNavController();
            nav.navigate(R.id.settings);
            await(() -> find(root,"外观")!=null);
            androidx.recyclerview.widget.RecyclerView list=root.findViewById(R.id.list);
            list.scrollToPosition(2);
            await(() -> find(root,"磅 lb")!=null);
            find(root,"磅 lb").performClick();
            assertEquals(com.shilei.gym.training.MassUnit.LB,Units.training());
            assertEquals(Units.training(),Units.body());
            Units.set(activity,true,com.shilei.gym.training.MassUnit.LB);
            Units.set(activity,false,com.shilei.gym.training.MassUnit.KG);
            Units.load(activity);
            assertEquals("lb",Units.symbol("体重"));
            assertEquals("cm",Units.symbol("腰围"));
            assertEquals(0,gym.state().getValue().version);
            nav.navigate(R.id.body);
            await(() -> find(root,"＋  记录今天的体重")!=null);
            find(root,"＋  记录今天的体重").performClick();
            View form=ShadowDialog.getLatestDialog().getWindow().getDecorView();
            firstInput(form).setText("150.5");
            find(form,"保存").performClick();
            await(() -> !gym.state().getValue().measurements.isEmpty());
            assertEquals(68266,gym.state().getValue().measurements.get(0).value);
            assertNotNull(find(root,"150.5 lb"));
        }
    }

    @Test public void manualMeasurementPersistsAndShowsTrend() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null);
            int before = gym.state().getValue().measurements.size();
            host(activity).getNavController().navigate(R.id.body);
            View root = activity.getWindow().getDecorView();
            await(() -> find(root, "＋  记录今天的体重") != null);
            find(root, "＋  记录今天的体重").performClick();
            var dialog = ShadowDialog.getLatestDialog();
            android.widget.EditText input = firstInput(dialog.getWindow().getDecorView());
            assertNotNull(input);
            input.setText("75.125");
            find(dialog.getWindow().getDecorView(),"保存").performClick();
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
            nav.navigate(R.id.settings);
            await(() -> find(root, "外观") != null);
            androidx.recyclerview.widget.RecyclerView list=root.findViewById(R.id.list);
            list.scrollToPosition(list.getAdapter().getItemCount()-1);
            await(() -> find(root, "云端功能与教练偏好") != null);
            find(root, "云端功能与教练偏好").performClick();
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
            await(() -> find(activity.getWindow().getDecorView(), "＋  记录今天的体重") != null);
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

    @Test @Config(qualifiers = "w320dp-h640dp-night")
    public void goalWeekAndPrivatePhotosRequireExplicitActions() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null);
            var nav = host(activity).getNavController();
            View root = activity.getWindow().getDecorView();
            nav.navigate(R.id.diary);
            await(() -> find(root, "设置目标") != null);
            find(root, "设置目标").performClick();
            var goals = ShadowDialog.getLatestDialog();
            firstInput(goals.getWindow().getDecorView()).setText("1500");
            find(goals.getWindow().getDecorView(),"保存目标").performClick();
            await(() -> gym.state().getValue().goals.size() == 1);
            find(root, "本周饮食").performClick();
            AlertDialog weekly = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(find(weekly.getWindow().getDecorView(), "一周饮食与体重"));
            weekly.dismiss();
            nav.popBackStack();
            nav.navigate(R.id.body);
            await(() -> find(root, "展开私有对比照") != null);
            assertNull(find(root, "选择对比照"));
            find(root, "展开私有对比照").performClick();
            assertNotNull(find(root, "选择对比照"));
            assertTrue((activity.getWindow().getAttributes().flags
                    & android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0);
            find(root, "收起私有对比照").performClick();
            assertNull(find(root, "选择对比照"));
            assertEquals(0, gym.state().getValue().measurements.size());
        }
    }

    @Test public void manualBarcodeLookupNeverRecordsAnUnknownFood() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null);
            Bundle args = new Bundle();
            args.putString("id", "new");
            host(activity).getNavController().navigate(R.id.diary, args);
            View root = activity.getWindow().getDecorView();
            await(() -> find(root, "手输商品码") != null);
            find(root, "手输商品码").performClick();
            AlertDialog lookup = (AlertDialog) ShadowDialog.getLatestDialog();
            firstInput(lookup.getWindow().getDecorView()).setText("4000000000006");
            lookup.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            AlertDialog pending = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(find(pending.getWindow().getDecorView(), "未绑定 · 4000000000006"));
            pending.dismiss();
            assertTrue(gym.state().getValue().meals.isEmpty());
            assertTrue(gym.state().getValue().barcodes.isEmpty());
        }
    }

    @Test public void quickWaistSurvivesRotationAndReturnsOnce() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null);
            var current = host(activity).getChildFragmentManager().getPrimaryNavigationFragment();
            com.shilei.gym.Hub.measure(current,"腰围");
            await(() -> ShadowDialog.getLatestDialog() != null && ShadowDialog.getLatestDialog().isShowing());
            var dialog = ShadowDialog.getLatestDialog();
            firstInput(dialog.getWindow().getDecorView()).setText("80.5");
            controller.recreate();
            await(() -> ShadowDialog.getLatestDialog() != dialog && ShadowDialog.getLatestDialog().isShowing());
            var restored = ShadowDialog.getLatestDialog();
            assertEquals("80.5", firstInput(restored.getWindow().getDecorView()).getText().toString());
            find(restored.getWindow().getDecorView(),"保存").performClick();
            await(() -> gym.state().getValue().measurements.size() == 1 &&
                    host(controller.get()).getNavController().getCurrentDestination().getId() == R.id.today);
            var result = gym.state().getValue().measurements.get(0);
            assertEquals("腰围",result.metric);
            assertEquals(805,result.value);
        }
    }

    @Test @Config(qualifiers="w320dp-h640dp-night")
    public void quickMealCommitsOnlyOnceReturnsAndShowsHistoricDateSeparately() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null);
            var host = host(activity);
            View root = activity.getWindow().getDecorView();
            Bundle args = new Bundle();
            args.putBoolean("quickMeal",true);
            args.putString("day", "2026-01-02");
            host.getNavController().navigate(R.id.diary,args);
            await(() -> find(root,"餐照识别") != null);
            Portion p = Nutrition.portion(Nutrition.foods(gym.state().getValue()).get(0),
                    BigDecimal.valueOf(100), "g", true);
            Bundle result = new Bundle();
            result.putString("portions",new Gson().toJson(Collections.singletonList(p)));
            host.getChildFragmentManager().setFragmentResult("photoCandidates",result);
            await(() -> find(root,"确认新建餐次") != null);
            find(root,"确认新建餐次").performClick();
            assertTrue(gym.state().getValue().meals.isEmpty());
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            await(() -> gym.state().getValue().meals.size()==1 &&
                    host.getNavController().getCurrentDestination().getId() == R.id.today);
            args.remove("quickMeal");
            host.getNavController().navigate(R.id.diary,args);
            await(() -> find(root,"1 条记录") != null);
            find(root,"前一天").performClick();
            await(() -> find(root,"0 条记录") != null);
            assertEquals("2026-01-02",gym.state().getValue().meals.get(0).day);
        }
    }

    @Test public void wholeMealSheetPreservesUnknownsAndSavesOnce() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity = controller.get();
            var gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null);
            host(activity).getNavController().navigate(R.id.diary);
            View root = activity.getWindow().getDecorView();
            await(() -> find(root,"记一餐") != null);
            find(root,"记一餐").performClick();
            var dialog = ShadowDialog.getLatestDialog();
            assertTrue(dialog instanceof com.google.android.material.bottomsheet.BottomSheetDialog);
            var panel = dialog.getWindow().getDecorView();
            firstInput(panel).setText("合成测试餐");
            find(panel,"保存餐次").performClick();
            assertTrue(dialog.isShowing());
            assertTrue(gym.state().getValue().meals.isEmpty());
            var energy = (android.widget.EditText) panel.findViewById(find(panel,"热量 · 千卡").getLabelFor());
            energy.setText("330");
            var commit = find(panel,"保存餐次");
            commit.performClick();
            commit.performClick();
            await(() -> gym.state().getValue().meals.size() == 1);
            var actual = gym.state().getValue().meals.get(0);
            assertTrue(actual.whole);
            assertEquals("合成测试餐", actual.portions.get(0).food.name);
            assertEquals(0,BigDecimal.valueOf(330).compareTo(actual.portions.get(0).food.energy));
            assertNull(actual.portions.get(0).food.protein);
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
