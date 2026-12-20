package com.finflow.service;

import com.finflow.dto.PaymentDtos.*;
import com.finflow.dto.TransactionDtos.Input;
import com.finflow.enums.TransactionType;
import com.finflow.exception.AuthException;
import com.finflow.repository.AuthStore;
import com.finflow.repository.CategoryRepository;
import com.finflow.repository.NotificationStore;
import com.finflow.repository.PaymentStore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true)
public class PaymentService {
    private final PaymentStore store;
    private final AuthStore accounts;
    private final CategoryRepository categories;
    private final NotificationStore notifications;
    private final TransactionService transactions;
    private final ZoneId zone;

    public PaymentService(PaymentStore store,AuthStore accounts,CategoryRepository categories,NotificationStore notifications,
            TransactionService transactions,@Value("${finflow.finance-zone}") String zone) {
        this.store=store; this.accounts=accounts; this.categories=categories; this.notifications=notifications;
        this.transactions=transactions; this.zone=ZoneId.of(zone);
    }

    private LocalDate today() { return LocalDate.now(zone); }
    private AuthException bad(String message) { return new AuthException(HttpStatus.BAD_REQUEST,message); }
    private AuthException conflict(String message) { return new AuthException(HttpStatus.CONFLICT,message); }
    private Recurring recurring(long owner,long id) { return store.recurring(owner,id).orElseThrow(()->new AuthException(HttpStatus.NOT_FOUND,"Recurring payment not found.")); }
    private Occurrence occurrence(long owner,long id) { return store.occurrence(owner,id).orElseThrow(()->new AuthException(HttpStatus.NOT_FOUND,"Payment occurrence not found.")); }
    private PaymentStore.LoanRow loanRow(long owner,long id) { return store.loans(owner).stream().filter(l->l.id()==id).findFirst().orElseThrow(()->new AuthException(HttpStatus.NOT_FOUND,"Loan not found.")); }
    public List<Recurring> list(long owner) { return store.recurring(owner); }
    public Recurring get(long owner,long id) { return recurring(owner,id); }

    private void validateDate(LocalDate date,boolean confirmed) {
        if (date.isBefore(today().minusYears(40)) || date.isAfter(today().plusYears(40))) throw bad("Choose a date within forty years of today.");
        if (date.isBefore(today().minusYears(1)) && !confirmed) throw new AuthException(HttpStatus.CONFLICT,"BACKFILL_CONFIRMATION_REQUIRED","Confirm backfill explicitly before tracking payments starting more than 12 months ago.");
    }
    private void validate(RecurringInput input) {
        validateDate(input.startDate(),input.confirmBackfill());
        if(input.endDate()!=null && (input.endDate().isBefore(input.startDate()) || input.endDate().isAfter(input.startDate().plusYears(40)))) throw bad("Choose a valid end date.");
        if(!categories.existsById(input.category()) || Set.of("TRANSFER","REFUND","OTHER_INCOME","SALARY","FREELANCING","INTEREST","LOAN_EMI").contains(input.category())) throw bad("Choose an expense category.");
        if((input.accountLabel()!=null && input.accountLabel().matches(".*(?:\\d[ -]?){5,}.*")) || input.name().matches(".*(?:\\d[ -]?){5,}.*")) throw bad("Use a payment label or only the last four digits of an account.");
    }
    @Transactional
    public Recurring create(long owner,RecurringInput input) {
        validate(input); accounts.lockAccount(owner);
        long id=store.createRecurring(owner,input,RecurringDates.first(input.startDate(),input.frequency(),input.dayOfMonth()));
        processLocked(owner,today()); return recurring(owner,id);
    }
    @Transactional
    public Recurring update(long owner,long id,RecurringInput input) {
        validate(input); accounts.lockAccount(owner); Recurring old=recurring(owner,id); ordinary(old);
        if(old.status().equals("ENDED")) throw conflict("This payment has ended.");
        LocalDate now=today(); store.removeUpcoming(owner,id,now);
        LocalDate next=RecurringDates.onOrAfter(input.startDate(),input.frequency(),input.dayOfMonth(),now);
        store.updateRecurring(owner,id,input,next); processLocked(owner,now); return recurring(owner,id);
    }
    private void ordinary(Recurring row) { if(row.loanId()!=null) throw conflict("Manage this recurring payment through its loan."); }
    @Transactional
    public void pause(long owner,long id) {
        accounts.lockAccount(owner); Recurring row=recurring(owner,id); ordinary(row);
        if(row.status().equals("ENDED")) throw conflict("This payment has ended.");
        store.removeUpcoming(owner,id,today()); store.status(owner,id,"PAUSED",null,false);
    }
    @Transactional
    public void resume(long owner,long id) {
        accounts.lockAccount(owner); Recurring row=recurring(owner,id); ordinary(row);
        if(row.status().equals("ENDED")) throw conflict("This payment has ended.");
        if(row.status().equals("PAUSED")) store.status(owner,id,"ACTIVE",RecurringDates.onOrAfter(row.startDate(),row.frequency(),row.dayOfMonth(),today()),false);
        processLocked(owner,today());
    }
    @Transactional
    public void end(long owner,long id,boolean delete) {
        accounts.lockAccount(owner); Recurring row=recurring(owner,id); ordinary(row);
        store.removeUpcoming(owner,id,today()); store.status(owner,id,"ENDED",null,delete);
    }
    @Transactional
    public void process(long owner) { accounts.lockAccount(owner); processLocked(owner,today()); }

