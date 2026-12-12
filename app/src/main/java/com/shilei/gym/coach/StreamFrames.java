package com.shilei.gym.coach;

import static com.shilei.gym.coach.Jsons.*;
import com.google.gson.*;
import com.shilei.gym.agent.AgentRunner.*;
import java.util.*;
import java.util.function.Consumer;

/** Separate assembler per HTTP attempt. Only a legal finish followed by [DONE] yields a reply. */
final class StreamFrames {
    private static final class Partial {
        String id, name;
        final StringBuilder arguments = new StringBuilder();
    }
    private final Map<Integer,Partial> partials = new TreeMap<>();
    private final StringBuilder body = new StringBuilder();
    private String finish;
    private Usage usage;
    private int size;
    private boolean done;

    Reply append(String data, Consumer<String> review) {
        check(!done && data != null && (size += data.length()) <= 262144);
        if ("[DONE]".equals(data)) {
            done = true;
            if ("stop".equals(finish)) {
                check(partials.isEmpty() && !body.toString().trim().isEmpty());
                return new Reply(body.toString(), Collections.emptyList(), usage);
            }
            check("tool_calls".equals(finish) && !partials.isEmpty() && body.toString().trim().isEmpty());
            List<Call> calls = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            for (int i = 0; i < partials.size(); i++) {
                Partial p = partials.get(i);
                check(p != null && p.name != null && p.id != null && ids.add(p.id));
                String args = p.arguments.toString();
                parse(args);
                calls.add(new Call(p.id, p.name, args));
            }
            return new Reply("", calls, usage);
        }
        JsonObject packet = parse(data);
        check(!packet.has("error") && usage == null);
        JsonArray choices = array(packet, "choices", 0, 1);
        if (has(packet, "usage")) {
            JsonObject u = object(packet.get("usage"));
            usage = new Usage(tokens(u, "prompt_tokens"), tokens(u, "completion_tokens"),
                    has(u, "prompt_cache_hit_tokens") ? tokens(u,"prompt_cache_hit_tokens") : null,
                    has(u, "prompt_cache_miss_tokens") ? tokens(u,"prompt_cache_miss_tokens") : null);
        }
        if (choices.isEmpty()) {
            check(finish != null && usage != null);
            return null;
        }
        check(finish == null);
        JsonObject choice = object(choices.get(0));
        number(choice, "index", 0, 0);
        JsonObject delta = object(choice.get("delta"));
        check(!has(delta, "refusal"));
        if (has(delta, "content")) {
            String part = string(delta.get("content"), 16384);
            check(body.length() + part.length() <= 32768);
            body.append(part);
            if (review != null && !part.isEmpty()) review.accept(part);
        }
        if (has(delta, "tool_calls")) {
            check(review == null);
            for (JsonElement item : array(delta, "tool_calls", 1, 16)) addCall(object(item));
        }
        if (has(choice, "finish_reason")) {
            finish = text(choice, "finish_reason", 32);
            check("stop".equals(finish) || "tool_calls".equals(finish));
        }
        return null;
    }
    private void addCall(JsonObject piece) {
        int index = number(piece, "index", 0, 15);
        Partial p = partials.computeIfAbsent(index, unused -> new Partial());
        if (has(piece, "type")) check("function".equals(text(piece, "type", 16)));
        if (has(piece, "id")) {
            check(p.id == null);
            p.id = text(piece, "id", 128);
        }
        JsonObject fn = object(piece.get("function"));
        if (has(fn, "name")) {
            check(p.name == null);
            p.name = text(fn, "name", 64);
        }
        if (has(fn, "arguments")) p.arguments.append(string(fn.get("arguments"), 16384));
        check(p.arguments.length() <= 16384);
    }
    private static int tokens(JsonObject o, String name) { return number(o, name, 0, 10000000); }
}
