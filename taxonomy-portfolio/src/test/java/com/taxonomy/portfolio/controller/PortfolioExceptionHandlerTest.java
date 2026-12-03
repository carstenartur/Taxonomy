package com.taxonomy.portfolio.controller;

import com.taxonomy.portfolio.model.PortfolioTypes.ProjectStatus;
import com.taxonomy.portfolio.service.PortfolioException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PortfolioExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new MalformedRequestProbeController())
                .setControllerAdvice(new PortfolioExceptionHandler())
                .build();
    }

    @Test
    void validProjectStatusStillDeserializes() throws Exception {
        mockMvc.perform(post("/portfolio-handler-test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PLANNING\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PLANNING"));
    }

    @Test
    void malformedProjectStatusReturnsBoundedProblemDetail() throws Exception {
        mockMvc.perform(post("/portfolio-handler-test")
                        .queryParam("private", "malformed-private-marker")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DRAFT\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid portfolio request body"))
                .andExpect(jsonPath("$.detail").value(
                        "The portfolio request body is malformed or contains an unsupported value."))
                .andExpect(jsonPath("$.type").value(
                        "urn:taxonomy:portfolio:malformed-request"))
                .andExpect(jsonPath("$.instance").value("/portfolio-handler-test"))
                .andExpect(jsonPath("$.detail", not(containsString("PortfolioTypes"))))
                .andExpect(jsonPath("$.detail", not(containsString("Cannot deserialize"))))
                .andExpect(jsonPath("$.detail", not(containsString("com.taxonomy"))));
    }

    @Test
    void identityConflictRetainsRequestPathWithoutQueryOrPayload() throws Exception {
        mockMvc.perform(get("/taxonomy/portfolio-handler-test/conflict")
                        .contextPath("/taxonomy")
                        .queryParam("private", "foreign-baseline-payload"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().json("""
                        {
                          "type": "urn:taxonomy:portfolio:conflict",
                          "title": "Portfolio state conflict",
                          "status": 409,
                          "detail": "Stored reformulation baseline does not match proposal identity",
                          "instance": "/taxonomy/portfolio-handler-test/conflict"
                        }
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void everyTypedPortfolioFailureHasItsOwnStableProblemContract() {
        PortfolioExceptionHandler handler = new PortfolioExceptionHandler();
        Map<PortfolioException.Kind, ExpectedProblem> contracts = Map.of(
                PortfolioException.Kind.NOT_FOUND,
                new ExpectedProblem(HttpStatus.NOT_FOUND, "Portfolio resource not found"),
                PortfolioException.Kind.CONFLICT,
                new ExpectedProblem(HttpStatus.CONFLICT, "Portfolio state conflict"),
                PortfolioException.Kind.VALIDATION,
                new ExpectedProblem(HttpStatus.BAD_REQUEST, "Invalid portfolio request"),
                PortfolioException.Kind.PAYLOAD_TOO_LARGE,
                new ExpectedProblem(HttpStatus.PAYLOAD_TOO_LARGE, "AI prompt budget exceeded"),
                PortfolioException.Kind.ANALYSIS_FAILED,
                new ExpectedProblem(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "Portfolio analysis payload failure"),
                PortfolioException.Kind.UNAVAILABLE,
                new ExpectedProblem(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Portfolio analysis capacity unavailable"));

        contracts.forEach((kind, expected) -> {
            String detail = "bounded detail for " + kind.name();
            ResponseEntity<ProblemDetail> response = handler.handlePortfolioException(
                    new PortfolioException(kind, detail), new MockHttpServletRequest("GET", "/portfolio-handler-test"));

            assertThat(response.getStatusCode()).isEqualTo(expected.status());
            assertThat(response.getBody()).isNotNull();
            ProblemDetail problem = response.getBody();
            assertThat(problem.getStatus()).isEqualTo(expected.status().value());
            assertThat(problem.getTitle()).isEqualTo(expected.title());
            assertThat(problem.getDetail()).isEqualTo(detail);
            assertThat(problem.getType()).hasToString(
                    "urn:taxonomy:portfolio:" + kind.name().toLowerCase());
        });
    }

    @Test
    void databaseConstraintFailureDoesNotExposePersistenceDiagnostics() throws Exception {
        mockMvc.perform(get("/portfolio-handler-test/constraint")
                        .queryParam("private", "constraint-private-marker"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().json("""
                        {
                          "type": "urn:taxonomy:portfolio:constraint-conflict",
                          "title": "Portfolio constraint conflict",
                          "status": 409,
                          "detail": "The requested portfolio change violates a uniqueness or reference constraint.",
                          "instance": "/portfolio-handler-test/constraint"
                        }
                        """, JsonCompareMode.STRICT));
    }

    private record ExpectedProblem(HttpStatus status, String title) {
    }

    @RestController
    static class MalformedRequestProbeController {

        record ProbeRequest(ProjectStatus status) {
        }

        @PostMapping("/portfolio-handler-test")
        ProbeRequest parse(@RequestBody ProbeRequest request) {
            return request;
        }

        @GetMapping("/portfolio-handler-test/conflict")
        void conflict() {
            throw new PortfolioException(PortfolioException.Kind.CONFLICT,
                    "Stored reformulation baseline does not match proposal identity");
        }

        @GetMapping("/portfolio-handler-test/constraint")
        void constraint() {
            throw new DataIntegrityViolationException("secret table and SQL details");
        }
    }
}
