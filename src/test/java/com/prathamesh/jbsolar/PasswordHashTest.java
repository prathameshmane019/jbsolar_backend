package com.prathamesh.jbsolar;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordHashTest {

    @Test
    void generateAdminPasswordHash() {
        PasswordEncoder encoder = new BCryptPasswordEncoder();

        String password = "1234";
        String hash = encoder.encode(password);

        System.out.println("Generated BCrypt hash: " + hash);
        System.out.println(
                "Hash verification: " + encoder.matches(password, hash)
        );
    }
}