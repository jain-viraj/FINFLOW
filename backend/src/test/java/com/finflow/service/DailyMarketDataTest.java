package com.finflow.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DailyMarketDataTest {
    @Test
    void acceptsOnlyMatchingIndianDailyCloses() throws Exception {
        var response = new ObjectMapper().readTree("""
                {"status":"ok","meta":{"currency":"INR","mic_code":"XNSE","symbol":"INFY"},
                 "values":[{"datetime":"2026-12-14","close":"1275.25"}]}
                """);
        var date = LocalDate.parse("2026-12-14");
        assertThat(DailyMarketData.closingQuote(response, "XNSE", "INFY", date).price())
                .isEqualByComparingTo("1275.25");
        assertThat(DailyMarketData.closingQuote(response, "XBOM", "INFY", date)).isNull();
        assertThat(DailyMarketData.closingQuote(response, "XNSE", "INFY", date.minusDays(1))).isNull();
    }

    @Test
    void filtersSearchResultsToInrListingsOnTheSupportedVenues() throws Exception {
        var response = new ObjectMapper().readTree("""
                {"data":[
                  {"symbol":"INFY","mic_code":"XNSE","currency":"INR","instrument_name":"Infosys"},
                  {"symbol":"INFY","mic_code":"XNYS","currency":"USD","instrument_name":"Infosys"}]}
                """);
        assertThat(DailyMarketData.instruments(response)).containsExactly(
                new MarketQuotes.Instrument("XNSE|INFY", "INFY", "Infosys", "NSE"));
    }
}
