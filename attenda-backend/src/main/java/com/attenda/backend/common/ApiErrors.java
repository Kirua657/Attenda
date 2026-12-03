package com.attenda.backend.common;

import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ApiErrors {
    public record ErrorBody(String code, String message, Map<String, String> fieldErrors) {}
    @ExceptionHandler(ApiException.class)
    ResponseEntity<ErrorBody> business(ApiException e) {
        return ResponseEntity.status(e.status).body(new ErrorBody(e.code, e.getMessage(), Map.of()));
    }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorBody> input(Exception e) {
        return ResponseEntity.badRequest().body(new ErrorBody("INVALID_INPUT", "入力内容を確認してください。", Map.of()));
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ErrorBody> integrity(DataIntegrityViolationException e) {
        return ResponseEntity.status(409).body(new ErrorBody("DATA_CONFLICT", "データが競合しました。再取得して確認してください。", Map.of()));
    }
}
