package com.example.demo.assistant;

import com.example.demo.assistant.dto.PendingAction;
import com.example.demo.dto.ReservationResponse;
import com.example.demo.entity.Room;
import com.example.demo.repository.ReservationRepository;
import com.example.demo.repository.RoomRepository;
import com.example.demo.service.TimeSlots;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Outils que le modèle peut appeler (function calling) sur les données réelles de SmartCampus.
 *
 * Deux familles :
 * - lecture : salles, équipements, réservations, disponibilités ;
 * - action : prepare_reservation et prepare_cancellation préparent une proposition, mais
 *   n'écrivent jamais en base. L'écriture n'a lieu qu'après confirmation de l'utilisateur
 *   dans l'interface (voir AssistantActionService).
 */
@Component
public class AssistantTools {

    public static final List<Map<String, Object>> DEFINITIONS;

    static {
        DEFINITIONS = List.of(
                function("list_rooms",
                        "Liste toutes les salles du campus avec leur identifiant, leur capacité et leurs équipements.",
                        Map.of(), List.of()),
                function("room_details",
                        "Donne le détail d'une salle : capacité, équipements et prochaines occupations.",
                        Map.of("room_id", Map.of("type", "integer", "description", "Identifiant numérique de la salle")),
                        List.of("room_id")),
                function("check_availability",
                        "Vérifie quelles salles sont libres ou occupées pour une date (AAAA-MM-JJ) et, si fourni, un créneau horaire.",
                        Map.of(
                                "date", Map.of("type", "string", "description", "Date au format AAAA-MM-JJ"),
                                "time_slot", Map.of("type", "string", "description", "Heure de début du créneau, par exemple 10:00")),
                        List.of("date")),
                function("day_reservations",
                        "Liste toutes les réservations d'une journée donnée (AAAA-MM-JJ).",
                        Map.of("date", Map.of("type", "string", "description", "Date au format AAAA-MM-JJ")),
                        List.of("date")),
                function("my_reservations",
                        "Liste les réservations de l'utilisateur connecté.",
                        Map.of(), List.of()),
                function("prepare_reservation",
                        "Prépare une réservation pour l'utilisateur connecté. Rien n'est enregistré : "
                                + "la proposition s'affiche dans l'interface et attend la confirmation de l'utilisateur. "
                                + "Vérifiez d'abord la disponibilité avec check_availability.",
                        Map.of(
                                "room_id", Map.of("type", "integer", "description", "Identifiant de la salle (voir list_rooms)"),
                                "date", Map.of("type", "string", "description", "Date au format AAAA-MM-JJ"),
                                "time_slot", Map.of("type", "string",
                                        "description", "Créneau au format HH:MM-HH:MM, par exemple 10:00-12:00")),
                        List.of("room_id", "date", "time_slot")),
                function("prepare_cancellation",
                        "Prépare l'annulation d'une des réservations de l'utilisateur connecté. "
                                + "Rien n'est supprimé : la proposition attend la confirmation de l'utilisateur. "
                                + "Utilisez my_reservations pour retrouver la date et le créneau exacts.",
                        Map.of(
                                "date", Map.of("type", "string", "description", "Date de la réservation (AAAA-MM-JJ)"),
                                "time_slot", Map.of("type", "string", "description", "Créneau de la réservation, par exemple 10:00-12:00"),
                                "room_id", Map.of("type", "integer",
                                        "description", "Identifiant de la salle, seulement si plusieurs réservations correspondent")),
                        List.of("date", "time_slot")));
    }

    private final RoomRepository roomRepository;
    private final ReservationRepository reservationRepository;
    private final AssistantActionService actionService;
    private final ObjectMapper objectMapper;

    public AssistantTools(RoomRepository roomRepository,
                          ReservationRepository reservationRepository,
                          AssistantActionService actionService,
                          ObjectMapper objectMapper) {
        this.roomRepository = roomRepository;
        this.reservationRepository = reservationRepository;
        this.actionService = actionService;
        this.objectMapper = objectMapper;
    }

