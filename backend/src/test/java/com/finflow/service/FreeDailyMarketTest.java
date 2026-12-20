package com.finflow.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FreeDailyMarketTest {
    @Test
    void usesClosingPriceAndSkipsInvalidPrices() throws Exception {
        var response = new ObjectMapper().readTree("""
                {"data":[{"symbol":"RELIANCE","name":"Reliance Industries","close":1284.70,"last":1289.00},
                         {"symbol":"INVALID","close":0}]}
                """);
        var listings = FreeDailyMarket.parse(response, "NSE", LocalDate.parse("2026-12-11"));
        assertThat(listings).containsOnlyKeys("NSE|RELIANCE");
        assertThat(listings.get("NSE|RELIANCE").quote().price()).isEqualByComparingTo("1284.70");
        assertThat(listings.get("NSE|RELIANCE").quote().tradedAt()).isEqualTo(Instant.parse("2026-12-11T10:00:00Z"));
    }

    @Test
    void measuresPriceChangeBetweenPriorCloseAndSelectedPeriodEnd() throws Exception {
        var response = new ObjectMapper().readTree("""
                {"data":[{"date":"2026-11-27","close":98},{"date":"2026-11-30","close":100},
                {"date":"2026-12-01","close":104},{"date":"2026-12-15","close":110},
                {"date":"2026-12-20","close":190}]}
                """);
        var result = FreeDailyMarket.parsePeriod(response, LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-19"));
        assertThat(result.openingDate()).isEqualTo(LocalDate.parse("2026-11-30"));
        assertThat(result.closingDate()).isEqualTo(LocalDate.parse("2026-12-15"));
        assertThat(InvestmentReportService.percent(result.closingPrice().subtract(result.openingPrice()), result.openingPrice()))
                .isEqualByComparingTo("10.00");
        assertThat(FreeDailyMarket.parsePeriod(response, LocalDate.parse("2026-11-01"), LocalDate.parse("2026-12-19"))).isNull();
    }
}
