package com.taxonomy.portfolio.controller;

import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.workbench.MissingSnapshotArchitecture;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;
import java.util.Objects;

/**
 * RFC 9457 responses for the project portfolio API.
 * Explicit precedence keeps these typed responses ahead of the application's
 * catch-all handler, independently of classpath and module discovery order.
 * The established request-path instance is populated explicitly because
 * Spring Framework 7.1 no longer supplies it automatically.
 */
@RestControllerAdvice(basePackages = "com.taxonomy.portfolio")
@Order(0)
public class PortfolioExceptionHandler {

    @ExceptionHandler(PortfolioException.class)
    public ResponseEntity<ProblemDetail> handlePortfolioException(
            PortfolioException exception, HttpServletRequest request) {
        HttpStatus status = switch (exception.getKind()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case VALIDATION -> HttpStatus.BAD_REQUEST;
            case PAYLOAD_TOO_LARGE -> HttpStatus.PAYLOAD_TOO_LARGE;
            case ANALYSIS_FAILED -> HttpStatus.UNPROCESSABLE_ENTITY;
            case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, exception.getMessage());
        problem.setTitle(switch (exception.getKind()) {
            case NOT_FOUND -> "Portfolio resource not found";
            case CONFLICT -> "Portfolio state conflict";
            case VALIDATION -> "Invalid portfolio request";
            case PAYLOAD_TOO_LARGE -> "AI prompt budget exceeded";
            case ANALYSIS_FAILED -> "Portfolio analysis payload failure";
            case UNAVAILABLE -> "Portfolio analysis capacity unavailable";
        });
        problem.setType(URI.create("urn:taxonomy:portfolio:"
                + exception.getKind().name().toLowerCase()));
        problem.setInstance(URI.create(request.getRequestURI()));
        if (exception.getCode() != null) {
            problem.setProperty("code", exception.getCode());
        }
        if (exception instanceof MissingSnapshotArchitecture empty) {
            var snapshot = empty.snapshot();
            problem.setProperty("projectId", snapshot.projectId());
            problem.setProperty("requirementId", snapshot.requirementId());
            problem.setProperty("snapshotId", snapshot.id());
            problem.setProperty("snapshotStatus", snapshot.status());
            if (empty.repositoryId() != null && snapshot.branchName() != null && snapshot.requirementVersionId() != null) {
                problem.setProperty("repositoryId", empty.repositoryId());
                problem.setProperty("workspaceId", Objects.toString(snapshot.workspaceId(), ""));
                problem.setProperty("branch", snapshot.branchName());
                problem.setProperty("requirementVersionId", snapshot.requirementVersionId());
            }
        }
        return ResponseEntity.status(status).body(problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleMalformedRequest(
            HttpMessageNotReadableException exception, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "The portfolio request body is malformed or contains an unsupported value.");
        problem.setTitle("Invalid portfolio request body");
        problem.setType(URI.create("urn:taxonomy:portfolio:malformed-request"));
        problem.setInstance(URI.create(request.getRequestURI()));
        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(
            DataIntegrityViolationException exception, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "The requested portfolio change violates a uniqueness or reference constraint.");
        problem.setTitle("Portfolio constraint conflict");
        problem.setType(URI.create("urn:taxonomy:portfolio:constraint-conflict"));
        problem.setInstance(URI.create(request.getRequestURI()));
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }
}
