package com.qms.common.exception;

import com.qms.common.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiResponse<Object>> handleApp(AppException ex, HttpServletRequest req) {
        log.warn("[{}] {}: {}", ex.getErrorCode(), req.getRequestURI(), ex.getMessage());
        return ApiResponse.error(ex.getHttpStatus(), ex.getMessage());
    }

    /**
     * Wrong HTTP method (e.g. DELETE on a record): 405, not 500. Records in
     * this system are never deleted; they are disabled or voided instead.
     */
    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Object>> handleMethod(
            org.springframework.web.HttpRequestMethodNotSupportedException ex) {
        String msg = "DELETE".equalsIgnoreCase(ex.getMethod())
                ? "Records cannot be deleted. Disable (or void) it instead."
                : "Method " + ex.getMethod() + " is not supported here.";
        return ApiResponse.error(HttpStatus.METHOD_NOT_ALLOWED, msg);
    }

    /** Unreadable body (bad JSON, or a value that is not allowed, e.g. a removed enum value): 400, not 500. */
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Object>> handleUnreadable(
            org.springframework.http.converter.HttpMessageNotReadableException ex) {
        Throwable c = ex.getMostSpecificCause();
        if (c instanceof com.fasterxml.jackson.databind.exc.InvalidFormatException ife
                && ife.getTargetType() != null && ife.getTargetType().isEnum()) {
            String field = ife.getPath().isEmpty() ? "value" : ife.getPath().get(ife.getPath().size() - 1).getFieldName();
            return ApiResponse.error(HttpStatus.BAD_REQUEST, "'" + ife.getValue() + "' is not allowed for " + field
                    + ". Allowed: " + java.util.Arrays.toString(ife.getTargetType().getEnumConstants()) + ".");
        }
        return ApiResponse.error(HttpStatus.BAD_REQUEST, "The request body could not be read.");
    }

    /** No endpoint at this path for any method: 404, not 500 (a DELETE gets the no-delete message). */
    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Object>> handleNoResource(
            org.springframework.web.servlet.resource.NoResourceFoundException ex, HttpServletRequest req) {
        if ("DELETE".equalsIgnoreCase(req.getMethod()))
            return ApiResponse.error(HttpStatus.METHOD_NOT_ALLOWED, "Records cannot be deleted. Disable (or void) it instead.");
        return ApiResponse.error(HttpStatus.NOT_FOUND, "Not found: " + req.getRequestURI());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Object>> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fe.getField(), fe.getDefaultMessage());
        }
        return ApiResponse.error(HttpStatus.BAD_REQUEST, "Validation failed", errors);
    }

    // Triggered by @Min/@Max/@NotBlank etc. on @RequestParam / @PathVariable (@Validated controllers)
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Object>> handleConstraintViolation(ConstraintViolationException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getConstraintViolations().forEach(cv -> {
            // Path is like "getAll.size" — keep only the parameter name
            String field = cv.getPropertyPath().toString();
            String paramName = field.contains(".") ? field.substring(field.lastIndexOf('.') + 1) : field;
            errors.putIfAbsent(paramName, cv.getMessage());
        });
        return ApiResponse.error(HttpStatus.BAD_REQUEST, "Invalid request parameters", errors);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Object>> handleMaxUpload(MaxUploadSizeExceededException ex) {
        return ApiResponse.error(HttpStatus.PAYLOAD_TOO_LARGE,
                "File size exceeds the maximum allowed limit (50 MB)");
    }

    /** Sign-in refused: say why, instead of "unexpected error". */
    @ExceptionHandler(org.springframework.security.core.AuthenticationException.class)
    public ResponseEntity<ApiResponse<Object>> handleSignIn(
            org.springframework.security.core.AuthenticationException ex, HttpServletRequest req) {
        if (ex instanceof org.springframework.security.authentication.InternalAuthenticationServiceException) {
            return handleGeneric(ex, req);    // a real fault (e.g. database down), not a wrong password
        }
        log.warn("Sign-in refused on {}: {}", req.getRequestURI(), ex.getMessage());
        if (ex instanceof org.springframework.security.authentication.LockedException) {
            return ApiResponse.error(HttpStatus.FORBIDDEN, "This account is temporarily locked after too many "
                    + "wrong passwords. Try again later or ask an administrator to unlock it.");
        }
        if (ex instanceof org.springframework.security.authentication.DisabledException) {
            return ApiResponse.error(HttpStatus.FORBIDDEN, AppException.accountDisabled().getMessage());
        }
        return ApiResponse.error(HttpStatus.UNAUTHORIZED, "Incorrect username or password.");
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Object>> handleAccessDenied() {
        return ApiResponse.error(HttpStatus.FORBIDDEN, "Access denied");
    }

    // Client disconnected before the response finished flushing (browser refresh,
    // navigation, timeout). Not a server bug — log one line, no stack trace.
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleClientDisconnect(AsyncRequestNotUsableException ex, HttpServletRequest req) {
        log.debug("Client disconnected on {}: {}", req.getRequestURI(), ex.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Object>> handleGeneric(Exception ex, HttpServletRequest req) {
        log.error("Unhandled exception on {}: {}", req.getRequestURI(), ex.getMessage(), ex);
        return ApiResponse.error(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred. Please contact support.");
    }
}
