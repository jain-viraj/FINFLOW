package com.finflow.repository;

import com.finflow.dto.PaymentDtos.*;
import com.finflow.enums.PaymentMethod;
import com.finflow.service.LoanMath;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentStore {
    private static final String RECURRING = "SELECT r.*, l.id loan_id FROM recurring_payments r LEFT JOIN loans l ON l.recurring_id=r.id ";
    private static final String OCCURRENCES = """
            SELECT o.*,r.name,r.category_code,r.variable_amount,l.id loan_id
            FROM payment_occurrences o JOIN recurring_payments r ON r.id=o.recurring_id AND r.user_id=o.user_id
            LEFT JOIN loans l ON l.recurring_id=r.id
            """;
    private final JdbcTemplate jdbc;
    public PaymentStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static LocalDate date(ResultSet r, String name) throws SQLException { return r.getObject(name, LocalDate.class); }
    private static Long nullableLong(ResultSet r, String name) throws SQLException { return r.getObject(name, Long.class); }
    private static Recurring recurring(ResultSet r, int i) throws SQLException {
        return new Recurring(r.getLong("id"),r.getString("name"),r.getLong("amount_paise"),r.getString("category_code"),
                PaymentMethod.valueOf(r.getString("payment_method")),r.getString("account_label"),Frequency.valueOf(r.getString("frequency")),
                date(r,"start_date"),date(r,"end_date"),r.getInt("day_of_month"),r.getString("status"),Mode.valueOf(r.getString("record_mode")),
                r.getBoolean("variable_amount"),r.getLong("tolerance_paise"),r.getInt("reminder_days"),date(r,"next_due_date"),
                date(r,"last_processed_date"),nullableLong(r,"loan_id"));
    }
    private static Occurrence occurrence(ResultSet r, int i) throws SQLException {
        return new Occurrence(r.getLong("id"),r.getLong("recurring_id"),r.getString("name"),r.getString("category_code"),date(r,"due_date"),
                r.getLong("expected_paise"),nullableLong(r,"actual_paise"),r.getString("status"),nullableLong(r,"transaction_id"),
                r.getString("payment_source"),r.getBoolean("variable_amount"),nullableLong(r,"loan_id"));
    }
    public List<Recurring> recurring(long owner) {
        return jdbc.query(RECURRING+" WHERE r.user_id=? AND r.deleted_at IS NULL ORDER BY r.name,r.id",PaymentStore::recurring,owner);
    }
    public Optional<Recurring> recurring(long owner,long id) {
        return jdbc.query(RECURRING+" WHERE r.user_id=? AND r.id=? AND r.deleted_at IS NULL",PaymentStore::recurring,owner,id).stream().findFirst();
    }
    public List<Long> activeOwners() {
        return jdbc.queryForList("SELECT DISTINCT user_id FROM recurring_payments WHERE status='ACTIVE' AND deleted_at IS NULL",Long.class);
    }
    public long createRecurring(long owner,RecurringInput r,LocalDate first) {
        jdbc.update("""
                INSERT INTO recurring_payments(user_id,name,amount_paise,category_code,payment_method,account_label,frequency,start_date,
                end_date,day_of_month,record_mode,variable_amount,tolerance_paise,reminder_days,next_due_date)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,owner,r.name().strip(),r.amountPaise(),r.category(),r.paymentMethod().name(),label(r.accountLabel()),r.frequency().name(),
                r.startDate(),r.endDate(),r.dayOfMonth(),r.recordMode().name(),r.variableAmount(),r.tolerancePaise(),r.reminderDaysBefore(),first);
        return lastId();
    }
    public void updateRecurring(long owner,long id,RecurringInput r,LocalDate next) {
        jdbc.update("""
                UPDATE recurring_payments SET name=?,amount_paise=?,category_code=?,payment_method=?,account_label=?,frequency=?,start_date=?,
                end_date=?,day_of_month=?,record_mode=?,variable_amount=?,tolerance_paise=?,reminder_days=?,next_due_date=?
                WHERE user_id=? AND id=?
                """,r.name().strip(),r.amountPaise(),r.category(),r.paymentMethod().name(),label(r.accountLabel()),r.frequency().name(),r.startDate(),
                r.endDate(),r.dayOfMonth(),r.recordMode().name(),r.variableAmount(),r.tolerancePaise(),r.reminderDaysBefore(),next,owner,id);
    }
    private String label(String value) { return value==null ? "" : value.strip(); }
    private long lastId() { return jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class); }
    public void cursor(long owner,long id,LocalDate next,LocalDate processed) {
        jdbc.update("UPDATE recurring_payments SET next_due_date=?,last_processed_date=? WHERE user_id=? AND id=?",next,processed,owner,id);
    }
    public void status(long owner,long id,String status,LocalDate next,boolean deleted) {
        jdbc.update("UPDATE recurring_payments SET status=?,next_due_date=?,deleted_at=CASE WHEN ? THEN CURRENT_TIMESTAMP(6) ELSE deleted_at END WHERE user_id=? AND id=?",
                status,next,deleted,owner,id);
    }
    public void removeUpcoming(long owner,long recurring,LocalDate from) {
        jdbc.update("DELETE FROM payment_occurrences WHERE user_id=? AND recurring_id=? AND due_date>=? AND status='UPCOMING' AND transaction_id IS NULL",owner,recurring,from);
    }
    public long occurrence(long owner,long recurring,LocalDate due,long amount) {
        jdbc.update("""
                INSERT INTO payment_occurrences(user_id,recurring_id,due_date,expected_paise) VALUES(?,?,?,?)
                ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id)
                """,owner,recurring,due,amount);
        return lastId();
    }
    public Optional<Occurrence> occurrence(long owner,long id) {
        return jdbc.query(OCCURRENCES+" WHERE o.user_id=? AND o.id=?",PaymentStore::occurrence,owner,id).stream().findFirst();
    }
    public List<Occurrence> processable(long owner,LocalDate horizon) {
        return jdbc.query(OCCURRENCES+" WHERE o.user_id=? AND r.status='ACTIVE' AND r.deleted_at IS NULL AND o.due_date<=? AND o.status IN ('UPCOMING','DUE') ORDER BY o.due_date,o.id",
                PaymentStore::occurrence,owner,horizon);
    }
    public List<Occurrence> upcoming(long owner,LocalDate horizon) {
        return jdbc.query(OCCURRENCES+" WHERE o.user_id=? AND r.deleted_at IS NULL AND o.due_date<=? AND o.status IN ('UPCOMING','DUE','MISSED') ORDER BY o.due_date,o.id",
                PaymentStore::occurrence,owner,horizon);
    }
    public List<Occurrence> timeline(long owner,LocalDate from,LocalDate horizon) {
        return jdbc.query(OCCURRENCES+" WHERE o.user_id=? AND o.due_date<=? AND ((r.deleted_at IS NULL AND o.status IN ('UPCOMING','DUE','MISSED')) OR (o.status IN ('PAID','SKIPPED') AND o.due_date>=?)) ORDER BY o.due_date,o.id",
                PaymentStore::occurrence,owner,horizon,from);
    }
    public List<Occurrence> matches(long owner,LocalDate date) {
        return jdbc.query(OCCURRENCES+" WHERE o.user_id=? AND r.deleted_at IS NULL AND o.due_date BETWEEN ? AND ? AND (o.status IN ('UPCOMING','DUE','MISSED') OR (o.status='PAID' AND o.payment_source IN ('AUTO','MANUAL'))) ORDER BY o.due_date,o.id",
                PaymentStore::occurrence,owner,date.minusDays(3),date.plusDays(3));
    }
    public void occurrenceStatus(long owner,long id,String status) {
        jdbc.update("UPDATE payment_occurrences SET status=? WHERE user_id=? AND id=? AND status<>'PAID'",status,owner,id);
    }
    public void paid(long owner,long id,long transaction,long amount,String source) {
        jdbc.update("UPDATE payment_occurrences SET status='PAID',transaction_id=?,actual_paise=?,payment_source=? WHERE user_id=? AND id=?",transaction,amount,source,owner,id);
    }
    public void unpay(long owner,long id,String status) {
        jdbc.update("UPDATE payment_occurrences SET status=?,transaction_id=NULL,actual_paise=NULL,payment_source=NULL WHERE user_id=? AND id=? AND payment_source IN ('AUTO','MANUAL')",status,owner,id);
    }
    public boolean linked(long owner,long transaction) {
        return jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM payment_occurrences WHERE user_id=? AND transaction_id=? UNION ALL SELECT 1 FROM loan_prepayments WHERE user_id=? AND transaction_id=?)",Boolean.class,owner,transaction,owner,transaction);
    }
    public long createLoan(long owner,long recurring,LoanInput l,long emi) {
        jdbc.update("""
                INSERT INTO loans(user_id,recurring_id,lender,loan_type,principal_paise,annual_rate,tenure_months,origination_date,emi_day,emi_paise,processing_fee_paise)
                VALUES(?,?,?,?,?,?,?,?,?,?,?)
                """,owner,recurring,l.lender().strip(),l.loanType().name(),l.principalPaise(),l.annualRate(),l.tenureMonths(),l.startDate(),l.emiDay(),emi,l.processingFeePaise());
        return lastId();
    }
    public void installment(long owner,long loan,long recurring,LoanMath.Part p) {
        long occurrence=occurrence(owner,recurring,p.date(),p.payment());
        jdbc.update("INSERT INTO loan_installments(user_id,loan_id,occurrence_id,installment_number,principal_paise,interest_paise,balance_paise) VALUES(?,?,?,?,?,?,?)",
                owner,loan,occurrence,p.number(),p.principal(),p.interest(),p.balance());
    }
    public List<Installment> schedule(long owner,long loan) {
        return jdbc.query("""
                SELECT i.*,o.due_date,o.expected_paise,o.status FROM loan_installments i JOIN payment_occurrences o ON o.id=i.occurrence_id
                WHERE i.user_id=? AND i.loan_id=? ORDER BY i.installment_number
                """,(r,n)->new Installment(r.getInt("installment_number"),r.getLong("occurrence_id"),date(r,"due_date"),r.getLong("expected_paise"),
                r.getLong("principal_paise"),r.getLong("interest_paise"),r.getLong("balance_paise"),r.getString("status")),owner,loan);
    }
    public record LoanRow(long id,long recurringId,String lender,LoanType type,long principal,java.math.BigDecimal rate,int tenure,
                          LocalDate start,int day,long emi,long fee,String status,long prepaid) {}
    public List<LoanRow> loans(long owner) {
        return jdbc.query("""
                SELECT l.*,COALESCE((SELECT SUM(p.amount_paise) FROM loan_prepayments p WHERE p.loan_id=l.id),0) prepaid
                FROM loans l WHERE l.user_id=? ORDER BY l.id DESC
                """,(r,n)->new LoanRow(r.getLong("id"),r.getLong("recurring_id"),r.getString("lender"),LoanType.valueOf(r.getString("loan_type")),
                r.getLong("principal_paise"),r.getBigDecimal("annual_rate"),r.getInt("tenure_months"),date(r,"origination_date"),r.getInt("emi_day"),
                r.getLong("emi_paise"),r.getLong("processing_fee_paise"),r.getString("status"),r.getLong("prepaid")),owner);
    }
    public void prepay(long owner,long loan,long txn,long amount,LocalDate date,Strategy strategy) {
        jdbc.update("INSERT INTO loan_prepayments(user_id,loan_id,transaction_id,amount_paise,paid_date,strategy) VALUES(?,?,?,?,?,?)",owner,loan,txn,amount,date,strategy.name());
    }
    public List<PrepaymentEntry> prepayments(long owner,long loan) {
        return jdbc.query("SELECT id,amount_paise,paid_date,strategy,transaction_id FROM loan_prepayments WHERE user_id=? AND loan_id=? ORDER BY paid_date,id",
                (r,n)->new PrepaymentEntry(r.getLong(1),r.getLong(2),r.getObject(3,LocalDate.class),Strategy.valueOf(r.getString(4)),r.getObject(5,Long.class)),owner,loan);
    }
    public void deleteFutureSchedule(long owner,long loan,LocalDate from) {
        jdbc.update("""
                DELETE o FROM payment_occurrences o JOIN loan_installments i ON i.occurrence_id=o.id
                WHERE i.user_id=? AND i.loan_id=? AND o.due_date>=? AND o.status='UPCOMING' AND o.transaction_id IS NULL
                """,owner,loan,from);
    }
    public void updateEmi(long owner,long loan,long recurring,long emi,LocalDate end,boolean closed) {
        jdbc.update("UPDATE loans SET emi_paise=?,status=? WHERE user_id=? AND id=?",emi,closed?"CLOSED":"ACTIVE",owner,loan);
        jdbc.update("UPDATE recurring_payments SET amount_paise=?,end_date=?,status=? WHERE user_id=? AND id=?",emi,end,closed?"ENDED":"ACTIVE",owner,recurring);
    }
    public void closeLoan(long owner,long loan,long recurring) {
        jdbc.update("UPDATE loans SET status='CLOSED' WHERE user_id=? AND id=?",owner,loan);
        jdbc.update("UPDATE recurring_payments SET status='ENDED',next_due_date=NULL WHERE user_id=? AND id=?",owner,recurring);
    }
    public void reopenLoan(long owner,long loan,long recurring) {
        jdbc.update("UPDATE loans SET status='ACTIVE' WHERE user_id=? AND id=?",owner,loan);
        jdbc.update("UPDATE recurring_payments SET status='ACTIVE' WHERE user_id=? AND id=?",owner,recurring);
    }
    public long committed(long owner,String category,LocalDate start,LocalDate end) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(o.expected_paise),0) FROM payment_occurrences o JOIN recurring_payments r ON r.id=o.recurring_id
                WHERE o.user_id=? AND r.category_code=? AND o.status IN ('UPCOMING','DUE','MISSED') AND o.due_date BETWEEN ? AND ?
                """,Long.class,owner,category,start,end);
    }
    public long monthlyEmi(long owner,LocalDate start,LocalDate end) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(o.expected_paise),0) FROM payment_occurrences o JOIN loan_installments i ON i.occurrence_id=o.id
                WHERE o.user_id=? AND o.due_date BETWEEN ? AND ? AND o.status<>'SKIPPED'
                """,Long.class,owner,start,end);
    }
    public long paidPart(long owner,LocalDate start,LocalDate end,boolean interest) {
        String column=interest?"interest_paise":"principal_paise";
        long amount=jdbc.queryForObject("SELECT COALESCE(SUM(i."+column+"),0) FROM loan_installments i JOIN payment_occurrences o ON o.id=i.occurrence_id JOIN financial_transactions t ON t.id=o.transaction_id WHERE i.user_id=? AND o.status='PAID' AND t.transaction_date BETWEEN ? AND ?",Long.class,owner,start,end);
        return interest?amount:Math.addExact(amount,jdbc.queryForObject("SELECT COALESCE(SUM(amount_paise),0) FROM loan_prepayments WHERE user_id=? AND paid_date BETWEEN ? AND ?",Long.class,owner,start,end));
    }

    public record History(long id,String merchant,String description,long amount,String category,LocalDate date) {}
    public List<Long> importedCandidates(long owner,LocalDate due,long min,long max) {
        return jdbc.queryForList("""
                SELECT DISTINCT t.id FROM financial_transactions t JOIN imported_transaction_keys k ON k.transaction_id=t.id AND k.user_id=t.user_id
                WHERE t.user_id=? AND t.type='EXPENSE' AND t.classification='NORMAL' AND t.transaction_date BETWEEN ? AND ?
                AND t.amount BETWEEN ? AND ? AND NOT EXISTS(SELECT 1 FROM payment_occurrences o WHERE o.transaction_id=t.id)
                """,Long.class,owner,due.minusDays(3),due.plusDays(3),java.math.BigDecimal.valueOf(min,2),java.math.BigDecimal.valueOf(max,2));
    }
    public List<History> history(long owner,LocalDate from) {
        return jdbc.query("""
                SELECT t.id,t.normalized_merchant,t.description,t.amount,t.category_code,t.transaction_date
                FROM financial_transactions t JOIN imported_transaction_keys k ON k.transaction_id=t.id AND k.user_id=t.user_id
                WHERE t.user_id=? AND t.type='EXPENSE' AND t.classification='NORMAL' AND t.transaction_date>=?
                AND NOT EXISTS(SELECT 1 FROM payment_occurrences o WHERE o.transaction_id=t.id)
                ORDER BY t.transaction_date,t.id
                """,(r,n)->new History(r.getLong(1),r.getString(2),r.getString(3),r.getBigDecimal(4).movePointRight(2).longValueExact(),r.getString(5),r.getObject(6,LocalDate.class)),owner,from);
    }
}
