package com.example.demo.assistant;

import com.example.demo.assistant.dto.PendingAction;
import java.util.ArrayList;
import java.util.List;

/**
 * Contexte d'un tour de conversation : l'utilisateur authentifié (jamais transmis au modèle)
 * et la proposition d'action éventuellement préparée pendant le tour.
 *
 * Une seule proposition reste valable à la fois : une nouvelle proposition remplace la précédente.
 */
public final class AssistantContext {

    private final String userEmail;
    private final AssistantActionService actionService;
    private final List<PendingAction> proposals = new ArrayList<>();

    public AssistantContext(String userEmail, AssistantActionService actionService) {
        this.userEmail = userEmail;
        this.actionService = actionService;
    }

    public String userEmail() {
        return userEmail;
    }

    public void addProposal(PendingAction action) {
        for (PendingAction previous : proposals) {
            actionService.discard(userEmail, previous.id());
        }
        proposals.clear();
        proposals.add(action);
    }

    /** Dernière proposition du tour, ou null si l'assistant n'a rien préparé. */
    public PendingAction pendingAction() {
        return proposals.isEmpty() ? null : proposals.get(proposals.size() - 1);
    }
}
