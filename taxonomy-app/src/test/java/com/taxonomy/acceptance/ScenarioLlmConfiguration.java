package com.taxonomy.acceptance;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Replaces only the remote HTTP exchange, including in asynchronous Copilot jobs. */
@TestConfiguration(proxyBeanMethods = false)
public class ScenarioLlmConfiguration {
    public static final String URL = "https://scenario.invalid/v1/chat/completions";

    @Bean @Lazy(false)
    ScenarioLlmPlayback scenarioLlmPlayback(RestTemplate restTemplate, org.springframework.core.env.Environment environment) throws Exception {
        var playback = environment.getProperty("scenario.reformulation", Boolean.class, false)
                ? new ScenarioLlmPlayback(ReformulationScenarioCorpus.scenario(environment.getProperty("scenario.reformulation-case", "flood"))) : ScenarioLlmPlayback.flood();
        if (environment.getProperty("scenario.compact-playback", Boolean.class, false)) playback.recordCompactCalls();
        var mapper = new ObjectMapper();
        var server = MockRestServiceServer.bindTo(restTemplate).build(new ScenarioRequestExpectationManager());
        server.expect(ExpectedCount.manyTimes(), request -> { }).andRespond(request -> {
            if (!request.getURI().toString().equals(URL) || request.getMethod() != HttpMethod.POST) {
                playback.reject("Unexpected remote request; no network fallback permitted");
            }
            var body = mapper.readTree(((MockClientHttpRequest) request).getBodyAsString());
            if (!body.path("model").asText().equals("scenario-fixture")
                    || body.path("messages").size() != 1
                    || !body.at("/messages/0/role").asText().equals("user")) {
                playback.reject("Unexpected OpenAI-compatible request envelope");
            }
            String prompt = body.at("/messages/0/content").asText();
            String schema = body.at("/response_format/json_schema/name").asText("");
            if (ScenarioFunctionalDesignPlayback.accepts(prompt, schema)) {
                try { ScenarioFunctionalDesignPlayback.validateWire(body); }
                catch (IllegalArgumentException ex) { playback.reject(ex.getMessage()); }
            }
            return withSuccess(playback.respond(prompt, schema),
                    MediaType.APPLICATION_JSON).createResponse(request);
        });
        return playback;
    }
}
