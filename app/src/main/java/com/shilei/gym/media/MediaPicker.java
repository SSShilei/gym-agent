package com.shilei.gym.media;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.activity.result.*;
import androidx.activity.result.contract.ActivityResultContracts.*;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.*;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.shilei.gym.R;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.Local;
import java.io.File;
import java.lang.ref.WeakReference;

public final class MediaPicker {
    private final Fragment owner;
    private final ActivityResultLauncher<PickVisualMediaRequest> picker;
    private final ActivityResultLauncher<Void> capture;
    private final ActivityResultLauncher<String> permission;
    private final Handler main = new Handler(Looper.getMainLooper());

    public static final class Selection extends ViewModel {
        String id, day;
        State source;
    }

    public MediaPicker(Fragment owner) {
        this.owner = owner;
        picker = owner.registerForActivityResult(new PickVisualMedia(), uri -> save(uri, null));
        capture = owner.registerForActivityResult(new TakePicturePreview(), bitmap -> save(null, bitmap));
        permission = owner.registerForActivityResult(new RequestPermission(), granted -> {
            if (granted) take();
            else info("未授权相机，仍可从相册选择");
        });
    }

    private GymViewModel model() {
        return new ViewModelProvider(owner.requireActivity()).get(GymViewModel.class);
    }

    private Selection selection() { return new ViewModelProvider(owner).get(Selection.class); }

    private void info(String message) {
        if (owner.getView() != null) Toast.makeText(owner.requireContext(), message, Toast.LENGTH_LONG).show();
    }

    private void take() {
        try { capture.launch(null); }
        catch (RuntimeException missing) { info("相机不可用，请从相册选择"); }
    }

    private void save(Uri uri, Bitmap image) {
        Selection current = selection();
        State before = current.source;
        current.source = null;
        if (uri == null && image == null) return;
        if (before == null) { info("页面已变化，请重新选择"); return; }
        Context context = owner.requireContext().getApplicationContext();
        GymViewModel gym = model();
        String id = current.id, day = current.day;
        PrivateMedia.IO.execute(() -> {
            try {
                PrivateMedia.store(context, before, id, day, uri, image);
                main.post(gym::refresh);
            } catch (Exception | OutOfMemoryError failed) {
                main.post(() -> info("未保存。请核对可用空间和记录版本，图片限 20 MiB，动作视频限 1 分钟、1080p、32 MiB"));
            }
        });
    }

    public boolean show(LinearLayout parent, String exerciseId, boolean editable) {
        return display(parent, "exercise/" + exerciseId, null, editable);
    }

    public boolean body(LinearLayout parent, String day, String angle, boolean editable) {
        return display(parent, "body/" + day + "/" + angle, day, editable);
    }

    private boolean display(LinearLayout parent, String id, String day, boolean editable) {
        GymViewModel gym = model();
        State state = gym.state().getValue();
        if (state == null) return false;
        Local ref = state.local("media", id);
        if (ref != null) image(parent, PrivateMedia.file(parent.getContext(), state.dataset, ref.payload));
        if (!editable) return ref != null;
        String type = day == null ? "示范图片或 MP4" : "对比照";
        button(parent, (ref == null ? "选择" : "替换") + type, () -> {
            Selection target = selection();
            target.source = state;
            target.id = id;
            target.day = day;
            picker.launch(new PickVisualMediaRequest.Builder().setMediaType(day == null
                    ? PickVisualMedia.ImageAndVideo.INSTANCE : PickVisualMedia.ImageOnly.INSTANCE).build());
        });
        if (day != null) button(parent, ref == null ? "拍摄对比照" : "重拍并替换", () -> {
            Selection target = selection();
            target.source = state;
            target.id = id;
            target.day = day;
            permission.launch(android.Manifest.permission.CAMERA);
        });
        if (ref != null) button(parent, "删除本地副本", () -> {
            Context app = owner.requireContext().getApplicationContext();
            track(new MaterialAlertDialogBuilder(parent.getContext()).setTitle("删除这份私有媒体？")
                    .setMessage("仅删除应用内副本。测量记录和相册原件会保留。")
                    .setNegativeButton("保留", null).setPositiveButton("删除", (d, i) ->
                            gym.write(state, s -> s.local.remove(s.local("media", id)),
                                    saved -> PrivateMedia.collect(app))).create());
        });
        return ref != null;
    }

    private void button(LinearLayout parent, String label, Runnable action) {
        MaterialButton button = new MaterialButton(parent.getContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setOnClickListener(v -> action.run());
        parent.addView(button, -1, -2);
    }

    private void image(LinearLayout parent, File file) {
        ImageView view = new ImageView(parent.getContext());
        boolean video = file.getName().endsWith(".mp4");
        view.setImageResource(R.drawable.ic_gym);
        view.setContentDescription(video ? "点击播放动作短片" : "点击放大本地图片");
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        parent.addView(view, -1, Math.round(164 * parent.getResources().getDisplayMetrics().density));
        WeakReference<ImageView> target = new WeakReference<>(view);
        Lifecycle life = owner.getViewLifecycleOwner().getLifecycle();
        PrivateMedia.IO.execute(() -> {
            try {
                Bitmap bitmap = PrivateMedia.thumbnail(file);
                main.post(() -> {
                    ImageView image = target.get();
                    if (life.getCurrentState() == Lifecycle.State.DESTROYED || image == null) return;
                    image.setImageBitmap(bitmap);
                    image.setOnClickListener(v -> expand(file, bitmap, video));
                });
            } catch (Exception | OutOfMemoryError ignored) {
                main.post(() -> {
                    ImageView image = target.get();
                    if (image != null && life.getCurrentState() != Lifecycle.State.DESTROYED)
                        image.setContentDescription("无法显示媒体，可重新选择");
                });
            }
        });
    }

    private void expand(File file, Bitmap bitmap, boolean video) {
        Context context = owner.requireContext();
        View content;
        if (video) {
            VideoView player = new VideoView(context);
            player.setMediaController(new MediaController(context));
            player.setVideoPath(file.getPath());
            player.setOnErrorListener((p, what, extra) -> { info("无法播放，请更换短片"); return true; });
            player.start();
            content = player;
        } else {
            ImageView full = new ImageView(context);
            full.setAdjustViewBounds(true);
            full.setImageBitmap(bitmap);
            content = full;
        }
        Dialog dialog = new MaterialAlertDialogBuilder(context).setView(content)
                .setPositiveButton("关闭", null).create();
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        track(dialog, () -> { if (content instanceof VideoView v) v.stopPlayback(); });
    }

    private void track(Dialog dialog) { track(dialog, () -> {}); }

    private void track(Dialog dialog, Runnable onDismiss) {
        Lifecycle life = owner.getViewLifecycleOwner().getLifecycle();
        DefaultLifecycleObserver observer = new DefaultLifecycleObserver() {
            @Override public void onStop(LifecycleOwner owner) { dialog.dismiss(); }
        };
        life.addObserver(observer);
        dialog.setOnDismissListener(d -> {
            life.removeObserver(observer);
            onDismiss.run();
        });
        dialog.show();
    }
}
