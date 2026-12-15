package ru.kinobroni.config;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;

import org.apache.catalina.filters.FailedRequestFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** Ограничивает число мест, принимаемых формой бронирования. */
@Configuration(proxyBeanMethods = false)
public class BookingFormConfiguration {

    @Bean
    FilterRegistrationBean<Filter> bookingFormParsing() {
        Filter rejectFailedParsing = new FailedRequestFilter();
        FilterRegistrationBean<Filter> registration =
                new FilterRegistrationBean<>(
                        (request, response, chain) -> {
                            var http = (HttpServletRequest) request;
                            if ("POST".equals(http.getMethod())
                                    && http.getServletPath().endsWith("/seats")) {
                                rejectFailedParsing.doFilter(request, response, chain);
                            } else {
                                chain.doFilter(request, response);
                            }
                        });
        registration.addUrlPatterns("/screenings/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }
}