    /** Execute un appel d'outil et renvoie le resultat en JSON (jamais d'exception vers le modele). */
    public String execute(String name, String arguments, AssistantContext context) {
        try {
            JsonNode args = readArguments(arguments);
            String userEmail = context.userEmail();
            Map<String, Object> result;
            switch (name == null ? "" : name) {
                case "list_rooms" -> result = Map.of("salles", roomsPayload());
                case "room_details" -> result = roomDetails(args.path("room_id").asLong());
                case "check_availability" -> result = availability(
                        requireDate(args.path("date").asText(null)),
                        text(args.path("time_slot")));
                case "day_reservations" -> {
                    String date = requireDate(args.path("date").asText(null));
                    result = Map.of("date", date, "reservations", reservationsPayload(date));
                }
                case "my_reservations" -> result = Map.of("reservations", myReservationsPayload(userEmail));
                case "prepare_reservation" -> result = prepareReservation(args, context);
                case "prepare_cancellation" -> result = prepareCancellation(args, context);
                default -> result = Map.of("erreur", "Outil inconnu : " + name);
            }
            return objectMapper.writeValueAsString(result);
        } catch (IllegalArgumentException exception) {
            return error(exception.getMessage());
        } catch (Exception exception) {
            return error("Impossible de lire les données demandées.");
        }
    }

    /** Prepare une reservation : validation complete, aucune ecriture. */
    private Map<String, Object> prepareReservation(JsonNode args, AssistantContext context) {
        Long roomId = longValue(args.path("room_id"));
        PendingAction action = actionService.proposeReservation(
                context.userEmail(),
                roomId,
                text(args.path("date")),
                text(args.path("time_slot")));
        context.addProposal(action);
        return proposalPayload(action,
                "Aucune réservation n'est enregistrée : la proposition s'affiche dans l'interface "
                        + "et attend la confirmation de l'utilisateur.");
    }

    /** Prepare l'annulation d'une reservation de l'utilisateur : aucune suppression. */
    private Map<String, Object> prepareCancellation(JsonNode args, AssistantContext context) {
        PendingAction action = actionService.proposeCancellation(
                context.userEmail(),
                text(args.path("date")),
                text(args.path("time_slot")),
                longValue(args.path("room_id")));
        context.addProposal(action);
        return proposalPayload(action,
                "Aucune annulation n'est effectuée : la proposition s'affiche dans l'interface "
                        + "et attend la confirmation de l'utilisateur.");
    }

    private Map<String, Object> proposalPayload(PendingAction action, String confirmation) {
        Map<String, Object> proposal = new LinkedHashMap<>();
        proposal.put("type", action.type());
        proposal.put("salle", action.roomName());
        proposal.put("date", action.date());
        proposal.put("creneau", action.timeSlot());
        proposal.put("resume", action.summary());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("proposition", proposal);
        result.put("confirmation", confirmation);
        return result;
    }

