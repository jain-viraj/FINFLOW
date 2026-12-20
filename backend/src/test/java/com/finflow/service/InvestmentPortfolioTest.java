package com.finflow.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.dto.InvestmentDtos.Holding;
import com.finflow.enums.InvestmentType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InvestmentPortfolioTest {
    private static BigDecimal decimal(String value){return value==null?null:new BigDecimal(value);}
    private static Holding holding(long id,String invested,String value,String day,String base) {
        BigDecimal cost=decimal(invested),market=decimal(value),profit=market==null?null:market.subtract(cost);
        return new Holding(id,"Test",InvestmentType.STOCKS,cost,market,LocalDate.of(2026,1,1),BigDecimal.TEN,"",Instant.parse("2026-12-18T10:00:00Z"),"MANUAL",profit,
                InvestmentMath.percentage(profit,cost),null,InvestmentMath.perUnit(market,BigDecimal.TEN),"MANUAL",null,null,
                InvestmentMath.perUnit(cost,BigDecimal.TEN),decimal(day),null,decimal(base),null,false);
    }

    @Test void exactAveragesSharesAndOriginalReturnSemantics() {
        assertEquals(new BigDecimal("12.345000"),InvestmentMath.perUnit(decimal("123.45"),BigDecimal.TEN));
        assertNull(InvestmentMath.perUnit(BigDecimal.TEN,BigDecimal.ZERO));
        assertNull(InvestmentMath.percentage(BigDecimal.TEN,BigDecimal.ZERO));
        assertEquals(new BigDecimal("25.00"),InvestmentMath.share(decimal("50"),decimal("200")));
        assertEquals(BigDecimal.ZERO,InvestmentMath.share(BigDecimal.ZERO,BigDecimal.ZERO));
        assertNull(InvestmentMath.share(null,decimal("200")));
        var first=holding(1,"100.10","150.25","10.25","140.00");
        var second=holding(2,"199.90","149.75",null,null);
        var totals=InvestmentMath.totals(List.of(first,second));
        assertEquals(0,decimal("300.00").compareTo(totals.investedAmount()));
        assertEquals(0,decimal("300.00").compareTo(totals.marketValue()));
        assertEquals(0,decimal("0.00").compareTo(totals.profitLoss()));
        assertEquals(decimal("0.00"),totals.returnPercentage());
        assertEquals(decimal("10.25"),totals.dayChange());assertEquals(1,totals.dayChangeHoldings());
        assertEquals(decimal("7.32"),totals.dayChangePercentage());
        var partial=InvestmentMath.totals(List.of(first,holding(3,"200",null,null,null)));
        assertEquals(decimal("150.25"),partial.marketValue());assertNull(partial.profitLoss());assertNull(partial.returnPercentage());
        assertNull(InvestmentMath.totals(List.of(holding(3,"200",null,null,null))).marketValue());
        assertNull(InvestmentMath.totals(List.of(second)).dayChange());
    }

    @Test void weekdayStalenessSkipsWeekend() {
        var zone=ZoneId.of("Asia/Kolkata");var friday=Instant.parse("2026-12-18T10:00:00Z");
        assertFalse(InvestmentMath.stale(friday,Instant.parse("2026-12-20T10:00:00Z"),zone,24));
        assertTrue(InvestmentMath.stale(friday,Instant.parse("2026-12-21T10:01:00Z"),zone,24));
    }

    @Test void providerPreviousCloseIsOptionalAndVerified() throws Exception {
        var mapper=new ObjectMapper();var date=LocalDate.of(2026,12,18);
        var feed=mapper.readTree("""
                {"data":[{"symbol":"INFY","close":1500,"prev_close":1480},{"symbol":"OTHER","close":1500},{"symbol":"INVALID","close":1500,"prev_close":0}]}
                """);
        var listings=FreeDailyMarket.parse(feed,"NSE",date);
        assertEquals(0,decimal("1480").compareTo(listings.get("NSE|INFY").quote().previousClose()));
        assertNull(listings.get("NSE|OTHER").quote().previousClose());assertNull(listings.get("NSE|INVALID").quote().previousClose());
        var daily=mapper.readTree("""
                {"status":"ok","meta":{"currency":"INR","mic_code":"XNSE","symbol":"INFY"},"values":[{"datetime":"2026-12-18","close":"1500","previous_close":"1480"}]}
                """);
        assertEquals(decimal("1480"),DailyMarketData.closingQuote(daily,"XNSE","INFY",date).previousClose());
        String key="NSE_EQ|INE002A01018";
        var upstox=mapper.readTree("""
                {"status":"success","data":{"x":{"instrument_token":"NSE_EQ|INE002A01018","last_price":1500,"last_trade_time":"1765363200000","prev_close_price":1480}}}
                """);
        assertEquals(0,decimal("1480").compareTo(MarketQuotes.parse(upstox,java.util.Set.of(key),Instant.ofEpochMilli(1765363200001L)).get(key).previousClose()));
        byte[] tick=java.util.HexFormat.of().parseHex("12320a134e53455f45517c494e45303032413031303138121b0a190900000000004860401080e0e2beb033210000000000405f40");
        assertEquals(0,decimal("125").compareTo(UpstoxFeedDecoder.decode(tick).get(key).previousClose()));
    }
}
