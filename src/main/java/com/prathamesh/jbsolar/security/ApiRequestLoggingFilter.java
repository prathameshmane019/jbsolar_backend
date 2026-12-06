package com.prathamesh.jbsolar.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class ApiRequestLoggingFilter extends OncePerRequestFilter {
    private static final Logger logger = LoggerFactory.getLogger(ApiRequestLoggingFilter.class);
    private static final int MAX_BODY_BYTES = 8192;
    private static final Pattern SENSITIVE_FIELD = Pattern.compile(
            ".*(password|secret|token|authorization|aadhaar|mobile|phone|email|address|name|"
                    + "url|uri|signature|credential|accesskey|filename|merchantid|clientid|"
                    + "village|district|taluka|accountnumber|cardnumber|cvv|otp|pin).*",
            Pattern.CASE_INSENSITIVE);

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!path.startsWith("/api/")) {
            chain.doFilter(request, response);
            return;
        }

        long startNanos = System.nanoTime();
        if (path.startsWith("/api/v1/exports") || path.equals("/api/v1/payments/phonepe/webhook")) {
            try {
                chain.doFilter(request, response);
            } finally {
                logRequest(request, response, startNanos, "[omitted]", "[omitted]");
            }
            return;
        }

        ContentCachingRequestWrapper wrappedRequest =
                new ContentCachingRequestWrapper(request, MAX_BODY_BYTES);
        ContentCachingResponseWrapper wrappedResponse = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(wrappedRequest, wrappedResponse);
        } finally {
            String requestBody = formatJsonBody(wrappedRequest.getContentAsByteArray(),
                    request.getContentType(), wrappedRequest.getContentAsByteArray().length >= MAX_BODY_BYTES);
            String responseBody = formatJsonBody(wrappedResponse.getContentAsByteArray(),
                    wrappedResponse.getContentType(), wrappedResponse.getContentAsByteArray().length > MAX_BODY_BYTES);
            logRequest(request, wrappedResponse, startNanos, requestBody, responseBody);
            wrappedResponse.copyBodyToResponse();
        }
    }

    String formatJsonBody(byte[] body, String contentType, boolean truncated) {
        if (body.length == 0) {
            return "[empty]";
        }
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).contains("json")) {
            return "[omitted: non-JSON]";
        }
        if (truncated) {
            return "[omitted: body exceeds logging limit]";
        }

        try {
            JsonNode json = objectMapper.readTree(new String(body, StandardCharsets.UTF_8));
            if (json == null || (!json.isObject() && !json.isArray())) {
                return "[omitted: non-object JSON]";
            }
            redactSensitiveFields(json);
            return objectMapper.writeValueAsString(json);
        } catch (JsonProcessingException exception) {
            return "[omitted: invalid JSON]";
        }
    }

    private void redactSensitiveFields(JsonNode node) {
        if (node.isObject()) {
            ObjectNode object = (ObjectNode) node;
            Iterator<Map.Entry<String, JsonNode>> fields = object.properties().iterator();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                if (SENSITIVE_FIELD.matcher(field.getKey()).matches()) {
                    object.put(field.getKey(), "[REDACTED]");
                } else {
                    redactSensitiveFields(field.getValue());
                }
            }
        } else if (node.isArray()) {
            node.forEach(this::redactSensitiveFields);
        }
    }

    private void logRequest(HttpServletRequest request, HttpServletResponse response, long startNanos,
            String requestBody, String responseBody) {
        long durationMillis = (System.nanoTime() - startNanos) / 1_000_000;
        logger.info("API {} {} status={} durationMs={} requestBody={} responseBody={}",
                request.getMethod(), request.getRequestURI(), response.getStatus(), durationMillis,
                requestBody, responseBody);
    }
}
