package com.homeexpense.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** The pay, month-end and report pages are switched off: any request for them goes back to the Today page. */
@Configuration
public class RemovedPagesConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
                response.sendRedirect(request.getContextPath() + "/");
                return false;
            }
        }).addPathPatterns("/pay", "/pay/**", "/settlement/**", "/reports", "/reports/**");
    }
}
