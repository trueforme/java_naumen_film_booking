package ru.kinobroni.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import ru.kinobroni.service.BookingNotFoundException;
import ru.kinobroni.service.HallConflictException;
import ru.kinobroni.service.HallNotFoundException;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.MovieNotFoundException;
import ru.kinobroni.service.ReportNotFoundException;
import ru.kinobroni.service.ReportNotReadyException;
import ru.kinobroni.service.ScreeningConflictException;
import ru.kinobroni.service.ScreeningNotFoundException;

public record AdminError(int status, String message) {

    private static final Logger LOG = LoggerFactory.getLogger(AdminError.class);

    public static AdminError from(Exception error) {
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
        if (error instanceof HttpMediaTypeNotSupportedException) {
            return new AdminError(415, "Неподдерживаемый тип содержимого запроса");
        }
        if (error instanceof MissingServletRequestParameterException
                || error instanceof MethodArgumentTypeMismatchException
                || error instanceof HttpMessageNotReadableException
                || error instanceof BindException) {
            return new AdminError(400, "Некорректные параметры запроса");
        }
        LOG.error("Ошибка административного запроса: {}", error.getClass().getName());
        return new AdminError(500, "Не удалось выполнить операцию, попробуйте позже");
    }
}
