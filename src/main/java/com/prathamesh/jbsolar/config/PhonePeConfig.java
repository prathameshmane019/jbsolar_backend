package com.prathamesh.jbsolar.config;

import com.phonepe.sdk.pg.Env;
import com.phonepe.sdk.pg.payments.v2.StandardCheckoutClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PhonePeConfig {
    @Bean
    StandardCheckoutClient phonePeClient(
            @Value("${phonepe.client-id}") String id,
            @Value("${phonepe.client-secret}") String secret,
            @Value("${phonepe.client-version}") Integer version,
            @Value("${phonepe.env}") String env) {
        return StandardCheckoutClient.getInstance(id, secret, version, Env.valueOf(env));
    }
}