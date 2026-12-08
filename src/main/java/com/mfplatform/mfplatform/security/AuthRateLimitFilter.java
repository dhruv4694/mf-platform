package com.mfplatform.mfplatform.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mfplatform.mfplatform.common.GlobalExceptionHandler.ErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.time.Instant;

/**
 * Per-IP limits on login and signup. Created by SecurityConfig rather than
 * being a @Component, so it runs only inside the security chain — after the
 * CORS filter, otherwise the browser couldn't read the 429 response.
 *
 * CLIENT IP:
 * Behind a reverse proxy getRemoteAddr() is the proxy's address, so every user
 * would share one bucket. Set app.rate-limit.client-ip-header (X-Real-IP on
 * Railway) to read the real address. Leave it blank when there is no proxy:
 * a client can send any header it likes.
 */
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private final AuthRateLimiter rateLimiter;
    private final ObjectMapper objectMapper;
    private final String clientIpHeader;
    private final UrlPathHelper pathHelper = new UrlPathHelper();

    public AuthRateLimitFilter(AuthRateLimiter rateLimiter, ObjectMapper objectMapper, String clientIpHeader) {
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
        this.clientIpHeader = clientIpHeader;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if ("POST".equals(request.getMethod())) {
            // Decoded path, so an encoded spelling like /auth/%6Cogin is limited too
            String path = pathHelper.getPathWithinApplication(request);
            try {
                if (path.equals("/api/v1/auth/login")) {
                    rateLimiter.checkLogin(clientIp(request));
                } else if (path.startsWith("/api/v1/auth/signup/")) {
                    rateLimiter.checkSignup(clientIp(request));
                }
            } catch (RateLimitExceededException ex) {
                response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()));
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                objectMapper.writeValue(response.getOutputStream(),
                        new ErrorResponse(ex.getMessage(), Instant.now()));
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private String clientIp(HttpServletRequest request) {
        if (!clientIpHeader.isBlank()) {
            String value = request.getHeader(clientIpHeader);
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return request.getRemoteAddr();
    }
}
