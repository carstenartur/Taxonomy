package com.taxonomy;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.awaitility.Awaitility;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.openqa.selenium.support.ui.ExpectedCondition;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Complete real-browser acceptance for one AI-assisted requirement session.
 *
 * <p>The test uses the packaged application, PostgreSQL, the real browser UI
 * and the deterministic mock LLM. It does not inject result HTML or fabricate
 * successful terminal data. Explicit {@code -Ptest-local} runs the same complete
 * scenario against real Spring/HSQLDB and the repository's local browser adapter.
 * The injected faults are limited to public browser
 * API boundaries and prove cancellation, reconnecting and consolidated failure
 * presentation around real persisted operations.</p>
 */
@Tag("ui-acceptance")
@Tag("browser")
@Tag("ci-app-shard-browser")
class CompleteCopilotSessionIT {

    private static final String ADMIN_PASSWORD = "Complete-Copilot-Session-2026!";
    private static final Duration UI_WAIT_TIMEOUT = Duration.ofMinutes(5);
    private static final String REQUIREMENT_SENTENCE =
            "Provide traceable resilient command communication with auditable architecture decisions.";

    private static Network network;
    @SuppressWarnings("rawtypes")
    private static PostgreSQLContainer database;
    private static GenericContainer<?> application;
    private static ContainerTestUtils.BrowserSession browserSession;
    private static com.taxonomy.testsupport.BrowserSession localBrowserSession;
    private static ConfigurableApplicationContext localApplication;
    @TempDir private static Path localData;
    private static String browserOrigin;
    private static RemoteWebDriver driver;
    private static WebDriverWait wait;

    @BeforeAll
    static void startPersistentApplicationAndBrowser() throws Exception {
        boolean localRuntime = switch (System.getProperty("taxonomy.test.browser", "")) {
            case "local" -> true;
            case "", "container" -> false;
            default -> throw new IllegalArgumentException("Expected taxonomy.test.browser=local or container");
        };
        if (localRuntime) {
            startLocalApplication();
            int port = localApplication.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            localBrowserSession = com.taxonomy.testsupport.BrowserSession.open(port,
                    Path.of("target", "complete-copilot-session-evidence", "downloads"));
            browserOrigin = localBrowserSession.origin();
            driver = localBrowserSession.driver();
        } else {
            startContainerApplicationAndBrowser();
        }
        driver.manage().window().setSize(new Dimension(1440, 1000));
        wait = new WebDriverWait(driver, UI_WAIT_TIMEOUT);
        login();
    }

    private static void startContainerApplicationAndBrowser() {
        network = Network.newNetwork();
        database = ContainerTestUtils.postgresContainer(network);
        database.start();

        application = ContainerTestUtils.postgresAppContainer(network)
                .withEnv("TAXONOMY_ADMIN_PASSWORD", ADMIN_PASSWORD)
                .withEnv("TAXONOMY_REQUIRE_PASSWORD_CHANGE", "false")
                .withEnv("TAXONOMY_EMBEDDING_ENABLED", "false")
                .withEnv("TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD", "false")
                .withEnv("TAXONOMY_INIT_ASYNC", "true")
                .withEnv("TAXONOMY_THYMELEAF_CACHE", "false")
                .withEnv("TAXONOMY_AI_MAX_ARCHITECTURE_NODES", "100")
                .withEnv("LLM_MOCK", "true")
                .withStartupTimeout(Duration.ofMinutes(5));
        application.start();

        browserSession = ContainerTestUtils.startBrowser(network);
        browserOrigin = ContainerTestUtils.APP_ORIGIN;
        driver = browserSession.driver();
    }

    private static void startLocalApplication() throws IOException {
        Path data = Files.createDirectories(localData.resolve("application"));
        localApplication = new SpringApplicationBuilder(TaxonomyApplication.class).run(
                "--server.port=0", "--spring.profiles.active=hsqldb",
                "--spring.datasource.url=jdbc:hsqldb:file:" + data.resolve("db").toAbsolutePath() + ";shutdown=true",
                "--spring.datasource.username=SA", "--spring.datasource.password=",
                "--spring.datasource.driver-class-name=org.hsqldb.jdbc.JDBCDriver",
                "--spring.jpa.hibernate.ddl-auto=update",
                "--spring.jpa.properties.hibernate.search.backend.directory.type=local-heap",
                "--taxonomy.admin-password=" + ADMIN_PASSWORD,
                "--taxonomy.security.require-password-change=false",
                "--embedding.enabled=false", "--embedding.allow-download=false",
                "--taxonomy.init.async=true", "--spring.thymeleaf.cache=false",
                "--taxonomy.ai.max-architecture-nodes=100", "--llm.mock=true");
        URI origin = URI.create("http://127.0.0.1:"
                + localApplication.getEnvironment().getRequiredProperty("local.server.port"));
        String authorization = "Basic " + Base64.getEncoder().encodeToString(
                ("admin:" + ADMIN_PASSWORD).getBytes(StandardCharsets.UTF_8));
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            Awaitility.await("Complete Copilot application readiness and asynchronous taxonomy initialization")
                    .atMost(UI_WAIT_TIMEOUT).pollInterval(Duration.ofSeconds(1)).untilAsserted(() -> {
                        var health = client.send(HttpRequest.newBuilder(origin.resolve("/actuator/health/readiness"))
                                .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
                        assertThat(health.statusCode()).as("Actual application readiness endpoint").isEqualTo(200);
                        var startup = client.send(HttpRequest.newBuilder(origin.resolve("/api/status/startup"))
                                .header("Authorization", authorization).timeout(Duration.ofSeconds(5)).GET().build(),
                                HttpResponse.BodyHandlers.ofString());
                        assertThat(startup.statusCode()).as("Actual authenticated startup endpoint").isEqualTo(200);
                        assertThat(json.readTree(startup.body()).path("initialized").asBoolean())
                                .as("INIT_ASYNC must finish before browser actions").isTrue();
                    });
        }
    }

