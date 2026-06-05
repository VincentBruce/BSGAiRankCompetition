package com.bsgai.clickhouseops.exception;

import com.bsgai.clickhouseops.common.response.ApiResponse;
import com.bsgai.clickhouseops.config.api.ApiErrorMessageProperties;
import com.bsgai.clickhouseops.dto.ErrorMessage;
import com.bsgai.clickhouseops.dto.ValidationErrorMessage;
import com.bsgai.clickhouseops.dto.ValidationFieldMessage;
import jakarta.validation.ConstraintViolationException;
import java.util.Comparator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final ApiErrorMessageProperties errorMessages;

    public GlobalExceptionHandler(ApiErrorMessageProperties errorMessages) {
        this.errorMessages = errorMessages;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiResponse<Object>> handleMethodArgumentNotValid(MethodArgumentNotValidException exception) {
        List<ValidationFieldMessage> fields = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new ValidationFieldMessage(error.getField(), error.getDefaultMessage()))
                .sorted(Comparator.comparing(ValidationFieldMessage::field))
                .toList();
        return validationError(fields);
    }

    @ExceptionHandler({
            HandlerMethodValidationException.class,
            ConstraintViolationException.class,
            MissingServletRequestParameterException.class,
            MissingRequestHeaderException.class
    })
    ResponseEntity<ApiResponse<Object>> handleValidationException(Exception exception) {
        return validationError(List.of());
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            TypeMismatchException.class
    })
    ResponseEntity<ApiResponse<Object>> handleRequestFormatException(Exception exception) {
        return error(ApiErrorCode.REQUEST_FORMAT_ERROR);
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    ResponseEntity<ApiResponse<Object>> handleNotFound(Exception exception) {
        return error(ApiErrorCode.NOT_FOUND);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiResponse<Object>> handleMethodNotSupported(HttpRequestMethodNotSupportedException exception) {
        return error(ApiErrorCode.METHOD_NOT_SUPPORTED);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiResponse<Object>> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException exception) {
        return error(ApiErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ApiResponse<Object>> handleBusinessException(BusinessException exception) {
        if (exception.returnMessage() != null) {
            return ResponseEntity
                    .status(exception.errorCode().httpStatus())
                    .body(ApiResponse.error(exception.errorCode(), exception.returnMessage()));
        }
        return error(exception.errorCode());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiResponse<Object>> handleUnexpectedException(Exception exception) {
        log.error("Unexpected API exception", exception);
        return error(ApiErrorCode.INTERNAL_ERROR);
    }

    private ResponseEntity<ApiResponse<Object>> validationError(List<ValidationFieldMessage> fields) {
        ApiErrorCode errorCode = ApiErrorCode.VALIDATION_ERROR;
        String message = errorMessages.messageFor(errorCode);
        return ResponseEntity
                .status(errorCode.httpStatus())
                .body(ApiResponse.error(errorCode, new ValidationErrorMessage(message, fields)));
    }

    private ResponseEntity<ApiResponse<Object>> error(ApiErrorCode errorCode) {
        return ResponseEntity
                .status(errorCode.httpStatus())
                .body(ApiResponse.error(errorCode, new ErrorMessage(errorMessages.messageFor(errorCode))));
    }
}
