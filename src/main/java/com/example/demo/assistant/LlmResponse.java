package com.example.demo.assistant;

import java.util.List;

/** Reponse du modele : texte final ou demandes d'appels d'outils. */
public record LlmResponse(String content, List<LlmToolCall> toolCalls) {

    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }
}
