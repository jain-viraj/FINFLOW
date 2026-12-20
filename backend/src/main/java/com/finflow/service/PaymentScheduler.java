package com.finflow.service;

import com.finflow.repository.PaymentStore;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentScheduler {
    private final PaymentStore store;
    private final PaymentService payments;
    public PaymentScheduler(PaymentStore store,PaymentService payments) { this.store=store; this.payments=payments; }
    @Scheduled(cron="0 5 0 * * *",zone="Asia/Kolkata")
    public void process() {
        for(long owner:store.activeOwners()) {
            try { payments.process(owner); }
            catch(RuntimeException failure) { LoggerFactory.getLogger(PaymentScheduler.class).warn("Tracked-payment catch-up failed; will retry on next access."); }
        }
    }
}
