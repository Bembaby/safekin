package dev.safekin.lab;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.web.filter.OncePerRequestFilter;

/** Local exercise only. Restrict the browser origin, host and transfer framing before JSON binding. */
final class LoopbackFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String host = request.getHeader("Host");
        String origin = request.getHeader("Origin");
        if ((host != null && !host.equals("127.0.0.1:4173") && !host.equals("127.0.0.1:18765"))
                || (origin != null && !origin.equals("http://127.0.0.1:4173"))
                || "cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
            reject(response, 403, "DENIED");
            return;
        }
        long size = request.getContentLengthLong();
        if (request.getMethod().equals("POST") && (size < 0 || size > 16384)) {
            reject(response, 413, "BODY_LIMIT");
            return;
        }
        chain.doFilter(request, response);
    }

    private static void reject(HttpServletResponse response, int status, String code) throws IOException {
        response.setStatus(status);
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/problem+json");
        response.getWriter()
                .print(
                        "{\"status\":"
                                + status
                                + ",\"code\":\""
                                + code
                                + "\",\"requestId\":\""
                                + UUID.randomUUID()
                                + "\"}");
    }
}
