package com.finflow.service;

import com.finflow.dto.PaymentDtos.*;
import com.finflow.dto.TransactionDtos.Input;
import com.finflow.dto.DashboardDtos.Period;
import com.finflow.entity.User;
import com.finflow.enums.PaymentMethod;
import com.finflow.enums.TransactionType;
import com.finflow.exception.AuthException;
import com.finflow.repository.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="FINFLOW_RUN_MYSQL_TESTS",matches="true")
class PaymentIntegrationTest {
    @Autowired PaymentService payments;
    @Autowired TransactionImportService imports;
    @Autowired DashboardService dashboard;
    @Autowired BudgetService budgets;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate database;
    private final LocalDate today=LocalDate.now(ZoneId.of("Asia/Kolkata"));
    private long account(){String tag=UUID.randomUUID().toString().replace("-","").substring(0,12);return users.saveAndFlush(new User("Payment integration test",tag,tag+"@example.invalid","+1"+String.format("%010d",Math.floorMod(UUID.randomUUID().getLeastSignificantBits(),10_000_000_000L)),encoder.encode("payment-test-password"))).getId();}

    @Test void catchesUpOnceAcrossConcurrentRunsAndEnforcesOwnership() throws Exception {
        long owner=account(),other=account();
        try {
            var recurring=payments.create(owner,new RecurringInput("Test daily bill",10000,"BILLS",PaymentMethod.UPI,"",Frequency.DAILY,today.minusDays(10),today,1,Mode.AUTO_RECORD,false,0,0,false));
            try(var executor=Executors.newFixedThreadPool(2)){var first=executor.submit(()->payments.process(owner));var second=executor.submit(()->payments.process(owner));first.get();second.get();}
            assertEquals(11,database.queryForObject("SELECT COUNT(*) FROM payment_occurrences WHERE recurring_id=? AND status='PAID'",Integer.class,recurring.id()));
            assertEquals(11,database.queryForObject("SELECT COUNT(*) FROM financial_transactions WHERE user_id=?",Integer.class,owner));
            assertThrows(AuthException.class,()->payments.get(other,recurring.id()));
            assertThrows(AuthException.class,()->payments.pause(other,recurring.id()));
        } finally {database.update("DELETE FROM users WHERE id IN (?,?)",owner,other);}
    }
    @Test void importsReconcileAndLoanPrincipalReducesWealth() {
        long owner=account();
        try {
            payments.create(owner,new RecurringInput("Netflix",49900,"SUBSCRIPTIONS",PaymentMethod.UPI,"",Frequency.MONTHLY,today,null,today.getDayOfMonth(),Mode.AUTO_RECORD,false,0,3,false));
            var debit=new Input(new BigDecimal("499.00"),TransactionType.EXPENSE,"OTHER","UPI Netflix",today,PaymentMethod.UPI,"synthetic");
            var preview=imports.preview(owner,List.of(debit));assertTrue(preview.getFirst().paymentMatches().getFirst().confident());
            imports.importRows(owner,List.of(debit));
            assertEquals(1,database.queryForObject("SELECT COUNT(*) FROM financial_transactions WHERE user_id=?",Integer.class,owner));
            var loan=payments.createLoan(owner,new LoanInput("Test lender",LoanType.PERSONAL,1_200_000,BigDecimal.ZERO,12,today,today.getDayOfMonth(),null,0,PaymentMethod.BANK_TRANSFER,Mode.REMIND_ONLY,3,false));
            var data=dashboard.summary(owner,Period.MONTH);assertEquals(0,new BigDecimal("12000.00").compareTo(data.loanLiabilities()));
            assertEquals(0,data.balance().subtract(data.loanLiabilities()).compareTo(data.totalWealth()));
            assertEquals(12,payments.schedule(owner,loan.id()).size());
        } finally{database.update("DELETE FROM users WHERE id=?",owner);}
    }

    @Test void ambiguousVariableAmountsRequireChoiceAndBudgetCountsOnce() {
        long owner=account();
        try {
            var electricity=payments.create(owner,new RecurringInput("Electric utility",100_000,"BILLS",PaymentMethod.BANK_TRANSFER,"",Frequency.MONTHLY,today,null,today.getDayOfMonth(),Mode.AUTO_RECORD,true,20_000,3,false));
            payments.create(owner,new RecurringInput("Water utility",100_000,"BILLS",PaymentMethod.BANK_TRANSFER,"",Frequency.MONTHLY,today,null,today.getDayOfMonth(),Mode.REMIND_ONLY,true,20_000,3,false));
            var input=new Input(new BigDecimal("1100.00"),TransactionType.EXPENSE,"OTHER","NACH MANDATE",today.minusDays(2),PaymentMethod.BANK_TRANSFER,"synthetic variable payment");
            var preview=imports.preview(owner,List.of(input)).getFirst();
            assertEquals(2,preview.paymentMatches().size());assertTrue(preview.paymentMatches().stream().noneMatch(Match::confident));
            assertThrows(AuthException.class,()->imports.importRows(owner,List.of(input)));
            long occurrence=payments.upcoming(owner,30).stream().filter(o->o.recurringId()==electricity.id()&&o.dueDate().equals(today)).findFirst().orElseThrow().id();
            imports.importRows(owner,List.of(input),"CSV",java.util.Map.of(0,occurrence));
            var budget=budgets.save(owner,new com.finflow.dto.BudgetDtos.Input(java.time.YearMonth.from(today),"BILLS",new BigDecimal("10000")));
            if(today.getDayOfMonth()>2)assertEquals(0,budget.spent().compareTo(new BigDecimal("1100")));
            assertTrue(budget.committed().compareTo(new BigDecimal("1000"))>=0);
            assertEquals(1,database.queryForObject("SELECT COUNT(*) FROM financial_transactions WHERE user_id=?",Integer.class,owner));
        } finally{database.update("DELETE FROM users WHERE id=?",owner);}
    }

    @Test void prepaymentsPreservePaidInstallmentAndChangeRemainingSchedule() {
        long owner=account();
        try {
            var loan=payments.createLoan(owner,new LoanInput("Test car lender",LoanType.CAR,1_200_000,BigDecimal.ZERO,12,today.minusDays(1),today.getDayOfMonth(),null,0,PaymentMethod.BANK_TRANSFER,Mode.AUTO_RECORD,3,false));
            var paid=payments.schedule(owner,loan.id()).getFirst();assertEquals("PAID",paid.status());
            var revised=payments.prepay(owner,loan.id(),new Prepayment(200_000,Strategy.REDUCE_EMI));
            assertEquals(900_000,revised.outstandingPaise());assertTrue(revised.emiPaise()<loan.emiPaise());
            assertEquals(paid,payments.schedule(owner,loan.id()).getFirst());
            assertEquals(1,payments.prepayments(owner,loan.id()).size());
            var second=payments.createLoan(owner,new LoanInput("Test education lender",LoanType.EDUCATION,1_200_000,BigDecimal.ZERO,12,today,today.getDayOfMonth(),null,0,PaymentMethod.BANK_TRANSFER,Mode.REMIND_ONLY,3,false));
            var shorter=payments.prepay(owner,second.id(),new Prepayment(300_000,Strategy.REDUCE_TENURE));
            assertEquals(second.emiPaise(),shorter.emiPaise());assertEquals(9,shorter.remainingInstallments());
            assertEquals(0,payments.schedule(owner,second.id()).getLast().balancePaise());
        } finally{database.update("DELETE FROM users WHERE id=?",owner);}
    }
}
