package com.finflow.service;

import com.finflow.dto.InvestmentDtos.*;
import com.finflow.entity.Investment;
import com.finflow.enums.InvestmentType;
import com.finflow.exception.AuthException;
import com.finflow.repository.AuthStore;
import com.finflow.repository.InvestmentRepository;
import com.finflow.repository.InvestmentValuationStore;
import com.finflow.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.Duration;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.EnumMap;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.scheduling.annotation.Scheduled;

@Service
@Transactional(readOnly = true)
public class InvestmentService {
    private final InvestmentRepository investments;
    private final UserRepository users;
    private final AuthStore accounts;
    private final MarketQuotes quotes;
    private final InvestmentValuationStore history;
    private final ZoneId zone;
    private final int stalePriceHours;
    private final int retentionDays;
    private final BigDecimal concentrationThreshold;

    public InvestmentService(InvestmentRepository investments, UserRepository users, AuthStore accounts, MarketQuotes quotes,
            InvestmentValuationStore history,
            @Value("${finflow.finance-zone}") String financeZone,
            @Value("${finflow.investments.stale-price-hours:24}") int stalePriceHours,
            @Value("${finflow.investments.deleted-retention-days:30}") int retentionDays,
            @Value("${finflow.investments.concentration-threshold:40}") BigDecimal concentrationThreshold) {
        this.investments = investments;
        this.users = users;
        this.accounts = accounts;
        this.quotes = quotes;
        this.history = history;
        this.zone = ZoneId.of(financeZone);
        if(stalePriceHours<1||stalePriceHours>720||retentionDays<1||retentionDays>365||concentrationThreshold.signum()<=0||concentrationThreshold.compareTo(BigDecimal.valueOf(100))>0)
            throw new IllegalArgumentException("Invalid investment portfolio configuration.");
        this.stalePriceHours=stalePriceHours;
        this.retentionDays=retentionDays;
        this.concentrationThreshold=concentrationThreshold;
    }

    public Portfolio portfolio(long owner) {
        boolean marketEnabled = quotes.enabled(owner);
        var snapshot = quotes.snapshot(owner);
        var holdings = investments.findByOwnerIdOrderByPurchaseDateDescIdDesc(owner)
                .stream().map(investment -> holding(investment, snapshot)).toList();
        var totals=InvestmentMath.totals(holdings);
        var byType = new EnumMap<InvestmentType, BigDecimal>(InvestmentType.class);
        for (var holding : holdings) {
            if (holding.marketValue() != null) {
                byType.merge(holding.type(), holding.marketValue(), BigDecimal::add);
            }
        }
        BigDecimal totalValue = totals.marketValue();
        var allocation = byType.entrySet().stream().map(entry -> new Allocation(entry.getKey(),
                entry.getValue(), InvestmentMath.share(entry.getValue(), totalValue)))
                .toList();
        var rows=holdings.stream().map(h->h.withShare(InvestmentMath.share(h.marketValue(),totalValue))).toList();
        return new Portfolio(totals,allocation,rows,marketEnabled,stalePriceHours,concentrationThreshold);
    }

    public Holding get(long owner, long id) {
        return portfolio(owner).holdings().stream().filter(h->h.id()==id).findFirst()
                .orElseThrow(()->new AuthException(HttpStatus.NOT_FOUND,"Investment not found."));
    }

