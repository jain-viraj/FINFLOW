package com.finflow;

import com.finflow.entity.User;
import com.finflow.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "finflow.openapi-enabled=true")
@EnabledIfEnvironmentVariable(named = "FINFLOW_RUN_MYSQL_TESTS", matches = "true")
class FoundationTest {

    @Autowired
    private TestRestTemplate http;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwords;

    @Test
    void exposesHealthAndOpenApiAndDeniesPrivateRoutes() {
        assertThat(http.getForEntity("/actuator/health", String.class).getBody()).contains("\"UP\"");
        assertThat(http.getForEntity("/v3/api-docs", String.class).getBody()).contains("FINFLOW API");
        assertThat(http.getForEntity("/api/dashboard", String.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @Transactional
    void storesAndReadsAnIdentityWithABcryptHash() {
        String password = "integration-only-password";
        var user = users.saveAndFlush(new User("Test User", "foundation-test",
                "foundation@example.invalid", "+15550101010", passwords.encode(password)));

        assertThat(user.getId()).isNotNull();
        assertThat(users.findByUsername("foundation-test")).hasValueSatisfying(found ->
                assertThat(passwords.matches(password, found.getPasswordHash())).isTrue());
        assertThat(users.findByEmail("foundation@example.invalid")).isPresent();
    }
}
