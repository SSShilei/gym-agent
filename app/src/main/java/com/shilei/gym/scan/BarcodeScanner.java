package com.shilei.gym.scan;

import android.Manifest;
import android.content.pm.PackageManager;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.ImageProxy;
import androidx.camera.view.*;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Local camera analysis only. Frames and intermediate pixels never reach the diary. */
public final class BarcodeScanner {
    private final Fragment owner;
    private final ActivityResultLauncher<String> permission;
    private final Consumer<String> result;
    public BarcodeScanner(Fragment owner, Consumer<String> result) {
        this.owner = owner;
        this.result = result;
        permission = owner.registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
            if (owner.getView() == null) return;
            if (ok) open(); else unavailable();
        });
    }

    public void scan() {
        if (ContextCompat.checkSelfPermission(owner.requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) open();
        else permission.launch(Manifest.permission.CAMERA);
    }

    private void unavailable() {
        Toast.makeText(owner.requireContext(), "相机不可用，可以手动输入商品码", Toast.LENGTH_SHORT).show();
    }

    private void open() {
        var context = owner.requireContext();
        PreviewView preview = new PreviewView(context);
        preview.setMinimumHeight(Math.round(240 * context.getResources().getDisplayMetrics().density));
        var dialog = new MaterialAlertDialogBuilder(context).setTitle("把商品条码横放在画面中央")
                .setView(preview).setNegativeButton("手动输入", null).create();
        LifecycleOwner life = owner.getViewLifecycleOwner();
        LifecycleCameraController camera = new LifecycleCameraController(context);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        DefaultLifecycleObserver observer = new DefaultLifecycleObserver() {
            @Override public void onStop(LifecycleOwner source) { dialog.dismiss(); }
        };
        life.getLifecycle().addObserver(observer);
        dialog.setOnDismissListener(d -> {
            life.getLifecycle().removeObserver(observer);
            camera.clearImageAnalysisAnalyzer();
            camera.unbind();
            worker.shutdown();
        });
        dialog.show();
        try {
            camera.setEnabledUseCases(CameraController.IMAGE_ANALYSIS);
            camera.setImageAnalysisAnalyzer(worker, new androidx.camera.core.ImageAnalysis.Analyzer() {
                private String previous;
                @Override public void analyze(@androidx.annotation.NonNull ImageProxy frame) {
                    try {
                        String found = decode(frame);
                        if (found != null && found.equals(previous)) preview.post(() -> {
                            if (!dialog.isShowing() || !life.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) return;
                            dialog.dismiss();
                            result.accept(found);
                        });
                        previous = found;
                    } finally { frame.close(); }
                }
            });
            preview.setController(camera);
            camera.bindToLifecycle(life);
        } catch (RuntimeException denied) { dialog.dismiss(); unavailable(); }
    }

    private static String decode(ImageProxy frame) {
        ImageProxy.PlaneProxy plane = frame.getPlanes()[0];
        ByteBuffer y = plane.getBuffer();
        for (int axis = 0; axis < 2; axis++) {
            int[] pixels = new int[axis == 0 ? frame.getWidth() : frame.getHeight()];
            int other = axis == 0 ? frame.getHeight() : frame.getWidth();
            for (int at = 4; at <= 6; at++) {
                int start = y.position() + (other * at / 10) * (axis == 0 ? plane.getRowStride() : plane.getPixelStride());
                int stride = axis == 0 ? plane.getPixelStride() : plane.getRowStride();
                if (start + stride * (pixels.length - 1) >= y.limit()) continue;
                for (int i = 0; i < pixels.length; i++) pixels[i] = y.get(start + stride * i) & 255;
                String code = Ean.read(pixels);
                if (code != null) return code;
                for (int i = 0, j = pixels.length - 1; i < j; i++, j--) {
                    int value = pixels[i]; pixels[i] = pixels[j]; pixels[j] = value;
                }
                code = Ean.read(pixels);
                if (code != null) return code;
            }
        }
        return null;
    }
}
