package com.example.demo.assistant.dto;

import java.util.List;

/** Réponse de l'assistant : texte, outils consultés, et éventuelle proposition à confirmer. */
public record ChatAnswer(
        String reply,
        List<ToolTrace> tools,
        String model,
        long latencyMs,
        PendingAction action) {

    /** Réponse sans proposition d'action (lecture seule). */
    public ChatAnswer(String reply, List<ToolTrace> tools, String model, long latencyMs) {
        this(reply, tools, model, latencyMs, null);
    }
}
