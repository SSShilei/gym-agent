package com.shilei.gym.media;

import static org.junit.Assert.*;
import android.content.Context;
import android.graphics.Bitmap;
import com.shilei.gym.data.*;
import com.shilei.gym.backup.BackupCodec;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowStatFs;
import org.robolectric.util.ReflectionHelpers;

/** This class runs only in an isolated Robolectric virtual filesystem. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PrivateMediaTest {
    private final Context app = RuntimeEnvironment.getApplication();
    private final GymDatabase db = GymDatabase.open(app);
    private final GymRepository repo = new GymRepository(db);
    private final String day = "2026-10-11", key = "body/" + day + "/front";

    @After public void close() throws Exception {
        PrivateMedia.IO.submit(() -> {}).get(10, TimeUnit.SECONDS);
        db.close();
        ReflectionHelpers.setStaticField(GymDatabase.class, "instance", null);
    }
    @Test public void lowSpacePreservesOriginalThenDeletionCollectsOnlyOrphans() throws Exception {
        PrivateMedia.IO.submit(() -> {
            State data = repo.read();
            File dir = PrivateMedia.file(app, data.dataset, Models.id() + ".jpg").getParentFile();
            assertNotNull(dir);
            Bitmap bitmap = Bitmap.createBitmap(36, 48, Bitmap.Config.ARGB_8888);
            ShadowStatFs.registerStats(dir.getPath(), 50000, 40000, 40000);
            PrivateMedia.store(app, data, key, day, null, bitmap);
            State saved = repo.read();
            String ref = saved.local("media", key).payload;
            File photo = PrivateMedia.file(app, data.dataset, ref);
            assertTrue(photo.isFile());
            assertFalse(new String(BackupCodec.encode(saved), StandardCharsets.UTF_8).contains(ref));
            ShadowStatFs.registerStats(dir.getPath(), 50000, 1, 1);
            assertThrows(IOException.class, () -> PrivateMedia.store(app, saved, key, day, null, bitmap));
            assertEquals(ref, repo.read().local("media", key).payload);
            assertTrue(photo.isFile());
            repo.write(saved, s -> s.local.remove(s.local("media", key)));
            PrivateMedia.collect(app);
            return photo;
        }).get(15, TimeUnit.SECONDS);
        PrivateMedia.IO.submit(() -> {
            State clean = repo.read();
            File dir = PrivateMedia.file(app, clean.dataset, Models.id() + ".jpg").getParentFile();
            assertArrayEquals(new String[0], dir.list());
            assertNull(clean.local("media", key));
        }).get(10, TimeUnit.SECONDS);
    }

    @Test public void sameCountReplacementRejectsStalePreviewAndPreservesActualFile() throws Exception {
        PrivateMedia.IO.submit(() -> {
            State original = repo.read();
            File dir = PrivateMedia.file(app, original.dataset, Models.id() + ".jpg").getParentFile();
            ShadowStatFs.registerStats(dir.getPath(), 50000, 40000, 40000);
            Bitmap bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
            PrivateMedia.store(app, original, key, day, null, bitmap);
            State preview = repo.read();
            State archive = BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(preview)));
            String first = preview.local("media", key).payload;
            PrivateMedia.store(app, preview, key, day, null, bitmap);
            State changed = repo.read();
            String latest = changed.local("media", key).payload;
            assertNotEquals(first, latest);
            assertEquals(preview.local.size(), changed.local.size());
            assertThrows(IllegalStateException.class, () -> repo.replace(preview, archive));
            assertEquals(latest, repo.read().local("media", key).payload);
            assertTrue(PrivateMedia.file(app, changed.dataset, latest).isFile());
            State replaced = repo.replace(changed, archive);
            assertThrows(IllegalStateException.class, () -> PrivateMedia.store(app, changed, key, day, null, bitmap));
            assertNotEquals(changed.dataset, replaced.dataset);
            assertNull(repo.read().local("media", key));
            PrivateMedia.collect(app);
            return null;
        }).get(20, TimeUnit.SECONDS);
    }

    @Test public void noPathEscapeOrStaleMediaReference() {
        assertThrows(IllegalArgumentException.class, () -> PrivateMedia.file(app, Models.id(), "../photo.jpg"));
        assertThrows(IllegalArgumentException.class, () -> PrivateMedia.file(app, "..", Models.id() + ".jpg"));
    }
}
