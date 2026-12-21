package com.example.demo.assistant.dto;

import java.util.List;

/** Question de l'utilisateur + historique recent (optionnel). */
public record ChatRequest(String message, List<ChatTurn> history) {

    public List<ChatTurn> safeHistory() {
        return history == null ? List.of() : history;
    }
}
