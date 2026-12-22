package com.example.demo.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

import com.example.demo.assistant.dto.ChatAnswer;
import com.example.demo.assistant.dto.ChatRequest;
import com.example.demo.assistant.dto.ChatTurn;
import com.example.demo.assistant.dto.ToolTrace;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:assistant;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
class AssistantServiceTest {

    private static final String USER_EMAIL = "etudiant@smartcampus.ma";

    @Autowired
    private AssistantService assistantService;

    @Autowired
    private AssistantTools assistantTools;

    @Autowired
    private AssistantActionService actionService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private LlmClient llmClient;

    private Long roomId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM reservations");
        jdbcTemplate.update("DELETE FROM room_equipment");
        jdbcTemplate.update("DELETE FROM rooms");
        jdbcTemplate.update("INSERT INTO rooms (name, capacity) VALUES (?, ?)", "Salle Test", 20);
        roomId = jdbcTemplate.queryForObject("SELECT id FROM rooms WHERE name = 'Salle Test'", Long.class);
        jdbcTemplate.update("INSERT INTO room_equipment (room_id, equipment) VALUES (?, ?)", roomId, "Projecteur");
        jdbcTemplate.update(
                "INSERT INTO reservations (user_email, room_id, date, time_slot) VALUES (?, ?, CAST(? AS DATE), ?)",
                "autre@smartcampus.ma", roomId, "2026-12-22", "10:00-12:00");

