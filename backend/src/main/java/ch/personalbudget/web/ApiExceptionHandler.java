package ch.personalbudget.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/**
 * Errors become JSON problem details. For our own errors "detail" is a short code such as NO_TAX_TABLE,
 * which the frontend translates into German (or any other language).
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail badInput(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> status(ResponseStatusException e) {
        String code = e.getReason() == null ? "" : e.getReason();
        ProblemDetail body = ProblemDetail.forStatusAndDetail(e.getStatusCode(), code);
        if (e instanceof ApiError error && !error.params().isEmpty()) {
            body.setProperty("params", error.params());
        }
        return ResponseEntity.status(e.getStatusCode()).body(body);
    }
}
