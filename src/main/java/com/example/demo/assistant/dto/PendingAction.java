package com.example.demo.assistant.dto;

/**
 * Proposition d'action préparée par l'assistant, en attente de la confirmation de l'utilisateur.
 *
 * Rien n'est écrit en base tant que l'utilisateur n'a pas confirmé : la proposition porte un
 * identifiant opaque, une durée de vie courte, et un résumé lisible affiché dans l'interface.
 */
public record PendingAction(
        String id,
        String type,
        Long roomId,
        String roomName,
        String date,
        String timeSlot,
        String summary,
        String expiresAt) {

    public static final String TYPE_CREATE = "reservation_create";
    public static final String TYPE_CANCEL = "reservation_cancel";
}
