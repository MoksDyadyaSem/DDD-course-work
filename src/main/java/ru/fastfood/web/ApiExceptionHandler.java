package ru.fastfood.web;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.CannotSerializeTransactionException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import ru.fastfood.config.ClickHouseUnavailableException;
import ru.fastfood.shared.BusinessException;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiErrorResponse> handleBusiness(BusinessException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(new ApiErrorResponse(ex.getCode(), categoryFor(ex), safeMessage(ex.getMessage()), ex.getDetails()));
    }

    @ExceptionHandler({
            MethodArgumentNotValidException.class,
            BindException.class,
            ConstraintViolationException.class,
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ApiErrorResponse> handleValidation(Exception ex) {
        return ResponseEntity.badRequest()
                .body(new ApiErrorResponse("VALIDATION_ERROR", "VALIDATION", "Некорректный запрос", validationDetails(ex)));
    }

    @ExceptionHandler({DataIntegrityViolationException.class})
    public ResponseEntity<ApiErrorResponse> handleConflict(DataIntegrityViolationException ex) {
        log.warn("Data conflict without exposing database details: {}", ex.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiErrorResponse("CONCURRENT_MODIFICATION", "CONFLICT", "Конфликт данных", Map.of()));
    }

    /**
     * Deadlock, lock timeout and serialization failure are expected concurrent
     * conflicts. Subclasses of {@link PessimisticLockingFailureException} are listed
     * explicitly so they are not swallowed by the generic {@link DataAccessException}
     * handler as HTTP 500.
     */
    @ExceptionHandler({
            PessimisticLockingFailureException.class,
            CannotAcquireLockException.class,
            DeadlockLoserDataAccessException.class,
            CannotSerializeTransactionException.class
    })
    public ResponseEntity<ApiErrorResponse> handleLockConflict(PessimisticLockingFailureException ex) {
        log.warn("Concurrent lock conflict: {}", ex.getClass().getSimpleName());
        return concurrentModification();
    }

    @ExceptionHandler(ClickHouseUnavailableException.class)
    public ResponseEntity<ApiErrorResponse> handleAnalytics(ClickHouseUnavailableException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ApiErrorResponse("ANALYTICS_UNAVAILABLE", "ANALYTICS_UNAVAILABLE",
                        "Аналитика временно недоступна", Map.of()));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiErrorResponse> handleDataAccess(DataAccessException ex) {
        log.error("Database access failed: {}", ex.getClass().getSimpleName());
        return internalError();
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<?> handleMissingResource(Exception ex, HttpServletRequest request) {
        if (wantsHtmlPage(request) && !isApiPath(request)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                    .body(NOT_FOUND_HTML);
        }
        return notFound();
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception ex) {
        log.error("Unexpected error: {}", ex.getClass().getSimpleName());
        return internalError();
    }

    private static ResponseEntity<ApiErrorResponse> concurrentModification() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiErrorResponse("CONCURRENT_MODIFICATION", "CONFLICT",
                        "Операция не выполнена из-за одновременного изменения данных. Повторите запрос.", Map.of()));
    }

    private static final String NOT_FOUND_HTML = """
            <!DOCTYPE html>
            <html lang="ru">
            <head>
            <meta charset="UTF-8">
            <link rel="icon" type="image/svg+xml" href="/favicon.svg">
            <title>Страница не найдена</title>
            </head>
            <body>
            <h1>Страница не найдена</h1>
            <p><a href="/">На главную</a></p>
            </body>
            </html>
            """;

    private static ResponseEntity<ApiErrorResponse> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ApiErrorResponse("NOT_FOUND", "NOT_FOUND", "Ресурс не найден", Map.of()));
    }

    private static boolean wantsHtmlPage(HttpServletRequest request) {
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        if (accept == null || accept.isBlank()) {
            return false;
        }
        try {
            for (MediaType mediaType : MediaType.parseMediaTypes(accept)) {
                if ("text".equals(mediaType.getType()) && "html".equals(mediaType.getSubtype())
                        && mediaType.getQualityValue() > 0.0d) {
                    return true;
                }
            }
        } catch (InvalidMediaTypeException ignored) {
            return false;
        }
        return false;
    }

    private static boolean isApiPath(HttpServletRequest request) {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) {
            path = path.substring(context.length());
        }
        return "/api".equals(path) || path.startsWith("/api/");
    }

    private static ResponseEntity<ApiErrorResponse> internalError() {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiErrorResponse("INTERNAL", "INTERNAL", "Внутренняя ошибка", Map.of()));
    }

    private static String categoryFor(BusinessException ex) {
        return switch (ex.getStatus()) {
            case 400 -> "VALIDATION";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 409 -> conflictCode(ex.getCode()) ? "CONFLICT" : "BUSINESS_RULE";
            case 503 -> "ANALYTICS_UNAVAILABLE";
            default -> "INTERNAL";
        };
    }

    private static boolean conflictCode(String code) {
        return "STALE_INVENTORY_COUNT".equals(code) || "CONCURRENT_MODIFICATION".equals(code);
    }

    private static Map<String, Object> validationDetails(Exception ex) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (ex instanceof MethodArgumentNotValidException manv) {
            for (FieldError fieldError : manv.getBindingResult().getFieldErrors()) {
                details.put(fieldError.getField(), fieldError.getDefaultMessage());
            }
        } else if (ex instanceof BindException bind) {
            for (FieldError fieldError : bind.getBindingResult().getFieldErrors()) {
                details.put(fieldError.getField(), fieldError.getDefaultMessage());
            }
        } else if (ex instanceof ConstraintViolationException violation) {
            violation.getConstraintViolations()
                    .forEach(item -> details.put(item.getPropertyPath().toString(), item.getMessage()));
        } else if (ex instanceof MissingServletRequestParameterException missing) {
            details.put(missing.getParameterName(), "required");
        } else if (ex instanceof MethodArgumentTypeMismatchException mismatch) {
            details.put(mismatch.getName(), "invalid");
        }
        return details;
    }

    private static String safeMessage(String message) {
        return message == null || message.isBlank() ? "Ошибка бизнес-правила" : message;
    }

}
