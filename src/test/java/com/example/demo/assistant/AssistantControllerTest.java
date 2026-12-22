package com.example.demo.assistant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.demo.assistant.dto.ActionResult;
import com.example.demo.assistant.dto.AssistantStatus;
import com.example.demo.assistant.dto.ChatAnswer;
import com.example.demo.assistant.dto.PendingAction;
import com.example.demo.assistant.dto.ToolTrace;
import com.example.demo.service.JwtService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:assistant-api;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
@AutoConfigureMockMvc
class AssistantControllerTest {

    private static final String USER_EMAIL = "etudiant@smartcampus.ma";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private AssistantService assistantService;

    @MockBean
    private AssistantActionService actionService;

    @Test
    void answersAuthenticatedQuestion() throws Exception {
        when(assistantService.chat(anyString(), any())).thenReturn(new ChatAnswer(
                "La salle B1 est libre a 10:00.",
                List.of(new ToolTrace("check_availability", "Disponibilites verifiees")),
                "openai/gpt-oss-120b",
                420L));

        mockMvc.perform(post("/api/assistant/chat")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Quelle salle libre ?\",\"history\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("La salle B1 est libre a 10:00."))
                .andExpect(jsonPath("$.model").value("openai/gpt-oss-120b"))
                .andExpect(jsonPath("$.tools[0].tool").value("check_availability"));
    }

    @Test
    void rejectsAnonymousQuestion() throws Exception {
        mockMvc.perform(post("/api/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Bonjour\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void exposesStatus() throws Exception {
        when(assistantService.status()).thenReturn(new AssistantStatus(true, "openai/gpt-oss-120b", "Groq"));
        mockMvc.perform(get("/api/assistant/status")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true));
    }

    @Test
    void returnsServiceUnavailableWhenLlmFails() throws Exception {
        when(assistantService.chat(anyString(), any())).thenThrow(new AssistantException("LLM injoignable."));
        mockMvc.perform(post("/api/assistant/chat")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Bonjour\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("LLM injoignable."));
    }

    @Test
    void returnsTooManyRequestsWhenRateLimited() throws Exception {
        when(assistantService.chat(anyString(), any()))
                .thenThrow(new AssistantRateLimitException("Trop de questions."));
        mockMvc.perform(post("/api/assistant/chat")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Bonjour\"}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void returnsTheProposalToConfirm() throws Exception {
        PendingAction action = new PendingAction("action-1", PendingAction.TYPE_CREATE, 3L, "Salle B1",
                "2030-03-12", "10:00-12:00",
                "Réserver « Salle B1 » le mardi 12 mars 2030, de 10:00 à 12:00", "2030-01-01T00:00:00Z");
        when(assistantService.chat(anyString(), any())).thenReturn(new ChatAnswer(
                "Confirmez la proposition pour enregistrer la réservation.",
                List.of(new ToolTrace("prepare_reservation", "Proposition de réservation préparée")),
                "openai/gpt-oss-120b", 900L, action));

        mockMvc.perform(post("/api/assistant/chat")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Reserve la salle B1 demain 10h\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action.id").value("action-1"))
                .andExpect(jsonPath("$.action.type").value("reservation_create"))
                .andExpect(jsonPath("$.action.roomName").value("Salle B1"));
    }

    @Test
    void confirmsAProposalForTheAuthenticatedUser() throws Exception {
        when(actionService.confirm(anyString(), anyString())).thenReturn(new ActionResult(
                PendingAction.TYPE_CREATE, "confirmed", 3L, "Salle B1", "2030-03-12", "10:00-12:00",
                "Réservation confirmée : « Salle B1 » le mardi 12 mars 2030, de 10:00 à 12:00."));

        mockMvc.perform(post("/api/assistant/actions/action-1/confirm")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("confirmed"))
                .andExpect(jsonPath("$.message").value(
                        "Réservation confirmée : « Salle B1 » le mardi 12 mars 2030, de 10:00 à 12:00."));
    }

    @Test
    void confirmationRequiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/assistant/actions/action-1/confirm"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownProposalReturns404() throws Exception {
        when(actionService.confirm(anyString(), anyString()))
                .thenThrow(new AssistantActionNotFoundException("Cette proposition n'existe plus."));

        mockMvc.perform(post("/api/assistant/actions/inconnue/confirm")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Cette proposition n'existe plus."));
    }

    @Test
    void staleProposalReturns409() throws Exception {
        when(actionService.confirm(anyString(), anyString()))
                .thenThrow(new AssistantActionFailedException("Ce créneau est déjà réservé pour cette salle."));

        mockMvc.perform(post("/api/assistant/actions/action-1/confirm")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isConflict());
    }

    @Test
    void discardingAProposalReturns204() throws Exception {
        mockMvc.perform(delete("/api/assistant/actions/action-1")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isNoContent());
    }
}
