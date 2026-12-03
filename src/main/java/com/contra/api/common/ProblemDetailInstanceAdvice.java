package com.contra.api.common;

import java.net.URI;

import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Sets "instance" (RFC 9457: the URI of this occurrence of the problem) to the request path on every
 * ProblemDetail response that doesn't set it itself.
 *
 * Spring Framework 7.0 did this by default. 7.1 (with Spring Boot 4.2) no longer does, so error bodies
 * lost the field without any code change here. ProblemDetailContractTest now pins the fields.
 *
 * One place for every error: GlobalExceptionHandler's own handlers and the Spring MVC errors it inherits
 * from ResponseEntityExceptionHandler (validation, malformed JSON, unknown route...).
 */
@RestControllerAdvice
public class ProblemDetailInstanceAdvice implements ResponseBodyAdvice<Object> {

	@Override
	public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
		return true; // the body type is only known at write time (handlers return ResponseEntity<Object> too)
	}

	@Override
	public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
			Class<? extends HttpMessageConverter<?>> selectedConverterType, ServerHttpRequest request,
			ServerHttpResponse response) {
		if (body instanceof ProblemDetail problem && problem.getInstance() == null) {
			problem.setInstance(URI.create(request.getURI().getRawPath()));
		}
		return body;
	}
}
