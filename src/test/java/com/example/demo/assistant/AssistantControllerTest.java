package com.example.demo.assistant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.demo.assistant.dto.AssistantStatus;
import com.example.demo.assistant.dto.ChatAnswer;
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
}
