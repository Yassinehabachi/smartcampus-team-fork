package com.example.demo.assistant;

/** Trop de requetes pour cet utilisateur sur la fenetre courante. */
public class AssistantRateLimitException extends RuntimeException {

    public AssistantRateLimitException(String message) {
        super(message);
    }
}
