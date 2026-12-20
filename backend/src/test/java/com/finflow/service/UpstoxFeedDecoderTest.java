package com.finflow.service;

import java.time.Instant;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UpstoxFeedDecoderTest {
    @Test
    void decodesAnEquityLastTradeFromTheV3LtpcFeed() {
        byte[] tick = HexFormat.of().parseHex("12290a134e53455f45517c494e4530303241303130313812120a100900000000004860401080e0e2beb033");
        var quotes = UpstoxFeedDecoder.decode(tick);
        assertThat(quotes).containsOnlyKeys("NSE_EQ|INE002A01018");
        var quote = quotes.get("NSE_EQ|INE002A01018");
        assertThat(quote.price()).isEqualByComparingTo("130.25");
        assertThat(quote.tradedAt()).isEqualTo(Instant.ofEpochMilli(1765363200000L));
    }

    @Test
    void ignoresAnEmptyMarketStatusMessage() {
        assertThat(UpstoxFeedDecoder.decode(new byte[] {8, 2, 34, 0})).isEmpty();
    }
}
