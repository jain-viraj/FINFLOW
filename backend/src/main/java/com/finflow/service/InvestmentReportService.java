package com.finflow.service;

import com.finflow.dto.InvestmentDtos.*;
import com.finflow.exception.AuthException;
import com.finflow.repository.InvestmentRepository;
import com.finflow.repository.InvestmentValuationStore;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class InvestmentReportService {
    private final InvestmentService investments;
    private final InvestmentRepository repository;
    private final InvestmentValuationStore history;
    private final FreeDailyMarket market;
    private final ZoneId zone;

    public InvestmentReportService(InvestmentService investments, InvestmentRepository repository,
            InvestmentValuationStore history, FreeDailyMarket market, @Value("${finflow.finance-zone}") String zone) {
        this.investments = investments;
        this.repository = repository;
        this.history = history;
        this.market = market;
        this.zone = ZoneId.of(zone);
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 300_000)
    public void captureValuations() {
        for (long owner : repository.findInvestmentOwners()) {
            try {
                investments.portfolio(owner).holdings().forEach(holding -> {
                    history.record(owner, holding);
                    LocalDate today = LocalDate.now(zone);
                    market.pricePeriod(holding.instrumentKey(), today.minusDays(365), today);
                });
            } catch (RuntimeException unavailable) {
                // The next scheduled observation will retry. No estimated price is stored.
            }
        }
    }

    public PeriodReport report(long owner, LocalDate start, LocalDate end) {
        if (!end.equals(LocalDate.now(zone)) || start.isAfter(end) || ChronoUnit.DAYS.between(start, end) > 366)
            throw new AuthException(HttpStatus.BAD_REQUEST, "Choose a current reporting period of up to one year.");
        Portfolio portfolio = investments.portfolio(owner);
        BigDecimal newCapital = BigDecimal.ZERO, opening = BigDecimal.ZERO, closing = BigDecimal.ZERO;
        int comparable = 0;
        var rows = new ArrayList<PeriodHolding>();
        for (Holding holding : portfolio.holdings()) {
            history.record(owner, holding);
            boolean newlyPurchased = !holding.purchaseDate().isBefore(start);
            if (newlyPurchased) newCapital = newCapital.add(holding.investedAmount());
            PeriodHolding row = periodHolding(owner, holding, start, end, newlyPurchased);
            rows.add(row);
            if (row.returnPercentage() != null && !newlyPurchased && row.openingValue() != null) {
                comparable++;
                opening = opening.add(row.openingValue());
                closing = closing.add(row.closingValue());
            }
        }
        BigDecimal change = comparable == 0 ? null : closing.subtract(opening);
        return new PeriodReport(start, end, portfolio, newCapital, comparable == 0 ? null : opening,
                comparable == 0 ? null : closing, change, percent(change, opening), comparable, rows);
    }

    private PeriodHolding periodHolding(long owner, Holding holding, LocalDate start, LocalDate end, boolean newHolding) {
        LocalDate observed = holding.valuationAt() == null ? null : holding.valuationAt().atZone(zone).toLocalDate();
        if (newHolding) {
            BigDecimal value = observed != null && !observed.isBefore(holding.purchaseDate()) && !observed.isAfter(end)
                    ? holding.marketValue() : null;
            return measured(holding, holding.purchaseDate(), observed, holding.investedAmount(), value, "Since purchase");
        }
        var prices = market.pricePeriod(holding.instrumentKey(), start, end);
        if (prices != null) {
            return measured(holding, prices.openingDate(), prices.closingDate(),
                    money(prices.openingPrice().multiply(holding.quantity())),
                    money(prices.closingPrice().multiply(holding.quantity())), "Historical closing price change, current units");
        }
        var prior = history.before(owner, holding.id(), start.atStartOfDay(zone).toInstant()).orElse(null);
        if (prior != null && observed != null && !observed.isBefore(start) && !observed.isAfter(end)
                && prior.quantity().compareTo(holding.quantity()) == 0
                && prior.investedAmount().compareTo(holding.investedAmount()) == 0) {
            LocalDate priorDate = prior.observedAt().atZone(zone).toLocalDate();
            if (ChronoUnit.DAYS.between(priorDate, start) <= 10)
                return measured(holding, priorDate, observed, prior.marketValue(), holding.marketValue(), "Recorded valuation change");
        }
        return new PeriodHolding(holding, null, observed, null, null, null, null, "Opening or closing valuation unavailable");
    }

    private static PeriodHolding measured(Holding holding, LocalDate from, LocalDate to, BigDecimal opening,
            BigDecimal closing, String basis) {
        BigDecimal change = closing == null || opening == null ? null : closing.subtract(opening);
        return new PeriodHolding(holding, from, to, opening, closing, change, percent(change, opening), basis);
    }

    static BigDecimal percent(BigDecimal change, BigDecimal base) {
        return change == null || base == null || base.signum() <= 0 ? null
                : change.movePointRight(2).divide(base, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal money(BigDecimal value) { return value.setScale(2, RoundingMode.HALF_UP); }
}
