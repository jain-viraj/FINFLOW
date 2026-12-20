package com.finflow.controller;

import com.finflow.exception.AuthException;
import com.finflow.repository.NotificationStore;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notifications")
@SecurityRequirement(name = "bearerAuth")
public class NotificationController {
    private final NotificationStore notifications;

    public NotificationController(NotificationStore notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public List<NotificationStore.Entry> list(@AuthenticationPrincipal Jwt jwt) {
        return notifications.recent(Long.parseLong(jwt.getSubject()));
    }

    @PatchMapping("/{id}/read")
    public ResponseEntity<Void> markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        if (!notifications.markRead(Long.parseLong(jwt.getSubject()), id)) {
            throw new AuthException(HttpStatus.NOT_FOUND, "Notification not found.");
        }
        return ResponseEntity.noContent().build();
    }
}
