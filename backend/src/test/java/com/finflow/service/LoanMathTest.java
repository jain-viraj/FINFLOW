package com.finflow.service;

import com.finflow.dto.PaymentDtos.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LoanMathTest {
    @Test void independentEmiExamples() {
        assertEquals(888488,LoanMath.emi(10_000_000,new BigDecimal("12"),12));
        assertEquals(836440,LoanMath.emi(100_000_000,new BigDecimal("8"),240));
        assertEquals(10_100_000,LoanMath.emi(10_000_000,new BigDecimal("12"),1));
        assertEquals(416667,LoanMath.emi(5_000_000,BigDecimal.ZERO,12));
    }
    @Test void amortizationEndsAtZeroIncludingNoCostAndLongTenure() {
        for(var rate:java.util.List.of(BigDecimal.ZERO,new BigDecimal("8.5"))) {
            for(int months:new int[]{1,12,480}) {
                long principal=12_345_678,emi=LoanMath.emi(principal,rate,months);
                var schedule=LoanMath.schedule(principal,rate,months,emi,LocalDate.of(2024,1,31),31,1,false);
                assertEquals(principal,schedule.stream().mapToLong(LoanMath.Part::principal).sum());
                assertEquals(0,schedule.getLast().balance());
                assertTrue(schedule.stream().allMatch(row->row.payment()==row.principal()+row.interest()));
                if(rate.signum()==0)assertEquals(0,schedule.stream().mapToLong(LoanMath.Part::interest).sum());
            }
        }
    }
    @Test void monthEndDoesNotDrift() {
        var jan=LocalDate.of(2024,1,31);
        var feb=RecurringDates.next(jan,Frequency.MONTHLY,31);
        assertEquals(LocalDate.of(2024,2,29),feb);
        assertEquals(LocalDate.of(2024,3,31),RecurringDates.next(feb,Frequency.MONTHLY,31));
        assertEquals(LocalDate.of(2025,2,28),RecurringDates.next(LocalDate.of(2025,1,31),Frequency.MONTHLY,31));
        assertEquals(LocalDate.of(2024,4,30),RecurringDates.next(jan,Frequency.QUARTERLY,31));
    }
    @Test void prepaymentStrategiesPreserveScheduleBasis() {
        var rate=new BigDecimal("12");long amount=10_000_000;
        long emi=LoanMath.emi(amount,rate,24);
        var original=LoanMath.schedule(amount,rate,24,emi,LocalDate.of(2024,1,31),31,1,false);
        long after=original.getFirst().balance()-2_000_000;
        var lower=LoanMath.schedule(after,rate,23,LoanMath.emi(after,rate,23),original.get(1).date(),31,2,false);
        var shorter=LoanMath.schedule(after,rate,23,emi,original.get(1).date(),31,2,true);
        assertTrue(lower.getFirst().payment()<emi);assertTrue(shorter.size()<lower.size());
        assertEquals(2,shorter.getFirst().number());assertEquals(0,shorter.getLast().balance());
        assertEquals(amount,original.getFirst().principal()+2_000_000+shorter.stream().mapToLong(LoanMath.Part::principal).sum());
    }
}
