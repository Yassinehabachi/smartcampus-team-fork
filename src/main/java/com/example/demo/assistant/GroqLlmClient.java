package com.example.demo.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Client du fournisseur LLM, compatible avec l'API OpenAI (chat/completions + function calling).
 *
 * Par defaut : Groq, modèle open source gpt-oss-120b (poids ouverts, licence Apache 2.0).
 * L'URL, le modèle et la clé sont configurables par variables d'environnement, ce qui permet
 * de brancher un autre fournisseur compatible (Ollama, vLLM, OpenRouter, ...) sans changer le code.
 */
@Component
public class GroqLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(GroqLlmClient.class);

    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String model;
    private final String apiKey;
    private final int maxTokens;
    private final double temperature;
    private final RestClient restClient;

    public GroqLlmClient(
            ObjectMapper objectMapper,
            @Value("${assistant.llm.base-url:https://api.groq.com/openai/v1}") String baseUrl,
            @Value("${assistant.llm.model:openai/gpt-oss-120b}") String model,
            @Value("${assistant.llm.api-key:}") String apiKey,
            @Value("${assistant.llm.timeout-seconds:30}") int timeoutSeconds,
            @Value("${assistant.llm.max-tokens:900}") int maxTokens,
            @Value("${assistant.llm.temperature:0.2}") double temperature) {
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl;
        this.model = model;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.maxTokens = maxTokens;
        this.temperature = temperature;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeoutSeconds * 1000);
        factory.setReadTimeout(timeoutSeconds * 1000);
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    @Override
    public boolean isConfigured() {
        return !apiKey.isBlank();
    }

    @Override
    public String model() {
        return model;
    }

    public String providerBaseUrl() {
        return baseUrl;
    }

    @Override
    public LlmResponse complete(List<LlmMessage> messages, List<Map<String, Object>> tools) {
        if (!isConfigured()) {
            throw new AssistantException("Aucune clé API n'est configurée pour l'assistant.");
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        List<Map<String, Object>> payloadMessages = new ArrayList<>();
        for (LlmMessage message : messages) {
            payloadMessages.add(toPayload(message));
        }
        payload.put("messages", payloadMessages);
        payload.put("temperature", temperature);
        payload.put("max_tokens", maxTokens);
        payload.put("parallel_tool_calls", false);
        if (tools != null && !tools.isEmpty()) {
            payload.put("tools", tools);
            payload.put("tool_choice", "auto");
        }

        String body;
        try {
            body = restClient.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException exception) {
            log.warn("LLM HTTP {} : {}", exception.getStatusCode().value(),
                    truncate(exception.getResponseBodyAsString()));
            throw new AssistantException(
                    "Le service LLM a refusé la requête (HTTP " + exception.getStatusCode().value() + ").",
                    exception);
        } catch (RestClientException exception) {
            log.warn("LLM injoignable : {}", exception.getMessage());
            throw new AssistantException("Le service LLM est injoignable pour le moment.", exception);
        }

        try {
            JsonNode root = objectMapper.readTree(body == null ? "{}" : body);
            JsonNode error = root.path("error");
            if (!error.isMissingNode() && !error.isNull()) {
                throw new AssistantException("Erreur du service LLM : " + error.path("message").asText("inconnue"));
            }
            JsonNode message = root.path("choices").path(0).path("message");
            JsonNode contentNode = message.path("content");
            String content = contentNode.isMissingNode() || contentNode.isNull() ? null : contentNode.asText();

            List<LlmToolCall> toolCalls = new ArrayList<>();
            for (JsonNode call : message.path("tool_calls")) {
                toolCalls.add(new LlmToolCall(
                        call.path("id").asText(),
                        call.path("function").path("name").asText(),
                        call.path("function").path("arguments").asText("{}")));
            }
            return new LlmResponse(content, toolCalls);
        } catch (AssistantException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new AssistantException("Réponse illisible du service LLM.", exception);
        }
    }

    private Map<String, Object> toPayload(LlmMessage message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("role", message.role());
        if ("tool".equals(message.role())) {
            payload.put("tool_call_id", message.toolCallId());
            payload.put("content", message.content() == null ? "" : message.content());
            return payload;
        }
        if (message.hasToolCalls()) {
            if (message.content() != null && !message.content().isBlank()) {
                payload.put("content", message.content());
            }
            List<Map<String, Object>> calls = new ArrayList<>();
            for (LlmToolCall call : message.toolCalls()) {
                Map<String, Object> function = new LinkedHashMap<>();
                function.put("name", call.name());
                function.put("arguments", call.arguments());
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("id", call.id());
                entry.put("type", "function");
                entry.put("function", function);
                calls.add(entry);
            }
            payload.put("tool_calls", calls);
            return payload;
        }
        payload.put("content", message.content() == null ? "" : message.content());
        return payload;
    }

    private static String truncate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() > 300 ? value.substring(0, 300) + "..." : value;
    }
}
