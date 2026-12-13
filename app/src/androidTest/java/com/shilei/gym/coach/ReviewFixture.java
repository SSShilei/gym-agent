package com.shilei.gym.coach;

import java.util.function.Consumer;

/** Test-only SSE source. No transport or credentials. */
public final class ReviewFixture {
    private final StreamFrames frames = new StreamFrames();
    public void frame(String body, Consumer<String> visible) {
        frames.append("{\"choices\":[{\"index\":0,\"delta\":{\"reasoning_content\":\"hidden\",\"content\":"
                + new com.google.gson.Gson().toJson(body) + "}}]}",visible);
    }
}
