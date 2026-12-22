package com.example.demo.assistant;

/** La proposition ne peut plus être exécutée : créneau pris entre-temps, réservation disparue, etc. */
public class AssistantActionFailedException extends RuntimeException {

    public AssistantActionFailedException(String message) {
        super(message);
    }
}