    @AfterAll
    static void stopPersistentApplicationAndBrowser() throws Exception {
        // Local cleanup must not initialize ContainerTestUtils and its packaged image.
        Exception failure = null;
        for (AutoCloseable resource : new AutoCloseable[]{localBrowserSession, browserSession,
                localApplication, application, database, network}) {
            if (resource == null) continue;
            try { resource.close(); }
            catch (Exception exception) {
                if (failure == null) failure = exception; else failure.addSuppressed(exception);
            }
        }
        if (failure != null) throw failure;
    }

    @Test
    void completeSessionSupportsCancelReconnectReloadResultsAndEquivalentExports() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String projectKey = "P-SESSION-" + suffix;
        String requirementKey = "REQ-SESSION-" + suffix;

        open("/projects?lang=en", By.id("portfolioMain"));
        createProject(projectKey);
        createRequirement(requirementKey, REQUIREMENT_SENTENCE);
        long projectId = selectedProjectId();
        long requirementId = requirementId(requirementKey);

        open("/projects/" + projectId + "/requirements/" + requirementId + "?lang=en",
                By.id("requirementMain"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("requirementCopilotCard")));
        wait.until(ExpectedConditions.elementToBeClickable(By.id("copilotRun")));

        assertCopilotControlsAreAccessibleAndInventoried();
        String cancelledOperation = cancelFirstExhaustiveRunThroughVisibleControl();

        installSingleTransientStatusFailure();
        String successfulOperation = startForcedExhaustiveRun(cancelledOperation);
        wait.until(attributeEquals(By.id("copilotOperation"),
                "data-operation-status", "RECONNECTING"));
        assertThat(driver.findElement(By.id("copilotReconnectMessage")).getText())
                .containsIgnoringCase("Reconnect");
        assertThat(driver.findElement(By.id("copilotError")).isDisplayed()).isFalse();

