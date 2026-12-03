package com.api.apiadmin.auth;

public interface VerificationSender {
    void send(String channel, String target, String code, String purpose);
}
