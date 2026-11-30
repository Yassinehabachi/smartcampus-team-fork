package com.example.demo.controller;

import com.example.demo.dto.ReservationResponse;
import com.example.demo.service.ReservationService;
import java.security.Principal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reservations")
public class ReservationController {

    private final ReservationService reservationService;

    public ReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    /**
     * GET /api/reservations — retourne uniquement les réservations de l'utilisateur connecté.
     */
    @GetMapping
    public List<ReservationResponse> getMyReservations(Principal principal) {
        return reservationService.getReservationsForUser(principal.getName());
    }

    /**
     * GET /api/reservations/{id} — retourne les détails d'une réservation de l'utilisateur connecté.
     */
    @GetMapping("/{id}")
    public ReservationResponse getMyReservation(@PathVariable Long id, Principal principal) {
        return reservationService.getReservationForUser(id, principal.getName());
    }

    /**
     * DELETE /api/reservations/{id} — annule une réservation appartenant à l'utilisateur connecté.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelReservation(@PathVariable Long id, Principal principal) {
        reservationService.cancelReservation(id, principal.getName());
    }
}