        driver.navigate().refresh();
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("requirementCopilotCard")));
        wait.until(attributeEquals(By.id("copilotOperation"),
                "data-operation-id", successfulOperation));
        wait.until(browser -> {
            String status = browser.findElement(By.id("copilotOperation"))
                    .getAttribute("data-operation-status");
            return "SUCCESS".equals(status) || "PARTIAL".equals(status);
        });

        openSelectedSnapshotThroughVisibleAnalysisControls(projectId);
        exerciseRequirementWorkspaceControls();
        assertSessionControlsAreNotObscuredWhenFocused();
        Map<String, ExportEvidence> exports = exerciseAndReadAllDecisionReportExports(projectId);
        assertEquivalentExportSemantics(exports, requirementKey, REQUIREMENT_SENTENCE);
        assertResponsiveAndKeyboardReachable();
        assertOneConsolidatedProviderFailure();
    }

    private static String cancelFirstExhaustiveRunThroughVisibleControl() {
        selectProfile("EXHAUSTIVE");
        setChecked("copilotForce", true);
        javascript().executeScript("""
                const original = window.TaxonomyCopilotApi.start.bind(window.TaxonomyCopilotApi);
                window.TaxonomyCopilotApi.start = async function(projectId, requirementId, request) {
                    const operation = await original(projectId, requirementId, request);
                    window.TaxonomyCopilotApi.start = original;
                    setTimeout(function() {
                        const cancel = document.getElementById('copilotCancel');
                        if (cancel && !cancel.disabled) cancel.click();
                    }, 0);
                    return operation;
                };
                """);
        click(By.id("copilotRun"));

        wait.until(browser -> {
            WebElement surface = browser.findElement(By.id("copilotOperation"));
            String id = surface.getAttribute("data-operation-id");
            return id != null && !id.isBlank();
        });
        String operationId = driver.findElement(By.id("copilotOperation"))
                .getAttribute("data-operation-id");
        wait.until(attributeEquals(By.id("copilotOperation"),
                "data-operation-status", "CANCELLED"));
        assertThat(driver.findElement(By.id("copilotOperationMessage")).getText())
                .containsIgnoringCase("cancel");
        assertThat(driver.findElement(By.id("copilotRun")).isEnabled()).isTrue();
        return operationId;
    }

    private static String startForcedExhaustiveRun(String previousOperationId) {
        wait.until(ExpectedConditions.elementToBeClickable(By.id("copilotRun")));
        selectProfile("EXHAUSTIVE");
        setChecked("copilotForce", true);
        click(By.id("copilotRun"));
        wait.until(browser -> {
            String id = browser.findElement(By.id("copilotOperation"))
                    .getAttribute("data-operation-id");
            return id != null && !id.isBlank() && !id.equals(previousOperationId);
        });
        return driver.findElement(By.id("copilotOperation"))
                .getAttribute("data-operation-id");
    }

    private static void installSingleTransientStatusFailure() {
        javascript().executeScript("""
                window.__taxonomyOriginalCopilotGet = window.TaxonomyCopilotApi.get.bind(window.TaxonomyCopilotApi);
                window.__taxonomyTransientPollFailures = 0;
                window.TaxonomyCopilotApi.get = async function(projectId, operationId) {
                    if (window.__taxonomyTransientPollFailures++ === 0) {
                        throw new Error('Simulated transient status transport failure');
                    }
                    return window.__taxonomyOriginalCopilotGet(projectId, operationId);
                };
                """);
    }

    private static void openSelectedSnapshotThroughVisibleAnalysisControls(long projectId) {
        // The selected immutable result must be the visible destination of
        // terminal Copilot navigation; no compensating tab or snapshot click.
        wait.until(browser -> browser.getCurrentUrl().contains("snapshot="));
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("analyses-tab")));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(
                By.cssSelector(".portfolio-busy:not(.d-none)")));
        wait.until(attributeEquals(By.id("analyses-tab"),
                "aria-selected", "true"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.id("snapshotResultOverview")));
        wait.until(browser -> browser.findElements(
                By.cssSelector("[data-decision-report-format]")).size() == 1);

        assertThat(driver.findElements(By.cssSelector(
                "#snapshotList [data-snapshot-id].active[aria-current='true']")))
                .hasSize(1);
        assertThat(driver.findElements(By.cssSelector(
                "#snapshotResultOverview .portfolio-result-kpi")))
                .hasSize(6);

        WebElement selectedSnapshot = driver.findElement(By.cssSelector(
                "#snapshotList [data-snapshot-id].active[aria-current='true']"));
        String selectedSnapshotId = selectedSnapshot.getAttribute("data-snapshot-id");
        String workbenchHref = driver.findElement(By.cssSelector(
                "#snapshotResultOverview a[href*='/architecture/workbench']"))
                .getAttribute("href");
        assertThat(workbenchHref)
                .contains("/architecture/workbench")
                .contains("projectId=" + projectId)
                .contains("snapshotId=" + selectedSnapshotId);

        String visibleResult = driver.findElement(By.id("snapshotDetail")).getText();
        assertThat(visibleResult)
                .contains("Copilot result overview")
                .contains("Obligation assessment")
                .contains("No obligations were evaluated; this is not a completeness claim.")
                .contains("Mean relevance")
                .contains("Recorded evidence scope: RETAINED_ANALYSIS · INCOMPLETE")
                .contains("Candidate ranking and mean relevance use only retained effective relevance scores.")
                .contains("Assessment matches")
                .contains("Detected patterns")
                .contains("Recommendation")
                .doesNotContain("missingRelations")
                .doesNotContain("businessText");

        assertThat(driver.findElement(By.id("gapResultSection")).getText())
                .contains("compatibility")
                .contains("No obligations were evaluated")
                .doesNotContain("Open compatibility checks");
        assertThat(driver.findElements(By.cssSelector("#gapResultSection .text-bg-success")))
                .isEmpty();

        List<WebElement> findingDetails = driver.findElements(
                By.cssSelector("#snapshotDetail details.portfolio-finding-details"));
        assertThat(findingDetails).isNotEmpty();
        assertThat(findingDetails).allSatisfy(detail ->
                assertThat(detail.getAttribute("open")).isNull());
        assertRetainedRecommendationDetails(projectId, selectedSnapshotId);
        assertThat(driver.findElement(By.id("technicalSnapshotData"))
                .getAttribute("open")).isNull();

        if (Boolean.getBoolean("generateScreenshots")) {
            saveCompleteCopilotRunResultScreenshot();
        }
    }

    @SuppressWarnings("unchecked")
    private static void assertRetainedRecommendationDetails(long projectId, String snapshotId) {
        Map<String, Object> evidence = (Map<String, Object>) javascript().executeAsyncScript("""
                const projectId = arguments[0], snapshotId = arguments[1];
                const done = arguments[arguments.length - 1];
                window.TaxonomyPortfolioApi.getSnapshot(projectId, snapshotId).then(detail => {
                    const copilot = detail.analysis?.copilot;
                    done({snapshotId: String(detail.summary?.id), schemaVersion: copilot?.schemaVersion,
                        profileId: copilot?.gaps?.profileId, judgments: copilot?.gaps?.judgments,
                        recommendation: copilot?.recommendation,
                        rendered: [...document.querySelectorAll('#recommendationResultSection details.portfolio-finding-details')]
                            .map(disclosure => ({summary: disclosure.querySelector('summary').textContent.trim(),
                                open: disclosure.open,
                                rows: [...disclosure.querySelectorAll('tbody tr')]
                                    .map(row => [...row.querySelectorAll('td')].map(cell => cell.textContent))}))});
                }).catch(error => done({error: String(error && error.stack || error)}));
                """, projectId, snapshotId);
        assertThat(evidence).doesNotContainKey("error");
        assertThat(evidence.get("snapshotId")).isEqualTo(snapshotId);
        assertThat(((Number) evidence.get("schemaVersion")).intValue()).isEqualTo(2);
        assertThat(evidence.get("profileId")).isEqualTo("compatibility");
        assertThat((List<?>) evidence.get("judgments")).isEmpty();
        Map<String, Object> recommendation = (Map<String, Object>) evidence.get("recommendation");
        assertThat((List<?>) recommendation.get("suggestedRelations"))
                .as("Retained analysis must not fabricate new relationship suggestions").isEmpty();
        var categories = new LinkedHashMap<String, String>();
        categories.put("matchedElements", "Assessment matches");
        categories.put("acceptedElements", "Elements in the selected model");
        categories.put("proposedElements", "Proposed elements");
        List<Map<String, Object>> expected = new ArrayList<>();
        for (var category : categories.entrySet()) {
            assertThat(recommendation.get(category.getKey())).isInstanceOf(List.class);
            List<Map<String, Object>> elements = (List<Map<String, Object>>) recommendation.get(category.getKey());
            if (elements.isEmpty()) continue;
            var rows = elements.stream().map(element -> List.of(
                    retainedFindingText(element.get("nodeCode")), retainedFindingText(element.get("title")),
                    retainedFindingText(element.get("taxonomyRoot")), retainedFindingText(element.get("reasoning")))).toList();
            expected.add(Map.of("summary", category.getValue() + " " + elements.size(), "open", false, "rows", rows));
        }
        assertThat(expected).as("The selected frozen report contains actual element evidence to inspect").isNotEmpty();
        assertThat(evidence.get("rendered"))
                .as("Closed details must show exactly the selected snapshot's retained categories and evidence")
                .isEqualTo(expected);
    }

    private static String retainedFindingText(Object value) {
        return value == null || "".equals(value) ? "—" : String.valueOf(value);
    }

    private static void saveCompleteCopilotRunResultScreenshot() {
        Dimension previousSize = driver.manage().window().getSize();
        Boolean settingsWereOpen = false;
        try {
            driver.manage().window().setSize(new Dimension(2200, 1600));
            settingsWereOpen = (Boolean) javascript().executeScript("""
                    const settings = document.getElementById('copilotRunSettings');
                    const wasOpen = Boolean(settings && settings.open);
                    if (settings) settings.open = false;
                    document.querySelectorAll('#snapshotDetail details[open]')
                        .forEach(detail => { detail.open = false; });
                    return wasOpen;
                    """);
            wait.until(attributeEquals(By.id("analyses-tab"),
                    "aria-selected", "true"));
            wait.until(ExpectedConditions.visibilityOfElementLocated(
                    By.id("snapshotDetail")));
            wait.until(browser -> {
                Number height = (Number) javascript().executeScript(
                        "return document.getElementById('snapshotDetail')"
                                + ".getBoundingClientRect().height");
                return height.doubleValue() > 100.0;
            });
            javascript().executeScript("""
                    document.getElementById('snapshotDetail')
                        .scrollIntoView({block:'start', inline:'nearest', behavior:'instant'});
                    """);
            new WebDriverWait(driver, Duration.ofSeconds(20))
                    .withMessage("The captured viewport must show the selected snapshot, result overview and decision-report action")
                    .until(browser -> Boolean.TRUE.equals(javascript().executeScript("""
                            const detail = document.getElementById('snapshotDetail');
                            return [detail.querySelector('h2'),
                                document.getElementById('snapshotResultOverview'),
                                detail.querySelector('[data-decision-report-format]')].every(control => {
                                if (!control) return false;
                                const bounds = control.getBoundingClientRect();
                                const x = bounds.left + bounds.width / 2;
                                const y = bounds.top + bounds.height / 2;
                                return bounds.width > 0 && bounds.height > 0
                                    && bounds.left >= 0 && bounds.top >= 0
                                    && bounds.right <= innerWidth && bounds.bottom <= innerHeight
                                    && control.contains(document.elementFromPoint(x, y));
                            });
                            """)));

            Path module = Path.of(System.getProperty("project.basedir", "."))
                    .toAbsolutePath()
                    .normalize();
            Path repository = module.getParent() == null ? module : module.getParent();
            String configured = System.getenv("TAXONOMY_DOCS_IMAGE_DIR");
            if (configured == null || configured.isBlank()) configured = System.getProperty("taxonomy.docs.image.dir");
            Path outputDirectory = configured == null || configured.isBlank()
                    ? repository.resolve("docs/images") : Path.of(configured);
            Path output = outputDirectory.resolve("72-complete-copilot-run-result.png");
            Files.createDirectories(output.getParent());
            File screenshot = ((TakesScreenshot) driver)
                    .getScreenshotAs(OutputType.FILE);
            Files.copy(screenshot.toPath(), output,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            throw new AssertionError(
                    "Could not save the complete Copilot result screenshot", exception);
        } finally {
            Boolean restoreOpen = settingsWereOpen;
            try {
                javascript().executeScript("""
                        const settings = document.getElementById('copilotRunSettings');
                        if (settings) settings.open = arguments[0];
                        """, restoreOpen);
            } catch (RuntimeException ignoredDuringNavigation) {
                // The owning test remains authoritative if the page navigated meanwhile.
            }
            driver.manage().window().setSize(previousSize);
        }
    }

    private static void exerciseRequirementWorkspaceControls() {
        for (String tabId : List.of(
                "text-tab", "versions-tab", "analyses-tab",
                "architecture-tab", "decisions-tab", "solutions-tab")) {
            click(By.id(tabId));
            WebElement tab = driver.findElement(By.id(tabId));
            String target = tab.getAttribute("data-bs-target");
            wait.until(attributeEquals(By.id(tabId), "aria-selected", "true"));
            WebElement panel = wait.until(ExpectedConditions.visibilityOfElementLocated(
                    By.cssSelector(target)));
            assertThat(tab.getAttribute("aria-selected"))
                    .as("selected state for %s", tabId)
                    .isEqualTo("true");
            assertThat(panel.isDisplayed())
                    .as("visible panel for %s", tabId)
                    .isTrue();
        }

        click(By.id("newVersionButton"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("newVersionModal")));
        WebElement close = driver.findElement(By.cssSelector("#newVersionModal .btn-close"));
        assertThat(close.getAccessibleName()).isNotBlank();
        close.click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("newVersionModal")));

        click(By.id("analyses-tab"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("snapshotDetail")));
    }

    private static Map<String, ExportEvidence> exerciseAndReadAllDecisionReportExports(long projectId) {
        javascript().executeScript("""
                window.__taxonomyExportEvents = [];
                document.addEventListener('taxonomy:export-operation-state', function(event) {
                    window.__taxonomyExportEvents.push(event.detail);
                });
                """);

        for (String format : List.of("docx", "html", "json")) {
            click(By.cssSelector("[data-decision-report-format='docx']"));
            wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector(".decision-export-dialog")));
            // The visible dialog loads renderer capabilities and the saved scope asynchronously.
            wait.until(ExpectedConditions.elementToBeClickable(By.cssSelector(".decision-export-dialog [type='submit']")));
            new Select(driver.findElement(By.cssSelector(".decision-export-dialog [name='format']"))).selectByValue(format);
            click(By.cssSelector(".decision-export-dialog [type='submit']"));
            wait.until(browser -> {
                List<WebElement> surfaces = browser.findElements(By.id("requirementExportOperation"));
                if (surfaces.isEmpty()) return false;
                WebElement surface = surfaces.getFirst();
                return "SUCCESS".equals(surface.getAttribute("data-operation-status"))
                        && surface.getText().toLowerCase(Locale.ROOT).contains(format);
            });
            WebElement control = driver.findElement(
                    By.cssSelector("[data-decision-report-format='docx']"));
            assertThat(control.getAttribute("data-session-test-outcome")).isEqualTo("export");
        }

        @SuppressWarnings("unchecked")
        Map<String, Map<String, Object>> raw = (Map<String, Map<String, Object>>) driver.executeAsyncScript("""
                const projectId = arguments[0];
                const done = arguments[arguments.length - 1];
                const selected = document.querySelector('#snapshotList [data-snapshot-id].active')
                    || document.querySelector('#snapshotList [data-snapshot-id]');
                const snapshotId = new URL(window.location.href).searchParams.get('snapshot')
                    || selected?.dataset.snapshotId;
                function bytesToBase64(bytes) {
                    let binary = '';
                    const block = 0x8000;
                    for (let index = 0; index < bytes.length; index += block) {
                        binary += String.fromCharCode(...bytes.subarray(index, index + block));
                    }
                    return btoa(binary);
                }
                (async function() {
                    if (!snapshotId) throw new Error('No selected snapshot identity');
                    const result = {};
                    for (const format of ['docx', 'html', 'json']) {
                        const response = await window.TaxonomyPortfolioApi.downloadDecisionReport(
                            projectId, snapshotId, format, 'en');
                        const bytes = new Uint8Array(await response.arrayBuffer());
                        result[format] = {
                            status: response.status,
                            contentType: response.headers.get('Content-Type') || '',
                            disposition: response.headers.get('Content-Disposition') || '',
                            byteLength: bytes.length,
                            base64: bytesToBase64(bytes)
                        };
                    }
                    done(result);
                }()).catch(error => done({ error: { message: String(error && error.stack || error) } }));
                """, projectId);

        assertThat(raw).doesNotContainKey("error");
        Map<String, ExportEvidence> result = new LinkedHashMap<>();
        raw.forEach((format, values) -> result.put(format, new ExportEvidence(
                ((Number) values.get("status")).intValue(),
                String.valueOf(values.get("contentType")),
                String.valueOf(values.get("disposition")),
                ((Number) values.get("byteLength")).intValue(),
                Base64.getDecoder().decode(String.valueOf(values.get("base64"))))));
        return result;
    }

    private static void assertEquivalentExportSemantics(Map<String, ExportEvidence> exports,
                                                         String requirementKey,
                                                         String requirementText) {
        assertThat(exports).containsKeys("docx", "html", "json");
        exports.forEach((format, evidence) -> {
            assertThat(evidence.status()).as(format + " HTTP status").isEqualTo(200);
            assertThat(evidence.byteLength()).as(format + " bytes").isGreaterThan(0);
            assertThat(evidence.disposition()).as(format + " filename")
                    .containsIgnoringCase("filename");
        });

        String marker = requirementText.substring(0, 24);
        ExportEvidence json = exports.get("json");
        assertThat(json.contentType()).containsIgnoringCase("application/json");
        String jsonText = new String(json.bytes(), StandardCharsets.UTF_8);
        assertThat(jsonText).startsWith("{").contains(marker);

        ExportEvidence html = exports.get("html");
        assertThat(html.contentType()).containsIgnoringCase("text/html");
        String htmlText = new String(html.bytes(), StandardCharsets.UTF_8);
        assertThat(htmlText).containsIgnoringCase("<html").contains(marker);

        ExportEvidence docx = exports.get("docx");
        assertThat(docx.contentType()).containsAnyOf(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/octet-stream");
        Map<String, byte[]> entries = unzip(docx.bytes());
        assertThat(entries).containsKeys("[Content_Types].xml", "word/document.xml");
        String documentText = normalizeXmlText(entries.get("word/document.xml"));
        assertThat(documentText).contains(marker);

        assertThat(requirementKey).isNotBlank();
    }

    private static void assertCopilotControlsAreAccessibleAndInventoried() {
        List<WebElement> controls = driver.findElements(By.cssSelector(
                "#requirementCopilotCard button, #requirementCopilotCard select, #requirementCopilotCard input"));
        assertThat(controls).isNotEmpty();
        for (WebElement control : controls) {
            if (!control.isDisplayed()) continue;
            assertThat(control.getAccessibleName())
                    .as("accessible name for #%s", control.getAttribute("id"))
                    .isNotBlank();
            assertThat(control.getAttribute("data-session-control"))
                    .as("control inventory for #%s", control.getAttribute("id"))
                    .isNotBlank();
            assertThat(control.getAttribute("data-session-test-outcome"))
                    .as("test outcome for #%s", control.getAttribute("id"))
                    .isIn("toggle", "operation", "cancel");
        }
    }

    private static void assertSessionControlsAreNotObscuredWhenFocused() {
        List<WebElement> controls = driver.findElements(By.cssSelector("[data-session-control]"));
        for (WebElement control : controls) {
            if (!control.isDisplayed() || !control.isEnabled()) continue;
            // Bootstrap enables smooth scrolling. Measure the final position, not an animation frame.
            Boolean unobscured = (Boolean) javascript().executeScript("""
                    const element = arguments[0];
                    element.focus({preventScroll: true});
                    element.scrollIntoView({behavior:'instant',block:'center',inline:'nearest'});
                    const rect = element.getBoundingClientRect();
                    const hit = document.elementFromPoint(
                        rect.left + rect.width / 2,
                        rect.top + rect.height / 2);
                    return document.activeElement === element
                        && (hit === element || element.contains(hit));
                    """, control);
            assertThat(unobscured)
                    .as("session control %s is actionable when focused",
                            control.getAttribute("data-session-control"))
                    .isTrue();
        }
    }

    private static void assertResponsiveAndKeyboardReachable() {
        driver.manage().window().setSize(new Dimension(390, 844));
        Number overflow = (Number) javascript().executeScript(
                "return Math.max(0, document.documentElement.scrollWidth-document.documentElement.clientWidth)");
        assertThat(overflow.longValue()).isLessThanOrEqualTo(2L);

        driver.manage().window().setSize(new Dimension(1440, 1000));
        click(By.id("copilotProfile"));
        driver.findElement(By.id("copilotProfile"))
                .sendKeys(org.openqa.selenium.Keys.TAB);
        String activeId = String.valueOf(javascript().executeScript(
                "return document.activeElement && document.activeElement.id"));
        assertThat(activeId).isNotBlank().isNotEqualTo("null");
    }

    private static void assertOneConsolidatedProviderFailure() {
        String oversizedText = "€".repeat(90_000);

        click(By.id("newVersionButton"));
        WebElement modal = wait.until(
                ExpectedConditions.visibilityOfElementLocated(By.id("newVersionModal")));
        WebElement textField = modal.findElement(By.id("versionText"));
        javascript().executeScript("""
                const field = arguments[0];
                field.value = arguments[1];
                field.dispatchEvent(new Event('input', { bubbles: true }));
                field.dispatchEvent(new Event('change', { bubbles: true }));
                """, textField, oversizedText);
        fill(modal, "changeReason", "Exercise the real prompt-budget rejection contract.");
        modal.findElement(By.cssSelector("button[type='submit']")).click();
        chooseIntakeAction("newVersionModal", "CHANGE");
        modal.findElement(By.cssSelector("button[type='submit']")).click();
        waitForModalClosed("newVersionModal");
        wait.until(textPresent(By.id("detailInfo"), "immutable version"));
        wait.until(browser -> ((Number) javascript().executeScript(
                "return (document.getElementById('currentText')?.textContent || '').length"))
                .intValue() == oversizedText.length());
        wait.until(ExpectedConditions.elementToBeClickable(By.id("copilotRun")));

        String previousOperationId = driver.findElement(By.id("copilotOperation"))
                .getAttribute("data-operation-id");
        setChecked("copilotForce", true);
        click(By.id("copilotRun"));
        wait.until(browser -> {
            String current = browser.findElement(By.id("copilotOperation"))
                    .getAttribute("data-operation-id");
            return current != null && !current.isBlank()
                    && !current.equals(previousOperationId);
        });
        wait.until(attributeEquals(By.id("copilotOperation"),
                "data-operation-status", "FAILED"));

        WebElement operation = driver.findElement(By.id("copilotOperation"));
        assertThat(operation.getAttribute("role")).isEqualTo("alert");
        assertThat(driver.findElement(By.id("copilotOperationMessage")).getText())
                .contains("PROMPT_BUDGET_EXCEEDED")
                .containsIgnoringCase("AI target");
        assertThat(driver.findElement(By.id("copilotError")).isDisplayed()).isFalse();

        long visibleErrors = ((Number) javascript().executeScript("""
                return Array.from(document.querySelectorAll('[role="alert"]'))
                    .filter(element => {
                        const style = getComputedStyle(element);
                        return style.display !== 'none' && style.visibility !== 'hidden'
                            && element.getBoundingClientRect().height > 0;
                    }).length;
                """)).longValue();
        assertThat(visibleErrors).isEqualTo(1L);
        assertThat(driver.findElement(By.id("copilotRun")).isEnabled()).isTrue();
    }

    private static Map<String, byte[]> unzip(byte[] archive) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                zip.transferTo(output);
                entries.put(entry.getName(), output.toByteArray());
            }
        } catch (Exception exception) {
            throw new AssertionError("DOCX export is not a readable OOXML ZIP", exception);
        }
        return entries;
    }

    private static String normalizeXmlText(byte[] xml) {
        return new String(xml, StandardCharsets.UTF_8)
                .replaceAll("<[^>]+>", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static void login() {
        driver.get(browserOrigin + "/login");
        wait.until(ExpectedConditions.presenceOfElementLocated(By.name("username")))
                .sendKeys("admin");
        driver.findElement(By.name("password")).sendKeys(ADMIN_PASSWORD);
        driver.findElement(By.cssSelector("form")).submit();
        wait.until(browser -> !browser.getCurrentUrl().contains("/login"));
        driver.get(browserOrigin + "/");
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("applicationWorkspaces")));
        dismissOnboardingWhenShown();
    }

    private static void createProject(String projectKey) {
        click(By.cssSelector("[data-bs-target='#projectModal']"));
        WebElement modal = wait.until(
                ExpectedConditions.visibilityOfElementLocated(By.id("projectModal")));
        fill(modal, "projectKey", projectKey);
        fill(modal, "projectTitle", "Complete Copilot session");
        fill(modal, "projectDescription",
                "Created by the authoritative complete-session JUnit acceptance test.");
        wait.until(ExpectedConditions.elementToBeClickable(
                By.cssSelector("#projectModal button[type='submit']"))).click();
        waitForModalClosed("projectModal");
        wait.until(textPresent(By.id("selectedProjectKey"), projectKey));
    }

    private static void createRequirement(String key, String text) {
        click(By.cssSelector("[data-bs-target='#requirementModal']"));
        WebElement modal = wait.until(
                ExpectedConditions.visibilityOfElementLocated(By.id("requirementModal")));
        fill(modal, "requirementKey", key);
        fill(modal, "requirementTitle", "Traceable resilient command communication");
        new Select(modal.findElement(By.id("requirementType"))).selectByValue("SECURITY");
        fill(modal, "requirementText", text);
        modal.findElement(By.cssSelector("button[type='submit']")).click();
        chooseIntakeAction("requirementModal", "NEW");
        modal.findElement(By.cssSelector("button[type='submit']")).click();
        waitForModalClosed("requirementModal");
        wait.until(textPresent(By.cssSelector("#requirementsTable tbody"), key));
    }

    private static long selectedProjectId() {
        Object value = javascript().executeScript(
                "return window.localStorage.getItem('taxonomy.portfolio.projectId')");
        return Long.parseLong(String.valueOf(value));
    }

    private static long requirementId(String requirementKey) {
        WebElement row = wait.until(browser -> browser.findElements(
                        By.cssSelector("#requirementsTable tbody tr")).stream()
                .filter(element -> element.getText().contains(requirementKey))
                .findFirst().orElse(null));
        return Long.parseLong(row.findElement(
                By.cssSelector(".requirement-snapshots")).getAttribute("data-requirement-id"));
    }

    private static void selectProfile(String value) {
        new Select(wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.id("copilotProfile")))).selectByValue(value);
    }

    private static void setChecked(String id, boolean checked) {
        WebElement element = driver.findElement(By.id(id));
        if (element.isSelected() != checked) element.click();
    }

    private static void open(String path, By readyElement) {
        driver.get(browserOrigin + path);
        wait.until(ExpectedConditions.visibilityOfElementLocated(readyElement));
    }

    private static void waitForModalClosed(String modalId) {
        try {
            wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id(modalId)));
            wait.until(ExpectedConditions.invisibilityOfElementLocated(
                    By.cssSelector(".modal-backdrop.show")));
        } catch (RuntimeException failure) {
            captureModalFailure(modalId, failure);
            throw failure;
        }
    }

    private static void chooseIntakeAction(String modalId, String action) {
        By choice = By.cssSelector("#" + modalId + " .requirement-intake-review > [data-intake-choice='" + action + "']");
        try {
            new WebDriverWait(driver, UI_WAIT_TIMEOUT)
                    .ignoring(ElementClickInterceptedException.class)
                    .ignoring(StaleElementReferenceException.class)
                    .withMessage("Explicit requirement intake choice " + action + " in " + modalId)
                    .until(browser -> {
                        WebElement element = browser.findElement(choice);
                        if (!element.isDisplayed() || !element.isEnabled()) return false;
                        javascript().executeScript("arguments[0].scrollIntoView({block:'center',behavior:'instant'});", element);
                        element.click();
                        return true;
                    });
        } catch (RuntimeException failure) {
            captureModalFailure(modalId, failure);
            throw failure;
        }
    }

    private static void captureModalFailure(String modalId, RuntimeException failure) {
        try {
            Path directory = Files.createDirectories(Path.of("target", "complete-copilot-session-evidence"));
            String name = modalId.replaceAll("[^A-Za-z0-9_-]", "_") + "-" + System.nanoTime();
            String state = (String) javascript().executeScript("""
                    const modal = document.getElementById(arguments[0]);
                    const form = modal?.querySelector('form');
                    const instance = modal && window.bootstrap?.Modal.getInstance(modal);
                    const overview = window.TaxonomyArchitectureLifecycle?.state();
                    const visible = element => Boolean(element.getClientRects().length);
                    return JSON.stringify({
                        url: location.href,
                        lifecycle: overview && {context:overview.context, source:overview.source,
                            projectionState:overview.projectionState, publicationState:overview.publicationState},
                        focus: document.activeElement?.id,
                        busy: [...document.querySelectorAll('.portfolio-busy')].map(element => ({id:element.id,visible:visible(element)})),
                        alerts: [...document.querySelectorAll('.alert,[role=alert]')].filter(visible)
                            .map(element => ({id:element.id,text:element.textContent.slice(0,1000)})).slice(0,8),
                        dialog: modal && {id:modal.id, classes:modal.className,
                            shown:instance?._isShown, transitioning:instance?._isTransitioning},
                        review: form && [...form.querySelectorAll('.requirement-intake-review > h3,.requirement-intake-review > p')]
                            .map(element => element.textContent.slice(0,1000)).slice(0,8),
                        fields: form && [...form.querySelectorAll('input,textarea,select')]
                            .map(element => ({id:element.id,length:element.value.length,
                                valid:element.validity.valid,validationMessage:element.validationMessage.slice(0,250)})),
                        controls: form && [...form.querySelectorAll('[type=submit],[data-intake-choice]')]
                            .map(element => ({choice:element.dataset.intakeChoice,label:element.textContent.slice(0,150),
                                disabled:element.disabled,visible:visible(element)})).slice(0,30)
                    }, null, 2);
                    """, modalId);
            Files.writeString(directory.resolve(name + ".json"), state);
            failure.addSuppressed(new IllegalStateException("Modal save state: " + state));
            Files.write(directory.resolve(name + ".png"), driver.getScreenshotAs(OutputType.BYTES));
        } catch (Exception diagnosticFailure) {
            failure.addSuppressed(diagnosticFailure);
        }
    }

    private static void click(By locator) {
        wait.until(ExpectedConditions.invisibilityOfElementLocated(
                By.cssSelector(".modal-backdrop.show")));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(
                By.cssSelector(".portfolio-busy:not(.d-none)")));
        wait.until(browser -> {
            try {
                WebElement element = browser.findElement(locator);
                if (!element.isDisplayed() || !element.isEnabled()) return false;
                // Do not inherit smooth scrolling: the native click needs settled geometry.
                javascript().executeScript(
                        "arguments[0].scrollIntoView({block:'center',inline:'nearest',behavior:'instant'});",
                        element);
                element.click();
                return true;
            } catch (ElementClickInterceptedException | StaleElementReferenceException error) {
                return false;
            }
        });
    }

    private static void fill(WebElement root, String id, String value) {
        WebElement element = root.findElement(By.id(id));
        element.clear();
        element.sendKeys(value);
    }

    private static ExpectedCondition<Boolean> attributeEquals(By locator,
                                                               String attribute,
                                                               String value) {
        return ExpectedConditions.refreshed(ExpectedConditions.attributeToBe(locator, attribute, value));
    }

    private static ExpectedCondition<Boolean> textPresent(By locator, String expectedText) {
        return browser -> {
            List<WebElement> elements = browser.findElements(locator);
            return !elements.isEmpty()
                    && elements.getFirst().getText().toLowerCase(Locale.ROOT)
                    .contains(expectedText.toLowerCase(Locale.ROOT));
        };
    }

    private static JavascriptExecutor javascript() {
        return driver;
    }

    private static void dismissOnboardingWhenShown() {
        List<WebElement> dismissButtons = driver.findElements(By.id("onboardingDismiss"));
        if (dismissButtons.isEmpty() || !dismissButtons.getFirst().isDisplayed()) return;
        dismissButtons.getFirst().click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("onboardingOverlay")));
    }

    private record ExportEvidence(int status,
                                  String contentType,
                                  String disposition,
                                  int byteLength,
                                  byte[] bytes) {
    }
}
