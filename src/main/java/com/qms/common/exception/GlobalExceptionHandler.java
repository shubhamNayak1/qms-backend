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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    /** A value in the address or form that is missing or not of the right kind: 400 with its name, not 500. */
    @ExceptionHandler(org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Object>> handleWrongKind(
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException ex) {
        Class<?> wanted = ex.getRequiredType();
        String allowed = wanted != null && wanted.isEnum()
                ? " Allowed: " + java.util.Arrays.toString(wanted.getEnumConstants()) + "." : "";
        return ApiResponse.error(HttpStatus.BAD_REQUEST,
                "'" + ex.getValue() + "' is not allowed for " + ex.getName() + "." + allowed);
    }

    @ExceptionHandler(org.springframework.web.bind.ServletRequestBindingException.class)
    public ResponseEntity<ApiResponse<Object>> handleMissing(org.springframework.web.bind.ServletRequestBindingException ex) {
        String name = ex instanceof org.springframework.web.bind.MissingServletRequestParameterException p ? p.getParameterName() : null;
        return ApiResponse.error(HttpStatus.BAD_REQUEST, name != null ? "'" + name + "' is missing." : "The request is not complete.");
    }

    @ExceptionHandler(org.springframework.web.multipart.support.MissingServletRequestPartException.class)
    public ResponseEntity<ApiResponse<Object>> handleMissingPart(
            org.springframework.web.multipart.support.MissingServletRequestPartException ex) {
        return ApiResponse.error(HttpStatus.BAD_REQUEST, "'" + ex.getRequestPartName() + "' is missing.");
    }

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Object>> handleMediaType(org.springframework.web.HttpMediaTypeNotSupportedException ex) {
        return ApiResponse.error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "This kind of content is not accepted here.");
    }

    /** A value our own code refused, or a word that is none of an enum's; anything else stays an unexpected error. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Object>> handleRefusedValue(IllegalArgumentException ex, HttpServletRequest req) {
        String msg = ex.getMessage() == null ? "" : ex.getMessage();
        if (msg.startsWith("No enum constant ")) {
            return ApiResponse.error(HttpStatus.BAD_REQUEST, "'" + msg.substring(msg.lastIndexOf('.') + 1) + "' is not a known value.");
        }
        StackTraceElement[] at = ex.getStackTrace();
        if (at.length > 0 && at[0].getClassName().startsWith("com.qms.") && !msg.isBlank()) {
            return ApiResponse.error(HttpStatus.BAD_REQUEST, msg);
        }
        // A page number below zero, or a page size below one.
        if (at.length > 0 && at[0].getClassName().startsWith("org.springframework.data.domain.")) {
            return ApiResponse.error(HttpStatus.BAD_REQUEST, "The page number or page size is not valid.");
        }
        return handleGeneric(ex, req);
    }

    /** The database refused the change: say what is wrong with it, and keep the details in the log. */
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Object>> handleIntegrity(
            org.springframework.dao.DataIntegrityViolationException ex, HttpServletRequest req) {
        log.error("Change refused by the database on {}: {}", req.getRequestURI(), ex.getMessage(), ex);
        String detail = String.valueOf(ex.getMostSpecificCause().getMessage());
        String state = ex.getMostSpecificCause() instanceof java.sql.SQLException sql ? sql.getSQLState() : null;
        if ("23505".equals(state)) return ApiResponse.error(HttpStatus.CONFLICT, "This already exists, so it was not saved again.");
        if ("23502".equals(state)) {
            Matcher m = NULL_COLUMN.matcher(detail);
            return ApiResponse.error(HttpStatus.BAD_REQUEST,
                    (m.find() ? "'" + m.group(1).replace('_', ' ') + "'" : "A value") + " is required.");
        }
        if ("22001".equals(state)) return ApiResponse.error(HttpStatus.BAD_REQUEST, "One of the texts is too long.");
        return ApiResponse.error(HttpStatus.BAD_REQUEST, "The change does not fit the data it belongs to, so it was not saved.");
    }

    /** A check that ran while the change was being written, e.g. a text that is too long. */
    @ExceptionHandler(org.springframework.transaction.TransactionSystemException.class)
    public ResponseEntity<ApiResponse<Object>> handleCommit(
            org.springframework.transaction.TransactionSystemException ex, HttpServletRequest req) {
        for (Throwable t = ex; t != null; t = t.getCause()) if (t instanceof AppException app) return handleApp(app, req);
        return handleGeneric(ex, req);
    }

    private static final Pattern NULL_COLUMN = Pattern.compile("null value in column \"([^\"]+)\"");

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
        return ApiResponse.error(HttpStatus.BAD_REQUEST, inWords(errors), errors);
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
        return ApiResponse.error(HttpStatus.BAD_REQUEST, inWords(errors), errors);
    }

    /** "Not saved. Title: at most 255 characters. Due date: must not be empty." */
    static String inWords(Map<String, String> errors) {
        if (errors.isEmpty()) return "Not saved. Please check what you entered.";
        StringBuilder out = new StringBuilder("Please correct:");
        errors.forEach((field, why) -> {
            // "steps[0].dueDate" is the due date of step 1; the id at the end of "departmentId" says nothing to a person
            StringBuilder name = new StringBuilder();
            for (String part : field.split("\\.")) {
                Matcher m = Pattern.compile("(\\w+)(?:\\[(\\d+)])?").matcher(part);
                if (!m.matches()) { name.append(name.isEmpty() ? "" : ", ").append(part); continue; }
                String words = m.group(1).replaceAll("(?<=[a-z])Ids?$", "").replaceAll("([a-z0-9])([A-Z])", "$1 $2").toLowerCase(java.util.Locale.ROOT);
                name.append(name.isEmpty() ? "" : ", ").append(words);
                if (m.group(2) != null) name.append(' ').append(Integer.parseInt(m.group(2)) + 1);
            }
            String label = Character.toUpperCase(name.charAt(0)) + name.substring(1);
            String reason = why == null ? "is not valid" : why
                    .replaceFirst("^size must be between 0 and (\\d+)$", "at most $1 characters")
                    .replaceFirst("^size must be between 1 and (\\d+)$", "1 to $1 characters")
                    .replaceFirst("^must not be (blank|null|empty)$", "must be filled in");
            // A message that is a sentence of its own needs no name in front of it.
            boolean sentence = Character.isUpperCase(reason.charAt(0));
            out.append(' ').append(sentence ? reason : label + ": " + reason).append(reason.endsWith(".") ? "" : ".");
        });
        return out.toString();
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
