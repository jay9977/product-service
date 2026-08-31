package com.jay.productservice.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jay.productservice.common.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Security failures are raised by filters, which run before the
 * {@code @RestControllerAdvice} can see them. This writes the same ApiError
 * body from inside the filter chain so clients get one consistent shape.
 */
@Component
class ApiErrorWriter {

    private final ObjectMapper objectMapper;

    ApiErrorWriter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String message)
            throws IOException {

        ApiError body = ApiError.of(status.value(), status.getReasonPhrase(), message, request.getRequestURI());

        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
