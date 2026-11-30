package com.example.demo.service;

import com.example.demo.dto.ReservationResponse;
import com.example.demo.repository.ReservationRepository;
import com.example.demo.repository.ReservationRepository.ReservationWithOwner;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReservationService {

    private final ReservationRepository reservationRepository;

    public ReservationService(ReservationRepository reservationRepository) {
        this.reservationRepository = reservationRepository;
    }

    public List<ReservationResponse> getReservationsForUser(String userEmail) {
        return reservationRepository.findByUserEmail(userEmail);
    }

    public ReservationResponse getReservationForUser(Long reservationId, String requestingEmail) {
        return requireOwnedReservation(reservationId, requestingEmail);
    }

    @Transactional
    public void cancelReservation(Long reservationId, String requestingEmail) {
        requireOwnedReservation(reservationId, requestingEmail);
        reservationRepository.deleteById(reservationId);
    }

    private ReservationResponse requireOwnedReservation(Long reservationId, String requestingEmail) {
        ReservationWithOwner entry = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable."));

        if (!entry.ownerEmail().equalsIgnoreCase(requestingEmail)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Vous n'êtes pas autorisé à accéder à cette réservation.");
        }

        return entry.reservation();
    }
}
