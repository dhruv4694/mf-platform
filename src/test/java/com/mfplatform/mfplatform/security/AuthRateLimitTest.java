package com.mfplatform.mfplatform.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Auth rate limiting")
class AuthRateLimitTest {

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    // login/IP 2, failures/username 3, signup/IP 2, signup global 3
    private final AuthRateLimiter limiter = new AuthRateLimiter(2, 3, 2, 3, 100);

    private int post(String path, String remoteAddr, String realIp, String ipHeaderSetting) throws Exception {
        var request = new MockHttpServletRequest("POST", path);
        request.setRemoteAddr(remoteAddr);
        if (realIp != null) request.addHeader("X-Real-IP", realIp);
        var response = new MockHttpServletResponse();
        new AuthRateLimitFilter(limiter, objectMapper, ipHeaderSetting)
                .doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    private int login(String ip) throws Exception {
        return post("/api/v1/auth/login", ip, null, "");
    }

    @Test
    @DisplayName("login is limited per IP, and other IPs are unaffected")
    void loginLimitedPerIp() throws Exception {
        assertThat(login("1.1.1.1")).isEqualTo(200);
        assertThat(login("1.1.1.1")).isEqualTo(200);
        assertThat(login("1.1.1.1")).isEqualTo(429);
        assertThat(login("2.2.2.2")).isEqualTo(200);
    }

    @Test
    @DisplayName("both signup types share the per-IP limit and the global cap applies across IPs")
    void signupPerIpAndGlobal() throws Exception {
        assertThat(post("/api/v1/auth/signup/investor", "1.1.1.1", null, "")).isEqualTo(200);
        assertThat(post("/api/v1/auth/signup/distributor", "1.1.1.1", null, "")).isEqualTo(200);
        assertThat(post("/api/v1/auth/signup/investor", "1.1.1.1", null, "")).isEqualTo(429);
        assertThat(post("/api/v1/auth/signup/investor", "2.2.2.2", null, "")).isEqualTo(200);
        assertThat(post("/api/v1/auth/signup/investor", "3.3.3.3", null, "")).isEqualTo(429);
    }

    @Test
    @DisplayName("a client-sent X-Real-IP is ignored unless the header is configured")
    void headerOnlyTrustedWhenConfigured() throws Exception {
        post("/api/v1/auth/login", "1.1.1.1", "9.9.9.1", "");
        post("/api/v1/auth/login", "1.1.1.1", "9.9.9.2", "");
        assertThat(post("/api/v1/auth/login", "1.1.1.1", "9.9.9.3", "")).isEqualTo(429);

        // Configured: same proxy address, different real clients, separate buckets
        post("/api/v1/auth/login", "10.0.0.1", "8.8.8.8", "X-Real-IP");
        post("/api/v1/auth/login", "10.0.0.1", "8.8.8.8", "X-Real-IP");
        assertThat(post("/api/v1/auth/login", "10.0.0.1", "8.8.8.8", "X-Real-IP")).isEqualTo(429);
        assertThat(post("/api/v1/auth/login", "10.0.0.1", "7.7.7.7", "X-Real-IP")).isEqualTo(200);
    }

    @Test
    @DisplayName("only failed logins count against a username, whatever its case")
    void usernameCountsFailuresOnly() {
        for (int i = 0; i < 10; i++) {
            limiter.checkUsername("priya");
            limiter.loginSucceeded("priya");
        }
        limiter.checkUsername("priya");
        limiter.checkUsername("PRIYA");
        limiter.checkUsername("Priya");

        assertThatThrownBy(() -> limiter.checkUsername("priya"))
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessageContaining("Try again in");
    }
}
