package com.shilei.gym.security;

import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.shilei.gym.R;
import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.common.ToolsFragment;
import com.shilei.gym.data.Models.Preference;
import com.shilei.gym.data.State;
import java.time.LocalDate;
import java.util.concurrent.Executors;

public final class CloudFragment extends ToolsFragment {
    private static final java.util.concurrent.ExecutorService CREDENTIALS = Executors.newSingleThreadExecutor();
    private static final String[] SCOPES = {"all", "weekdays", "weekends"};
    private static final String[] LABELS = {"每天", "工作日", "周末"};
    public CloudFragment() { super(R.string.cloud); }
    @Override public void onViewCreated(@NonNull View view, Bundle state) {
        requireActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        gym.state().observe(getViewLifecycleOwner(), this::render);
    }

    private void render(State s) {
        binding.content.removeAllViews();
        Vault vault = new Vault(requireContext());
        heading("DeepSeek");
        text("仅在你确认发送时联网，服务商可能收费并按其条款处理内容。关闭或清除密钥会撤销本机授权，已发出的内容无法收回。");
        MaterialSwitch enabled = add(new MaterialSwitch(requireContext()));
        enabled.setText("启用教练和餐照识别");
        enabled.setChecked(vault.enabled());
        EditText key = field(vault.hasKey() ? "密钥已加密，留空保留" : "API Key", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (android.os.Build.VERSION.SDK_INT >= 26)
            key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        EditText model = field("教练模型", vault.model(), InputType.TYPE_CLASS_TEXT);
        EditText vision = field("视觉模型，留空关闭识别", vault.vision(), InputType.TYPE_CLASS_TEXT);
        button("保存云端设置", true, () -> {
            String fresh = key.getText().toString().trim();
            key.setText("");
            String chat = model.getText().toString().trim();
            String image = vision.getText().toString().trim();
            boolean allow = enabled.isChecked();
            change(s, () -> vault.configure(fresh, chat, image, allow));
        });
        if (vault.hasKey()) button("清除本机密钥", false, () ->
                confirm("清除密钥并关闭联网？", "训练记录和已确认偏好将保留。", "清除", () -> change(s, vault::forget)));
        heading("长期训练偏好");
        text("按适用日期使用已启用的限制。多条同时生效时，按最短时长安排。");
        for (Preference item : s.preferences) {
            text(describe(s, item) + (item.enabled ? "" : " · 已停用") + "\n" + item.fromDay
                    + " 至 " + (item.untilDay == null ? "长期" : item.untilDay)
                    + ("coach".equals(item.source) ? " · 教练建议" : " · 手动"));
            button(item.enabled ? "停用" : "启用", false, () -> gym.write(s, current -> {
                Preference p = State.require(current.preferences, item.id);
                p.enabled = !p.enabled;
                p.revision++;
            }));
            button("删除这条偏好", false, () -> confirm("删除这条偏好？", describe(s, item), "删除",
                    () -> gym.write(s, current -> current.preferences.removeIf(p -> p.id.equals(item.id)))));
        }
        heading("新增或修改偏好");
        Spinner scope = add(new Spinner(requireContext()));
        scope.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, LABELS));
        scope.setMinimumHeight(dp(48));
        EditText minutes = field("分钟（1–300）", "", InputType.TYPE_CLASS_NUMBER);
        EditText from = field("生效日 yyyy-MM-dd", LocalDate.now().toString(), InputType.TYPE_CLASS_DATETIME);
        EditText until = field("截止日，留空长期", "", InputType.TYPE_CLASS_DATETIME);
        text("按上面的日期与范围单独保存每项。目标与场地仅在周问卷里提示，选择后才纳入本次条件。");
        Spinner goals = add(new Spinner(requireContext()));
        goals.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item,
                com.shilei.gym.agent.WeekSurvey.Key.GOAL.choices));
        goals.setMinimumHeight(dp(48));
        java.util.function.BiConsumer<String,String> save = (kind, value) -> {
            Preference p = new Preference();
            p.key = kind;
            p.scope = SCOPES[scope.getSelectedItemPosition()];
            p.value = value;
            p.fromDay = from.getText().toString().trim();
            p.untilDay = until.length() == 0 ? null : until.getText().toString().trim();
            p.source = "manual";
            try { BackupCodec.validatePreference(p); }
            catch (RuntimeException e) { toast("请核对分钟数和起止日期"); return; }
            confirm("保存长期偏好？", describe(s, p) + "\n" + p.fromDay + " 至 "
                    + (p.untilDay == null ? "长期" : p.untilDay)
                    + "。会替换相同范围和起止日的同类偏好。", "保存",
                    () -> gym.write(s, current -> remember(current, p)));
        };
        button("保存训练目标", false, () -> save.accept("goal", goals.getSelectedItem().toString()));
        if (!s.venues.isEmpty()) {
            Spinner places = add(new Spinner(requireContext()));
            java.util.List<String> names = new java.util.ArrayList<>();
            s.venues.forEach(v -> names.add(v.name));
            places.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, names));
            places.setMinimumHeight(dp(48));
            button("保存场地偏好", false, () -> save.accept("venue", s.venues.get(places.getSelectedItemPosition()).id));
        } else text("在器械管理中添加场地后可保存场地偏好。");
        button("保存时长限制", true, () -> save.accept("minutes", minutes.getText().toString().trim()));
    }
    private static String describe(State s, Preference p) {
        if (!"venue".equals(p.key)) return describe(p);
        return describe(p) + " · " + State.require(s.venues, p.value).name;
    }

    public static String describe(Preference p) {
        if(p.key.startsWith("exclude/"))return "教练排课排除 · "+State.require(
                com.shilei.gym.training.Training.exercises(new State()),p.value).name;
        int i = java.util.Arrays.asList(SCOPES).indexOf(p.scope);
        return LABELS[Math.max(i, 0)] + " · " + switch (p.key) {
            case "goal" -> "目标 " + p.value;
            case "venue" -> "常用场地";
            case "equipment" -> "优先使用 " + p.value;
            default -> "最多 " + p.value + " 分钟";
        };
    }
    public static void remember(State s, Preference p) {
        BackupCodec.validatePreference(p);
        for (Preference old : s.preferences) {
            if (old.key.equals(p.key) && old.scope.equals(p.scope) && old.fromDay.equals(p.fromDay)
                    && java.util.Objects.equals(old.untilDay, p.untilDay)) {
                old.enabled = true;
                old.value = p.value;
                old.source = p.source;
                old.revision++;
                return;
            }
        }
        s.preferences.add(p);
    }

    private interface Change { void run() throws Exception; }
    private void change(State seen, Change change) {
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        var owner = gym;
        var db = com.shilei.gym.data.GymDatabase.open(requireContext());
        var repository = new com.shilei.gym.data.GymRepository(db);
        Vault config = new Vault(requireContext().getApplicationContext());
        CREDENTIALS.execute(() -> {
            try {
                change.run();
                com.shilei.gym.assistant.WeekSessions.revoke(db, config.version());
                State current = repository.read();
                if (current.dataset.equals(seen.dataset)) repository.write(current,
                        s -> s.local.removeIf(l -> "preferenceCandidate".equals(l.kind)));
                main.post(() -> {
                    owner.refresh();
                    toast("云端设置已更新");
                });
            } catch (Exception e) {
                main.post(() -> {
                    owner.refresh();
                    toast("请检查保存结果、模型名和密钥。密钥失效时先清除再填写。");
                });
            }
        });
    }
    @Override public void onDestroyView() {
        requireActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        super.onDestroyView();
    }
}