    private Map<String, Object> roomDetails(long roomId) {
        Room room = roomRepository.findAll().stream()
                .filter(candidate -> candidate.getId() != null && candidate.getId() == roomId)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Aucune salle avec l'identifiant " + roomId + "."));

        List<Map<String, Object>> upcoming = new ArrayList<>();
        for (ReservationResponse reservation : reservationRepository.findUpcomingByRoom(roomId)) {
            upcoming.add(Map.of(
                    "date", reservation.getDate(),
                    "creneau", reservation.getTimeSlot()));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("salle", roomPayload(room));
        result.put("prochaines_occupations", upcoming);
        return result;
    }

    private Map<String, Object> availability(String date, String timeSlot) {
        List<Room> rooms = roomRepository.findAll();
        List<ReservationResponse> dayReservations = reservationRepository.findByDate(date);
        String requestedStart = timeSlot == null ? null : TimeSlots.startLabel(timeSlot);

        Set<Long> occupiedRoomIds = new HashSet<>();
        List<Map<String, Object>> occupied = new ArrayList<>();
        for (ReservationResponse reservation : dayReservations) {
            boolean matches = requestedStart == null
                    || TimeSlots.startLabel(reservation.getTimeSlot()).equals(requestedStart);
            if (matches) {
                occupiedRoomIds.add(reservation.getRoomId());
                // Creneau utile seulement quand la question porte sur la journee entiere :
                // sinon il est deja connu et n'apporte rien au modele.
                occupied.add(requestedStart == null
                        ? Map.of("salle", reservation.getRoomName(), "creneau", reservation.getTimeSlot())
                        : Map.of("salle", reservation.getRoomName()));
            }
        }

        List<Map<String, Object>> free = new ArrayList<>();
        for (Room room : rooms) {
            if (!occupiedRoomIds.contains(room.getId())) {
                free.add(roomPayload(room));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("date", date);
        result.put("creneau_demande", timeSlot == null ? "journée entière" : timeSlot);
        result.put("salles_libres", free);
        result.put("salles_occupees", occupied);
        return result;
    }

    private List<Map<String, Object>> roomsPayload() {
        List<Map<String, Object>> payload = new ArrayList<>();
        for (Room room : roomRepository.findAll()) {
            payload.add(roomPayload(room));
        }
        return payload;
    }

    private Map<String, Object> roomPayload(Room room) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", room.getId());
        payload.put("nom", room.getName());
        payload.put("capacite", room.getCapacity());
        payload.put("equipements", room.getEquipment());
        return payload;
    }

    private List<Map<String, Object>> reservationsPayload(String date) {
        List<Map<String, Object>> payload = new ArrayList<>();
        for (ReservationResponse reservation : reservationRepository.findByDate(date)) {
            payload.add(Map.of(
                    "salle", reservation.getRoomName(),
                    "creneau", reservation.getTimeSlot()));
        }
        return payload;
    }

    /**
     * Réservations de l'utilisateur connecté. Aucun identifiant de ligne, aucune adresse :
     * seuls la salle, la date et le créneau sont transmis au modèle.
     */
    private List<Map<String, Object>> myReservationsPayload(String userEmail) {
        List<Map<String, Object>> payload = new ArrayList<>();
        for (ReservationResponse reservation : reservationRepository.findByUserEmail(userEmail)) {
            payload.add(Map.of(
                    "salle", reservation.getRoomName(),
                    "date", reservation.getDate(),
                    "creneau", reservation.getTimeSlot()));
        }
        return payload;
    }

    private JsonNode readArguments(String arguments) {
        try {
            if (arguments == null || arguments.isBlank()) {
                return objectMapper.createObjectNode();
            }
            return objectMapper.readTree(arguments);
        } catch (Exception exception) {
            return objectMapper.createObjectNode();
        }
    }

    private static Long longValue(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.asLong();
        }
        String value = node.asText("").trim();
        if (value.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Identifiant de salle invalide : " + value);
        }
    }

    private static String requireDate(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("La date est obligatoire (format AAAA-MM-JJ).");
        }
        try {
            return LocalDate.parse(value.trim()).toString();
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("Date invalide : utilisez le format AAAA-MM-JJ.");
        }
    }

    private static String text(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        String value = node.asText("").trim();
        return value.isEmpty() ? null : value;
    }

    private String error(String message) {
        try {
            return objectMapper.writeValueAsString(Map.of("erreur", message == null ? "erreur" : message));
        } catch (Exception exception) {
            return "{\"erreur\":\"erreur\"}";
        }
    }

    private static Map<String, Object> function(String name, String description,
                                                Map<String, Object> properties, List<String> required) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", properties);
        if (!required.isEmpty()) {
            parameters.put("required", required);
        }
        parameters.put("additionalProperties", false);

        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("description", description);
        function.put("parameters", parameters);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }
}
