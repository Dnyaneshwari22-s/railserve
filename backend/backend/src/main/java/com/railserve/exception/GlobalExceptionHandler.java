package com.railserve.exception;

import java.time.Instant;
import java.util.Map;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps every failure to a consistent JSON body: {timestamp, status, message}. */
@RestControllerAdvice @Slf4j
public class GlobalExceptionHandler {

    @Getter
    public static class ApiException extends RuntimeException {
        private final HttpStatus status;
        public ApiException(HttpStatus status, String message) { super(message); this.status = status; }
        public static ApiException notFound(String m) { return new ApiException(HttpStatus.NOT_FOUND, m); }
        public static ApiException bad(String m) { return new ApiException(HttpStatus.BAD_REQUEST, m); }
        public static ApiException conflict(String m) { return new ApiException(HttpStatus.CONFLICT, m); }
        public static ApiException forbidden(String m) { return new ApiException(HttpStatus.FORBIDDEN, m); }
    }

    private ResponseEntity<Map<String, Object>> body(HttpStatus s, String msg) {
        return ResponseEntity.status(s).body(Map.of("timestamp", Instant.now().toString(), "status", s.value(), "message", msg));
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<?> api(ApiException e) { return body(e.getStatus(), e.getMessage()); }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<?> validation(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
            .map(f -> f.getField() + " " + f.getDefaultMessage()).sorted().reduce((a, b) -> a + "; " + b).orElse("Invalid request");
        return body(HttpStatus.BAD_REQUEST, msg);
    }

    @ExceptionHandler(BadCredentialsException.class)
    ResponseEntity<?> creds(BadCredentialsException e) { return body(HttpStatus.UNAUTHORIZED, "Invalid email or password"); }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<?> denied(AccessDeniedException e) { return body(HttpStatus.FORBIDDEN, "Access denied"); }

    @ExceptionHandler({OptimisticLockingFailureException.class, PessimisticLockingFailureException.class, DataIntegrityViolationException.class})
    ResponseEntity<?> conflict(Exception e) { return body(HttpStatus.CONFLICT, "Conflicting concurrent or duplicate request"); }

    @ExceptionHandler({CannotCreateTransactionException.class, DataAccessResourceFailureException.class})
    ResponseEntity<?> unavailable(Exception e) {
        log.error("Database unavailable or pool exhausted: {}", e.getMessage());
        return body(HttpStatus.SERVICE_UNAVAILABLE, "Service temporarily unavailable, please retry");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> other(Exception e) {
        log.error("Unhandled error", e);
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error");
    }
}
