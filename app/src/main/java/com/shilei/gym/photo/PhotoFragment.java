package com.shilei.gym.photo;

import android.Manifest;
import android.content.ContentResolver;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.ImageView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts.*;
import androidx.annotation.NonNull;
import androidx.camera.core.*;
import androidx.camera.view.*;
import androidx.core.content.ContextCompat;
import com.google.gson.Gson;
import com.shilei.gym.R;
import com.shilei.gym.common.ToolsFragment;
import com.shilei.gym.data.*;
import com.shilei.gym.nutrition.*;
import com.shilei.gym.security.Vault;
import java.util.concurrent.*;

/** No persisted URI, image file, retry, or saved instance image state. */
public final class PhotoFragment extends ToolsFragment {
    private final Handler main = new Handler(Looper.getMainLooper());
    private ExecutorService worker;
    private LifecycleCameraController camera;
    private MealPhoto image;
    private ImageView preview;
    private VisionClient request;
    private volatile int generation;
    private final ActivityResultLauncher<PickVisualMediaRequest> picker =
            registerForActivityResult(new PickVisualMedia(), uri -> {
                if (uri == null || binding == null) return;
                ContentResolver resolver = requireContext().getContentResolver();
                load(() -> MealPhoto.decode(resolver.openInputStream(uri)));
            });
    private final ActivityResultLauncher<String> permission =
            registerForActivityResult(new RequestPermission(), allowed -> {
                if (binding == null) return;
                if (allowed) camera();
                else toast("未授权相机，可从相册选择或返回手动记餐");
            });

    public PhotoFragment() { super(R.string.photo); }

    @Override public void onViewCreated(@NonNull View view, Bundle state) {
        requireActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        worker = Executors.newSingleThreadExecutor();
        home();
    }
    private void home() {
        reset();
        Vault vault = new Vault(requireContext());
        heading("先看清，再发送");
        text("照片只在本次操作的内存中处理。发送前可旋转、裁剪或取消。不会保存照片，也不会更改相册原图。");
        if (!vault.enabled() || !VisionClient.supports(vault.vision())) {
            text("请在设置中启用云端功能并配置可用的视觉模型。当前可以手动记餐。");
        } else {
            button("拍一张", true, () -> permission.launch(Manifest.permission.CAMERA));
            button("从相册选择", false, () ->
                    picker.launch(new PickVisualMediaRequest.Builder()
                            .setMediaType(PickVisualMedia.ImageOnly.INSTANCE).build()));
        }
        button("返回手动记餐", false, this::back);
    }
    private void camera() {
        reset();
        int ticket = generation;
        try {
            PreviewView live = add(new PreviewView(requireContext()));
            live.getLayoutParams().height = dp(350);
            camera = new LifecycleCameraController(requireContext());
            camera.setEnabledUseCases(CameraController.IMAGE_CAPTURE);
            camera.bindToLifecycle(getViewLifecycleOwner());
            live.setController(camera);
            button("拍摄餐食", true, () -> {
                if (camera == null || ticket != generation) return;
                try {
                    camera.takePicture(ContextCompat.getMainExecutor(requireContext()),
                            new ImageCapture.OnImageCapturedCallback() {
                        @Override public void onCaptureSuccess(@NonNull ImageProxy proxy) {
                            if (generation != ticket || binding == null) { proxy.close(); return; }
                            load(() -> MealPhoto.capture(proxy));
                        }
                        @Override public void onError(@NonNull ImageCaptureException exception) {
                            fail(ticket, "相机不可用，请从相册选择");
                        }
                    });
                } catch (RuntimeException e) { fail(ticket, "无法拍摄，请尝试从相册选择"); }
            });
            button("取消拍摄", false, this::home);
        } catch (RuntimeException e) { fail(ticket, "当前设备无法使用相机"); }
    }

    private void load(Callable<MealPhoto> operation) {
        int ticket = ++generation;
        if (preview != null) preview.setImageDrawable(null);
        image = null; // ownership passes to the worker
        binding.content.removeAllViews();
        text("正在处理图片…");
        button("取消", false, this::home);
        worker.execute(() -> {
            try {
                MealPhoto result = operation.call();
                main.post(() -> {
                    if (ticket != generation || binding == null) { result.close(); return; }
                    if (camera != null) { camera.unbind(); camera = null; }
                    show(result);
                });
            } catch (Exception e) {
                main.post(() -> fail(ticket, "无法处理这张图片，请改用 20 MiB 以内的 JPEG、PNG 或 WebP"));
            }
        });
    }