    private void processLocked(long owner,LocalDate now) { processLocked(owner,now,30); }

    private void processLocked(long owner,LocalDate now,int days) {
        LocalDate horizon=now.plusDays(Math.max(30,days));
        for(Recurring row:store.recurring(owner)) {
            if(!row.status().equals("ACTIVE")) continue;
            if(row.loanId()==null) {
                LocalDate next=row.nextDueDate();
                while(next!=null && !next.isAfter(horizon) && (row.endDate()==null || !next.isAfter(row.endDate()))) {
                    store.occurrence(owner,row.id(),next,row.amountPaise());
                    next=RecurringDates.next(next,row.frequency(),row.dayOfMonth());
                }
                if(next!=null && row.endDate()!=null && next.isAfter(row.endDate())) next=null;
                store.cursor(owner,row.id(),next,now);
            } else store.cursor(owner,row.id(),null,now);
        }
        for(Occurrence due:store.processable(owner,horizon)) {
            Recurring row=recurring(owner,due.recurringId());
            if(!due.dueDate().isAfter(now) && row.recordMode()==Mode.AUTO_RECORD && !row.variableAmount()) {
                var existing=store.importedCandidates(owner,due.dueDate(),due.expectedPaise(),due.expectedPaise()).stream()
                        .map(id->transactions.get(owner,id)).filter(tx->merchantMatch(row.name(),tx.description())).toList();
                if(existing.size()==1) {
                    var tx=existing.getFirst();
                    var input=new Input(tx.amount(),tx.type(),row.category(),tx.description(),tx.transactionDate(),tx.paymentMethod(),tx.notes());
                    transactions.reconcilePayment(owner,tx.id(),input);
                    store.paid(owner,due.id(),tx.id(),due.expectedPaise(),"IMPORT"); checkLoan(owner,due.loanId()); continue;
                }
                if(existing.size()>1){store.occurrenceStatus(owner,due.id(),"MISSED");notify(owner,"PAYMENT_MATCH_REVIEW",due,"Review payment matches",due.name()+" matches more than one imported payment.");continue;}
                recordPaid(owner,due,row,due.expectedPaise(),due.dueDate(),"AUTO");
                continue;
            }
            if(due.dueDate().isBefore(now)) {
                store.occurrenceStatus(owner,due.id(),"MISSED");
                notify(owner,"PAYMENT_MISSED",due,"Payment overdue",due.name()+" was due on "+due.dueDate()+". Confirm payment when recorded.");
            } else if(due.dueDate().equals(now)) {
                store.occurrenceStatus(owner,due.id(),"DUE");
                notify(owner,"PAYMENT_REMINDER",due,"Payment due",due.name()+" is due today.");
            } else if(!now.isBefore(due.dueDate().minusDays(row.reminderDaysBefore()))) {
                notify(owner,"PAYMENT_REMINDER",due,"Upcoming payment",due.name()+" is due on "+due.dueDate()+".");
            }
        }
        for(Recurring row:store.recurring(owner)) {
            if(row.loanId()==null&&row.status().equals("ACTIVE")&&row.endDate()!=null&&row.endDate().isBefore(now)&&row.nextDueDate()==null)
                store.status(owner,row.id(),"ENDED",null,false);
        }
    }
    private void notify(long owner,String kind,Occurrence due,String title,String message) {
        notifications.publish(owner,kind,Long.toString(due.id()),title,message);
    }
    @Transactional
    public List<Occurrence> upcoming(long owner,int days) {
        if(days<1||days>365) throw bad("Choose a range from 1 to 365 days.");
        accounts.lockAccount(owner); processLocked(owner,today(),days);
        return store.timeline(owner,today().minusDays(30),today().plusDays(days));
    }
    @Transactional
    public Occurrence markPaid(long owner,long id,Long actual) {
        accounts.lockAccount(owner); Occurrence due=occurrence(owner,id);
        if(due.status().equals("PAID")) return due;
        if(due.loanId()!=null && store.schedule(owner,due.loanId()).stream().anyMatch(i->i.dueDate().isBefore(due.dueDate())&&!i.status().equals("PAID")))
            throw conflict("Record earlier installments before this payment.");
        Recurring row=recurring(owner,due.recurringId());
        if(row.variableAmount() && actual==null) throw bad("Enter the actual payment amount.");
        long amount=actual==null?due.expectedPaise():actual;
        if(!row.variableAmount() && amount!=due.expectedPaise()) throw bad("The amount must match the scheduled fixed payment.");
        recordPaid(owner,due,row,amount,today(),"MANUAL"); return occurrence(owner,id);
    }
    private void recordPaid(long owner,Occurrence due,Recurring row,long amount,LocalDate date,String source) {
        var saved=transactions.create(owner,new Input(BigDecimal.valueOf(amount,2),TransactionType.EXPENSE,row.category(),row.name(),date,row.paymentMethod(),"Tracked payment"));
        store.paid(owner,due.id(),saved.id(),amount,source); checkLoan(owner,due.loanId());
    }
    @Transactional
    public void skip(long owner,long id) {
        accounts.lockAccount(owner); Occurrence due=occurrence(owner,id);
        String status=due.loanId()==null?"SKIPPED":"MISSED";
        if(due.status().equals("PAID")) {
            if(!("AUTO".equals(due.paymentSource())||"MANUAL".equals(due.paymentSource()))||due.transactionId()==null) throw conflict("A payment reconciled with a bank statement cannot be skipped.");
            if(due.loanId()!=null&&(store.schedule(owner,due.loanId()).stream().anyMatch(i->i.dueDate().isAfter(due.dueDate())&&i.status().equals("PAID"))
                    ||store.prepayments(owner,due.loanId()).stream().anyMatch(p->!p.paidDate().isBefore(due.dueDate()))))
                throw conflict("This installment is part of a later repayment history and cannot be undone.");
            store.unpay(owner,id,status);
            transactions.delete(owner,due.transactionId());
            if(due.loanId()!=null)store.reopenLoan(owner,due.loanId(),due.recurringId());
        } else store.occurrenceStatus(owner,id,status);
        if(due.loanId()!=null)notify(owner,"PAYMENT_MISSED",due,"Installment missed",due.name()+" remains outstanding.");
    }

