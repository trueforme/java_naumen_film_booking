package ru.kinobroni.web;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.HandlerMapping;

import ru.kinobroni.service.BookingNotFoundException;
import ru.kinobroni.service.HallConflictException;
import ru.kinobroni.service.HallNotFoundException;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.MovieNotFoundException;
import ru.kinobroni.service.ReportNotFoundException;
import ru.kinobroni.service.ReportNotReadyException;
import ru.kinobroni.service.ReportQueueFullException;
import ru.kinobroni.service.ScreeningConflictException;
import ru.kinobroni.service.ScreeningNotFoundException;

import java.sql.SQLException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.regex.Pattern;

/**
 * Унифицированное тело ошибки административного API.
 *
 * @param status текущее состояние
 * @param message текст сообщения
 */
public record AdminError(int status, String message) {

    private static final Logger LOG = LoggerFactory.getLogger(AdminError.class);

    private static final Pattern SQLSTATE = Pattern.compile("[0-9A-Z]{5}");

    public static AdminError from(Exception error, HttpServletRequest request) {
        if (error instanceof HallNotFoundException
                || error instanceof BookingNotFoundException
                || error instanceof MovieNotFoundException
                || error instanceof ReportNotFoundException
                || error instanceof ScreeningNotFoundException) {
            return new AdminError(404, error.getMessage());
        }
        if (error instanceof AccessDeniedException) {
            return new AdminError(403, "Недостаточно прав для выполнения операции");
        }
        if (error instanceof InputValidationException) {
            return new AdminError(400, error.getMessage());
        }
        if (error instanceof HallConflictException
                || error instanceof ScreeningConflictException
                || error instanceof ReportNotReadyException) {
            return new AdminError(409, error.getMessage());
        }
        if (error instanceof ReportQueueFullException) {
            return new AdminError(503, error.getMessage());
        }
        if (error instanceof HttpMediaTypeNotSupportedException) {
            return new AdminError(415, "Неподдерживаемый тип содержимого запроса");
        }
        if (error instanceof MissingServletRequestParameterException
                || error instanceof MethodArgumentTypeMismatchException
                || error instanceof HttpMessageNotReadableException
                || error instanceof BindException) {
            return new AdminError(400, "Некорректные параметры запроса");
        }
        String operation =
                request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE)
                                instanceof HandlerMethod handler
                        ? handler.getBeanType().getSimpleName()
                                + "."
                                + handler.getMethod().getName()
                        : "admin";
        String sqlstate = sqlstate(error);
        if (sqlstate == null) {
            LOG.error("Ошибка операции {}: {}", operation, error.getClass().getName());
        } else {
            LOG.error("Ошибка БД в операции {}: SQLSTATE={}", operation, sqlstate);
        }
        return new AdminError(500, "Не удалось выполнить операцию, попробуйте позже");
    }

    private static String sqlstate(Throwable error) {
        var visited = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        for (Throwable cause = error;
                cause != null && visited.add(cause);
                cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                String state = sql.getSQLState();
                if (state != null && SQLSTATE.matcher(state).matches()) {
                    return state;
                }
            }
        }
        return null;
    }
}
