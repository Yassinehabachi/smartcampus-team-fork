package com.example.demo.assistant.dto;

/** Résultat d'une action confirmée par l'utilisateur (réservation créée ou annulée). */
public record ActionResult(
        String type,
        String status,
        Long roomId,
        String roomName,
        String date,
        String timeSlot,
        String message) {
}
