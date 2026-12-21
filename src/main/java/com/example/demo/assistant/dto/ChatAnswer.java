package com.example.demo.assistant.dto;

import java.util.List;

/** Reponse de l'assistant. */
public record ChatAnswer(String reply, List<ToolTrace> tools, String model, long latencyMs) {
}
