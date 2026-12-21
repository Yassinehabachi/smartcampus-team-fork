package com.example.demo.assistant.dto;

/** Un tour de conversation renvoye par le client pour garder le contexte. */
public record ChatTurn(String role, String content) {
}
