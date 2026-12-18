package com.webhooks.security;

import com.webhooks.repo.ClientRepository;
import com.webhooks.util.Hashing;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Producer authentication. Reads X-Api-Key, hashes it, looks the client up.
 * If valid, the client id becomes the authentication principal. If not, we simply do not authenticate
 * and the security chain answers 401. Rate limiting (429) happens here once the client is known.
 * This class is created inside SecurityConfig and is deliberately NOT a Spring bean.
 */
public class ApiKeyFilter extends OncePerRequestFilter {
    private final ClientRepository clients;
    private final TokenBucketRateLimiter limiter;

    public ApiKeyFilter(ClientRepository clients, TokenBucketRateLimiter limiter) {
        this.clients = clients;
        this.limiter = limiter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader("X-Api-Key");
        if (key != null && !key.isBlank()) {
            Optional<Long> clientId = clients.findIdByKeyHash(Hashing.sha256Hex(key.trim()));
            if (clientId.isPresent()) {
                if (!limiter.tryAcquire(clientId.get())) {
                    response.setStatus(429);
                    response.setHeader("Retry-After", "1");
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\":\"rate limit exceeded\"}");
                    return;
                }
                var auth = new UsernamePasswordAuthenticationToken(clientId.get(), null,
                        List.of(new SimpleGrantedAuthority("ROLE_PRODUCER")));
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
        }
        chain.doFilter(request, response);
    }
}