    @Transactional
    public Holding save(long owner, Long id, Input input) {
        if (input.purchaseDate().getYear() < 1000 || input.purchaseDate().isAfter(LocalDate.now(zone))) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "Choose a valid purchase date today or earlier.");
        }
        accounts.lockAccount(owner);
        Investment investment = id == null ? new Investment(users.getReferenceById(owner)) : owned(owner, id);
        if (id != null) history.record(owner, holding(investment, quotes.snapshot(owner)));
        boolean unitsOrCostChanged = id == null || investment.getQuantity().compareTo(input.quantity()) != 0
                || investment.getInvestedAmount().compareTo(input.investedAmount()) != 0;
        String key = input.instrumentKey() == null || input.instrumentKey().isBlank()
                ? null : input.instrumentKey().strip().toUpperCase(java.util.Locale.ROOT);
        if (key != null) {
            if (!MarketQuotes.supports(key)
                    || input.type() == InvestmentType.FIXED_DEPOSIT
                    || input.type() == InvestmentType.REAL_ESTATE || input.marketValue() != null) {
                throw new AuthException(HttpStatus.BAD_REQUEST, "Provide a valid NSE or BSE equity instrument key for automatic pricing.");
            }
            if (!quotes.canLink(owner, key) && !key.equals(investment.getInstrumentKey())) {
                throw new AuthException(HttpStatus.SERVICE_UNAVAILABLE, "Market quotes are unconfigured for this account.");
            }
            if (investment.getInstrumentKey() == null
                    && investments.countByOwnerIdAndInstrumentKeyIsNotNull(owner) >= MarketQuotes.MAX_LINKED_HOLDINGS) {
                throw new AuthException(HttpStatus.BAD_REQUEST, "The automatic pricing limit for this portfolio has been reached.");
            }
        } else if (input.marketValue() == null) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "Enter a current value or link a market instrument.");
        }
        investment.updateDetails(input.name().strip(), input.type(), input.investedAmount(),
                input.purchaseDate(), input.quantity(), input.notes() == null ? "" : input.notes().strip());
        String sector=input.sector()==null?investment.getSector():input.sector();
        String symbol=input.symbol()==null&&java.util.Objects.equals(key,investment.getInstrumentKey())?investment.getSymbol():input.symbol();
        investment.updateClassification(sector,symbol);
        investment.linkInstrument(key, MarketQuotes.source(key));
        if (key == null && (unitsOrCostChanged || investment.getMarketValue() == null
                || input.marketValue().compareTo(investment.getMarketValue()) != 0)) {
            investment.recordValuation(input.marketValue(), Instant.now(), "MANUAL");
        }
        var saved = holding(investments.saveAndFlush(investment), quotes.snapshot(owner));
        history.record(owner, saved);
        return get(owner,saved.id());
    }

    @Transactional
    public void delete(long owner, long id) {
        accounts.lockAccount(owner);
        Investment investment=owned(owner,id);
        history.record(owner,holding(investment,quotes.snapshot(owner)));
        investment.softDelete(Instant.now());
        investments.saveAndFlush(investment);
    }

    public List<DeletedHolding> recentlyDeleted(long owner) {
        return investments.recentlyDeleted(owner,cutoff()).stream().map(i->new DeletedHolding(i.getId(),i.getName(),i.getType(),
                displaySymbol(i),i.getDeletedAt(),i.getDeletedAt().plus(Duration.ofDays(retentionDays)))).toList();
    }

    @Transactional
    public Holding restore(long owner,long id) {
        accounts.lockAccount(owner);
        Investment investment=investments.findForRestore(id,owner).orElseThrow(()->new AuthException(HttpStatus.NOT_FOUND,"Investment not found."));
        if(investment.getDeletedAt()==null)return get(owner,id);
        if(investment.getDeletedAt().isBefore(cutoff()))throw new AuthException(HttpStatus.GONE,"The investment restore period has ended.");
        if(investment.getInstrumentKey()!=null&&investments.countByOwnerIdAndInstrumentKeyIsNotNull(owner)>=MarketQuotes.MAX_LINKED_HOLDINGS)
            throw new AuthException(HttpStatus.CONFLICT,"The automatic pricing limit for this portfolio has been reached.");
        investment.restore(); investments.saveAndFlush(investment); return get(owner,id);
    }

    @Scheduled(cron="0 30 3 * * *",zone="Asia/Kolkata")
    @Transactional
    public void purgeExpired() { investments.purgeDeleted(cutoff()); }

    private Instant cutoff(){return Instant.now().minus(Duration.ofDays(retentionDays));}

    private Investment owned(long owner, long id) {
        return investments.findByIdAndOwnerId(id, owner)
                .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "Investment not found."));
    }

    private Holding holding(Investment investment, MarketQuotes.Snapshot snapshot) {
        String key = investment.getInstrumentKey();
        MarketQuotes.Quote quote = key == null ? null : snapshot.quotes().get(key);
        BigDecimal marketValue = key == null ? investment.getMarketValue() :
                quote == null ? null : InvestmentMath.positionValue(quote.price(),investment.getQuantity());
        BigDecimal profit = marketValue == null ? null : marketValue.subtract(investment.getInvestedAmount());
        Instant observedAt = key == null ? investment.getValuationAt() : quote == null ? null : quote.tradedAt();
        String status=key==null?"MANUAL":snapshot.status(key,quote);
        Instant now=Instant.now();
        var local=now.atZone(zone);
        boolean session=local.getDayOfWeek()!=DayOfWeek.SATURDAY&&local.getDayOfWeek()!=DayOfWeek.SUNDAY
                && !local.toLocalTime().isBefore(LocalTime.of(9,15))&&local.toLocalTime().isBefore(LocalTime.of(15,30));
        boolean stale=InvestmentMath.stale(observedAt,now,zone,stalePriceHours)||("LAST_KNOWN".equals(status)&&session);
        BigDecimal previous=quote==null||stale?null:MarketQuotes.validPreviousClose(quote.previousClose());
        BigDecimal previousValue=InvestmentMath.positionValue(previous,investment.getQuantity());
        BigDecimal dayChange=marketValue==null||previousValue==null?null:marketValue.subtract(previousValue);
        BigDecimal dayPercentage=previous==null?null:InvestmentMath.percentage(quote.price().subtract(previous),previous);
        return new Holding(investment.getId(), investment.getName(), investment.getType(),
                investment.getInvestedAmount(), marketValue, investment.getPurchaseDate(),
                investment.getQuantity(), investment.getNotes(), observedAt,
                investment.getValuationSource(),
                profit, InvestmentMath.percentage(profit, investment.getInvestedAmount()),
                key, key==null?InvestmentMath.perUnit(marketValue,investment.getQuantity()):quote==null?null:quote.price(),status,
                investment.getSector(),displaySymbol(investment),InvestmentMath.perUnit(investment.getInvestedAmount(),investment.getQuantity()),
                dayChange,dayPercentage,previousValue,null,stale);
    }

    private String displaySymbol(Investment investment) {
        if(investment.getSymbol()!=null)return investment.getSymbol();
        String key=investment.getInstrumentKey();
        return key!=null&&(key.matches(DailyMarketData.KEY_PATTERN)||key.matches(FreeDailyMarket.KEY_PATTERN))?key.substring(key.indexOf('|')+1):null;
    }

}
