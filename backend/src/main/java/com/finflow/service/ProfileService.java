package com.finflow.service;

import com.finflow.dto.AuthDtos;
import com.finflow.entity.User;
import com.finflow.exception.AuthException;
import com.finflow.repository.AuthStore;
import com.finflow.repository.UserRepository;
import com.finflow.util.AuthSecrets;
import java.time.Instant;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class ProfileService {
    private final UserRepository users;
    private final AuthStore store;
    private final AuthSecrets secrets;
    private final OtpDelivery delivery;

    public ProfileService(UserRepository users, AuthStore store, AuthSecrets secrets, OtpDelivery delivery) {
        this.users = users;
        this.store = store;
        this.secrets = secrets;
        this.delivery = delivery;
    }

    @Transactional
    public AuthDtos.Account changeUsername(long owner, String requested) {
        String username = requested.toLowerCase(Locale.ROOT);
        User user = lockUser(owner);
        store.reserveUsername(owner, username);
        user.changeUsername(username);
        users.flush();
        return AuthDtos.Account.from(user);
    }

    @Transactional
    public void requestPhoneChange(long owner, String phone) {
        User user = lockUser(owner);
        if (phone.equals(user.getPhone())) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "Enter a different phone number.");
        }
        Instant now = Instant.now();
        if (store.phoneChange(owner).filter(change -> change.resendAt().isAfter(now)).isPresent()) {
            throw new AuthException(HttpStatus.TOO_MANY_REQUESTS, "Wait one minute before requesting another code.");
        }
        checkPhoneAvailable(phone);
        delivery.checkAvailable();
        String code = delivery.createCode();
        store.savePhoneChange(owner, phone, hash(owner, phone, code), now.plusSeconds(300), now.plusSeconds(60));
        String registeredEmail = user.getEmail();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                delivery.deliverPhoneChange(registeredEmail, code);
            }
        });
    }

    @Transactional(noRollbackFor = AuthException.class)
    public AuthDtos.Account confirmPhoneChange(long owner, String code) {
        User user = lockUser(owner);
        var pending = store.phoneChange(owner)
                .filter(change -> change.expiresAt().isAfter(Instant.now()) && change.attempts() < 5)
                .orElseThrow(() -> new AuthException(HttpStatus.BAD_REQUEST, "The code expired or ran out of attempts. Request a new code."));
        if (!secrets.matches(pending.hash(), hash(owner, pending.phone(), code))) {
            store.recordPhoneAttempt(owner);
            throw new AuthException(HttpStatus.BAD_REQUEST, "Incorrect verification code.");
        }
        checkPhoneAvailable(pending.phone());
        user.changePhone(pending.phone());
        users.flush();
        store.deletePhoneChange(owner);
        return AuthDtos.Account.from(user);
    }

    private User lockUser(long owner) {
        store.lockAccount(owner);
        return users.findById(owner).orElseThrow();
    }

    private void checkPhoneAvailable(String phone) {
        if (users.existsByPhone(phone)) throw new AuthException(HttpStatus.CONFLICT, "This phone number is unavailable.");
    }

    private String hash(long owner, String phone, String code) {
        return secrets.digest("phone-change:" + owner + ":" + phone, code);
    }
}
