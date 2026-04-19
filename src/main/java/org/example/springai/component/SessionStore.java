package org.example.springai.component;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Component
public class SessionStore {

    private final Map<String, Map<String, Object>> store = new HashMap<>();

    public Map<String, Object> getSession(String sessionId) {
        return store.computeIfAbsent(sessionId, k -> new HashMap<>());
    }
}