    public LoanPreview previewLoan(LoanInput input) {
        long computed=LoanMath.emi(input.principalPaise(),input.annualRate(),input.tenureMonths());
        long chosen=input.emiPaise()==null?computed:input.emiPaise();
        LocalDate first=LoanMath.firstDue(input.startDate(),input.emiDay());
        List<LoanMath.Part> schedule=calculate(input.principalPaise(),input.annualRate(),input.tenureMonths(),chosen,first,input.emiDay(),1,false);
        return new LoanPreview(computed,chosen,schedule.stream().mapToLong(LoanMath.Part::interest).sum(),LoanMath.differs(computed,chosen),first,schedule.getLast().date());
    }
    private List<LoanMath.Part> calculate(long principal,BigDecimal rate,int months,long amount,LocalDate first,int day,int number,boolean reduceTenure) {
        try { return LoanMath.schedule(principal,rate,months,amount,first,day,number,reduceTenure); }
        catch(IllegalArgumentException | ArithmeticException e) { throw bad("The EMI cannot repay the loan within the selected schedule."); }
    }
    @Transactional
    public Loan createLoan(long owner,LoanInput input) {
        if(input.lender().matches(".*(?:\\d[ -]?){5,}.*")) throw bad("Use a lender label or only the last four digits of an account.");
        validateDate(input.startDate(),input.confirmBackfill()); accounts.lockAccount(owner);
        LoanPreview preview=previewLoan(input);
        var recurring=new RecurringInput(input.lender().strip()+" EMI",preview.chosenEmiPaise(),"LOAN_EMI",input.paymentMethod(),"",
                Frequency.MONTHLY,preview.firstDueDate(),preview.closingDate(),input.emiDay(),input.recordMode(),false,0,input.reminderDaysBefore(),input.confirmBackfill());
        if(recurring.name().length()>120) throw bad("Use a shorter lender name.");
        long recurringId=store.createRecurring(owner,recurring,null);
        long loanId=store.createLoan(owner,recurringId,input,preview.chosenEmiPaise());
        for(var part:calculate(input.principalPaise(),input.annualRate(),input.tenureMonths(),preview.chosenEmiPaise(),preview.firstDueDate(),input.emiDay(),1,false)) store.installment(owner,loanId,recurringId,part);
        processLocked(owner,today()); return summary(owner,loanRow(owner,loanId));
    }
    public List<Loan> loans(long owner) { return store.loans(owner).stream().map(row->summary(owner,row)).toList(); }
    public List<Installment> schedule(long owner,long id) { loanRow(owner,id); return store.schedule(owner,id); }
    public List<PrepaymentEntry> prepayments(long owner,long id) { loanRow(owner,id); return store.prepayments(owner,id); }
    private Loan summary(long owner,PaymentStore.LoanRow row) {
        var schedule=store.schedule(owner,row.id());
        var remaining=schedule.stream().filter(i->!i.status().equals("PAID")).toList();
        long paid=schedule.stream().filter(i->i.status().equals("PAID")).mapToLong(Installment::principalPaise).sum();
        long outstanding=Math.max(0,row.principal()-paid-row.prepaid());
        return new Loan(row.id(),row.recurringId(),row.lender(),row.type(),row.principal(),row.rate(),row.tenure(),row.start(),row.day(),row.emi(),row.fee(),row.status(),outstanding,
                remaining.stream().mapToLong(Installment::interestPaise).sum(),schedule.size()-remaining.size(),remaining.size(),
                remaining.isEmpty()?null:remaining.getFirst().dueDate(),schedule.isEmpty()?null:schedule.getLast().dueDate(),LoanMath.differs(LoanMath.emi(row.principal(),row.rate(),row.tenure()),row.emi()));
    }
    private void checkLoan(long owner,Long id) {
        if(id==null) return;
        var loan=summary(owner,loanRow(owner,id));
        if(loan.outstandingPaise()==0) {
            store.closeLoan(owner,id,loan.recurringId()); notifications.publish(owner,"LOAN_CLOSED",Long.toString(id),"Loan closed",loan.lender()+" has no remaining tracked principal.");
        } else if(loan.remainingInstallments()<=1) notifications.publish(owner,"LOAN_NEAR_CLOSE",Long.toString(id),"Loan nearly closed",loan.lender()+" has one tracked installment remaining.");
    }
    @Transactional
    public Loan prepay(long owner,long id,Prepayment input) {
        accounts.lockAccount(owner); processLocked(owner,today()); var row=loanRow(owner,id); var current=summary(owner,row);
        if(input.amountPaise()>current.outstandingPaise()||current.outstandingPaise()==0) throw bad("Prepayment cannot exceed outstanding principal.");
        var remaining=store.schedule(owner,id).stream().filter(i->!i.status().equals("PAID")).toList();
        if(remaining.isEmpty()||remaining.stream().anyMatch(i->!i.status().equals("UPCOMING")||!i.dueDate().isAfter(today()))) throw conflict("Settle due installments before recording a prepayment.");
        long balance=current.outstandingPaise()-input.amountPaise(); long emi=row.emi();
        if(balance>0&&input.strategy()==Strategy.REDUCE_EMI) emi=LoanMath.emi(balance,row.rate(),remaining.size());
        var revised=balance==0?List.<LoanMath.Part>of():calculate(balance,row.rate(),remaining.size(),emi,remaining.getFirst().dueDate(),row.day(),remaining.getFirst().number(),input.strategy()==Strategy.REDUCE_TENURE);
        var recurring=recurring(owner,row.recurringId());
        var txn=transactions.create(owner,new Input(BigDecimal.valueOf(input.amountPaise(),2),TransactionType.EXPENSE,"LOAN_EMI",row.lender()+" principal prepayment",today(),recurring.paymentMethod(),"Loan prepayment"));
        store.prepay(owner,id,txn.id(),input.amountPaise(),today(),input.strategy());
        store.deleteFutureSchedule(owner,id,remaining.getFirst().dueDate());
        for(var part:revised) store.installment(owner,id,row.recurringId(),part);
        store.updateEmi(owner,id,row.recurringId(),emi,revised.isEmpty()?today():revised.getLast().date(),balance==0);
        checkLoan(owner,id); return summary(owner,loanRow(owner,id));
    }

