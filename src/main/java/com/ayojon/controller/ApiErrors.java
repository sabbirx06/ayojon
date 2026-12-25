package com.ayojon.controller;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Turns errors from every controller into the same JSON answer: { "message": "..." }.
 * The page shows this message to the user.
 */
@RestControllerAdvice
public class ApiErrors {

    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    /** Errors that our own code throws on purpose, for example "Event not found." */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> ourOwnError(ResponseStatusException error) {
        String message = error.getReason();
        if (message == null) {
            message = "Request could not be completed.";
        }
        return answer(error.getStatusCode(), message);
    }

    /** A wrong type in the URL, for example categoryId=music when a number is needed. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> wrongType(MethodArgumentTypeMismatchException error) {
        return answer(HttpStatus.BAD_REQUEST, "The value for " + error.getName() + " is not valid.");
    }

    /** The request body is missing or is not valid JSON. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> unreadableBody() {
        return answer(HttpStatus.BAD_REQUEST, "The request could not be read.");
    }

    /** The database refused a row, for example because the event was deleted a moment ago. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> refusedByDatabase(DataIntegrityViolationException error) {
        log.error("The database refused a change", error);
        return answer(HttpStatus.BAD_REQUEST,
                "This could not be saved. The user or event may no longer exist.");
    }

    /** Any other database problem. The details go to the server log, never to the user. */
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> databaseProblem(DataAccessException error) {
        log.error("A database operation failed", error);
        return answer(HttpStatus.INTERNAL_SERVER_ERROR,
                "The database is unavailable right now. Please try again.");
    }

    private static ResponseEntity<Map<String, String>> answer(HttpStatusCode status, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", message));
    }
}
