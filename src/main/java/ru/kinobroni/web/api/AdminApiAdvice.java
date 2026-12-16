package ru.kinobroni.web.api;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import ru.kinobroni.web.AdminError;

/** Преобразует исключения административного API в единый формат ошибок. */
@RestControllerAdvice(basePackageClasses = AdminHallApiController.class)
public class AdminApiAdvice {

    @ExceptionHandler(Exception.class)
    public ResponseEntity<AdminError> handle(Exception exception, HttpServletRequest request) {
        AdminError error = AdminError.from(exception, request);
        return ResponseEntity.status(error.status()).body(error);
    }
}
