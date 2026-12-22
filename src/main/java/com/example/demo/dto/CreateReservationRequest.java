package com.example.demo.dto;

/** Demande de réservation : la salle, la date et le créneau ; le propriétaire est l'utilisateur connecté. */
public record CreateReservationRequest(Long roomId, String date, String timeSlot) {
}
