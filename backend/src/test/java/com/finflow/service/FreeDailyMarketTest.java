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

    @Test
    void validatesHistoryIdentityAndRejectsStaleComparisonDates() throws Exception {
        var response = new ObjectMapper().readTree("""
                {"meta":{"exchange":"NSE","symbol":"MON100","from":"2025-01-01","to":"2025-03-31"},
                 "data":[{"date":"2025-01-01","close":100},{"date":"2025-02-28","close":110},
                         {"date":"2025-03-03","close":112},{"date":"2025-03-28","close":120}]}
                """);
        assertThat(FreeDailyMarket.validHistory(response, "NSE|MON100")).isTrue();
        assertThat(FreeDailyMarket.validHistory(response, "BSE|MON100")).isFalse();
        assertThat(FreeDailyMarket.validHistory(response, "NSE|OTHER")).isFalse();
        var result = FreeDailyMarket.parsePeriod(response, LocalDate.parse("2025-03-01"), LocalDate.parse("2025-03-31"));
        assertThat(result.openingPrice()).isEqualByComparingTo("110");
        assertThat(result.closingPrice()).isEqualByComparingTo("120");
        assertThat(FreeDailyMarket.parsePeriod(response, LocalDate.parse("2025-01-20"), LocalDate.parse("2025-03-31"))).isNull();
        assertThat(FreeDailyMarket.parsePeriod(response, LocalDate.parse("2025-03-01"), LocalDate.parse("2025-05-01"))).isNull();
    }
}
