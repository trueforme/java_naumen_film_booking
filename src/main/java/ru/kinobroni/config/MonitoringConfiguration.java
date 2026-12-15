package ru.kinobroni.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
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
import net.bull.javamelody.internal.web.CounterServletResponseWrapper;

import org.apache.catalina.core.ApplicationContextFacade;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.RegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Интегрирует JavaMelody с безопасностью и жизненным циклом веб-приложения. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "javamelody", name = "enabled", matchIfMissing = true)
class MonitoringConfiguration {

    private static final String MONITORING_PATH = "/admin/monitoring";

    @Bean(name = JavaMelodyAutoConfiguration.REGISTRATION_BEAN_NAME)
    RegistrationBean monitoringFilter(
            JavaMelodyConfigurationProperties properties, SecurityProperties security) {
        var filter = new TomcatMonitoringFilter();
        var registration = registration("javamelody", filter, "/*");
        registration.setOrder(security.getFilter().getOrder() - 1);
        properties.getInitParameters().forEach(registration::addInitParameter);
        registration.addInitParameter("monitoring-path", MONITORING_PATH);
        return registration;
    }

    @Bean
    RegistrationBean monitoringReport(SecurityProperties security) {
        var registration =
                registration(
                        "javamelody-report",
                        (request, response, chain) -> {
                            var melody =
                                    (AggregateMonitoringFilter)
                                            request.getServletContext()
                                                    .getAttribute(
                                                            AggregateMonitoringFilter.class
                                                                    .getName());
                            if (melody == null) {
                                chain.doFilter(request, response);
                                return;
                            }
                            melody.report(
                                    (HttpServletRequest) request,
                                    (HttpServletResponse) response,
                                    chain);
                        },
                        MONITORING_PATH);
        registration.setOrder(security.getFilter().getOrder() + 1);
        return registration;
    }

    private FilterRegistrationBean<Filter> registration(String name, Filter filter, String path) {
        var registration = new FilterRegistrationBean<>(filter);
        registration.setName(name);
        registration.addUrlPatterns(path);
        registration.setDispatcherTypes(DispatcherType.REQUEST);
        registration.setAsyncSupported(true);
        return registration;
    }

    /** Адаптирует фильтр JavaMelody к жизненному циклу встроенного Tomcat. */
    private static final class TomcatMonitoringFilter implements Filter {
        private AggregateMonitoringFilter delegate;

        @Override
        public void init(FilterConfig config) throws ServletException {
            var context = config.getServletContext();
            // Не инициализируем общее для JVM состояние JavaMelody в MockMvc.
            if (!(context instanceof ApplicationContextFacade)) {
                return;
            }
            try {
                var storage = Files.createTempDirectory("kinobroni-monitoring-");
                var melody = new AggregateMonitoringFilter(storage);
                melody.setApplicationType("Spring Boot");
                melody.init(new MonitoringFilterConfig(config, storage));
                delegate = melody;
                context.setAttribute(AggregateMonitoringFilter.class.getName(), melody);
            } catch (IOException e) {
                throw new ServletException("Cannot initialize JavaMelody storage", e);
            }
        }

        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            if (delegate == null) {
                chain.doFilter(request, response);
            } else {
                delegate.doFilter(request, response, chain);
            }
        }

        @Override
        public void destroy() {
            if (delegate != null) {
                delegate.destroy();
            }
        }
    }

    /**
     * Хранит исходную конфигурацию фильтра и каталог временных данных мониторинга.
     *
     * @param config исходная конфигурация фильтра
     * @param storage каталог временных данных мониторинга
     */
    private record MonitoringFilterConfig(FilterConfig config, Path storage)
            implements FilterConfig {
        @Override
        public String getFilterName() {
            return config.getFilterName();
        }

        @Override
        public ServletContext getServletContext() {
            return config.getServletContext();
        }

        @Override
        public String getInitParameter(String name) {
            return "storage-directory".equals(name)
                    ? storage.toString()
                    : config.getInitParameter(name);
        }

        @Override
        public java.util.Enumeration<String> getInitParameterNames() {
            var names = java.util.Collections.list(config.getInitParameterNames());
            if (!names.contains("storage-directory")) {
                names.add("storage-directory");
            }
            return java.util.Collections.enumeration(names);
        }
    }

    /** Объединяет несколько HTTP-запросов одной операции в одно измерение. */
    private static final class AggregateMonitoringFilter extends MonitoringFilter {
        private final Path storage;

        private AggregateMonitoringFilter(Path storage) {
            this.storage = storage;
        }

        @Override
        public void destroy() {
            try {
                super.destroy();
            } finally {
                try {
                    FileSystemUtils.deleteRecursively(storage);
                } catch (IOException e) {
                    LoggerFactory.getLogger(MonitoringConfiguration.class)
                            .warn(
                                    "Не удалось удалить временный каталог JavaMelody: {}",
                                    e.getClass().getSimpleName());
                }
            }
        }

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

        private void report(
                HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            if (!request.getRequestURI().equals(getMonitoringUrl(request))) {
                chain.doFilter(request, response);
                return;
            }
            if (!isAllowed(request, response)) {
                return;
            }
            if (!"GET".equals(request.getMethod()) || request.getQueryString() != null) {
                response.sendError(HttpServletResponse.SC_BAD_REQUEST);
                return;
            }
            // HTML-отчёт раскрывает аргументы JVM и диагностические данные.
            super.doFilter(
                    new HttpServletRequestWrapper(request) {
                        @Override
                        public String getParameter(String name) {
                            return "format".equals(name) ? "prometheus" : null;
                        }
                    },
                    response,
                    chain);
        }

        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            var httpRequest = (HttpServletRequest) request;
            if (httpRequest.getRequestURI().equals(getMonitoringUrl(httpRequest))) {
                chain.doFilter(request, response);
                return;
            }

            // JavaMelody сохраняет исключения, даже если счётчик ошибок скрыт.
            var outcome = new AggregateResponse((HttpServletResponse) response);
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
                    outcome,
                    (ignored, wrappedResponse) -> {
                        try {
                            chain.doFilter(request, wrappedResponse);
                        } catch (IOException
                                | ServletException
                                | RuntimeException
                                | Error failure) {
                            outcome.failure = failure;
                        }
                    });
            outcome.rethrow();
        }

        @Override
        protected HttpServletRequest createRequestWrapper(
                HttpServletRequest request, HttpServletResponse response) {
            return request;
        }

        @Override
        protected CounterServletResponseWrapper createResponseWrapper(
                HttpServletRequest request, HttpServletResponse response) {
            return (AggregateResponse) response;
        }
    }

    /** Обёртка ответа, сохраняющая итоговый HTTP-статус агрегированной операции. */
    private static final class AggregateResponse extends CounterServletResponseWrapper {
        private Throwable failure;

        private AggregateResponse(HttpServletResponse response) {
            super(response);
        }

        @Override
        public int getCurrentStatus() {
            return failure == null ? getStatus() : HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
        }

        @Override
        public void flushStream() {}

        private void rethrow() throws IOException, ServletException {
            switch (failure) {
                case IOException io -> throw io;
                case ServletException servlet -> throw servlet;
                case RuntimeException runtime -> throw runtime;
                case Error error -> throw error;
                case null -> {}
                default -> throw new AssertionError(failure);
            }
        }
    }
}