    private void show(MealPhoto photo) {
        image = photo;
        binding.content.removeAllViews();
        preview = add(new ImageView(requireContext()));
        preview.setContentDescription("将要发送的餐照");
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.getLayoutParams().height = dp(270);
        preview.setImageBitmap(photo.preview());
        text("仅发送上方图片和识别要求到 DeepSeek。云端处理受服务商条款约束，取消不能收回已发送的内容。");
        button("确认发送这张图片", true, this::send);
        button("顺时针旋转", false, () -> edit(photo, true));
        button("居中裁为正方形", false, () -> edit(photo, false));
        button("丢弃并重选", false, this::home);
    }
    private void edit(MealPhoto photo, boolean rotate) {
        load(() -> {
            try {
                if (rotate) photo.rotate();
                else {
                    Bitmap b = photo.preview();
                    int size = Math.min(b.getWidth(), b.getHeight());
                    int x = (b.getWidth() - size) / 2, y = (b.getHeight() - size) / 2;
                    photo.crop(new Rect(x, y, x + size, y + size));
                }
                return photo;
            } catch (Exception e) { photo.close(); throw e; }
        });
    }
    private void send() {
        State seen = gym.state().getValue();
        if (image == null || seen == null) return;
        Vault vault = new Vault(requireContext());
        long version = vault.version();
        int ticket = ++generation;
        preview.setImageDrawable(null);
        MealPhoto source = image;
        image = null;
        VisionClient client = new VisionClient();
        GymRepository repository = new GymRepository(GymDatabase.open(requireContext()));
        request = client;
        binding.content.removeAllViews();
        text("正在识别，可能需要约 30 秒…");
        button("取消识别", false, this::home);
        worker.execute(() -> {
            long started = SystemClock.elapsedRealtime();
            RunMetrics stats = new RunMetrics(RunMetrics.Operation.PHOTO);
            try (source) {
                String key = vault.unlock();
                if (ticket != generation || version != vault.version()) return;
                stats.requests = 1;
                var portions = client.recognize(source, key, vault.vision(), seen);
                if (portions.isEmpty()) throw new IllegalStateException();
                stats.outcome = RunMetrics.Outcome.COMPLETED;
                stats.candidates = portions.size();
                String json = new Gson().toJson(portions);
                main.post(() -> {
                    if (ticket != generation || binding == null) return;
                    if (version != vault.version() || gym.state().getValue() != seen) {
                        fail(ticket, "记录或授权已变化，请重新选择"); return;
                    }
                    Bundle result = new Bundle();
                    result.putString("portions", json);
                    getParentFragmentManager().setFragmentResult("photoCandidates", result);
                    back();
                });
            } catch (Exception e) {
                main.post(() -> fail(ticket, "识别未完成，请检查网络与云端设置，或返回手动录入"));
            } finally {
                stats.elapsedMillis = SystemClock.elapsedRealtime() - started;
                stats.collectPhoto(client.usage());
                if (ticket != generation && stats.outcome != RunMetrics.Outcome.COMPLETED)
                    stats.outcome = RunMetrics.Outcome.CANCELLED;
                else if (stats.elapsedMillis >= 30000) stats.outcome = RunMetrics.Outcome.TIMEOUT;
                repository.metrics(seen, stats);
            }
        });
    }
    private void fail(int ticket, String message) {
        if (binding != null && generation == ticket) { home(); toast(message); }
    }
    private void reset() {
        generation++;
        if (camera != null) { camera.unbind(); camera = null; }
        if (preview != null) { preview.setImageDrawable(null); preview = null; }
        if (image != null) { image.close(); image = null; }
        if (request != null) { request.cancel(); request = null; }
        binding.content.removeAllViews();
    }
    @Override public void onDestroyView() {
        reset();
        worker.shutdown();
        requireActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        super.onDestroyView();
    }
}
