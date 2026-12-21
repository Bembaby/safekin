package dev.safekin.service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
final class ProblemResponses {
    @ExceptionHandler(Failure.class)
    void rejected(Failure problem, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem.write(request, response);
    }

    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        ServletRequestBindingException.class,
        MethodArgumentTypeMismatchException.class,
        org.springframework.web.HttpRequestMethodNotSupportedException.class
    })
    void malformed(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Failure.malformed().write(request, response);
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    void concealed(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Failure.concealed().write(request, response);
    }

    @ExceptionHandler({
        BindException.class,
        HandlerMethodValidationException.class,
        jakarta.validation.ConstraintViolationException.class
    })
    void invalid(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Failure.invalid().write(request, response);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    void conflict(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Failure.conflict().write(request, response);
    }

    @ExceptionHandler({
        TransientDataAccessException.class,
        DataAccessResourceFailureException.class,
        org.springframework.transaction.CannotCreateTransactionException.class
    })
    void busy(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Failure.busy().write(request, response);
    }

    @ExceptionHandler(Exception.class)
    void unavailable(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Failure.internal().write(request, response);
    }
}
