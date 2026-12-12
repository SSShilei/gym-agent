package com.shilei.gym.media;

import android.content.Context;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.util.LruCache;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.Local;
import com.shilei.gym.nutrition.MealPhoto;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** All file operations and orphan collection share one queue. Room contains opaque file names only. */
public final class PrivateMedia {
    private PrivateMedia() {}
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    static final LruCache<String, Bitmap> cache = new LruCache<>(6 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getByteCount(); }
    };

    static File file(Context context, String dataset, String name) {
        if (!dataset.matches("[a-f0-9-]{36}") || !name.matches("[a-f0-9-]{36}\\.(jpg|mp4)"))
            throw new IllegalArgumentException("无效媒体编号");
        return new File(new File(root(context), dataset), name);
    }

    private static File root(Context context) {
        return new File(context.getNoBackupFilesDir(), "private-media");
    }

    static Bitmap thumbnail(File file) throws IOException {
        String path = file.getPath();
        Bitmap image = cache.get(path);
        if (image != null) return image;
        if (path.endsWith(".mp4")) {
            MediaMetadataRetriever reader = new MediaMetadataRetriever();
            try {
                reader.setDataSource(path);
                int width = Integer.parseInt(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                int height = Integer.parseInt(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                long duration = Long.parseLong(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                if (duration <= 0 || duration > 60000 || width <= 0 || height <= 0
                        || (long) width * height > 2073600) throw new IOException();
                image = reader.getFrameAtTime(0);
            } finally { reader.release(); }
        } else {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, options);
            options.inJustDecodeBounds = false;
            options.inSampleSize = 1;
            while (Math.max(options.outHeight, options.outWidth) / options.inSampleSize > 1000)
                options.inSampleSize *= 2;
            image = BitmapFactory.decodeFile(path, options);
        }
        if (image == null) throw new IOException();
        cache.put(path, image);
        return image;
    }

    static void store(Context context, State seen, String id, String day, Uri source, Bitmap capture)
            throws IOException {
        boolean video = day == null && source != null && "video/mp4".equals(context.getContentResolver().getType(source));
        String name = Models.id() + (video ? ".mp4" : ".jpg");
        File dest = file(context, seen.dataset, name);
        File dir = Objects.requireNonNull(dest.getParentFile());
        if ((!dir.isDirectory() && !dir.mkdirs()) || new android.os.StatFs(dir.getPath()).getAvailableBytes() < (video ? 36L : 5L) * 1024 * 1024)
            throw new IOException();
        File tmp = File.createTempFile("import-", ".tmp", dir);
        boolean committed = false;
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                if (capture != null) {
                    if (!capture.compress(Bitmap.CompressFormat.JPEG, 88, out)) throw new IOException();
                } else if (video) {
                    try (InputStream input = context.getContentResolver().openInputStream(source)) {
                        if (input == null) throw new IOException();
                        byte[] buffer = new byte[16384];
                        int size = 0;
                        for (int n; (n = input.read(buffer)) != -1;) {
                            if (n <= 0 || (size += n) > 32 * 1024 * 1024) throw new IOException();
                            out.write(buffer, 0, n);
                        }
                    }
                } else {
                    try (MealPhoto photo = MealPhoto.decode(context.getContentResolver().openInputStream(source))) {
                        if (!photo.preview().compress(Bitmap.CompressFormat.JPEG, 88, out)) throw new IOException();
                    }
                }
                out.getFD().sync();
            }
            if (!tmp.renameTo(dest)) throw new IOException();
            thumbnail(dest);
            new GymRepository(GymDatabase.open(context)).write(seen, current -> {
                Local old = current.local("media", id);
                if (old != null) current.local.remove(old);
                Local item = new Local();
                item.kind = "media";
                item.id = id;
                item.payload = name;
                item.day = day;
                current.local.add(item);
            });
            committed = true;
        } finally {
            if (tmp.exists()) tmp.delete();
            if (!committed) {
                cache.remove(dest.getPath());
                dest.delete();
            }
        }
        collect(context);
    }

    public static void collect(Context context) {
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            try {
                GymDatabase db = GymDatabase.open(app);
                if (!db.persistent()) return;
                State current = new GymRepository(db).read();
                Set<File> keep = new HashSet<>();
                for (Local local : current.local) if ("media".equals(local.kind))
                    keep.add(file(app, current.dataset, local.payload));
                File[] folders = root(app).listFiles();
                if (folders == null) return;
                for (File folder : folders) {
                    if (!folder.getName().matches("[a-f0-9-]{36}") || !folder.getCanonicalFile().equals(folder.getAbsoluteFile())) continue;
                    File[] files = folder.listFiles();
                    if (files == null) continue;
                    for (File item : files) if (!keep.contains(item) && item.isFile()) {
                        cache.remove(item.getPath());
                        item.delete();
                    }
                    if (!folder.getName().equals(current.dataset)) folder.delete();
                }
            } catch (IOException | RuntimeException unavailable) {
                // No deletion when the current references cannot be read. Retry at next startup.
            }
        });
    }
}
