package com.finflow.controller;

import com.finflow.dto.InvestmentDtos.*;
import com.finflow.service.InvestmentService;
import com.finflow.service.InvestmentReportService;
import com.finflow.service.MarketQuotes;
import com.finflow.service.MarketEvents;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/investments")
@SecurityRequirement(name = "bearerAuth")
public class InvestmentController {
    private final InvestmentService investments;
    private final MarketQuotes market;
    private final MarketEvents events;
    private final InvestmentReportService report;

    public InvestmentController(InvestmentService investments, MarketQuotes market, MarketEvents events, InvestmentReportService report) {
        this.investments = investments;
        this.market = market;
        this.events = events;
        this.report = report;
    }

    @GetMapping("/report")
    public PeriodReport report(@AuthenticationPrincipal Jwt jwt, @RequestParam java.time.LocalDate start,
            @RequestParam java.time.LocalDate end) {
        return report.report(Long.parseLong(jwt.getSubject()), start, end);
    }

    @GetMapping(value = "/quotes/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter quotes(@AuthenticationPrincipal Jwt jwt) throws java.io.IOException {
        return events.subscribe(Long.parseLong(jwt.getSubject()), jwt.getExpiresAt());
    }

    @GetMapping("/instruments")
    public List<MarketQuotes.Instrument> search(@AuthenticationPrincipal Jwt jwt, @RequestParam String query) {
        return market.search(Long.parseLong(jwt.getSubject()), query);
    }

    @GetMapping
    public Portfolio portfolio(@AuthenticationPrincipal Jwt jwt) {
        return investments.portfolio(Long.parseLong(jwt.getSubject()));
    }

    @GetMapping("/recently-deleted")
    public List<DeletedHolding> recentlyDeleted(@AuthenticationPrincipal Jwt jwt) {
        return investments.recentlyDeleted(Long.parseLong(jwt.getSubject()));
    }

    @PostMapping("/{id}/restore")
    public Holding restore(@AuthenticationPrincipal Jwt jwt,@PathVariable long id) {
        return investments.restore(Long.parseLong(jwt.getSubject()),id);
    }

    @GetMapping("/{id}")
    public Holding get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return investments.get(Long.parseLong(jwt.getSubject()), id);
    }

    @PostMapping
    public ResponseEntity<Holding> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Input input) {
        Holding saved = investments.save(Long.parseLong(jwt.getSubject()), null, input);
        return ResponseEntity.created(URI.create("/api/investments/" + saved.id())).body(saved);
    }

    @PutMapping("/{id}")
    public Holding update(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody Input input) {
        return investments.save(Long.parseLong(jwt.getSubject()), id, input);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        investments.delete(Long.parseLong(jwt.getSubject()), id);
        return ResponseEntity.noContent().build();
    }
}
