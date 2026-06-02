package com.bsgai.clickhouseops.common.tid;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class TidFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TidFilter.class);

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String tid = Tid.resolve(request.getHeader(Tid.HEADER_NAME));
        long startedAt = System.nanoTime();
        MDC.put(Tid.MDC_KEY, tid);
        response.setHeader(Tid.HEADER_NAME, tid);

        try {
            filterChain.doFilter(request, response);
        } finally {
            long durationMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
            log.info(
                    "request completed tid={} method={} path={} status={} durationMs={}",
                    tid,
                    request.getMethod(),
                    request.getRequestURI(),
                    response.getStatus(),
                    durationMillis);
            MDC.remove(Tid.MDC_KEY);
        }
    }
}
