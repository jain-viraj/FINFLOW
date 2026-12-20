package com.finflow.controller;

import com.finflow.dto.DashboardDtos.Period;
import com.finflow.dto.DashboardDtos.Summary;
import com.finflow.service.DashboardService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard")
@SecurityRequirement(name = "bearerAuth")
public class DashboardController {
    private final DashboardService dashboard;
    private final com.finflow.service.PaymentService payments;

    public DashboardController(DashboardService dashboard,com.finflow.service.PaymentService payments) {
        this.dashboard = dashboard;
        this.payments=payments;
    }

    @GetMapping
    public Summary show(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "MONTH") Period period) {
        long owner=Long.parseLong(jwt.getSubject()); payments.process(owner);
        return dashboard.summary(owner,period);
    }
}
