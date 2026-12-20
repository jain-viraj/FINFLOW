package com.finflow.service;

import com.finflow.util.AuthSecrets;
import jakarta.mail.Multipart;
import jakarta.mail.internet.MimeMessage;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import static org.assertj.core.api.Assertions.assertThat;

class EmailOtpTest {
    @Test
    void addressesBothFormatsOfEachResetCodeToItsOwnRecipient() throws Exception {
        var messages = new java.util.ArrayList<MimeMessage>();
        var sender = new JavaMailSenderImpl() {
            @Override
            public void send(MimeMessage message) {
                messages.add(message);
            }
        };
        var mail = new StaticListableBeanFactory(Map.of("mail", sender)).getBeanProvider(JavaMailSender.class);
        var secrets = new AuthSecrets(new SecretKeySpec(new byte[32], "HmacSHA256"));
        var delivery = new EmailOtp(secrets, mail, "smtp.example.invalid", "reset@example.invalid");
        delivery.checkAvailable();
        delivery.deliver("first@example.invalid", "135792");
        delivery.deliver("second@example.invalid", "246801");
        delivery.deliverPhoneChange("registered@example.invalid", "654321");

        assertThat(messages).hasSize(3);
        assertEmail(messages.get(0), "first@example.invalid", "135792", "246801");
        assertEmail(messages.get(1), "second@example.invalid", "246801", "135792");
        var profile = messages.get(2);
        profile.saveChanges();
        assertThat(profile.getAllRecipients()).extracting(Object::toString).containsExactly("registered@example.invalid");
        assertThat(profile.getSubject()).contains("phone number change");
        var body = (Multipart) ((Multipart) profile.getContent()).getBodyPart(0).getContent();
        assertThat((String) body.getBodyPart(1).getContent()).contains("Verify your phone number change", "654321");
    }

    private static void assertEmail(MimeMessage message, String address, String code, String otherCode) throws Exception {
        message.saveChanges();
        assertThat(message.getAllRecipients()).extracting(Object::toString).containsExactly(address);
        assertThat(message.getSubject()).isEqualTo("FINFLOW – Your password reset code");
        var mixed = (Multipart) message.getContent();
        var alternative = (Multipart) mixed.getBodyPart(0).getContent();
        assertThat(alternative.getBodyPart(0).isMimeType("text/plain")).isTrue();
        assertThat(alternative.getBodyPart(1).isMimeType("text/html")).isTrue();
        for (int i = 0; i < alternative.getCount(); i++) {
            assertThat((String) alternative.getBodyPart(i).getContent())
                    .contains(code, "5 minutes").doesNotContain(otherCode);
        }
    }
}
