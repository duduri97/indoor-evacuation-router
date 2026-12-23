package io.github.duduri97.evacuation.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import io.github.duduri97.evacuation.hazard.StaleRevisionException;
import io.github.duduri97.evacuation.routing.UnknownIdException;

@RestControllerAdvice
class ApiErrors extends ResponseEntityExceptionHandler {

	@ExceptionHandler
	ProblemDetail unknownId(UnknownIdException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
	}

	/** Carries the current state, so the client can show it and let the user decide again. */
	@ExceptionHandler
	ProblemDetail staleRevision(StaleRevisionException e) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
		problem.setProperty("currentRevision", e.current().revision());
		problem.setProperty("blockedSpaceIds", e.current().blockedSpaceIds());
		return problem;
	}
}
