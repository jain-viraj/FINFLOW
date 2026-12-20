package com.finflow.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class ChatDtos {
    private ChatDtos() {}

    public record Question(@NotBlank @Size(max = 600) String question, boolean useGemini, java.util.UUID sessionId) {}
    public record Reply(String question, String answer, String source) {}
}