    public FinancialImpact impact(long owner,LocalDate start,LocalDate end) {
        LocalDate now=today(); var upcoming=store.upcoming(owner,now.plusDays(30));
        long outstanding=loans(owner).stream().mapToLong(Loan::outstandingPaise).sum();
        return new FinancialImpact(upcoming.stream().filter(o->!o.dueDate().isBefore(now)).mapToLong(Occurrence::expectedPaise).sum(),store.monthlyEmi(owner,now.withDayOfMonth(1),now.withDayOfMonth(now.lengthOfMonth())),
                outstanding,store.paidPart(owner,start,end,false),store.paidPart(owner,start,end,true),upcoming);
    }
    public long committed(long owner,String category,LocalDate start,LocalDate end) { return store.committed(owner,category,start,end); }

    public List<Suggestion> suggestions(long owner) {
        var history=store.history(owner,today().minusMonths(12));
        var groups=new java.util.LinkedHashMap<String,List<PaymentStore.History>>();
        for(var h:history) {
            var merchant=MerchantNormalizer.normalize(h.description());
            String name=h.merchant()==null||h.merchant().isBlank()?merchant.cleanedMerchant():h.merchant();
            if(merchant.maskedPerson()||name.isBlank()||name.matches(".*\\d.*")||name.length()>80) continue;
            groups.computeIfAbsent(name+":"+h.amount(),k->new ArrayList<>()).add(new PaymentStore.History(h.id(),name,h.description(),h.amount(),h.category(),h.date()));
        }
        var existing=store.recurring(owner);
        var result=new ArrayList<Suggestion>();
        for(var rows:groups.values()) {
            var last=rows.getLast();
            if(existing.stream().anyMatch(r->r.amountPaise()==last.amount()&&r.name().toLowerCase(Locale.ROOT).contains(last.merchant()))) continue;
            boolean mandate=last.description().toLowerCase(Locale.ROOT).matches("(?s).*\\b(emi|nach|ecs|mandate|autopay|auto pay|si)\\b.*");
            int streak=1;
            for(int i=rows.size()-1;i>0;i--){long gap=java.time.temporal.ChronoUnit.DAYS.between(rows.get(i-1).date(),rows.get(i).date());if(gap>=25&&gap<=35)streak++;else if(gap>0)break;}
            if(mandate||streak>=3) result.add(new Suggestion(last.id(),last.merchant(),last.amount(),last.category(),last.date(),streak));
        }
        return result.stream().limit(30).toList();
    }

