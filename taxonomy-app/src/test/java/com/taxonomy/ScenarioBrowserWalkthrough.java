package com.taxonomy;

import com.taxonomy.acceptance.ScenarioExportQa;
import com.taxonomy.testsupport.BrowserSession;
import org.openqa.selenium.*;
import org.openqa.selenium.chromium.HasCdp;
import org.openqa.selenium.remote.Augmenter;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Real browser journey enabled by generateScreenshots in the scenario workflow and test-local. */
final class ScenarioBrowserWalkthrough implements AutoCloseable {
    private final RemoteWebDriver driver;
    private final WebDriverWait wait;
    private final String origin;
    private final Path output;
    private final Path screenshots;
    private final Path downloads;
    private final BrowserSession session;
    private final List<Map<String, Object>> controls = new ArrayList<>();
    private boolean completed;
    private int continuedPasses;

    ScenarioBrowserWalkthrough(int port, Path output) throws Exception {
        assertThat(Boolean.getBoolean("generateScreenshots")).isTrue();
        this.output = output;
        downloads = output.resolve("browser-downloads").toAbsolutePath();
        Files.createDirectories(downloads);
        Path documentationImages = Path.of(System.getProperty("project.basedir", ".")).toAbsolutePath()
                .normalize().getParent().resolve("docs/images");
        screenshots = Path.of(System.getProperty("scenario.screenshot.directory", documentationImages.toString()));
        Files.createDirectories(screenshots);
        session = BrowserSession.open(port, downloads);
        driver = session.driver();
        origin = session.origin();
        driver.manage().window().setSize(new Dimension(1600, 1100));
        wait = new WebDriverWait(driver, Duration.ofSeconds(45));
    }

