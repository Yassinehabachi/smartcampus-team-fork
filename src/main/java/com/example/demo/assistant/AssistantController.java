package com.example.demo.assistant;

import com.example.demo.assistant.dto.AssistantStatus;
import com.example.demo.assistant.dto.ChatAnswer;
import com.example.demo.assistant.dto.ChatRequest;
import java.security.Principal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Assistant conversationnel de SmartCampus (LLM open source + outils sur les donnees reelles). */
@RestController
@RequestMapping("/api/assistant")
public class AssistantController {

    private final AssistantService assistantService;

    public AssistantController(AssistantService assistantService) {
        this.assistantService = assistantService;
    }

    /**
     * POST /api/assistant/chat — pose une question a l'assistant.
     * Le filtre JWT garantit que l'utilisateur est authentifie (principal = email).
     */
    @PostMapping("/chat")
    public ChatAnswer chat(@RequestBody ChatRequest request, Principal principal) {
        return assistantService.chat(principal.getName(), request);
    }

    /** GET /api/assistant/status — indique si une cle LLM est configuree. */
    @GetMapping("/status")
    public AssistantStatus status() {
        return assistantService.status();
    }
}
