package com.cloudide.backend.auth;

public interface EmailSender {

    void sendVerificationEmail(String toEmail, String rawToken);

    void sendPasswordResetEmail(String toEmail, String rawToken);

    void sendExistingAccountRegistrationNotice(String toEmail);
}
