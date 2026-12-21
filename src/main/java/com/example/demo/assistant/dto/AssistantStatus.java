package com.example.demo.assistant.dto;

/** Etat du fournisseur LLM, affiche dans l'interface. */
public record AssistantStatus(boolean configured, String model, String provider) {
}
