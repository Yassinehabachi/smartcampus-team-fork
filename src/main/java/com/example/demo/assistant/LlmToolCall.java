package com.example.demo.assistant;

/** Appel d'outil demande par le modele (function calling). */
public record LlmToolCall(String id, String name, String arguments) {
}
