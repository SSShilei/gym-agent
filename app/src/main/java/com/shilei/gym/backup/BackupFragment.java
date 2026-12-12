package com.shilei.gym.backup;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.lifecycle.*;
import com.shilei.gym.R;
import com.shilei.gym.common.ToolsFragment;
import com.shilei.gym.data.State;
import java.io.*;
import java.time.LocalDate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class BackupFragment extends ToolsFragment {
    private final ActivityResultLauncher<String> export = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/json"), uri -> file(uri, true));
    private final ActivityResultLauncher<String[]> restore = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> file(uri, false));

    public BackupFragment() { super(R.string.backup); }

    public static final class Files extends ViewModel {
        final ExecutorService io = Executors.newSingleThreadExecutor();
        final MutableLiveData<Event> result = new MutableLiveData<>();
        State frozen;
        boolean busy;
        @Override protected void onCleared() { io.shutdown(); }
    }
    private record Event(State before, State restored, String message) {}
    private Files files;

    @Override public void onViewCreated(@NonNull View view, Bundle state) {
        files = new ViewModelProvider(this).get(Files.class);
        gym.refresh();
        heading("保管一份本地副本");
        text("明文 JSON 包含日期计划、开练日期、训练配置、模板与周期、场地、收藏、已完成训练、测量、目标、餐次、食谱、条码、自建项目、器械和确认偏好。请妥善保管。进行中与放弃的训练、密钥、图片和临时任务不会导出。");
        button("导出私人记录", true, () -> {
            State current = gym.state().getValue();
            if (current == null || files.busy) return;
            confirm("导出明文文件", BackupCodec.exclusions(current) + "请选择安全的保存位置。", "选择位置", () -> {
                files.frozen = current;
                export.launch("gym-" + LocalDate.now() + ".json");
            });
        });
        heading("从文件替换");
        text("先核对内容并预览变化。确认后将整体替换本机数据，无法撤销。支持本应用导出的版本 1 和 2 文件，最大 8 MiB。");
        button("选择备份并预览", false, () -> {
            State current = gym.state().getValue();
            if (current == null || files.busy) return;
            if (current.active() != null) { toast("请先完成或放弃当前训练"); return; }
            files.frozen = current;
            restore.launch(new String[]{"application/json", "text/plain", "application/octet-stream"});
        });
        files.result.observe(getViewLifecycleOwner(), event -> {
            if (event == null) return;
            files.result.setValue(null);
            files.busy = false;
            if (event.restored == null) { toast(event.message); return; }
            confirm("确认替换全部本地记录？", event.message, "替换记录", () ->
                gym.replace(event.before, event.restored, s -> {
                    if (binding == null) return;
                    toast("已从备份恢复");
                    requireActivity().recreate();
                }));
        });
    }
    private void file(Uri uri, boolean writing) {
        State frozen = files.frozen;
        files.frozen = null;
        if (uri == null || frozen == null) return;
        files.busy = true;
        ContentResolver resolver = requireContext().getContentResolver();
        Files target = files;
        toast(writing ? "正在生成备份" : "正在验证文件");
        target.io.execute(() -> {
            try {
                if (writing) {
                    byte[] bytes = BackupCodec.encode(frozen);
                    try (OutputStream stream = resolver.openOutputStream(uri, "wt")) {
                        if (stream == null) throw new IOException();
                        stream.write(bytes);
                    }
                    target.result.postValue(new Event(frozen, null, "备份已导出"));
                } else {
                    State restored;
                    try (InputStream in = resolver.openInputStream(uri)) {
                        if (in == null) throw new IOException();
                        restored = BackupCodec.decode(in);
                    }
                    target.result.postValue(new Event(frozen, restored, BackupCodec.preview(frozen, restored)));
                }
            } catch (Exception e) {
                target.result.postValue(new Event(frozen, null, writing
                        ? "导出失败，请检查剩余空间、文件大小和保存位置" : "无法读取或验证备份，原数据未更改"));
            }
        });
    }
}
