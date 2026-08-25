package com.cvinsight.security;

import com.cvinsight.config.GoogleOAuthProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Blocks Google OAuth redirects when real credentials are not configured,
 * so users never reach Google's "invalid_client" error page.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class GoogleOAuthGuardFilter extends OncePerRequestFilter {

    private static final String GOOGLE_AUTH_PATH = "/oauth2/authorization/google";

    private final GoogleOAuthProperties googleOAuthProperties;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!googleOAuthProperties.isConfigured()
                && GOOGLE_AUTH_PATH.equals(request.getRequestURI())) {
            response.sendRedirect("http://localhost:5173/login?google=unavailable");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
