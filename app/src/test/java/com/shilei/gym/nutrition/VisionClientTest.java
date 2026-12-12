package com.shilei.gym.nutrition;

import com.google.gson.Gson;
import com.shilei.gym.data.State;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisionClientTest {
    private final State state = new State();
    private static final String VALID = "{\"items\":[{\"name\":\"白米饭\",\"state\":\"煮熟\",\"unit\":\"g\",\"amount\":100}]}";

    private static String envelope(String content) {
        return new Gson().toJson(Map.of("choices", List.of(Map.of("finish_reason", "stop",
                "message", Map.of("content", content)))));
    }

    @Test public void candidateIsNotAnEntryAndCannotSupplyCalories() throws IOException {
        VisionClient.Reply reply = VisionClient.parse(envelope(VALID), state);
        assertNull(reply.usage());
        assertEquals("168878", reply.items().get(0).food.fdcId);
        assertTrue(reply.items().get(0).estimated);
        assertTrue(state.meals.isEmpty());
        assertThrows(IOException.class, () -> VisionClient.parse(
                envelope(VALID.replace("100", "100,\"energy\":200")), state));
        assertThrows(IOException.class, () -> VisionClient.parse(envelope(VALID.replace("g\"", "oz\"")), state));
        assertThrows(IOException.class, () -> VisionClient.parse(envelope(VALID).replace("stop", "length"), state));
        assertThrows(IOException.class, () -> VisionClient.parse(envelope(VALID.replace("100", "1e999")), state));
    }

    @Test public void unknownFoodAndMissingPortionStayPending() throws IOException {
        VisionClient.Reply reply = VisionClient.parse(envelope(VALID.replace("白米饭", "未匹配食物")
                .replace("100", "null")), state);
        assertNull(Nutrition.kcal(reply.items().get(0)));
    }

    @Test public void cancelledClientNeverStarts() {
        VisionClient client = new VisionClient();
        client.cancel();
        assertThrows(IOException.class, () -> client.recognize(null, null, null, state));
        assertFalse(VisionClient.supports("http://example.invalid"));
    }

    @Test public void inputLimitsAreCheckedBeforeDecode() throws IOException {
        assertEquals(1, MealPhoto.sample(2000, 2000));
        assertEquals(2, MealPhoto.sample(2001, 2000));
        assertEquals(4, MealPhoto.sample(4001, 4000));
        assertThrows(IOException.class, () -> MealPhoto.sample(Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertThrows(IOException.class, () -> MealPhoto.readLimited(new ByteArrayInputStream(new byte[13]), 12));
        assertEquals(12, MealPhoto.readLimited(new ByteArrayInputStream(new byte[12]), 12).length);
    }
}
