package ru.mdm.vkbot.model;

import ru.mdm.vkbot.bot.BotState;

import java.util.LinkedHashMap;
import java.util.Map;

public class BotSession {

    private final long vkUserId;
    private BotState state;
    private final Map<String, String> context;

    public BotSession(long vkUserId, BotState state, Map<String, String> context) {
        this.vkUserId = vkUserId;
        this.state = state;
        this.context = new LinkedHashMap<>(context);
    }

    public long vkUserId() {
        return vkUserId;
    }

    public BotState state() {
        return state;
    }

    public void state(BotState state) {
        this.state = state;
    }

    public Map<String, String> context() {
        return context;
    }

    public void put(String key, String value) {
        context.put(key, value);
    }

    public String get(String key) {
        return context.get(key);
    }

    public void clear() {
        context.clear();
    }
}
