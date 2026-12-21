package com.example.demo.assistant;

/** Le fournisseur LLM est indisponible ou a refuse la requete. */
public class AssistantException extends RuntimeException {

    public AssistantException(String message) {
        super(message);
    }

    public AssistantException(String message, Throwable cause) {
        super(message, cause);
    }
}