        when(llmClient.isConfigured()).thenReturn(true);
        when(llmClient.model()).thenReturn("openai/gpt-oss-120b");
    }

    @Test
    void executesToolCallAndGroundsAnswerOnRealData() {
        when(llmClient.complete(anyList(), any()))
                .thenReturn(new LlmResponse(null, List.of(new LlmToolCall(
                        "call-1", "check_availability",
                        "{\"date\":\"2026-12-22\",\"time_slot\":\"10:00\"}"))))
                .thenReturn(new LlmResponse("La salle Test est occupee de 10:00 a 12:00.", List.of()));

        ChatAnswer answer = assistantService.chat(USER_EMAIL, new ChatRequest("Quelles salles libres le 22 ?", List.of()));

        assertThat(answer.reply()).contains("occupee");
        assertThat(answer.model()).isEqualTo("openai/gpt-oss-120b");
        assertThat(answer.tools()).hasSize(1);
        assertThat(answer.tools().get(0).tool()).isEqualTo("check_availability");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LlmMessage>> messages = ArgumentCaptor.forClass(List.class);
        org.mockito.Mockito.verify(llmClient, org.mockito.Mockito.times(2)).complete(messages.capture(), any());
        List<LlmMessage> secondRound = messages.getAllValues().get(1);
        LlmMessage toolMessage = secondRound.stream()
                .filter(message -> "tool".equals(message.role()))
                .findFirst()
                .orElseThrow();
        assertThat(toolMessage.toolCallId()).isEqualTo("call-1");
        assertThat(toolMessage.content())
                .contains("Salle Test")
                .contains("\"salles_libres\":[]")
                .doesNotContain("10:00-12:00");
        assertThat(toolMessage.content()).doesNotContain("@");
    }

    @Test
    void forwardsRecentHistoryToTheModel() {
        when(llmClient.complete(anyList(), any())).thenReturn(new LlmResponse("Reponse courte.", List.of()));

        assistantService.chat(USER_EMAIL, new ChatRequest("Et pour 30 personnes ?", List.of(
                new ChatTurn("user", "Quelle salle pour un cours ?"),
                new ChatTurn("assistant", "La salle B1 convient."))));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LlmMessage>> messages = ArgumentCaptor.forClass(List.class);
        org.mockito.Mockito.verify(llmClient).complete(messages.capture(), any());
        assertThat(messages.getValue()).extracting(LlmMessage::role)
                .containsExactly("system", "user", "assistant", "user");
    }

    @Test
    void neverSendsPersonalDataToTheModel() {
        jdbcTemplate.update(
                "INSERT INTO reservations (user_email, room_id, date, time_slot) VALUES (?, ?, CAST(? AS DATE), ?)",
                USER_EMAIL, roomId, "2026-12-22", "14:00-16:00");
        when(llmClient.complete(anyList(), any()))
                .thenReturn(new LlmResponse(null, List.of(new LlmToolCall("call-me", "my_reservations", "{}"))))
                .thenReturn(new LlmResponse("Vous avez une reservation le 22 a 14:00.", List.of()));

        assistantService.chat(USER_EMAIL, new ChatRequest("Quelles sont mes reservations ?", List.of()));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LlmMessage>> messages = ArgumentCaptor.forClass(List.class);
        org.mockito.Mockito.verify(llmClient, org.mockito.Mockito.times(2)).complete(messages.capture(), any());

        for (List<LlmMessage> round : messages.getAllValues()) {
            for (LlmMessage message : round) {
                String content = message.content() == null ? "" : message.content();
                assertThat(content).doesNotContain(USER_EMAIL);
                assertThat(content).doesNotContain("@smartcampus.ma");
                assertThat(content).doesNotContain("user_email");
                assertThat(content).doesNotContain("reservedBy");
            }
        }

        LlmMessage toolResult = messages.getAllValues().get(1).stream()
                .filter(message -> "tool".equals(message.role()))
                .findFirst()
                .orElseThrow();
        assertThat(toolResult.content()).contains("Salle Test").contains("14:00-16:00");
    }

    @Test
    void rejectsEmptyMessage() {
        assertThatThrownBy(() -> assistantService.chat(USER_EMAIL, new ChatRequest("   ", List.of())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reportsMissingConfiguration() {
        when(llmClient.isConfigured()).thenReturn(false);
        assertThatThrownBy(() -> assistantService.chat(USER_EMAIL, new ChatRequest("Bonjour", List.of())))
                .isInstanceOf(AssistantException.class)
                .hasMessageContaining("ASSISTANT_LLM_API_KEY");
    }

    @Test
    void limitsRequestsPerUser() {
        when(llmClient.complete(anyList(), any())).thenReturn(new LlmResponse("Ok.", List.of()));
        AssistantService limited = new AssistantService(
                llmClient, assistantTools, actionService, "Africa/Casablanca", 2, 10);

        limited.chat(USER_EMAIL, new ChatRequest("Question 1", List.of()));
        limited.chat(USER_EMAIL, new ChatRequest("Question 2", List.of()));

        assertThatThrownBy(() -> limited.chat(USER_EMAIL, new ChatRequest("Question 3", List.of())))
                .isInstanceOf(AssistantRateLimitException.class);
    }

    @Test
    void availabilityToolSeparatesFreeAndOccupiedRooms() {
        String result = assistantTools.execute("check_availability",
                "{\"date\":\"2026-12-22\",\"time_slot\":\"10:00\"}", context());
        assertThat(result).contains("Salle Test").contains("salles_occupees");

        String freeResult = assistantTools.execute("check_availability",
                "{\"date\":\"2026-12-23\",\"time_slot\":\"10:00\"}", context());
        assertThat(freeResult).contains("salles_libres");
        assertThat(freeResult).contains("\"salles_occupees\":[]");
    }

    @Test
    void preparingAReservationReturnsAProposalAndWritesNothing() {
        when(llmClient.complete(anyList(), any()))
                .thenReturn(new LlmResponse(null, List.of(new LlmToolCall(
                        "call-prep", "prepare_reservation",
                        "{\"room_id\":" + roomId + ",\"date\":\"2030-03-12\",\"time_slot\":\"10:00-12:00\"}"))))
                .thenReturn(new LlmResponse(
                        "La salle Test peut etre reservee le 12 mars 2030 de 10:00 a 12:00 : "
                                + "confirmez la proposition pour l'enregistrer.", List.of()));

        ChatAnswer answer = assistantService.chat(USER_EMAIL, new ChatRequest("Reserve la salle Test", List.of()));

        assertThat(answer.action()).isNotNull();
        assertThat(answer.action().type()).isEqualTo("reservation_create");
        assertThat(answer.action().roomName()).isEqualTo("Salle Test");
        assertThat(answer.action().summary()).contains("Réserver");
        assertThat(answer.tools()).extracting(ToolTrace::tool).contains("prepare_reservation");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM reservations", Integer.class))
                .isEqualTo(1); // seulement la reservation de fond posee dans setUp
    }

    @Test
    void theActionIdentifierNeverReachesTheModel() {
        when(llmClient.complete(anyList(), any()))
                .thenReturn(new LlmResponse(null, List.of(new LlmToolCall(
                        "call-prep", "prepare_reservation",
                        "{\"room_id\":" + roomId + ",\"date\":\"2030-03-12\",\"time_slot\":\"10:00-12:00\"}"))))
                .thenReturn(new LlmResponse("Proposition prete a confirmer.", List.of()));

        ChatAnswer answer = assistantService.chat(USER_EMAIL, new ChatRequest("Reserve la salle Test", List.of()));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LlmMessage>> messages = ArgumentCaptor.forClass(List.class);
        org.mockito.Mockito.verify(llmClient, org.mockito.Mockito.times(2)).complete(messages.capture(), any());

        LlmMessage toolResult = messages.getAllValues().get(1).stream()
                .filter(message -> "tool".equals(message.role()))
                .findFirst()
                .orElseThrow();
        assertThat(toolResult.content())
                .contains("proposition")
                .doesNotContain(answer.action().id())
                .doesNotContain(USER_EMAIL)
                .doesNotContain("@");
    }

    @Test
    void prepareToolRefusesAnUnknownRoomWithoutWriting() {
        String result = assistantTools.execute("prepare_reservation",
                "{\"room_id\":999999,\"date\":\"2030-03-12\",\"time_slot\":\"10:00-12:00\"}", context());
        assertThat(result).contains("erreur").contains("introuvable");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM reservations", Integer.class)).isEqualTo(1);
    }

    private AssistantContext context() {
        return new AssistantContext(USER_EMAIL, actionService);
    }

    @Test
    void availabilityToolRejectsInvalidDate() {
        String result = assistantTools.execute("check_availability", "{\"date\":\"demain\"}", context());
        assertThat(result).contains("erreur");
    }
}
