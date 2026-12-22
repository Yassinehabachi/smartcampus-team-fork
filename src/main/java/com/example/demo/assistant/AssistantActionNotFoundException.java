package com.example.demo.assistant;

/** Proposition inconnue, expirée, déjà utilisée ou appartenant à un autre utilisateur. */
public class AssistantActionNotFoundException extends RuntimeException {

    public AssistantActionNotFoundException(String message) {
        super(message);
    }
}