    ScenarioArchitectureAcceptanceTest.Run start(JsonNode fixture, ScenarioArchitectureAcceptanceTest app) throws Exception {
        driver.get(origin + "/login");
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.name("username"))).sendKeys("admin");
        driver.findElement(By.name("password")).sendKeys(ScenarioArchitectureAcceptanceTest.PASSWORD);
        driver.findElement(By.cssSelector("form")).submit();
        wait.until(browser -> !browser.getCurrentUrl().contains("/login"));
        inspectLiveCatalogue();
        driver.get(origin + "/projects?lang=en");
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("portfolioMain")));
        String projectKey = "CIV-FLOOD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        click(By.cssSelector("[data-bs-target='#projectModal']"));
        var modal = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("projectModal")));
        fill(modal, "projectKey", projectKey);
        fill(modal, "projectTitle", "Flood information");
        fill(modal, "projectDescription", "GOV.UK service requirements and Environment Agency API contract; deterministic LLM responses.");
        modal.findElement(By.cssSelector("button[type='submit']")).click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("projectModal")));
        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("selectedProjectKey"), projectKey));
        click(By.cssSelector("[data-bs-target='#requirementModal']"));
        modal = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("requirementModal")));
        fill(modal, "requirementKey", fixture.at("/requirement/key").asText());
        fill(modal, "requirementTitle", fixture.at("/requirement/title").asText());
        new Select(modal.findElement(By.id("requirementType"))).selectByValue("FUNCTIONAL");
        fill(modal, "requirementText", fixture.at("/requirement/text").asText());
        modal.findElement(By.cssSelector("button[type='submit']")).click();
        wait.until(ExpectedConditions.elementToBeClickable(
                By.cssSelector("#requirementModal [data-intake-choice='NEW']"))).click();
        modal.findElement(By.cssSelector("button[type='submit']")).click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("requirementModal")));
        var row = wait.until(browser -> browser.findElements(By.cssSelector("#requirementsTable tbody tr")).stream()
                .filter(element -> element.getText().contains("FLOOD-001")).findFirst().orElse(null));
        long requirementId = Long.parseLong(row.findElement(By.cssSelector(".requirement-snapshots"))
                .getAttribute("data-requirement-id"));
        long projectId = Long.parseLong(String.valueOf(driver.executeScript(
                "return window.localStorage.getItem('taxonomy.portfolio.projectId')")));
        driver.get(origin + "/projects/" + projectId + "/requirements/" + requirementId + "?lang=en");
        wait.until(ExpectedConditions.elementToBeClickable(By.id("copilotRun")));
        verifySessionRefresh(app);
        new Select(driver.findElement(By.id("copilotProfile"))).selectByValue("EXHAUSTIVE");
        inventory("requirement");
        screenshot("73-scenario-requirement.png");
        click(By.id("copilotRun"));
        wait.until(browser -> {
            String id = browser.findElement(By.id("copilotOperation")).getAttribute("data-operation-id");
            return id != null && !id.isBlank();
        });
        String operation = driver.findElement(By.id("copilotOperation")).getAttribute("data-operation-id");
        // Reload while real server work is in progress; operation identity must survive the browser.
        driver.navigate().refresh();
        wait.until(browser -> browser.getCurrentUrl().contains("snapshot=")
                || browser.findElements(By.id("copilotOperation")).stream()
                .anyMatch(element -> operation.equals(element.getAttribute("data-operation-id"))));
        return new ScenarioArchitectureAcceptanceTest.Run(projectId, requirementId, operation);
    }

    /** Check the shipped catalogue in the same signed-in browser used by the scenario. */
    private void inspectLiveCatalogue() throws Exception {
        Path repository = Path.of(System.getProperty("project.basedir", ".")).toAbsolutePath().normalize().getParent();
        String requirement = Files.readString(repository.resolve("docs/testing/municipal-acceptance/inputs/HANNOVER-1283.txt")).strip();
        String originalTab = driver.getWindowHandle();
        driver.switchTo().newWindow(WindowType.TAB);
        try {
            driver.get(origin + "/?lang=de#analyze");
            wait.until(browser -> Boolean.TRUE.equals(driver.executeScript(
                    "return !!window.TaxonomyArchitectureWorkflow?.getScope?.()?.workspaceId && !!window.TaxonomyAnalysisSession?.state?.().ready")));
            for (var dismiss : driver.findElements(By.id("onboardingDismiss"))) {
                if (dismiss.isDisplayed()) click(By.id("onboardingDismiss"));
            }
            if (!driver.findElement(By.id("analysisPreviewLive")).isSelected()) click(By.id("analysisPreviewLive"));
            var editor = driver.findElement(By.id("businessText"));
            editor.sendKeys(requirement);
            click(By.id("analysisPreviewChooseSources"));
            assertThat(driver.switchTo().activeElement().getAttribute("id")).isEqualTo("analysisAdministrativeCatalogue");
            new Select(driver.switchTo().activeElement()).selectByValue("bundled-2");
            wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("analysisAdministrativeSources"), "1283"));
            click(By.id("analysisArchitectureFragments"));
            wait.until(browser -> "fragments".equals(new Select(driver.findElement(By.id("analysisPreviewQuestion")))
                    .getFirstSelectedOption().getAttribute("value")));
            var cdp = (HasCdp) new Augmenter().augment(driver);
            for (var size : List.of(new Dimension(1366, 768), new Dimension(390, 844))) {
                cdp.executeCdpCommand("Emulation.setDeviceMetricsOverride", Map.of("width", size.getWidth(), "height", size.getHeight(),
                        "deviceScaleFactor", 1, "mobile", size.getWidth() == 390));
                // Reopening retains the switch's position. Returning to the editor explicitly frames the diagram.
                By liveSwitch = By.id("analysisPreviewLive");
                click(liveSwitch);
                var control = driver.findElement(liveSwitch);
                String bounds = "const r=arguments[0].getBoundingClientRect();return [r.x,r.y,scrollY]";
                Object position = driver.executeScript(bounds, control);
                click(liveSwitch);
                wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("#analysisPreviewGraph [data-node-id]")));
                assertThat(driver.switchTo().activeElement()).isEqualTo(control);
                assertThat(driver.executeScript(bounds, control)).as("Opening the live diagram keeps its switch in place").isEqualTo(position);
                click(By.cssSelector("#analysisPreview .analysis-preview-input-link"));
                assertThat(driver.switchTo().activeElement()).isEqualTo(editor);
                wait.until(browser -> Boolean.TRUE.equals(driver.executeScript("""
                        const graph=document.querySelector('#analysisPreviewGraph:not([hidden]) svg');
                        if (!graph || !graph.querySelector('[data-node-id]')) return false;
                        const inside=el=>{const r=el.getBoundingClientRect();return r.height>0 && r.width>0
                            && r.top>=-1 && r.bottom<=innerHeight+1 && r.left>=-1 && r.right<=innerWidth+1};
                        return innerWidth===arguments[0] && inside(graph) && inside(document.getElementById('businessText'))
                            && document.documentElement.scrollWidth<=innerWidth;
                        """, size.getWidth())));
                assertThat(editor.getAttribute("value")).isEqualTo(requirement);
                String name = "live-hannover-" + size.getWidth();
                Files.write(output.resolve(name + ".png"), driver.getScreenshotAs(OutputType.BYTES));
                Object measurement = driver.executeScript("""
                        const bounds = el => { const b = el.getBoundingClientRect(); return [b.x,b.y,b.width,b.height]; };
                        return {viewport:[innerWidth,innerHeight], editor:bounds(document.getElementById('businessText')),
                            diagram:bounds(document.querySelector('#analysisPreviewGraph svg')),
                            cards:[...document.querySelectorAll('#analysisPreviewGraph [data-node-id]')].map(n=>n.dataset.nodeId),
                            status:document.getElementById('analysisPreviewStatus').textContent};
                        """);
                Files.writeString(output.resolve(name + ".json"), new ObjectMapper().writeValueAsString(measurement));
            }
        } finally {
            driver.close();
            driver.switchTo().window(originalTab);
        }
    }

    /** Exercise both refresh paths before analysis, using the existing application's provisioned workspace. */
    private void verifySessionRefresh(ScenarioArchitectureAcceptanceTest app) throws Exception {
        String originalUrl = driver.getCurrentUrl();
        String sourceText = "Original review note\n  Preserve this source fragment and the existing requirement version.";
        long projectId = app.post("/api/projects", Map.of("projectKey", "SESSION-" + UUID.randomUUID().toString().substring(0, 8),
                "title", "Browser session source check"), 201).path("id").asLong();
        long requirementId = app.post("/api/projects/" + projectId + "/requirements", Map.of(
                "requirementKey", "SESSION-001", "title", "Return to retained source",
                "text", "Retain this saved requirement across sign-in.",
                "source", Map.of("originalText", sourceText)), 201).path("id").asLong();
        String operationUrl = origin + "/projects/" + projectId + "/requirements/" + requirementId + "?lang=en#requirementCopilotCard";
        String requirementPath = "/api/projects/" + projectId + "/requirements/" + requirementId;
        String jobsPath = "/api/projects/" + projectId + "/analysis-jobs";
        JsonNode original = app.get(requirementPath);
        assertThat(original.at("/currentVersion/source/originalText").asText()).isEqualTo(sourceText);
        assertThat(app.get(jobsPath).isEmpty()).as("No analysis before the explicit Run click").isTrue();
        assertThat(app.get(requirementPath + "/snapshots").isEmpty()).as("No snapshots before session recovery").isTrue();
        String sessionId = driver.manage().getCookieNamed("JSESSIONID").getValue();
        var servletSession = app.browserSessions.sessions.get(sessionId);
        assertThat(servletSession).as("The browser owns an actual authenticated servlet session").isNotNull();
        int logins = app.browserSessions.successfulLogins.get();
        driver.get(operationUrl);
        wait.until(browser -> sourceText.equals(browser.findElement(By.id("sourceText")).getDomProperty("textContent")));

        refreshAuthenticatedOperation(driver, wait, operationUrl, app.browserSessions);
        assertThat(driver.getCurrentUrl()).isEqualTo(operationUrl);
        assertThat(driver.manage().getCookieNamed("JSESSIONID").getValue().equals(sessionId))
                .as("A live refresh retains its session").isTrue();
        assertThat(app.browserSessions.successfulLogins.get()).as("A live refresh needs no login").isEqualTo(logins);
        assertThat(app.get(requirementPath)).isEqualTo(original);

        servletSession.invalidate();
        assertThat(app.browserSessions.sessions.containsKey(sessionId)).as("The actual session was destroyed").isFalse();
        refreshAuthenticatedOperation(driver, wait, operationUrl, app.browserSessions);
        assertThat(driver.getCurrentUrl()).as("Expired-session recovery restores the exact requirement URL").isEqualTo(operationUrl);
        assertThat(app.browserSessions.successfulLogins.get()).as("Exactly one real login recovers the expired session").isEqualTo(logins + 1);
        assertThat(driver.manage().getCookieNamed("JSESSIONID").getValue().equals(sessionId)).isFalse();
        wait.until(browser -> original.at("/currentVersion/text").asText().equals(
                browser.findElement(By.id("currentText")).getDomProperty("textContent")));
        assertThat(driver.findElement(By.id("sourceText")).getDomProperty("textContent")).isEqualTo(sourceText);
        assertThat(driver.findElements(By.id("copilotOpenResult"))).hasSize(1);
        assertThat(app.get(requirementPath)).as("Requirement version and source remain unchanged").isEqualTo(original);
        assertThat(app.get(jobsPath).isEmpty()).as("Session recovery starts no analysis").isTrue();
        assertThat(app.get(requirementPath + "/snapshots").isEmpty()).as("Session recovery creates no snapshots").isTrue();
        driver.get(originalUrl);
        wait.until(ExpectedConditions.elementToBeClickable(By.id("copilotRun")));
    }

    static void refreshAuthenticatedOperation(WebDriver browser, WebDriverWait wait, String operationUrl,
                                               ScenarioArchitectureAcceptanceTest.BrowserSessions sessions) {
        int requestSequence = sessions.loginRequests.get();
        int loginsBefore = sessions.successfulLogins.get();
        Object beforeRefresh = ((JavascriptExecutor) browser).executeScript("""
                const state = window.TaxonomyAnalysisSession?.state?.();
                return {sessionApiPresent: Boolean(window.TaxonomyAnalysisSession),
                    ready: state?.ready === true, restoring: state?.restoring === true,
                    workspacePresent: Boolean(state?.workspaceId)};
                """);
        browser.navigate().refresh();
        if (!"/login".equals(java.net.URI.create(browser.getCurrentUrl()).getPath())) return;
        // HTTP-only analysis can outlive this browser's separate servlet session.
        // Sign in through the real form, then restore the operation being reviewed.
        var form = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("loginForm")));
        var csrfFields = form.findElements(By.cssSelector("input[name='_csrf']"));
        var formMetadata = Map.of("postMethod", "post".equalsIgnoreCase(form.getDomAttribute("method")),
                "loginAction", "/login".equals(java.net.URI.create(form.getDomProperty("action")).getPath()),
                "csrfFieldCount", csrfFields.size(), "csrfValuePresent", csrfFields.stream()
                        .anyMatch(field -> !Objects.toString(field.getDomProperty("value"), "").isBlank()));
        form.findElement(By.name("username")).sendKeys("admin");
        form.findElement(By.name("password")).sendKeys(ScenarioArchitectureAcceptanceTest.PASSWORD);
        form.findElement(By.cssSelector("button[type='submit']")).click();
        try {
            wait.until(current -> {
                var observed = sessions.loginObservationsAfter(requestSequence);
                boolean rejected = observed.stream().anyMatch(response -> "POST".equals(response.method())
                        && (response.status() == 403 || response.redirectsToLogin()));
                assertThat(rejected).withFailMessage("Scenario browser login was definitively rejected; "
                        + "beforeRefresh=%s, form=%s, successfulLoginsBefore=%s, successfulLoginsNow=%s, responses=%s",
                        beforeRefresh, formMetadata, loginsBefore, sessions.successfulLogins.get(), observed).isFalse();
                return !"/login".equals(java.net.URI.create(current.getCurrentUrl()).getPath());
            });
        } catch (TimeoutException timeout) {
            throw new TimeoutException("Scenario browser login did not leave the login route; beforeRefresh="
                    + beforeRefresh + ", form=" + formMetadata + ", successfulLoginsBefore=" + loginsBefore
                    + ", successfulLoginsNow=" + sessions.successfulLogins.get()
                    + ", responses=" + sessions.loginObservationsAfter(requestSequence), timeout);
        }
        browser.get(operationUrl);
    }

    /** Observe the same operation during HTTP-only cycles and keep the remote WebDriver session active. */
    void observeOperation(String operationId) {
        wait.until(ExpectedConditions.attributeToBe(By.id("copilotOperation"), "data-operation-id", operationId));
    }

    /** One real click authorizes one further cycle; status polling never submits another POST. */
    void continuePass(String jobId, long itemId) throws Exception {
        // Reload the persisted operation, including cycles performed before this page was read.
        driver.navigate().refresh();
        By action = By.cssSelector("[data-session-control='continue-analysis-pass'][data-job-id='"
                + jobId + "'][data-item-id='" + itemId + "']");
        wait.until(ExpectedConditions.elementToBeClickable(action));
        if (continuedPasses++ == 0) {
            inventory("analysis-continuation");
            screenshot("86-scenario-continuation.png");
        }
        click(action);
    }

    void inspect(long projectId, long requirementId, String snapshotId, JsonNode projection,
                 Map<String, byte[]> artifacts, ScenarioArchitectureAcceptanceTest app) throws Exception {
        // A partial analysis stays on its operation surface so its questions and
        // continuation actions remain reviewable. Open the selected result explicitly.
        refreshAuthenticatedOperation(driver, wait,
                origin + "/projects/" + projectId + "/requirements/" + requirementId + "?lang=en", app.browserSessions);
        wait.until(ExpectedConditions.attributeContains(By.id("copilotOpenResult"), "href", "snapshot=" + snapshotId));
        click(By.id("copilotOpenResult"));
        wait.until(browser -> browser.getCurrentUrl().contains("snapshot=" + snapshotId));
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("snapshotResultOverview")));
        inventory("result");
        driver.executeScript("arguments[0].scrollIntoView({block:'start'})",
                driver.findElement(By.id("snapshotResultOverview")));
        screenshot("74-scenario-result.png");
        driver.navigate().refresh();
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("snapshotResultOverview")));
        assertThat(driver.getCurrentUrl()).contains("snapshot=" + snapshotId);
        driver.get(origin + "/projects/" + projectId + "/requirements/" + requirementId + "/architecture?lang=en");
        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("architectureStatus"), "Loaded "));
        wait.until(browser -> browser.findElements(By.cssSelector(".architecture-node")).size() > 0);
        assertThat(driver.findElement(By.id("architectureTitle")).getText()).isEqualTo("Architecture Impact View");
        assertThat(driver.findElement(By.id("architectureProvenance")).getText()).contains(snapshotId);
        click(By.id("fitArchitecture"));
        awaitFit();
        inventory("architecture");
        screenshot("75-scenario-architecture.png");

        int total = driver.findElements(By.cssSelector(".architecture-node")).size();
        var search = driver.findElement(By.id("architectureSearch"));
        search.sendKeys("CI-1052");
        wait.until(ExpectedConditions.presenceOfElementLocated(By.cssSelector(".architecture-node.is-search-match[data-node-id='CI-1052']")));
        click(By.id("clearArchitectureSearch"));
        wait.until(browser -> browser.findElements(By.cssSelector(".architecture-node.is-search-match")).isEmpty());
        click(By.cssSelector(".architecture-node[data-node-id='CI-1052']"));
        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("architectureDetails"), "CI-1052"));
        click(By.id("architectureFocus"));
        wait.until(ExpectedConditions.attributeToBe(By.id("architectureFocus"), "aria-pressed", "true"));
        Set<String> neighbors = new TreeSet<>(Set.of("CI-1052"));
        for (JsonNode edge : projection.at("/scene/edges")) {
            if (edge.path("sourceId").asText().equals("CI-1052")) neighbors.add(edge.path("targetId").asText());
            if (edge.path("targetId").asText().equals("CI-1052")) neighbors.add(edge.path("sourceId").asText());
        }
        assertThat(neighbors.size()).isLessThan(total);
        wait.until(browser -> visibleNodeIds().equals(neighbors));
        click(By.id("fitArchitecture"));
        awaitFit();
        screenshot("76-scenario-focus.png");
        click(By.id("architectureOverview"));
        wait.until(browser -> browser.findElements(By.cssSelector(".architecture-node")).size() == total);
        Set<String> anchors = new TreeSet<>();
        projection.at("/scene/nodes").forEach(node -> {
            if (node.path("anchor").asBoolean()) anchors.add(node.path("id").asText());
        });
        var contextToggle = driver.findElement(By.id("showArchitectureContext"));
        if (anchors.isEmpty()) {
            // Evidence-backed views have no score-derived impact anchors. The
            // disabled, checked control must keep every model element visible.
            assertThat(contextToggle.isEnabled()).isFalse();
            assertThat(contextToggle.isSelected()).isTrue();
            assertThat(visibleNodeIds()).hasSize(total);
        } else {
            click(By.id("showArchitectureContext"));
            assertThat(contextToggle.isSelected()).isFalse();
            wait.until(browser -> visibleNodeIds().equals(anchors));
            click(By.id("showArchitectureContext"));
            assertThat(contextToggle.isSelected()).isTrue();
            wait.until(browser -> visibleNodeIds().size() == total);
        }
        click(By.id("fitArchitecture"));
        awaitFit();
        double before = zoom();
        click(By.id("zoomArchitectureIn"));
        wait.until(browser -> zoom() > before);
        click(By.id("zoomArchitectureOut"));
        wait.until(browser -> zoom() <= before + .01);
        click(By.id("fitArchitecture"));
        observeFullscreen(driver);
        try {
            click(By.id("fullscreenArchitecture"));
            awaitFullscreenChange(driver, wait, "architectureWorkbench");
            driver.executeScript("__recordFullscreen('entered');");
            click(By.id("fullscreenArchitecture"));
            awaitFullscreenChange(driver, wait, null);
            driver.executeScript("__recordFullscreen('exited');");
        } finally {
            // Save the real browser's decision even if the existing bounded wait fails.
            // Diagnostic failures must not replace the original interaction failure.
            try {
                driver.executeScript("__recordFullscreen('final');");
                new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(output.resolve("browser-fullscreen.json").toFile(),
                        Map.of("browser", driver.getCapabilities().asMap(),
                                "evidence", driver.executeScript("return __fullscreenEvidence;")));
            } catch (Exception evidenceFailure) {
                System.err.println("Unable to capture fullscreen evidence: " + evidenceFailure);
            }
        }
        Map<String, String> buttons = new LinkedHashMap<>();
        buttons.put("downloadArchitectureSvg", "architecture.svg");
        buttons.put("downloadArchitecturePdf", "architecture.pdf");
        buttons.put("downloadArchitectureWord", "report.docx");
        buttons.put("downloadDecisionWord", "decision.docx");
        buttons.put("downloadArchitectureArchiMate", "architecture.archimate.zip");
        buttons.put("downloadArchitectureVisio", "architecture.visio.zip");
        var downloaded = new LinkedHashMap<>(artifacts);
        var downloadHashes = new LinkedHashMap<String, String>();
        for (var button : buttons.entrySet()) {
            Set<String> beforeDownload = downloadedFiles();
            // Each download closes the native disclosure. Reopen it through the
            // same visible control a user needs before testing the next format.
            click(By.cssSelector("#architectureExportOptions > summary"));
            if (button.getKey().equals("downloadArchitectureWord") || button.getKey().equals("downloadArchitecturePdf"))
                new Select(driver.findElement(By.id("workbenchReportProfile"))).selectByValue("FULL");
            click(By.id(button.getKey()));
            if (button.getKey().equals("downloadDecisionWord")) {
                wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector(".decision-export-dialog")));
                new Select(driver.findElement(By.cssSelector(".decision-export-dialog [name='profile']"))).selectByValue("FULL");
                click(By.cssSelector(".decision-export-dialog details > summary"));
                new Select(wait.until(ExpectedConditions.visibilityOfElementLocated(
                        By.cssSelector(".decision-export-dialog [name='contents']")))).selectByValue("FULL");
                wait.until(ExpectedConditions.elementToBeClickable(By.cssSelector(".decision-export-dialog [type='submit']")));
                click(By.cssSelector(".decision-export-dialog [type='submit']"));
            }
            String name;
            try {
                name = wait.withMessage("Actual download from " + button.getKey()).until(browser -> downloadedFiles().stream()
                        .filter(file -> !beforeDownload.contains(file)).findFirst().orElse(null));
            } catch (TimeoutException failure) {
                Files.writeString(output.resolve("download-failure.json"), new ObjectMapper().writeValueAsString(Map.of(
                        "button", button.getKey(), "url", driver.getCurrentUrl(),
                        "downloads", session.downloadedFiles())));
                driver.get("chrome://downloads/");
                wait.until(browser -> Boolean.TRUE.equals(driver.executeScript(
                        "return !!document.querySelector('downloads-manager')?.shadowRoot")));
                Files.writeString(output.resolve("download-manager.json"), String.valueOf(driver.executeScript("""
                        const manager = document.querySelector('downloads-manager');
                        return JSON.stringify(manager.shadowRoot.querySelector('#downloadsList')?.items || manager.items_ || [],
                            (key, value) => typeof value === 'bigint' ? value.toString() : value);
                        """)));
                throw failure;
            }
            session.download(name);
            byte[] bytes = Files.readAllBytes(downloads.resolve(name));
            assertThat(bytes).as("Browser download %s", name).isNotEmpty();
            downloaded.put(button.getValue(), bytes);
            downloadHashes.put(button.getKey(), ScenarioExportQa.sha256(bytes));
        }
        ScenarioExportQa.verify(projection, downloaded, output, false);
        // Chrome clamps ordinary window widths to 500px. Emulate and assert the
        // actual narrow viewport, rather than accepting the requested outer size.
        ((HasCdp) new Augmenter().augment(driver)).executeCdpCommand("Emulation.setDeviceMetricsOverride",
                Map.of("width", 390, "height", 844, "deviceScaleFactor", 1, "mobile", true));
        wait.until(browser -> ((Number) driver.executeScript("return window.innerWidth")).intValue() == 390);
        click(By.id("fitArchitecture"));
        awaitFit();
        assertThat(Boolean.TRUE.equals(driver.executeScript(
                "return document.documentElement.scrollWidth <= window.innerWidth + 2"))).as("No horizontal page overflow").isTrue();
        screenshot("77-scenario-mobile.png");
        Files.writeString(output.resolve("controls.json"), new ObjectMapper().writeValueAsString(controls));
        Files.writeString(output.resolve("browser.json"), new ObjectMapper().writeValueAsString(Map.of(
                "browser", driver.getCapabilities().getBrowserName(), "version", driver.getCapabilities().getBrowserVersion(),
                "mobileViewport", Map.of("width", 390, "height", 844),
                "downloadSha256", downloadHashes, "contextNodeCount", total - anchors.size(),
                "snapshotId", snapshotId, "screenshots", List.of("73-scenario-requirement.png", "74-scenario-result.png",
                "75-scenario-architecture.png", "76-scenario-focus.png", "77-scenario-mobile.png"))));
        inspectNativePackageControls(app);
        inspectPublicationControls(app);
        Files.writeString(output.resolve("controls.json"), new ObjectMapper().writeValueAsString(controls));
        completed = true;
    }

    /** Real browser controls, backed by the API walkthrough's isolated native workspace. */
    private void inspectNativePackageControls(ScenarioArchitectureAcceptanceTest app) throws Exception {
        var context = new ObjectMapper().readTree(Files.readString(output.resolve("integration-native-context.json")));
        String scope = context.path("scope").asText();
        var editorContext = context.path("editorContext");
        var editorScope = new StringJoiner("&", "?", "");
        for (String key : List.of("repositoryId", "workspaceScopeKey", "branch")) {
            String value = editorContext.path(key).asText();
            assertThat(value).as("Native fixture editor context %s", key).isNotBlank();
            editorScope.add(key + "=" + URLEncoder.encode(value, StandardCharsets.UTF_8));
        }
        String packageId = context.path("packageId").asText();
        assertThat(packageId).as("Native fixture package identity").isNotBlank();
        ((HasCdp) new Augmenter().augment(driver)).executeCdpCommand("Emulation.clearDeviceMetricsOverride", Map.of());
        driver.get(origin + "/architecture/editor" + editorScope + "&lang=en");
        selectNativePackage(editorContext, packageId);
        var title = driver.findElement(By.id("editorPackageTitle")); title.clear(); title.sendKeys("Browser reviewed package");
        var rationale = driver.findElement(By.id("editorRationale")); rationale.clear(); rationale.sendKeys("Review native package through keyboard-accessible controls");
        click(By.id("editorSavePackage"));
        wait.until(ExpectedConditions.elementToBeClickable(By.id("editorAccept"))).click();
        wait.until(browser -> browser.findElement(By.id("editorPackages")).getText().contains("Browser reviewed package"));
        selectNativePackage(editorContext, packageId);
        assertThat(driver.findElement(By.id("editorPackageTitle")).getDomProperty("value")).isEqualTo("Browser reviewed package");
        showNativePackagePanel();
        inventory("native-package-en"); screenshot("78-native-package-en.png");
        driver.get(origin + "/architecture/editor" + editorScope + "&lang=de");
        selectNativePackage(editorContext, packageId);
        wait.until(browser -> browser.findElement(By.id("editorPackagesHeading")).getText().equals("Pakete"));
        assertThat(driver.findElement(By.id("editorPackageFields")).isEnabled()).isTrue();
        assertThat(driver.findElement(By.id("editorPackageTitle")).getDomProperty("value")).isEqualTo("Browser reviewed package");
        showNativePackagePanel();
        inventory("native-package-de"); screenshot("79-native-package-de.png");
        byte[] original = Files.readAllBytes(output.resolve("native-browser-fixture.xmi"));
        String changed = new String(original, StandardCharsets.UTF_8).replace("10000000-0000-4000-8000-000000000004", "10000000-0000-4000-8000-000000000005")
                .replace("10000000_0000_4000_8000_000000000004", "10000000_0000_4000_8000_000000000005");
        var preview = ScenarioIntegrationWalkthrough.uploadXmi(app, "/api/integrations/" + context.path("connection").asText(), scope, changed.getBytes(StandardCharsets.UTF_8));
        for (String language : List.of("en", "de")) {
            driver.get(origin + "/integrations" + scope + "&connection=" + context.path("connection").asText() + "&operation=" + preview.path("id").asText() + "&lang=" + language);
            wait.until(ExpectedConditions.elementToBeClickable(By.id("integrationApply")));
            var row = waitForIntegrationChangeRow("000000000005");
            var advanced = row.findElements(By.cssSelector("td:last-child details summary")); assertThat(advanced).isNotEmpty(); advanced.getFirst().click();
            var projection = row.findElements(By.tagName("select")).stream().filter(select -> select.findElements(By.cssSelector("option[value='REQUIREMENT_MAPPING']")).size() == 1).findFirst().orElseThrow();
            new Select(projection).selectByValue("REQUIREMENT_MAPPING");
            wait.until(browser -> browser.findElements(By.cssSelector("#integrationChanges select")).stream().anyMatch(select -> "REQUIREMENT_MAPPING".equals(select.getDomProperty("value"))));
            var updated = waitForIntegrationChangeRow("000000000005");
            updated.findElements(By.cssSelector("td:last-child details summary")).getFirst().click();
            driver.executeScript("arguments[0].scrollIntoView({block:'center'})", updated);
            inventory("native-endpoint-review-" + language); screenshot("80-native-endpoint-review-" + language + ".png");
        }
        var cancelRationale = driver.findElement(By.id("integrationRationale")); cancelRationale.clear(); cancelRationale.sendKeys("Cancel inspected native endpoint preview"); click(By.id("integrationCancel"));
        Files.writeString(output.resolve("native-browser.json"), new ObjectMapper().writeValueAsString(Map.of("nativePackageEdited", true,
                "languages", List.of("en", "de"), "requestInterception", false, "productCompatibility", "NOT_EXECUTED")));
    }

    private WebElement waitForIntegrationChangeRow(String text) {
        return wait.until(browser -> {
            try {
                return browser.findElements(By.cssSelector("#integrationChanges tr")).stream()
                        .filter(row -> row.getText().contains(text))
                        .findFirst()
                        .orElse(null);
            } catch (StaleElementReferenceException ignored) {
                // The integration preview replaces its table rows while settling.
                // Re-resolve them on the next wait poll instead of retaining a stale DOM reference.
                return null;
            }
        });
    }

    private void inspectPublicationControls(ScenarioArchitectureAcceptanceTest app) throws Exception {
        var context = new ObjectMapper().readTree(Files.readString(output.resolve("publication-context.json")));
        String link = origin + "/integrations" + context.path("scope").asText() + "&connection=" + context.path("connection").asText() + "&operation=" + context.path("operation").asText();
        for (String language : List.of("en", "de")) {
            driver.get(link + "&lang=" + language); wait.until(ExpectedConditions.elementToBeClickable(By.id("integrationApply")));
            assertThat(driver.findElement(By.id("integrationProvider")).getText()).contains("TEST ONLY");
            for (var select : driver.findElements(By.cssSelector("#integrationChanges td:last-child > select"))) select.sendKeys(Keys.HOME, Keys.ARROW_DOWN, Keys.ARROW_DOWN, Keys.TAB);
            for (var select : driver.findElements(By.cssSelector("#integrationChanges td:last-child > select"))) assertThat(select.getDomProperty("value")).isEqualTo("KEEP_LOCAL");
            driver.executeScript("arguments[0].scrollIntoView({block:'start'})", driver.findElement(By.id("integrationReview")));
            inventory("publication-review-" + language); screenshot("81-publication-review-" + language + ".png");
        }
        driver.findElement(By.id("integrationRationale")).sendKeys("Explicitly reviewed test-only publication; no PCS compatibility claim");
        driver.findElement(By.id("integrationApply")).sendKeys(Keys.ENTER);
        wait.until(ExpectedConditions.elementToBeClickable(By.id("integrationRetry")));
        for (String language : List.of("en", "de")) {
            driver.get(link + "&lang=" + language); wait.until(ExpectedConditions.elementToBeClickable(By.id("integrationRetry")));
            assertThat(driver.findElement(By.id("integrationPublicationCounts")).getText()).contains(language.equals("en") ? "Acknowledged: 1" : "Bestätigt: 1", language.equals("en") ? "Unknown outcome: 1" : "Unbekanntes Ergebnis: 1");
            assertThat(driver.findElement(By.id("integrationReconcile")).isEnabled()).isFalse();
            driver.executeScript("arguments[0].scrollIntoView({block:'center'})", driver.findElement(By.id("integrationPublicationOutcomes")));
            inventory("publication-partial-unknown-" + language); screenshot("82-publication-partial-" + language + ".png");
        }
        driver.findElement(By.id("integrationRetry")).sendKeys(Keys.ENTER);
        wait.until(browser -> !browser.findElement(By.id("integrationRetry")).isEnabled() && browser.findElement(By.id("integrationOperation")).getText().contains("verifiziert"));
        for (String language : List.of("en", "de")) {
            driver.get(link + "&lang=" + language); wait.until(browser -> browser.findElement(By.id("integrationOperation")).getText().contains(context.path("operation").asText()) && browser.findElement(By.id("integrationRefresh")).isEnabled());
            assertThat(driver.findElement(By.id("integrationRetry")).isEnabled()).isFalse();
            assertThat(driver.findElement(By.id("integrationPublicationCounts")).getText()).contains(language.equals("en") ? "Acknowledged: 3" : "Bestätigt: 3", language.equals("en") ? "Unknown outcome: 0" : "Unbekanntes Ergebnis: 0");
            driver.executeScript("arguments[0].scrollIntoView({block:'start'})", driver.findElement(By.id("integrationReview")));
            inventory("publication-recovery-" + language); screenshot("83-publication-recovery-" + language + ".png");
        }
        var divergence = ScenarioPublicationWalkthrough.prepareDivergence(app, app.publicationProvider, context);
        String predecessor = divergence.path("operationId").asText();
        String predecessorLink = origin + "/integrations" + context.path("scope").asText() + "&connection=" + context.path("connection").asText() + "&operation=" + predecessor;
        driver.get(predecessorLink + "&lang=en"); wait.until(ExpectedConditions.elementToBeClickable(By.id("integrationReject"))).sendKeys(Keys.ENTER);
        driver.findElement(By.id("integrationRationale")).sendKeys("Explicitly skip the new local item and review remaining divergence");
        driver.findElement(By.id("integrationApply")).sendKeys(Keys.ENTER);
        wait.until(ExpectedConditions.elementToBeClickable(By.id("integrationReconcile")));
        for (String language : List.of("en", "de")) {
            driver.get(predecessorLink + "&lang=" + language); wait.until(ExpectedConditions.elementToBeClickable(By.id("integrationReconcile")));
            assertThat(driver.findElement(By.id("integrationPublicationCounts")).getText()).contains(language.equals("en") ? "Unknown outcome: 0" : "Unbekanntes Ergebnis: 0");
            driver.executeScript("arguments[0].scrollIntoView({block:'center'})", driver.findElement(By.id("integrationReconcile")));
            inventory("publication-reconciliation-ready-" + language); screenshot("84-publication-reconciliation-ready-" + language + ".png");
        }
        var rationale = driver.findElement(By.id("integrationRationale")); rationale.clear(); rationale.sendKeys("Review explicit divergence in a linked successor");
        driver.findElement(By.id("integrationReconcile")).sendKeys(Keys.ENTER);
        wait.until(browser -> browser.findElement(By.id("integrationPredecessor")).isDisplayed() && browser.findElement(By.id("integrationApply")).isEnabled());
        String successorLink = driver.getCurrentUrl();
        for (String language : List.of("en", "de")) {
            driver.get(successorLink.replaceAll("([?&])lang=[^&]+", "$1lang=" + language));
            wait.until(ExpectedConditions.elementToBeClickable(By.id("integrationApply")));
            assertThat(driver.findElement(By.id("integrationPredecessor")).getText()).contains(predecessor);
            driver.executeScript("arguments[0].scrollIntoView({block:'start'})", driver.findElement(By.id("integrationReview")));
            inventory("publication-reconciliation-preview-" + language); screenshot("85-publication-reconciliation-preview-" + language + ".png");
        }
        Files.writeString(output.resolve("publication-browser.json"), new ObjectMapper().writeValueAsString(Map.of("provider", "taxonomy-publication-contract-v1", "testOnly", true, "languages", List.of("en", "de"), "keyboardDecisions", true, "unknownReload", true, "frozenRetry", true, "reconciliationKeyboard", true, "requestInterception", false, "productCompatibility", "NOT_EXECUTED")));
    }

    private void showNativePackagePanel() {
        showNativePackagePanel(driver, wait);
    }

    static void showNativePackagePanel(RemoteWebDriver driver, WebDriverWait wait) {
        driver.executeScript("arguments[0].scrollIntoView({block:'center'})", driver.findElement(By.id("editorPackageFields")));
        // The shared page uses Bootstrap's native smooth scroll when motion is allowed.
        wait.withMessage("Saved package controls are inside the actual screenshot viewport").until(browser ->
                Boolean.TRUE.equals(driver.executeScript("return ['editorPackageTitle','editorSavePackage','editorDeletePackage','editorMovePackage','editorPlaceElement','editorDetachElement'].every(id=>{const r=document.getElementById(id).getBoundingClientRect();return r.top>=0&&r.bottom<=innerHeight;});")));
        assertThat((Boolean) driver.executeScript("return ['editorPackageTitle','editorSavePackage','editorDeletePackage','editorMovePackage','editorPlaceElement','editorDetachElement'].every(id=>{const r=document.getElementById(id).getBoundingClientRect();return r.top>=0&&r.bottom<=innerHeight;});")).as("Saved package controls are inside the actual screenshot viewport").isTrue();
    }

    private void selectNativePackage(JsonNode expectedContext, String packageId) {
        wait.until(ExpectedConditions.attributeToBe(By.id("architectureEditor"), "aria-busy", "false"));
        assertThat(driver.findElement(By.id("editorError")).isDisplayed()).as("Native editor loaded without errors").isFalse();
        var context = driver.findElement(By.id("applicationContextDisclosure"));
        if (!"true".equals(context.getDomProperty("open"))) {
            context.findElement(By.tagName("summary")).sendKeys(Keys.ENTER);
        }
        var technical = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("applicationTechnicalContext")));
        boolean wasOpen = "true".equals(technical.getDomProperty("open"));
        if (!wasOpen) technical.findElement(By.tagName("summary")).sendKeys(Keys.ENTER);
        for (var field : Map.of("app.entity.architecture", "repositoryId",
                "app.context.workspace", "workspaceScopeKey", "app.context.branch", "branch").entrySet()) {
            String label = (String) driver.executeScript("""
                    return TaxonomyI18n.t('app.context.current') + ' · ' + TaxonomyI18n.t(arguments[0])
                        + (arguments[0] === 'app.entity.architecture' ? ' ID' : '');
                    """, field.getKey());
            var rows = technical.findElements(By.cssSelector("#applicationTechnicalDetails > dt")).stream()
                    .filter(term -> term.getText().equals(label)).toList();
            assertThat(rows).as("Visible current native workspace field %s", label).hasSize(1);
            assertThat(rows.getFirst().findElement(By.xpath("following-sibling::*[1][self::dd]")).getText())
                    .as("Exact native workspace field %s", field.getValue())
                    .isEqualTo(expectedContext.path(field.getValue()).asText());
        }
        if (!wasOpen) technical.findElement(By.tagName("summary")).sendKeys(Keys.ENTER);
        var selector = wait.withMessage("Expected native package " + packageId + " in " + expectedContext).until(browser -> {
            var element = browser.findElement(By.id("editorPackage"));
            var options = new Select(element);
            return element.isEnabled() && options.getOptions().stream().anyMatch(option -> packageId.equals(option.getDomAttribute("value")))
                    ? options : null;
        });
        selector.selectByValue(packageId);
        assertThat(selector.getFirstSelectedOption().getDomAttribute("value")).isEqualTo(packageId);
    }

    private double zoom() { return ((Number) driver.executeScript("return document.getElementById('architectureCanvas').__zoom.k")).doubleValue(); }
    private Set<String> visibleNodeIds() {
        Set<String> ids = new TreeSet<>();
        driver.findElements(By.cssSelector(".architecture-node"))
                .forEach(node -> ids.add(node.getAttribute("data-node-id")));
        return ids;
    }
    private Set<String> downloadedFiles() {
        var completed = new TreeSet<String>();
        session.downloadedFiles().stream()
                .filter(name -> name.endsWith(".svg") || name.endsWith(".pdf") || name.endsWith(".zip") || name.endsWith(".docx"))
                .forEach(completed::add);
        return completed;
    }

    private void awaitFit() {
        wait.until(browser -> Boolean.TRUE.equals(driver.executeScript("""
                const canvas = document.getElementById('architectureCanvas');
                if (canvas.__transition) return false;
                const bounds = canvas.getBoundingClientRect();
                return [...canvas.querySelectorAll('.architecture-node')].every(node => {
                    const box = node.getBoundingClientRect();
                    return box.left >= bounds.left - 2 && box.right <= bounds.right + 2
                        && box.top >= bounds.top - 2 && box.bottom <= bounds.bottom + 2;
                });
                """)));
    }
    @SuppressWarnings("unchecked")
    private void inventory(String page) {
        var entries = (List<Map<String, Object>>) driver.executeScript("""
                return [...document.querySelectorAll('button, input, select, a.btn')].map(e => ({
                    id:e.id || null, tag:e.tagName, label:e.getAttribute('aria-label') || e.title || e.innerText || e.name || '',
                    visible:!!(e.offsetWidth || e.offsetHeight), disabled:!!e.disabled
                }));
                """);
        entries.forEach(entry -> { var row = new LinkedHashMap<>(entry); row.put("page", page); controls.add(row); });
    }
    private void screenshot(String name) throws Exception {
        // D3 fit/zoom transitions must finish before documenting the actual viewport.
        wait.until(browser -> Boolean.TRUE.equals(driver.executeScript("""
                const canvas = document.getElementById('architectureCanvas');
                return !canvas || !canvas.__transition;
                """)));
        // Never alter the page or hide inconvenient state.
        driver.executeAsyncScript("const done=arguments[arguments.length-1]; requestAnimationFrame(()=>requestAnimationFrame(done));");
        byte[] bytes = driver.getScreenshotAs(OutputType.BYTES);
        Files.write(screenshots.resolve(name), bytes);
        Files.write(output.resolve(name), bytes);
    }
    private void click(By selector) {
        click(driver, wait, selector);
    }
    static void awaitFullscreenChange(RemoteWebDriver driver, WebDriverWait wait, String expectedElementId) {
        // The DOM state can change before the browser dispatches fullscreenchange.
        wait.until(browser -> Boolean.TRUE.equals(driver.executeScript("""
                const expected = arguments[0];
                return (document.fullscreenElement?.id ?? null) === expected
                    && __fullscreenEvidence.events.some(event =>
                        event.type === 'fullscreenchange' && event.isTrusted === true
                            && event.fullscreen === expected);
                """, expectedElementId)));
    }

    /** Observe native fullscreen without changing APIs, Promises, activation or input events. */
    static void observeFullscreen(RemoteWebDriver driver) {
        driver.executeScript("""
                const workbench=document.getElementById('architectureWorkbench');
                const button=document.getElementById('fullscreenArchitecture');
                const policy=document.permissionsPolicy || document.featurePolicy;
                window.__fullscreenEvidence={events:[],userAgent:navigator.userAgent};
                const state=()=>({time:performance.now(),fullscreen:document.fullscreenElement?.id || null,
                    fullscreenEnabled:document.fullscreenEnabled,allowsFullscreen:policy?.allowsFeature('fullscreen') ?? null,
                    hasFocus:document.hasFocus(),activation:{isActive:navigator.userActivation?.isActive,
                        hasBeenActive:navigator.userActivation?.hasBeenActive},
                    workbenchConnected:workbench.isConnected,workbenchDisplay:getComputedStyle(workbench).display,
                    buttonConnected:button.isConnected,buttonDisabled:button.disabled,
                    activeElement:document.activeElement?.id,viewport:{width:innerWidth,height:innerHeight},
                    workbenchBounds:workbench.getBoundingClientRect().toJSON(),
                    source:TaxonomyArchitectureWorkspace.getSource(),
                    selected:[...document.querySelectorAll('#architectureCanvas [data-node-id][aria-pressed="true"]')]
                        .map(node=>node.dataset.nodeId)});
                window.__recordFullscreen=(type,detail={})=>__fullscreenEvidence.events.push({type,...state(),...detail});
                for (const type of ['fullscreenchange','fullscreenerror']) {
                    document.addEventListener(type,event=>__recordFullscreen(type,
                        {isTrusted:event.isTrusted,target:event.target.id || event.target.nodeName}));
                }
                addEventListener('unhandledrejection',event=>__recordFullscreen('unhandledrejection',
                    {isTrusted:event.isTrusted,reason:{name:event.reason?.name || null,
                        message:event.reason?.message || String(event.reason)}}));
                // Observe native events only: no replacement fullscreen APIs, Promise handlers or synthetic clicks.
                for (const capture of [true,false]) for (const type of ['pointerdown','click']) {
                    document.addEventListener(type,event=>{
                        if (button===event.target || button.contains(event.target))
                            __recordFullscreen(type+(capture?':capture':':bubble'),{isTrusted:event.isTrusted});
                    },capture);
                }
                __recordFullscreen('before-entry');
                """);
    }

    static void click(RemoteWebDriver driver, WebDriverWait wait, By selector) {
        wait.until(browser -> {
            try {
                WebElement element = ExpectedConditions.elementToBeClickable(selector).apply(browser);
                if (element == null) return false;
                // Bootstrap's smooth scrolling can move the target during the native hit test.
                driver.executeScript(
                        "arguments[0].scrollIntoView({behavior:'instant',block:'center',inline:'nearest'})",
                        element);
                element.click();
                return true;
            } catch (ElementClickInterceptedException | StaleElementReferenceException transientChange) {
                return false;
            }
        });
    }
    private static void fill(WebElement root, String id, String text) {
        var field = root.findElement(By.id(id)); field.clear(); field.sendKeys(text);
    }
    @Override public void close() throws Exception {
        if (!completed) {
            // Preserve actual failure state for CI diagnosis without turning it into documentation.
            try {
                Files.write(output.resolve("browser-failure.png"), driver.getScreenshotAs(OutputType.BYTES));
                Files.writeString(output.resolve("browser-failure.html"), driver.getPageSource());
            } catch (Exception evidenceFailure) {
                System.err.println("Unable to capture scenario browser failure evidence: " + evidenceFailure.getClass().getSimpleName());
            }
        }
        session.close();
    }
}
