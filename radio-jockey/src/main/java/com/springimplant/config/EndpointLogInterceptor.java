package com.springimplant.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Logs each controller endpoint as it is hit: the HTTP method, the path and the Java method that handles it. */
public class EndpointLogInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(EndpointLogInterceptor.class);

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod method) {
            log.info("[ENDPOINT] {} {} -> {}.{}()", request.getMethod(), request.getRequestURI(),
                    method.getBeanType().getSimpleName(), method.getMethod().getName());
        }
        return true;
    }
}
