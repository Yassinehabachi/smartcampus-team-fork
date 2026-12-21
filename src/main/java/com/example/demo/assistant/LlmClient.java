package com.example.demo.assistant;

import java.util.List;
import java.util.Map;

/** Abstraction du fournisseur LLM (implementation par defaut : Groq, API compatible OpenAI). */
public interface LlmClient {

    LlmResponse complete(List<LlmMessage> messages, List<Map<String, Object>> tools);

    boolean isConfigured();

    String model();
}
