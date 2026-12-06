package com.prathamesh.jbsolar.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ApiRequestLoggingFilterTests {
    @Test
    void redactsCredentialsAndPersonalDetailsFromJsonBodies() {
        ApiRequestLoggingFilter filter = new ApiRequestLoggingFilter();

        String result = filter.formatJsonBody(
                """
                {"farmerName":"Farmer Name","agentName":"Agent Name","aadhaarNumber":"234567890123",
                 "password":"secret","checkoutToken":"checkout-secret",
                 "viewUrl":"https://storage.example/file?X-Amz-Signature=signature",
                 "amount":2360,"status":"PENDING"}
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "application/json", false);

        assertTrue(result.contains("\"farmerName\":\"[REDACTED]\""));
        assertTrue(result.contains("\"agentName\":\"[REDACTED]\""));
        assertTrue(result.contains("\"aadhaarNumber\":\"[REDACTED]\""));
        assertTrue(result.contains("\"password\":\"[REDACTED]\""));
        assertTrue(result.contains("\"checkoutToken\":\"[REDACTED]\""));
        assertTrue(result.contains("\"viewUrl\":\"[REDACTED]\""));
        assertFalse(result.contains("storage.example"));
        assertTrue(result.contains("\"amount\":2360"));
        assertTrue(result.contains("\"status\":\"PENDING\""));
    }

    @Test
    void omitsBodiesThatAreNotSafeToLog() {
        ApiRequestLoggingFilter filter = new ApiRequestLoggingFilter();

        assertTrue(filter.formatJsonBody(new byte[0], "application/json", false).equals("[empty]"));
        assertTrue(filter.formatJsonBody("private".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "text/plain", false).contains("omitted"));
        assertTrue(filter.formatJsonBody("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "application/json", true).contains("logging limit"));
    }
}
