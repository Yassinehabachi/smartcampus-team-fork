package com.example.demo.assistant;

import com.example.demo.assistant.dto.AssistantStatus;
import com.example.demo.assistant.dto.ChatAnswer;
import com.example.demo.assistant.dto.ChatRequest;
import com.example.demo.assistant.dto.ChatTurn;
import com.example.demo.assistant.dto.ToolTrace;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Orchestration de l'assistant : prompt système, historique, boucle d'appels d'outils,
 * garde-fous (longueur, nombre de tours, limitation de débit).
 */
@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);

    private static final int MAX_TOOL_ROUNDS = 4;
    private static final int MAX_HISTORY_TURNS = 8;
    private static final int MAX_MESSAGE_LENGTH = 2000;
    private static final DateTimeFormatter DAY_FORMAT =
            DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH);

    private final LlmClient llmClient;
    private final AssistantTools assistantTools;
    private final String zoneId;
    private final int requestsPerWindow;
    private final long windowMillis;
    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    public AssistantService(
            LlmClient llmClient,
            AssistantTools assistantTools,
            @Value("${assistant.timezone:Africa/Casablanca}") String zoneId,
            @Value("${assistant.rate-limit.requests:30}") int requestsPerWindow,
            @Value("${assistant.rate-limit.window-minutes:10}") int windowMinutes) {
        this.llmClient = llmClient;
        this.assistantTools = assistantTools;
        this.zoneId = zoneId;
        this.requestsPerWindow = requestsPerWindow;
        this.windowMillis = windowMinutes * 60_000L;
    }

    public AssistantStatus status() {
        return new AssistantStatus(llmClient.isConfigured(), llmClient.model(), "Groq");
    }

    public ChatAnswer chat(String userEmail, ChatRequest request) {
        String message = request == null || request.message() == null ? "" : request.message().trim();
        if (message.isEmpty()) {
            throw new IllegalArgumentException("La question est vide.");
        }
        if (message.length() > MAX_MESSAGE_LENGTH) {
            throw new IllegalArgumentException(
                    "Question trop longue : " + MAX_MESSAGE_LENGTH + " caractères maximum.");
        }
        if (!llmClient.isConfigured()) {
            throw new AssistantException(
                    "L'assistant n'est pas configuré : ajoutez la variable ASSISTANT_LLM_API_KEY.");
        }
        checkRateLimit(userEmail);

        long startedAt = System.currentTimeMillis();
        List<LlmMessage> conversation = new ArrayList<>();
        conversation.add(LlmMessage.system(systemPrompt()));

        List<ChatTurn> history = request.safeHistory();
        int from = Math.max(0, history.size() - MAX_HISTORY_TURNS);
        for (ChatTurn turn : history.subList(from, history.size())) {
            if (turn == null || turn.content() == null || turn.content().isBlank()) {
                continue;
            }
            String role = "assistant".equalsIgnoreCase(turn.role()) ? "assistant" : "user";
            conversation.add(new LlmMessage(role, turn.content().trim(), List.of(), null));
        }
        conversation.add(LlmMessage.user(message));

        List<ToolTrace> trace = new ArrayList<>();
        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            LlmResponse response = llmClient.complete(conversation, AssistantTools.DEFINITIONS);

            if (!response.hasToolCalls()) {
                String reply = response.content() == null ? "" : response.content().trim();
                if (reply.isEmpty()) {
                    reply = "Je n'ai pas de reponse a cette question. Reformulez ou consultez la page Salles.";
                }
                return new ChatAnswer(reply, trace, llmClient.model(),
                        System.currentTimeMillis() - startedAt);
            }

            conversation.add(LlmMessage.assistant(response.content(), response.toolCalls()));
            for (LlmToolCall call : response.toolCalls()) {
                String result = assistantTools.execute(call.name(), call.arguments(), userEmail);
                conversation.add(LlmMessage.tool(call.id(), result));
                trace.add(new ToolTrace(call.name(), label(call)));
                log.debug("Outil {} appelé par {} : {}", call.name(), userEmail, call.arguments());
            }
        }

        return new ChatAnswer(
                "J'ai consulté les données mais je n'arrive pas à conclure. Précisez la date et le créneau, "
                        + "ou consultez directement la page Salles.",
                trace,
                llmClient.model(),
                System.currentTimeMillis() - startedAt);
    }

    /**
     * Prompt système : aucune donnée personnelle n'y figure. L'identité de l'utilisateur
     * reste côté serveur et sert uniquement à limiter la portée de l'outil my_reservations.
     */
    private String systemPrompt() {
        LocalDate today = LocalDate.now(ZoneId.of(zoneId));
        return """
                Tu es l'assistant intelligent de SmartCampus, l'application de réservation de salles de l'ENSA Khouribga.
                Date du jour : %s (%s).

                Règles :
                - Réponds en français, de façon claire et concise (120 mots maximum sauf demande explicite).
                - Ne jamais inventer une salle, une capacité, un équipement, une date ou un créneau.
                  Utilise les outils fournis pour obtenir les données réelles ; si un outil renvoie une erreur, dis-le.
                - L'outil my_reservations est déjà limité aux réservations de la personne connectée :
                  ne demande jamais son adresse e-mail, son nom ou son identifiant, et ne les invente pas.
                - L'assistant ne crée ni ne supprime aucune réservation : pour réserver, indique le chemin
                  dans l'application (page Salles puis Mes réservations).
                - Si la question sort du cadre de SmartCampus, ramène poliment la conversation sur la réservation de salles.
                - Présente les salles en liste à puces (une salle par ligne, avec capacité et équipements) :
                  n'utilise jamais de tableau Markdown.
                - Utilise le vouvoiement et reste professionnel.
                """.formatted(today.format(DAY_FORMAT), today);
    }

    private String label(LlmToolCall call) {
        return switch (call.name()) {
            case "list_rooms" -> "Salles consultées";
            case "room_details" -> "Détail de la salle consulté";
            case "check_availability" -> "Disponibilités vérifiées";
            case "day_reservations" -> "Réservations du jour consultées";
            case "my_reservations" -> "Vos réservations consultées";
            default -> "Outil " + call.name();
        };
    }

    private void checkRateLimit(String userEmail) {
        long now = System.currentTimeMillis();
        Deque<Long> window = hits.computeIfAbsent(userEmail, key -> new ArrayDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() > windowMillis) {
                window.pollFirst();
            }
            if (window.size() >= requestsPerWindow) {
                throw new AssistantRateLimitException(
                        "Trop de questions en peu de temps. Patientez quelques minutes avant de réessayer.");
            }
            window.addLast(now);
        }
        if (hits.size() > 500) {
            hits.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        }
    }
}
