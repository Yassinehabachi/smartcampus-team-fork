package com.example.demo.assistant;

import com.example.demo.assistant.dto.ActionResult;
import com.example.demo.assistant.dto.PendingAction;
import com.example.demo.dto.ReservationResponse;
import com.example.demo.service.ReservationService;
import com.example.demo.service.TimeSlots;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Propositions d'action de l'assistant (réserver, annuler) et exécution après confirmation.
 *
 * Principe : le modèle ne déclenche jamais une écriture. Il prépare une proposition, affichée
 * dans l'interface avec un résumé lisible ; l'écriture n'a lieu qu'au clic de l'utilisateur,
 * sur un identifiant opaque, lié à son compte, à usage unique et valable quelques minutes.
 *
 * Toutes les règles métier (salle existante, date future, créneau non chevauché, réservation
 * appartenant à l'utilisateur) sont revérifiées au moment de la confirmation.
 */
@Service
public class AssistantActionService {

    private static final Logger log = LoggerFactory.getLogger(AssistantActionService.class);

    /** Durée de vie d'une proposition : au-delà, il faut en redemander une. */
    static final Duration TTL = Duration.ofMinutes(10);

    /** Nombre de propositions en attente conservées par utilisateur. */
    static final int MAX_PENDING_PER_USER = 5;

    private static final DateTimeFormatter DAY_FORMAT =
            DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH);

    private record StoredAction(
            String id,
            String userEmail,
            String type,
            Long roomId,
            String roomName,
            String date,
            String timeSlot,
            Long reservationId,
            Instant expiresAt) {
    }

    private final Map<String, StoredAction> pending = new ConcurrentHashMap<>();
    private final ReservationService reservationService;
    private final Clock clock;

    @Autowired
    public AssistantActionService(ReservationService reservationService) {
        this(reservationService, Clock.systemDefaultZone());
    }

    AssistantActionService(ReservationService reservationService, Clock clock) {
        this.reservationService = reservationService;
        this.clock = clock;
    }

    /**
     * Prépare une réservation pour l'utilisateur connecté.
     *
     * @throws IllegalArgumentException si la salle, la date ou le créneau sont invalides ou pris
     */
    public PendingAction proposeReservation(String userEmail, Long roomId, String date, String timeSlot) {
        ReservationService.PreparedReservation prepared;
        try {
            prepared = reservationService.prepare(roomId, date, timeSlot);
        } catch (ResponseStatusException exception) {
            throw new IllegalArgumentException(reason(exception));
        }
        String summary = "Réserver « %s » le %s, de %s à %s".formatted(
                prepared.roomName(),
                dayLabel(prepared.date()),
                TimeSlots.startLabel(prepared.timeSlot()),
                TimeSlots.endLabel(prepared.timeSlot()));
        return store(userEmail, PendingAction.TYPE_CREATE, prepared.roomId(), prepared.roomName(),
                prepared.date(), prepared.timeSlot(), null, summary);
    }

    /**
     * Prépare l'annulation d'une réservation de l'utilisateur connecté.
     *
     * @throws IllegalArgumentException si aucune réservation ne correspond, ou si plusieurs correspondent
     */
    public PendingAction proposeCancellation(String userEmail, String date, String timeSlot, Long roomId) {
        String day;
        String slot;
        try {
            day = TimeSlots.requireDate(date).toString();
            slot = TimeSlots.normalize(timeSlot);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(exception.getMessage());
        }

        List<ReservationResponse> matches = reservationService.findOwnedReservations(userEmail, day, slot, roomId);
        if (matches.isEmpty()) {
            throw new IllegalArgumentException(
                    "Aucune de vos réservations ne correspond à cette date et à ce créneau.");
        }
        if (matches.size() > 1) {
            String rooms = matches.stream()
                    .map(ReservationResponse::getRoomName)
                    .distinct()
                    .collect(Collectors.joining(", "));
            throw new IllegalArgumentException(
                    "Plusieurs de vos réservations correspondent (" + rooms + ") : précisez la salle.");
        }

        ReservationResponse target = matches.get(0);
        String summary = "Annuler votre réservation de « %s » le %s, de %s à %s".formatted(
                target.getRoomName(),
                dayLabel(target.getDate()),
                TimeSlots.startLabel(target.getTimeSlot()),
                TimeSlots.endLabel(target.getTimeSlot()));
        return store(userEmail, PendingAction.TYPE_CANCEL, target.getRoomId(), target.getRoomName(),
                target.getDate(), TimeSlots.normalize(target.getTimeSlot()), target.getId(), summary);
    }

    /**
     * Exécute la proposition après confirmation de l'utilisateur.
     *
     * @throws AssistantActionNotFoundException proposition inconnue, expirée, déjà utilisée ou d'un autre compte
     * @throws AssistantActionFailedException    l'action n'est plus possible (créneau pris, réservation disparue)
     */
    public ActionResult confirm(String userEmail, String actionId) {
        StoredAction action = pending.get(actionId);
        if (action != null && !Instant.now(clock).isBefore(action.expiresAt())) {
            pending.remove(actionId);
            throw new AssistantActionNotFoundException(
                    "Cette proposition a expiré. Demandez-en une nouvelle à l'assistant.");
        }
        if (action == null || !action.userEmail().equalsIgnoreCase(userEmail)) {
            throw new AssistantActionNotFoundException(
                    "Cette proposition n'existe plus. Demandez-en une nouvelle à l'assistant.");
        }
        purgeExpired();
        if (!pending.remove(actionId, action)) {
            throw new AssistantActionNotFoundException(
                    "Cette proposition a déjà été utilisée. Demandez-en une nouvelle à l'assistant.");
        }

        if (PendingAction.TYPE_CREATE.equals(action.type())) {
            ReservationResponse created;
            try {
                created = reservationService.createReservation(
                        userEmail, action.roomId(), action.date(), action.timeSlot());
            } catch (ResponseStatusException exception) {
                throw new AssistantActionFailedException(reason(exception));
            }
            log.info("Réservation {} créée par l'assistant pour {} (salle {} le {} {})",
                    created.getId(), userEmail, created.getRoomName(), created.getDate(), created.getTimeSlot());
            return new ActionResult(PendingAction.TYPE_CREATE, "confirmed", created.getRoomId(),
                    created.getRoomName(), created.getDate(), created.getTimeSlot(),
                    "Réservation confirmée : « %s » le %s, de %s à %s.".formatted(
                            created.getRoomName(),
                            dayLabel(created.getDate()),
                            TimeSlots.startLabel(created.getTimeSlot()),
                            TimeSlots.endLabel(created.getTimeSlot())));
        }

        try {
            reservationService.cancelReservation(action.reservationId(), userEmail);
        } catch (ResponseStatusException exception) {
            throw new AssistantActionFailedException(reason(exception));
        }
        log.info("Réservation {} annulée par l'assistant pour {}", action.reservationId(), userEmail);
        return new ActionResult(PendingAction.TYPE_CANCEL, "confirmed", action.roomId(), action.roomName(),
                action.date(), action.timeSlot(),
                "Annulation confirmée : « %s » le %s, de %s à %s.".formatted(
                        action.roomName(),
                        dayLabel(action.date()),
                        TimeSlots.startLabel(action.timeSlot()),
                        TimeSlots.endLabel(action.timeSlot())));
    }

    /** Abandonne une proposition (bouton « Annuler » de l'interface). Silencieux si elle n'existe plus. */
    public void discard(String userEmail, String actionId) {
        if (actionId == null) {
            return;
        }
        StoredAction action = pending.get(actionId);
        if (action != null && action.userEmail().equalsIgnoreCase(userEmail)) {
            pending.remove(actionId);
        }
    }

    /** Nombre de propositions en attente pour un utilisateur (diagnostic et tests). */
    public int pendingCount(String userEmail) {
        purgeExpired();
        return (int) pending.values().stream()
                .filter(action -> action.userEmail().equalsIgnoreCase(userEmail))
                .count();
    }

    private PendingAction store(String userEmail, String type, Long roomId, String roomName,
                                String date, String timeSlot, Long reservationId, String summary) {
        purgeExpired();
        List<StoredAction> existing = pending.values().stream()
                .filter(action -> action.userEmail().equalsIgnoreCase(userEmail))
                .sorted(Comparator.comparing(StoredAction::expiresAt))
                .toList();
        if (existing.size() >= MAX_PENDING_PER_USER) {
            for (int index = 0; index <= existing.size() - MAX_PENDING_PER_USER; index++) {
                pending.remove(existing.get(index).id());
            }
        }

        Instant expiresAt = Instant.now(clock).plus(TTL);
        String id = UUID.randomUUID().toString();
        pending.put(id, new StoredAction(
                id, userEmail, type, roomId, roomName, date, timeSlot, reservationId, expiresAt));
        return new PendingAction(id, type, roomId, roomName, date, timeSlot, summary, expiresAt.toString());
    }

    private void purgeExpired() {
        Instant now = Instant.now(clock);
        pending.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().expiresAt()));
    }

    private static String reason(ResponseStatusException exception) {
        String reason = exception.getReason();
        if (reason != null && !reason.isBlank()) {
            return reason;
        }
        return exception.getStatusCode() == HttpStatus.NOT_FOUND
                ? "Cet élément n'existe plus."
                : "Cette action n'est pas possible.";
    }

    private static String dayLabel(String date) {
        try {
            return LocalDate.parse(date).format(DAY_FORMAT);
        } catch (RuntimeException exception) {
            return date;
        }
    }
}
