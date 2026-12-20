package com.finflow.service;

import com.finflow.dto.InvestmentDtos.Holding;
import com.finflow.dto.InvestmentDtos.Totals;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

final class InvestmentMath {
    private InvestmentMath() {}

    static BigDecimal percentage(BigDecimal amount,BigDecimal base) {
        return amount==null||base==null||base.signum()==0?null:amount.movePointRight(2).divide(base,2,RoundingMode.HALF_UP);
    }

    static BigDecimal perUnit(BigDecimal value,BigDecimal units) {
        return value==null||units==null||units.signum()==0?null:value.divide(units,6,RoundingMode.HALF_UP);
    }

    static BigDecimal positionValue(BigDecimal price,BigDecimal units) {
        return price==null||units==null?null:price.multiply(units).setScale(2,RoundingMode.HALF_UP);
    }

    static BigDecimal share(BigDecimal value,BigDecimal total) {
        if(value==null||total==null)return null;
        return total.signum()==0?BigDecimal.ZERO:percentage(value,total);
    }

    static Totals totals(List<Holding> holdings) {
        BigDecimal invested=BigDecimal.ZERO,value=BigDecimal.ZERO,day=BigDecimal.ZERO,dayBase=BigDecimal.ZERO;
        int unpriced=0,covered=0,stale=0;
        Instant latest=null;
        for(Holding holding:holdings) {
            invested=invested.add(holding.investedAmount());
            if(holding.marketValue()==null)unpriced++;
            else value=value.add(holding.marketValue());
            if(holding.stalePrice())stale++;
            if(holding.valuationAt()!=null&&(latest==null||holding.valuationAt().isAfter(latest)))latest=holding.valuationAt();
            if(holding.dayChange()!=null&&holding.previousCloseValue()!=null) {
                day=day.add(holding.dayChange()); dayBase=dayBase.add(holding.previousCloseValue()); covered++;
            }
        }
        BigDecimal profit=unpriced==0?value.subtract(invested):null;
        BigDecimal marketValue=!holdings.isEmpty()&&unpriced==holdings.size()?null:value;
        return new Totals(invested,marketValue,profit,percentage(profit,invested),unpriced,covered==0?null:day,
                covered==0?null:percentage(day,dayBase),covered,stale,latest);
    }

    /** Weekends do not consume the configured quote-age allowance. */
    static boolean stale(Instant observed,Instant now,ZoneId zone,int hours) {
        if(observed==null)return false;
        if(observed.isAfter(now))return true;
        Duration limit=Duration.ofHours(hours),age=Duration.ZERO;
        var cursor=observed.atZone(zone);
        var end=now.atZone(zone);
        while(cursor.isBefore(end)){
            var midnight=cursor.toLocalDate().plusDays(1).atStartOfDay(zone);
            var until=midnight.isBefore(end)?midnight:end;
            if(cursor.getDayOfWeek()!=DayOfWeek.SATURDAY&&cursor.getDayOfWeek()!=DayOfWeek.SUNDAY) {
                age=age.plus(Duration.between(cursor,until));
                if(age.compareTo(limit)>0)return true;
            }
            cursor=until;
        }
        return false;
    }
}
