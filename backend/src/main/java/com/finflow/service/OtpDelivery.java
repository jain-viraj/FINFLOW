package com.finflow.service;

import com.finflow.exception.AuthException;
import com.finflow.util.AuthSecrets;
import jakarta.mail.MessagingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

interface OtpDelivery {
    void checkAvailable();
    String createCode();
    void deliver(String email, String code);
    void deliverPhoneChange(String email, String code);
}

@Component
@Profile("dev & !prod & !email")
class DevelopmentOtp implements OtpDelivery {
    private final String code;

    DevelopmentOtp(@Value("${finflow.auth.development-otp}") String code) {
        if (!code.matches("[0-9]{6}")) {
            throw new IllegalArgumentException("Set FINFLOW_DEV_OTP to a six-digit code for the dev profile");
        }
        this.code = code;
    }

    public void checkAvailable() {}

    public String createCode() {
        return code;
    }

    public void deliver(String email, String code) {
        // The configured development code can be entered without using SMTP.
    }

    public void deliverPhoneChange(String email, String code) {
        // The same development-only code is available for profile verification.
    }
}

@Component
@Profile("!dev | prod | email")
class EmailOtp implements OtpDelivery {
    private static final Logger LOG = LoggerFactory.getLogger(EmailOtp.class);
    private static final String HTML = """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <meta name="color-scheme" content="dark">
              <title>FINFLOW password reset</title>
            </head>
            <body style="margin:0;background:#171e1b;color:#f2f7f4;font-family:Arial,sans-serif">
              <table role="presentation" width="100%" cellspacing="0" cellpadding="0" bgcolor="#171e1b">
                <tr><td align="center" style="padding:24px 12px">
                  <table role="presentation" width="100%" cellspacing="0" cellpadding="0" bgcolor="#101815"
                    style="max-width:520px;border:1px solid #374940;border-radius:20px;text-align:left">
                    <tr><td style="padding:28px">
                      <p style="margin:0 0 17px;color:#9ae2bb;font-size:14px;font-weight:bold;letter-spacing:2px">FINFLOW</p>
                      <h1 style="margin:0 0 14px;color:#f2f7f4;font-size:28px;line-height:1.2">Reset your FINFLOW password</h1>
                      <p style="margin:0 0 22px;color:#c1d1c8;font-size:16px;line-height:1.55">
                        Enter the six-digit verification code below to reset your password. It expires in <strong>5 minutes</strong>.
                      </p>
                      <table role="presentation" width="100%" cellspacing="0" cellpadding="0" bgcolor="#20342a"
                        style="border:1px solid #416552;border-radius:14px">
                        <tr><td align="center" style="padding:20px 6px;color:#a8efc6;font-family:Consolas,monospace;font-size:30px;font-weight:bold;letter-spacing:5px;white-space:nowrap">{{code}}</td></tr>
                      </table>
                      <p style="margin:22px 0 0;color:#adbbb3;font-size:14px;line-height:1.55">
                        If you didn’t request a password reset, you can ignore this email. Your password will remain unchanged.
                      </p>
                    </td></tr>
                  </table>
                </td></tr>
              </table>
            </body>
            </html>
            """;
    private final AuthSecrets secrets;
    private final JavaMailSender mail;
    private final String host;
    private final String sender;

    EmailOtp(AuthSecrets secrets, ObjectProvider<JavaMailSender> mail,
            @Value("${spring.mail.host}") String host,
            @Value("${finflow.auth.email-from}") String sender) {
        this.secrets = secrets;
        this.mail = mail.getIfAvailable();
        this.host = host;
        this.sender = sender;
    }

    public void checkAvailable() {
        MailConnection connection = connection();
        if (connection == null) {
            throw new AuthException(HttpStatus.SERVICE_UNAVAILABLE, "Recovery email is currently unavailable.");
        }
        if (connection.localFile() && connection.mail() instanceof JavaMailSenderImpl gmail) {
            try {
                gmail.testConnection();
            } catch (MessagingException | MailException failure) {
                throw new AuthException(HttpStatus.SERVICE_UNAVAILABLE, "Gmail authentication is unavailable. Check the saved app password.");
            }
        }
    }

    private record MailConnection(JavaMailSender mail, String sender, boolean localFile) {}

    private MailConnection connection() {
        if (mail != null && !host.isBlank() && !sender.isBlank()) return new MailConnection(mail, sender, false);
        Path path = Files.isRegularFile(Path.of("pom.xml")) && Files.isDirectory(Path.of("../frontend"))
                ? Path.of("../.env") : Path.of(".env");
        Map<String, String> settings = new HashMap<>();
        try {
            if (!Files.isRegularFile(path) || Files.size(path) > 65536) return null;
            for (String line : Files.readAllLines(path)) {
                String[] entry = line.replace("\uFEFF", "").split("=", 2);
                if (entry.length != 2) continue;
                settings.put(entry[0].strip(), entry[1].strip().replaceFirst("^(['\"])(.*)\\1$", "$2"));
            }
        } catch (IOException unavailable) {
            return null;
        }
        String username = settings.getOrDefault("FINFLOW_SMTP_USERNAME", "");
        String password = settings.getOrDefault("FINFLOW_SMTP_PASSWORD", "").replaceAll("\\s", "");
        if (username.isBlank() || password.isBlank()) return null;
        var gmail = new JavaMailSenderImpl();
        gmail.setHost("smtp.gmail.com");
        gmail.setPort(587);
        gmail.setUsername(username);
        gmail.setPassword(password);
        gmail.setDefaultEncoding(StandardCharsets.UTF_8.name());
        Properties props = new Properties();
        props.setProperty("mail.smtp.auth", "true");
        props.setProperty("mail.smtp.starttls.enable", "true");
        props.setProperty("mail.smtp.starttls.required", "true");
        props.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        props.setProperty("mail.smtp.connectiontimeout", "5000");
        props.setProperty("mail.smtp.timeout", "7000");
        props.setProperty("mail.smtp.writetimeout", "7000");
        gmail.setJavaMailProperties(props);
        return new MailConnection(gmail, username, true);
    }

    public String createCode() {
        return secrets.otp();
    }

    public void deliver(String email, String code) {
        send(email, code, "password reset", HTML);
    }

    public void deliverPhoneChange(String email, String code) {
        String template = HTML.replace("FINFLOW password reset", "FINFLOW phone number change")
                .replace("Reset your FINFLOW password", "Verify your phone number change")
                .replace("reset your password", "change your phone number")
                .replace("a password reset", "a phone number change")
                .replace("Your password will remain unchanged.", "Your phone number will stay the same.");
        send(email, code, "phone number change", template);
    }

    private void send(String email, String code, String purpose, String template) {
        if (!code.matches("[0-9]{6}")) {
            throw new IllegalArgumentException("A recovery code must contain six digits");
        }
        try {
            MailConnection connection = connection();
            if (connection == null) throw new AuthException(HttpStatus.SERVICE_UNAVAILABLE, "Recovery email is currently unavailable.");
            var message = connection.mail().createMimeMessage();
            var helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED,
                    StandardCharsets.UTF_8.name());
            helper.setTo(email);
            helper.setFrom(connection.sender(), "FINFLOW");
            helper.setSubject("FINFLOW – Your " + purpose + " code");
            helper.setText("Your FINFLOW " + purpose + " code is " + code
                    + ". It expires in 5 minutes. If you didn’t request this change, you can ignore this email.",
                    template.replace("{{code}}", code));
            connection.mail().send(message);
        } catch (MailException | MessagingException | java.io.UnsupportedEncodingException failure) {
            LOG.warn("Account verification email could not be sent");
        }
    }
}
