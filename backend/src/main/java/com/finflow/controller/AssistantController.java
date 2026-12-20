package com.finflow.controller;

import com.finflow.dto.ChatDtos.*;
import com.finflow.service.AssistantService;
import com.finflow.service.GeminiFinance;
import com.finflow.exception.AuthException;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;
import java.util.Map;
import java.util.Set;
import java.util.Locale;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/assistant")
@SecurityRequirement(name = "bearerAuth")
public class AssistantController {
    private final AssistantService assistant;
    private final GeminiFinance gemini;

    public AssistantController(AssistantService assistant, GeminiFinance gemini) {
        this.assistant = assistant;
        this.gemini = gemini;
    }

    @PostMapping(value = "/transcribe", consumes = "multipart/form-data")
    public Map<String, String> transcribe(@RequestParam("audio") MultipartFile audio,
            @RequestParam(defaultValue = "en-IN") String language) throws java.io.IOException {
        if (audio.isEmpty() || audio.getSize() > 4L * 1024 * 1024)
            throw new AuthException(HttpStatus.BAD_REQUEST, "Record a short question of up to 45 seconds.");
        String mime = java.util.Objects.toString(audio.getContentType(), "").split(";")[0].toLowerCase(Locale.ROOT);
        if ("audio/mp4".equals(mime)) mime = "audio/m4a";
        if (!Set.of("audio/webm", "audio/ogg", "audio/wav", "audio/m4a").contains(mime))
            throw new AuthException(HttpStatus.BAD_REQUEST, "This recording format is unsupported.");
        return Map.of("text", gemini.transcribe(audio.getBytes(), mime, language));
    }

    @GetMapping
    public List<Reply> history(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) java.util.UUID sessionId) {
        return assistant.history(Long.parseLong(jwt.getSubject()), sessionId);
    }

    @GetMapping("/history")
    public List<Reply> previous(@AuthenticationPrincipal Jwt jwt, @RequestParam java.util.UUID sessionId) {
        return assistant.previousHistory(Long.parseLong(jwt.getSubject()), sessionId);
    }

    @GetMapping("/gemini")
    public boolean geminiConfigured() {
        return assistant.geminiConfigured();
    }

    @PostMapping
    public Reply ask(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Question input) {
        return assistant.ask(Long.parseLong(jwt.getSubject()), input.question().strip(), input.useGemini(), input.sessionId());
    }
}
