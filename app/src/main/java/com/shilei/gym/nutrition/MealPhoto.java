package com.shilei.gym.nutrition;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import androidx.exifinterface.media.ExifInterface;
import androidx.camera.core.ImageProxy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** Single-use in-memory photo. The displayed bitmap is decoded from the actual outbound JPEG. */
public final class MealPhoto implements AutoCloseable {
    static final int SOURCE_LIMIT = 20 * 1024 * 1024;
    static final int PIXELS = 4_000_000;
    static final int OUTPUT_LIMIT = 2 * 1024 * 1024;
    private Bitmap preview;
    private byte[] jpeg;

    private MealPhoto(Bitmap bitmap) throws IOException {
        encode(bitmap);
    }

    /** Takes ownership of the temporary input stream. No URI is kept. */
    public static MealPhoto decode(InputStream input) throws IOException {
        if (input == null) throw new IOException("无法读取图片");
        byte[] data;
        try (InputStream source = input) {
            data = readLimited(source, SOURCE_LIMIT);
        } catch (OutOfMemoryError e) {
            throw new IOException("内存不足，请选择更小的图片");
        }
        try {
            return prepare(data, null);
        } finally {
            Arrays.fill(data, (byte) 0);
        }
    }

    /** Takes ownership of a CameraX ImageCapture JPEG. No temporary camera file. */
    public static MealPhoto capture(ImageProxy image) throws IOException {
        byte[] data;
        int degrees;
        try {
            if (image.getFormat() != ImageFormat.JPEG || image.getPlanes().length != 1) {
                throw new IOException("请使用 JPEG 照片");
            }
            ByteBuffer buffer = image.getPlanes()[0].getBuffer().duplicate();
            buffer.rewind();
            if (buffer.remaining() > SOURCE_LIMIT) throw new IOException("图片超过 20 MiB");
            data = new byte[buffer.remaining()];
            buffer.get(data);
            degrees = image.getImageInfo().getRotationDegrees();
        } catch (OutOfMemoryError e) {
            throw new IOException("内存不足，请降低相机分辨率");
        } finally {
            image.close();
        }
        try {
            return prepare(data, degrees);
        } finally {
            Arrays.fill(data, (byte) 0);
        }
    }

    static byte[] readLimited(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] block = new byte[8192];
        for (;;) {
            int count = input.read(block, 0, Math.min(block.length, limit - out.size() + 1));
            if (count == -1) return out.toByteArray();
            if (count == 0 || out.size() + count > limit) throw new IOException("内容为空或超过大小限制");
            out.write(block, 0, count);
        }
    }

    static int sample(int width, int height) throws IOException {
        if (width <= 0 || height <= 0 || width > 65535 || height > 65535) {
            throw new IOException("图片尺寸无效");
        }
        int scale = 1;
        while (((width + scale - 1L) / scale) * ((height + scale - 1L) / scale) > PIXELS) {
            scale *= 2;
        }
        return scale;
    }

    private static MealPhoto prepare(byte[] data, Integer degrees) throws IOException {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (!("image/jpeg".equals(opts.outMimeType) || "image/png".equals(opts.outMimeType)
                    || "image/webp".equals(opts.outMimeType))) {
                throw new IOException("请选择 JPEG、PNG 或 WebP 图片");
            }
            opts.inSampleSize = sample(opts.outWidth, opts.outHeight);
            opts.inJustDecodeBounds = false;
            opts.inScaled = false;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Matrix matrix = new Matrix();
            if (degrees != null) {
                matrix.setRotate(degrees);
            } else if ("image/jpeg".equals(opts.outMimeType)) {
                ExifInterface exif = new ExifInterface(new ByteArrayInputStream(data));
                orient(matrix, exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1));
            }
            Bitmap decoded = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (decoded == null || (long) decoded.getWidth() * decoded.getHeight() > PIXELS) {
                if (decoded != null) decoded.recycle();
                throw new IOException("图片损坏或解码尺寸超限");
            }
            Bitmap transformed = decoded;
            try {
                if (!matrix.isIdentity()) {
                    transformed = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(),
                            matrix, true);
                    if (transformed != decoded) decoded.recycle();
                }
                return new MealPhoto(transformed);
            } finally {
                if (!decoded.isRecycled()) decoded.recycle();
                if (transformed != decoded) transformed.recycle();
            }
        } catch (OutOfMemoryError | RuntimeException badImage) {
            throw new IOException("图片无法处理，请尝试较小的照片");
        }
    }

    private static void orient(Matrix m, int orientation) {
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1, 1);
            case ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180);
            case ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1, -1);
            case ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90); m.postScale(-1, 1); }
            case ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90);
            case ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(270); m.postScale(-1, 1); }
            case ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(270);
            default -> { /* Normal or absent EXIF. User can rotate before consenting. */ }
        }
    }

    public synchronized Bitmap preview() {
        if (preview == null) throw new IllegalStateException("照片已释放，请重新选择");
        return preview;
    }

    public synchronized void crop(Rect crop) throws IOException {
        Bitmap current = preview();
        if (crop == null || crop.isEmpty() || crop.left < 0 || crop.top < 0 ||
                crop.right > current.getWidth() || crop.bottom > current.getHeight()) {
            throw new IOException("请检查裁剪范围");
        }
        transform(crop, new Matrix());
    }

    public synchronized void rotate() throws IOException {
        Matrix rotation = new Matrix();
        rotation.setRotate(90);
        transform(new Rect(0, 0, preview().getWidth(), preview().getHeight()), rotation);
    }

    private void transform(Rect crop, Matrix m) throws IOException {
        try {
            Bitmap bitmap = Bitmap.createBitmap(preview, crop.left, crop.top, crop.width(), crop.height(), m, true);
            if (bitmap != preview) {
                try {
                    encode(bitmap);
                } finally {
                    bitmap.recycle();
                }
            }
        } catch (OutOfMemoryError | RuntimeException failed) {
            throw new IOException("图片处理失败");
        }
    }

    private void encode(Bitmap bitmap) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output) ||
                output.size() == 0 || output.size() > OUTPUT_LIMIT) {
            throw new IOException("处理后的照片过大，请选择更小的图片");
        }
        byte[] bytes = output.toByteArray();
        Bitmap displayed = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (displayed == null) throw new IOException("无法显示预览");
        if (jpeg != null) Arrays.fill(jpeg, (byte) 0);
        preview = displayed;
        jpeg = bytes;
    }

    synchronized byte[] snapshot() throws IOException {
        if (jpeg == null) throw new IOException("请重新选择照片");
        return jpeg.clone();
    }

    @Override public synchronized void close() {
        if (jpeg != null) Arrays.fill(jpeg, (byte) 0);
        jpeg = null;
        // The UI may still be finishing a draw. Let Android reclaim rendered bitmaps safely.
        preview = null;
    }
}
