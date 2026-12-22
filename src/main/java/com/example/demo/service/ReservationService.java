package com.example.demo.service;

import com.example.demo.dto.ReservationResponse;
import com.example.demo.entity.Room;
import com.example.demo.repository.ReservationRepository;
import com.example.demo.repository.ReservationRepository.ReservationWithOwner;
import com.example.demo.repository.RoomRepository;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReservationService {

    /** Réservation validée mais pas encore écrite (base des propositions de l'assistant). */
    public record PreparedReservation(
            Long roomId, String roomName, int roomCapacity, String date, String timeSlot) {}

    private final ReservationRepository reservationRepository;
    private final RoomRepository roomRepository;

    public ReservationService(ReservationRepository reservationRepository, RoomRepository roomRepository) {
        this.reservationRepository = reservationRepository;
        this.roomRepository = roomRepository;
    }

    public List<ReservationResponse> getReservationsForUser(String userEmail) {
        return reservationRepository.findByUserEmail(userEmail);
    }

    public ReservationResponse getReservationForUser(Long reservationId, String requestingEmail) {
        return requireOwnedReservation(reservationId, requestingEmail);
    }

    /**
     * Crée une réservation pour l'utilisateur connecté.
     *
     * Règles : salle existante, date du jour ou future, créneau lisible et non chevauché.
     * Aucune donnée personnelle n'est demandée : le propriétaire est l'utilisateur authentifié.
     */
    @Transactional
    public ReservationResponse createReservation(String userEmail, Long roomId, String date, String timeSlot) {
        PreparedReservation prepared = prepare(roomId, date, timeSlot);
        // Le contrôle fait dans prepare() peut être périmé : deux requêtes simultanées peuvent
        // toutes deux le passer. On verrouille donc la salle, puis on revérifie sous verrou avant
        // d'écrire. C'est ce qui rend la règle "pas de chevauchement" vraie sous concurrence.
        roomRepository.lockById(prepared.roomId());
        if (isTaken(prepared.roomId(), prepared.date(), prepared.timeSlot(), null)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Ce créneau est déjà réservé pour cette salle.");
        }
        Long id = reservationRepository.insert(
                userEmail, prepared.roomId(), prepared.date(), prepared.timeSlot());
        return new ReservationResponse(
                id, prepared.roomId(), prepared.roomName(), prepared.roomCapacity(),
                prepared.date(), prepared.timeSlot());
    }

    /**
     * Valide une réservation sans rien écrire : salle existante, date future, créneau lisible,
     * pas de chevauchement avec une réservation existante de la même salle.
     *
     * @throws ResponseStatusException 400 (date, créneau, salle), 404 (salle inconnue), 409 (créneau pris)
     */
    public PreparedReservation prepare(Long roomId, String date, String timeSlot) {
        if (roomId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La salle est obligatoire.");
        }
        String normalizedSlot = normalizeSlot(timeSlot);
        LocalDate day = normalizeDate(date);
        Room room = requireRoom(roomId);
        if (isTaken(roomId, day.toString(), normalizedSlot, null)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Ce créneau est déjà réservé pour cette salle.");
        }
        return new PreparedReservation(
                room.getId(), room.getName(), room.getCapacity(), day.toString(), normalizedSlot);
    }

    /**
     * Réservations de l'utilisateur connecté qui correspondent exactement à la date et au créneau,
     * éventuellement restreintes à une salle. Sert à préparer une annulation sans exposer
     * d'identifiant au modèle.
     */
    public List<ReservationResponse> findOwnedReservations(
            String userEmail, String date, String timeSlot, Long roomId) {
        String normalizedSlot = TimeSlots.normalize(timeSlot);
        String day = TimeSlots.requireDate(date).toString();
        return reservationRepository.findByUserEmail(userEmail).stream()
                .filter(reservation -> reservation.getDate() != null && reservation.getDate().equals(day))
                .filter(reservation -> TimeSlots.sameSlot(reservation.getTimeSlot(), normalizedSlot))
                .filter(reservation -> roomId == null || roomId.equals(reservation.getRoomId()))
                .toList();
    }

    @Transactional
    public void cancelReservation(Long reservationId, String requestingEmail) {
        requireOwnedReservation(reservationId, requestingEmail);
        reservationRepository.deleteById(reservationId);
    }

    private Room requireRoom(Long roomId) {
        return roomRepository.findAll().stream()
                .filter(candidate -> candidate.getId() != null && candidate.getId().equals(roomId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Salle introuvable."));
    }

    private boolean isTaken(Long roomId, String date, String normalizedSlot, Long ignoredReservationId) {
        for (ReservationResponse existing : reservationRepository.findByRoomAndDate(roomId, date)) {
            if (ignoredReservationId != null && ignoredReservationId.equals(existing.getId())) {
                continue;
            }
            if (TimeSlots.overlaps(normalizedSlot, existing.getTimeSlot())) {
                return true;
            }
        }
        return false;
    }

    private String normalizeSlot(String timeSlot) {
        try {
            return TimeSlots.normalize(timeSlot);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage(), exception);
        }
    }

    private LocalDate normalizeDate(String date) {
        LocalDate day;
        try {
            day = TimeSlots.requireDate(date);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage(), exception);
        }
        if (day.isBefore(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La date est déjà passée.");
        }
        return day;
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
