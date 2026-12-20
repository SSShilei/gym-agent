package com.shilei.gym.ui;

import static org.junit.Assert.*;

import android.graphics.drawable.BitmapDrawable;
import android.text.Spanned;
import android.text.style.URLSpan;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.shilei.gym.R;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Training;
import java.util.HashSet;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ExerciseIconTest {
    @Test public void allBuiltInsUseOfflineArtAndOnlyAssistedPullUpSharesAnIcon() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var context = instrumentation.getTargetContext();
        var exercises = Training.exercises(new State());
        var photos = new HashSet<Integer>();
        instrumentation.runOnMainSync(() -> {
            for (var exercise : exercises) {
                int res = ExerciseIcon.resource(exercise.id);
                var icon = ExerciseIcon.create(context, exercise.id);
                assertNotNull(exercise.id, icon.getDrawable());
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, icon.getImportantForAccessibility());
                photos.add(res);
                assertTrue(exercise.id, context.getResources().getResourceEntryName(res).startsWith("gymbells_"));
                assertTrue(exercise.id, icon.getDrawable() instanceof BitmapDrawable);
                var bitmap = ((BitmapDrawable) icon.getDrawable()).getBitmap();
                assertEquals(exercise.id, 192, bitmap.getWidth());
                assertEquals(exercise.id, 192, bitmap.getHeight());
            }
        });
        assertEquals(59, photos.size());
        assertEquals(60, exercises.size());
        assertEquals(R.drawable.gymbells_pull_up_end, ExerciseIcon.resource("pull-up"));
        assertEquals(ExerciseIcon.resource("pull-up"), ExerciseIcon.resource("assisted-pull-up"));
        assertNotEquals(ExerciseIcon.resource("pull-up"), ExerciseIcon.resource("chin-up"));
        assertEquals(R.drawable.v22_dumbbell, ExerciseIcon.resource(null));
        assertEquals(R.drawable.v22_dumbbell, ExerciseIcon.resource("custom-bench-press"));
    }

    @Test public void demonstrationsMatchTheListPoseAndPreserveCustomExerciseFallback() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var context = instrumentation.getTargetContext();
        var exercises = Training.exercises(new State());
        instrumentation.runOnMainSync(() -> {
            LinearLayout box = new LinearLayout(context);
            for (var exercise : exercises) {
                var art = ExerciseIcon.artwork(exercise.id);
                var res = context.getResources();
                String pose = res.getResourceEntryName(art.icon())
                        .replaceFirst("^gymbells_", "").replaceFirst("_(start|end)$", "");
                assertEquals(exercise.id, "gymbells_demo_" + pose, res.getResourceEntryName(art.demo()));
                ExerciseDiagram.addTo(box, exercise.id);
                ImageView image = (ImageView) box.getChildAt(0);
                assertEquals(ImageView.ScaleType.FIT_CENTER, image.getScaleType());
                var bitmap = ((BitmapDrawable) image.getDrawable()).getBitmap();
                assertEquals(exercise.id, 432, bitmap.getHeight());
                boolean single = switch (exercise.id) {
                    case "plank", "side-plank", "wall-sit", "leg-raise" -> true;
                    default -> false;
                };
                assertEquals(exercise.id, single ? 432 : 864, bitmap.getWidth());
                box.removeAllViews();
            }
            ExerciseDiagram.addTo(box, "custom-bench-press");
            assertEquals("暂无示范，可查看动作要点", box.getChildAt(0).getContentDescription());
        });
    }

    @Test public void attributionLinksSurvivePackaging() {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var credit = (Spanned) context.getText(R.string.gymbells_credit);
        var urls = new HashSet<String>();
        for (URLSpan span : credit.getSpans(0, credit.length(), URLSpan.class)) urls.add(span.getURL());
        assertTrue(urls.contains("https://gymbells.gellyfish.dev/"));
        assertTrue(urls.contains("https://creativecommons.org/licenses/by-nc/4.0/"));
    }
}
