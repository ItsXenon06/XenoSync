package com.cloudide.backend.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class LoggingEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailSender.class);

    @Override
    public void sendVerificationEmail(String toEmail, String rawToken) {
        log.info("EmailSender placeholder: verification email queued (length={})", rawToken.length());
    }

    @Override
    public void sendPasswordResetEmail(String toEmail, String rawToken) {
        log.info("EmailSender placeholder: password reset email queued (length={})", rawToken.length());
    }

    @Override
    public void sendExistingAccountRegistrationNotice(String toEmail) {
        log.info("EmailSender placeholder: existing account registration notice queued");
    }
}
