package com.example.demo.assistant;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Traduit les erreurs de l'assistant en réponses HTTP lisibles par l'interface. */
@RestControllerAdvice(basePackageClasses = AssistantController.class)
public class AssistantExceptionHandler {

    @ExceptionHandler(AssistantRateLimitException.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    public Map<String, String> rateLimit(AssistantRateLimitException exception) {
        return Map.of("message", exception.getMessage());
    }

    @ExceptionHandler(AssistantActionNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> actionNotFound(AssistantActionNotFoundException exception) {
        return Map.of("message", exception.getMessage());
    }

    @ExceptionHandler(AssistantActionFailedException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, String> actionFailed(AssistantActionFailedException exception) {
        return Map.of("message", exception.getMessage());
    }

    @ExceptionHandler(AssistantException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Map<String, String> unavailable(AssistantException exception) {
        return Map.of("message", exception.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> badRequest(IllegalArgumentException exception) {
        return Map.of("message", exception.getMessage());
    }
}
