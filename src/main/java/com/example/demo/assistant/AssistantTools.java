package com.example.demo.assistant;

import com.example.demo.dto.ReservationResponse;
import com.example.demo.entity.Room;
import com.example.demo.repository.ReservationRepository;
import com.example.demo.repository.RoomRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Outils que le modèle peut appeler (function calling) pour lire les données réelles
 * de SmartCampus : salles, equipements, reservations, disponibilites.
 *
 * Aucun outil n'écrit en base : l'assistant conseille, la réservation se fait dans l'application.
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
                        Map.of(), List.of()));
    }

    private final RoomRepository roomRepository;
    private final ReservationRepository reservationRepository;
    private final ObjectMapper objectMapper;

    public AssistantTools(RoomRepository roomRepository,
                          ReservationRepository reservationRepository,
                          ObjectMapper objectMapper) {
        this.roomRepository = roomRepository;
        this.reservationRepository = reservationRepository;
        this.objectMapper = objectMapper;
    }

    /** Execute un appel d'outil et renvoie le resultat en JSON (jamais d'exception vers le modele). */
    public String execute(String name, String arguments, String userEmail) {
        try {
            JsonNode args = readArguments(arguments);
            Map<String, Object> result;
            switch (name == null ? "" : name) {
                case "list_rooms" -> result = Map.of("salles", roomsPayload());
                case "room_details" -> result = roomDetails(args.path("room_id").asLong());
                case "check_availability" -> result = availability(
                        requireDate(args.path("date").asText(null)),
                        text(args.path("time_slot")));
                case "day_reservations" -> result = Map.of(
                        "date", requireDate(args.path("date").asText(null)),
                        "reservations", reservationsPayload(requireDate(args.path("date").asText(null))));
                case "my_reservations" -> result = Map.of("reservations", myReservationsPayload(userEmail));
                default -> result = Map.of("erreur", "Outil inconnu : " + name);
            }
            return objectMapper.writeValueAsString(result);
        } catch (IllegalArgumentException exception) {
            return error(exception.getMessage());
        } catch (Exception exception) {
            return error("Impossible de lire les données demandées.");
        }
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
        String requestedStart = timeSlot == null ? null : slotStart(timeSlot);

        Set<Long> occupiedRoomIds = new HashSet<>();
        List<Map<String, Object>> occupied = new ArrayList<>();
        for (ReservationResponse reservation : dayReservations) {
            boolean matches = requestedStart == null || slotStart(reservation.getTimeSlot()).equals(requestedStart);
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

    /** "10:00-12:00", "10h00", "10:00" -> "10:00". */
    static String slotStart(String slot) {
        if (slot == null) {
            return "";
        }
        String cleaned = slot.trim().toLowerCase(Locale.ROOT).replace('h', ':');
        int dash = cleaned.indexOf('-');
        String start = dash > 0 ? cleaned.substring(0, dash) : cleaned;
        if (start.length() == 5 && start.charAt(2) == ':') {
            return start;
        }
        if (start.length() == 2 && start.chars().allMatch(Character::isDigit)) {
            return start + ":00";
        }
        return start.trim();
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
