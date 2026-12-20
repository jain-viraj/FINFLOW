package com.finflow.controller;

import com.finflow.dto.GoalDtos.*;
import com.finflow.service.GoalService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/goals")
@SecurityRequirement(name = "bearerAuth")
public class GoalController {
    private final GoalService goals;

    public GoalController(GoalService goals) {
        this.goals = goals;
    }

    @GetMapping
    public List<Entry> list(@AuthenticationPrincipal Jwt jwt) {
        return goals.list(Long.parseLong(jwt.getSubject()));
    }

    @PostMapping
    public ResponseEntity<Entry> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Input input) {
        var goal = goals.save(Long.parseLong(jwt.getSubject()), null, input);
        return ResponseEntity.created(URI.create("/api/goals/" + goal.id())).body(goal);
    }

    @PutMapping("/{id}")
    public Entry update(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody Input input) {
        return goals.save(Long.parseLong(jwt.getSubject()), id, input);
    }

    @PostMapping("/{id}/withdrawals")
    public Entry withdraw(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody Contribution withdrawal) {
        return goals.withdraw(Long.parseLong(jwt.getSubject()), id, withdrawal);
    }

    @GetMapping("/transfers")
    public List<ContributionEntry> history(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "0") int page) {
        return goals.history(Long.parseLong(jwt.getSubject()), page);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        goals.delete(Long.parseLong(jwt.getSubject()), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/contributions")
    public List<ContributionEntry> contributions(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return goals.contributions(Long.parseLong(jwt.getSubject()), id);
    }

    @PostMapping("/{id}/contributions")
    public Entry contribute(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody Contribution contribution) {
        return goals.contribute(Long.parseLong(jwt.getSubject()), id, contribution);
    }
}
