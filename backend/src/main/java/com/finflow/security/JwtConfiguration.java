package com.finflow.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.finflow.repository.AuthStore;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

@Configuration
public class JwtConfiguration {
    public static final String ISSUER = "finflow-api";

    @Bean
    SecretKey finflowKey(@Value("${finflow.auth.secret}") String encoded) {
        byte[] bytes = Base64.getDecoder().decode(encoded);
        if (bytes.length < 32) {
            throw new IllegalArgumentException("FINFLOW_AUTH_SECRET must be at least 32 random bytes encoded as Base64");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key, AuthStore authStore) {
        var decoder = NimbusJwtDecoder.withSecretKey(key).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER),
                jwt -> {
                    try {
                        long user = Long.parseLong(jwt.getSubject());
                        String family = UUID.fromString(jwt.getClaimAsString("sid")).toString();
                        if (jwt.getAudience().contains(ISSUER) && "USER".equals(jwt.getClaimAsString("role"))
                                && jwt.getExpiresAt() != null && jwt.getExpiresAt().isAfter(Instant.now())
                                && authStore.active(user, family, Instant.now())) {
                            return OAuth2TokenValidatorResult.success();
                        }
                    } catch (IllegalArgumentException | NullPointerException invalid) {
                        // Treat malformed claims as an invalid token.
                    }
                    return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
                }));
        return decoder;
    }
}
