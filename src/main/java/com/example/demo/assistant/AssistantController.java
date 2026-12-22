package com.example.demo.assistant;

import com.example.demo.assistant.dto.ActionResult;
import com.example.demo.assistant.dto.AssistantStatus;
import com.example.demo.assistant.dto.ChatAnswer;
import com.example.demo.assistant.dto.ChatRequest;
import java.security.Principal;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Assistant conversationnel de SmartCampus (LLM open source + outils sur les donnees reelles).
 *
 * L'assistant lit les données et prépare des actions ; la seule écriture possible passe par
 * /actions/{id}/confirm, c'est-à-dire par un clic de l'utilisateur dans l'interface.
 */
@RestController
@RequestMapping("/api/assistant")
public class AssistantController {

    private final AssistantService assistantService;
    private final AssistantActionService actionService;

    public AssistantController(AssistantService assistantService, AssistantActionService actionService) {
        this.assistantService = assistantService;
        this.actionService = actionService;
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

    /**
     * POST /api/assistant/actions/{id}/confirm — l'utilisateur confirme la proposition.
     * La proposition est relue, revérifiée (salle, créneau, propriétaire) puis exécutée une seule fois.
     */
    @PostMapping("/actions/{id}/confirm")
    public ActionResult confirm(@PathVariable String id, Principal principal) {
        return actionService.confirm(principal.getName(), id);
    }

    /** DELETE /api/assistant/actions/{id} — l'utilisateur renonce à la proposition. */
    @DeleteMapping("/actions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void discard(@PathVariable String id, Principal principal) {
        actionService.discard(principal.getName(), id);
    }
}
