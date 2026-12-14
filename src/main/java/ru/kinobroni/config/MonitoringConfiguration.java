package ru.kinobroni.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import net.bull.javamelody.JavaMelodyAutoConfiguration;
import net.bull.javamelody.JavaMelodyConfigurationProperties;
import net.bull.javamelody.MonitoringFilter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.RegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "javamelody", name = "enabled", matchIfMissing = true)
class MonitoringConfiguration {

    private static final String MONITORING_PATH = "/admin/monitoring";

    @Bean(name = JavaMelodyAutoConfiguration.REGISTRATION_BEAN_NAME)
    RegistrationBean monitoringFilter(
            JavaMelodyConfigurationProperties properties, SecurityProperties security) {
        // MockMvc initializes exposed FilterRegistrationBeans without a real servlet container.
        var initializer =
                new RegistrationBean() {
                    @Override
                    protected String getDescription() {
                        return "JavaMelody monitoring filter";
                    }

                    @Override
                    protected void register(String description, ServletContext servletContext) {
                        try {
                            registration(properties).onStartup(servletContext);
                        } catch (IOException | ServletException e) {
                            throw new IllegalStateException("Cannot initialize JavaMelody", e);
                        }
                    }
                };
        initializer.setOrder(security.getFilter().getOrder() + 1);
        return initializer;
    }

    private FilterRegistrationBean<MonitoringFilter> registration(
            JavaMelodyConfigurationProperties properties) throws IOException {
        var filter = new AggregateMonitoringFilter();
        filter.setApplicationType("Spring Boot");
        var registration = new FilterRegistrationBean<MonitoringFilter>(filter);
        registration.setName("javamelody");
        registration.addUrlPatterns("/*");
        registration.setDispatcherTypes(DispatcherType.REQUEST);
        registration.setAsyncSupported(true);
        properties.getInitParameters().forEach(registration::addInitParameter);
        registration.addInitParameter("monitoring-path", MONITORING_PATH);
        // JavaMelody also writes a diagnostic report on shutdown; keep the directory private.
        registration.addInitParameter(
                "storage-directory", Files.createTempDirectory("kinobroni-monitoring-").toString());
        return registration;
    }

    private static class AggregateMonitoringFilter extends MonitoringFilter {

        @Override
        protected String getMonitoringUrl(HttpServletRequest request) {
            return request.getContextPath() + MONITORING_PATH;
        }

        @Override
        protected boolean isAllowed(HttpServletRequest request, HttpServletResponse response)
                throws IOException {
            if (!request.isUserInRole("ADMIN")) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN);
                return false;
            }
            return true;
        }

        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            var httpRequest = (HttpServletRequest) request;
            var httpResponse = (HttpServletResponse) response;
            if (httpRequest.getRequestURI().equals(getMonitoringUrl(httpRequest))) {
                if (!isAllowed(httpRequest, httpResponse)) {
                    return;
                }
                if (!"GET".equals(httpRequest.getMethod())
                        || httpRequest.getQueryString() != null) {
                    httpResponse.sendError(HttpServletResponse.SC_BAD_REQUEST);
                    return;
                }
                // The built-in HTML report includes raw JVM arguments and diagnostic data.
                super.doFilter(
                        new HttpServletRequestWrapper(httpRequest) {
                            @Override
                            public String getParameter(String name) {
                                return "format".equals(name) ? "prometheus" : null;
                            }
                        },
                        response,
                        chain);
                return;
            }

            // Use a metadata-only request for JavaMelody without changing the app's input.
            super.doFilter(
                    new HttpServletRequestWrapper(httpRequest) {
                        @Override
                        public String getRequestURI() {
                            return getContextPath() + "/request";
                        }

                        @Override
                        public String getQueryString() {
                            return null;
                        }

                        @Override
                        public String getRemoteUser() {
                            return null;
                        }

                        @Override
                        public HttpSession getSession(boolean create) {
                            return null;
                        }
                    },
                    response,
                    (ignored, wrappedResponse) -> chain.doFilter(request, wrappedResponse));
        }

        @Override
        protected HttpServletRequest createRequestWrapper(
                HttpServletRequest request, HttpServletResponse response) {
            return request;
        }
    }
}