    public List<Match> matches(long owner,Input input) {
        if(input.type()!=TransactionType.EXPENSE) return List.of();
        long amount; try{amount=input.amount().movePointRight(2).longValueExact();}catch(ArithmeticException e){return List.of();}
        var normalized=MerchantNormalizer.normalize(input.description());
        String text=String.join(" ",normalized.tokens()).toLowerCase(Locale.ROOT);
        boolean mandate=text.matches("(?s).*\\b(emi|nach|ecs|mandate|autopay|auto pay|si)\\b.*");
        List<Match> candidates=new ArrayList<>();
        for(Occurrence due:store.matches(owner,input.transactionDate())) {
            Recurring row=recurring(owner,due.recurringId());
            long tolerance=row.variableAmount()?row.tolerancePaise():0;
            if(Math.abs(amount-due.expectedPaise())>tolerance) continue;
            boolean merchant=merchantMatch(row.name(),input.description());
            if(merchant||mandate) candidates.add(new Match(due.id(),due.name(),due.dueDate(),due.expectedPaise(),due.category(),merchant));
        }
        boolean confident=candidates.size()==1&&candidates.getFirst().confident();
        return candidates.stream().map(c->new Match(c.occurrenceId(),c.name(),c.dueDate(),c.expectedPaise(),c.category(),confident)).toList();
    }
    private boolean merchantMatch(String label,String description) {
        var merchant=MerchantNormalizer.normalize(description);
        String text=" "+String.join(" ",merchant.tokens())+" ";
        String name=String.join(" ",MerchantNormalizer.normalize(label).tokens());
        return !merchant.maskedPerson()&&!name.isBlank()&&(text.contains(" "+name+" ")||
                (merchant.cleanedMerchant().length()>=4&&(" "+name+" ").contains(" "+merchant.cleanedMerchant()+" ")));
    }
    @Transactional
    public long linkImport(long owner,Input input,Match match) {
        accounts.lockAccount(owner); Occurrence due=occurrence(owner,match.occurrenceId());
        if(matches(owner,input).stream().noneMatch(m->m.occurrenceId()==match.occurrenceId())) throw conflict("The selected payment match is no longer available.");
        var corrected=new Input(input.amount(),input.type(),due.category(),input.description(),input.transactionDate(),input.paymentMethod(),input.notes());
        long txn=due.transactionId()==null?transactions.create(owner,corrected).id():transactions.reconcilePayment(owner,due.transactionId(),corrected).id();
        store.paid(owner,due.id(),txn,input.amount().movePointRight(2).longValueExact(),"IMPORT"); checkLoan(owner,due.loanId()); return txn;
    }
}
