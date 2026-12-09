package com.taxonomy;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.awaitility.Awaitility;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.remote.LocalFileDetector;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.openqa.selenium.support.ui.ExpectedCondition;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.Testcontainers;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Base64;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Maven/Failsafe-owned browser acceptance for the project portfolio.
 *
 * <p>Domain, persistence, REST, Git and report-format semantics belong to the
 * ordinary JUnit service and controller tests. This class deliberately verifies
 * only behaviour that requires a real browser: forms, navigation, asynchronous
 * job visibility, reload recovery, dialogs, responsive layout and downloads.</p>
 * <p>The default remains the packaged application and Selenium containers.
 * Explicit {@code -Ptest-local} runs the same methods against the real Spring
 * application and the repository's local {@code BrowserSession} adapter.</p>
 */
@Tag("ui-acceptance")
@Tag("browser")
@Tag("ci-app-shard-browser")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PortfolioUiAcceptanceIT {

    private static final String ADMIN_PASSWORD = "Portfolio-Ui-Acceptance-2026!";
    private static final Duration UI_WAIT_TIMEOUT = Duration.ofSeconds(120);

    private static Network network;
    private static GenericContainer<?> application;
    private static ContainerTestUtils.BrowserSession browserSession;
    private static com.taxonomy.testsupport.BrowserSession localBrowserSession;
    private static ConfigurableApplicationContext localApplication;
    private static boolean localRuntime;
    @TempDir private static Path localData;
    private static RemoteWebDriver driver;
    private static WebDriverWait wait;
    private static PortfolioContextHttpFixture fixture;
    private static String browserOrigin;
    private static String contextPath = "";

    @BeforeAll
    static void startApplicationAndBrowser() throws Exception {
        localRuntime = switch (System.getProperty("taxonomy.test.browser", "")) {
            case "local" -> true;
            case "", "container" -> false;
            default -> throw new IllegalArgumentException("Expected taxonomy.test.browser=local or container");
        };
        if (!localRuntime) network = Network.newNetwork();
        startApplication("");
        fixture = new PortfolioContextHttpFixture(applicationOrigin());
        if (localRuntime) {
            localBrowserSession = com.taxonomy.testsupport.BrowserSession.open(fixture.port(),
                    Path.of("target", "portfolio-context-evidence", "downloads"));
            browserOrigin = localBrowserSession.origin();
            driver = localBrowserSession.driver();
        } else {
            Testcontainers.exposeHostPorts(fixture.port());
            browserOrigin = "http://host.testcontainers.internal:" + fixture.port();
            browserSession = ContainerTestUtils.startBrowser(network,
                    "--unsafely-treat-insecure-origin-as-secure=" + browserOrigin);
            driver = browserSession.driver();
            driver.setFileDetector(new LocalFileDetector());
        }
        driver.manage().window().setSize(new Dimension(1440, 1000));
        wait = new WebDriverWait(driver, UI_WAIT_TIMEOUT);
        login();
    }

    private static void startApplication(String context) throws Exception {
        contextPath = context;
        if (localRuntime) {
            Path data = Files.createDirectories(localData.resolve("application"));
            // Workspace metadata and JGit repositories share this isolated real
            // HSQLDB across the mount-path restart, as a deployed application's
            // persistent data would. GitRepositoryBootstrap deliberately runs
            // once per JVM; recreating an empty DB here would discard its branch.
            // The search index is scoped to each application context.
            localApplication = new SpringApplicationBuilder(TaxonomyApplication.class).run(
                    "--server.port=0", "--server.servlet.context-path=" + context,
                    "--spring.profiles.active=hsqldb",
                    "--spring.datasource.url=jdbc:hsqldb:file:" + data.resolve("db").toAbsolutePath() + ";shutdown=true",
                    "--spring.datasource.username=SA", "--spring.datasource.password=",
                    "--spring.datasource.driver-class-name=org.hsqldb.jdbc.JDBCDriver",
                    "--spring.jpa.hibernate.ddl-auto=update",
                    "--spring.jpa.properties.hibernate.search.backend.directory.type=local-heap",
                    "--taxonomy.admin-password=" + ADMIN_PASSWORD,
                    "--taxonomy.security.require-password-change=false",
                    "--embedding.enabled=false", "--embedding.allow-download=false",
                    "--taxonomy.init.async=true", "--spring.thymeleaf.cache=false", "--llm.mock=true");
            awaitLocalReadiness();
            return;
        }
        application = ContainerTestUtils.appContainer(network)
                .withEnv("TAXONOMY_ADMIN_PASSWORD", ADMIN_PASSWORD)
                .withEnv("TAXONOMY_REQUIRE_PASSWORD_CHANGE", "false")
                .withEnv("TAXONOMY_EMBEDDING_ENABLED", "false")
                .withEnv("TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD", "false")
                .withEnv("TAXONOMY_INIT_ASYNC", "true")
                .withEnv("TAXONOMY_THYMELEAF_CACHE", "false")
                .withEnv("LLM_MOCK", "true")
                .withEnv("SERVER_SERVLET_CONTEXT_PATH", context)
                .waitingFor(Wait.forHttp(context + "/actuator/health/readiness").forStatusCode(200).forPort(8080));
        application.start();
    }

    private static URI applicationOrigin() {
        if (localRuntime) return URI.create("http://127.0.0.1:"
                + localApplication.getEnvironment().getRequiredProperty("local.server.port"));
        return URI.create("http://" + application.getHost() + ":" + application.getMappedPort(8080));
    }

    private static void awaitLocalReadiness() {
        URI origin = applicationOrigin();
        String authorization = "Basic " + Base64.getEncoder().encodeToString(
                ("admin:" + ADMIN_PASSWORD).getBytes(StandardCharsets.UTF_8));
        var json = JsonMapper.builder().build();
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            Awaitility.await("Portfolio application HTTP readiness and asynchronous taxonomy initialization")
                    .atMost(Duration.ofSeconds(180)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() -> {
                        var health = client.send(HttpRequest.newBuilder(origin.resolve(contextPath + "/actuator/health/readiness"))
                                .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
                        assertThat(health.statusCode()).as("Actual application readiness endpoint").isEqualTo(200);
                        var startup = client.send(HttpRequest.newBuilder(origin.resolve(contextPath + "/api/status/startup"))
                                .header("Authorization", authorization).timeout(Duration.ofSeconds(5)).GET().build(),
                                HttpResponse.BodyHandlers.ofString());
                        assertThat(startup.statusCode()).as("Actual authenticated startup endpoint").isEqualTo(200);
                        assertThat(json.readTree(startup.body()).path("initialized").asBoolean())
                                .as("INIT_ASYNC must finish before browser actions").isTrue();
                    });
        }
    }

    private static void stopApplication() {
        if (localApplication != null) { localApplication.close(); localApplication = null; }
        if (application != null) { application.stop(); application = null; }
    }

    @AfterAll
    static void stopApplicationAndBrowser() throws Exception {
        // Do not initialize ContainerTestUtils (and its packaged-JAR image) in
        // explicit local mode just to perform generic resource cleanup.
        Exception failure = null;
        for (AutoCloseable resource : new AutoCloseable[]{localBrowserSession, browserSession, fixture,
                PortfolioUiAcceptanceIT::stopApplication, network}) {
            if (resource == null) continue;
            try { resource.close(); }
            catch (Exception exception) {
                if (failure == null) failure = exception; else failure.addSuppressed(exception);
            }
        }
        if (failure != null) throw failure;
    }

    @Test
    @Order(1)
    void portfolioWorkflowsAreOperableThroughTheRealBrowser() throws Exception {
        String suffix = uniqueSuffix();
        String projectKey = "P-JUNIT-" + suffix;
        String solutionKey = "SOL-JUNIT-" + suffix;
        String productKey = "PRD-JUNIT-" + suffix;

        open("/projects?lang=en", By.id("portfolioMain"));
        assertNativeProjectNavigation();
        createProject(projectKey);
        createRequirement("REQ-001", "Secure communication",
                "Provide traceable secure communication and auditable architecture decisions.");
        createRequirement("REQ-002", "Resilient exchange",
                "Provide resilient secure data exchange with auditable architecture decisions.");
        createRequirement("REQ-003", "Controlled operation",
                "Provide controlled operation and secure communication with human review.");
        createSolution(solutionKey);
        createProduct(productKey);

        verifyNonBlockingAnalysisAndReloadRecovery();

        long projectId = selectedProjectId();
        long requirementId = requirementId("REQ-001");
        verifyRequirementAndMatrixWorkspaces(projectId, requirementId);
        verifyGuidedImport(projectId, requirementId, suffix);
        verifyVersioningAndReports(projectId);
        verifyGuidedConflictDecision(suffix);
        verifyTaxonomyPickerAndProductComparison();
        verifyResponsiveLayout();
    }

    @Test
    @Order(2)
    void portfolioNavigationRecoveryAndMatrixMeaningsAtRoot() throws Exception {
        PortfolioContextBrowserChecks.run(driver, fixture, browserOrigin, "");
    }

    @Test
    @Order(3)
    void portfolioNavigationRecoveryAndMatrixMeaningsInServletContext() throws Exception {
        // Keep a single application JVM: finish the existing root workflows
        // before starting the same application with a real servlet context.
        driver.get("about:blank");
        stopApplication();
        startApplication("/taxonomy");
        fixture.upstream(applicationOrigin(), contextPath);
        driver.get(browserOrigin + contextPath + "/login");
        driver.manage().deleteAllCookies();
        login();
        PortfolioContextBrowserChecks.run(driver, fixture, browserOrigin, contextPath);
    }

    @Test
    @Order(4)
    void twelveRequirementsRetainTextVersionsRealizationHistoryAndRestartRecovery() throws Exception {
        fixture.deactivate();
        String projectKey="P-LIFECYCLE-"+uniqueSuffix();
        open("/projects?lang=en",By.id("portfolioMain"));
        createProject(projectKey);
        long projectId=selectedProjectId();
        String implementationTitle = "Evidence register " + projectKey;
        String completedTenthCommit=null;long completedTenthRevision=0;
        for(int number=1;number<=12;number++) {
            String key="REQ-"+number;
            createRequirement(key,"Lifecycle requirement "+number,
                    "The architecture shall retain auditable requirement evidence for capability "+number+".");
            if (number == 1) createRealizationDependency(projectId, implementationTitle);
            if(number<=10) {
                if(number==10) reviewRealization(key,"PARTIAL",implementationTitle);
                reviewRealization(key,"COMPLETE",implementationTitle);
            }
            if(number==10) {
                var overview=lifecycleOverview();completedTenthCommit=overview.path("context").path("commit").asString();
                completedTenthRevision=overview.path("context").path("revision").asLong();
                assertThat(completedTenthCommit).matches("[0-9a-f]{40}");
            }
        }
        long ninth=requirementId("REQ-9");
        String scope=lifecycleScope();
        open("/projects/"+projectId+"/requirements/"+ninth+"?lang=en&"+scope,By.id("requirementMain"));
        click(By.cssSelector("[data-bs-target='#newVersionModal']"));
        fill("versionText","The architecture shall retain immutable evidence for capability 9, including supplier clarifications.");
        fill("changeReason","Clarify requirement 9 after requirement 10 was completed");
        click(By.cssSelector("#newVersionForm button[type='submit']"));
        click(By.cssSelector("#newVersionForm .modal-body > .requirement-intake-review > [data-intake-choice='CHANGE']"));
        click(By.cssSelector("#newVersionForm button[type='submit']"));
        try {
            wait.until(textPresent(By.id("currentText"),"supplier clarifications"));
        } catch (RuntimeException failure) {
            captureModalFailure("newVersionModal", failure);
            throw failure;
        }
        open("/projects?projectId="+projectId+"&lang=en&"+scope,By.id("portfolioMain"));
        wait.until(browser->lifecycleRequirement("REQ-9").path("version").asInt()==2);
        assertLifecycleTwelve();
        openLifecycle();
        var ninthRow=lifecycleRow("REQ-9");
        assertThat(ninthRow.getText()).contains("2","1");
        captureLifecycleEvidence("twelve-current");

        click(lifecycleRow("REQ-10").findElement(By.cssSelector("[data-lifecycle-action='history']")));
        String tenthCommit=completedTenthCommit;
        wait.until(browser->browser.findElements(By.cssSelector("[data-lifecycle-history-list] a[href*='commit="+tenthCommit+"']")).size()>0);
        assertThat(driver.findElement(By.cssSelector("[data-lifecycle-history-list]")).getText()).contains("Complete REQ-10");
        captureLifecycleEvidence("tenth-history");
        click(By.cssSelector("[data-lifecycle-history-list] a[href*='commit="+tenthCommit+"']"));
        wait.until(browser->"HISTORICAL".equals(lifecycleOverview().path("projectionState").asString()));
        assertThat(lifecycleRequirement("REQ-9").path("version").asInt()).isEqualTo(1);
        assertThat(lifecycleOverview().path("mayEdit").asBoolean()).isFalse();
        captureLifecycleEvidence("tenth-historical");

        open("/architecture/editor?revision="+completedTenthRevision+"&lang=en&"+scope,By.id("architectureEditor"));
        wait.until(browser->"HISTORICAL".equals(lifecycleOverview().path("projectionState").asString()));
        assertThat(lifecycleRequirement("REQ-9").path("version").asInt()).isEqualTo(1);
        assertThat(lifecycleOverview().path("source").asString()).isEqualTo("WORKSPACE_REVISION");

        // Explicit local runtime restarts Spring against the same real file-backed HSQLDB/JGit store.
        // Container restart persistence is independently exercised by ProductionPersistenceRestartIT.
        if(localRuntime) {
            driver.get("about:blank");stopApplication();startApplication(contextPath);fixture.upstream(applicationOrigin(),contextPath);
            driver.manage().deleteAllCookies();login();
        }
        open("/projects?projectId="+projectId+"&lang=en&"+scope,By.id("portfolioMain"));
        wait.until(browser->lifecycleRequirement("REQ-9").path("version").asInt()==2);
        assertLifecycleTwelve();
        openLifecycle();captureLifecycleEvidence("twelve-reloaded");
    }

    private static void assertLifecycleTwelve() {
        var overview=lifecycleOverview();
        assertThat(overview.path("requirements").size()).isGreaterThanOrEqualTo(12);
        var ninth=lifecycleRequirement("REQ-9");
        assertThat(ninth.path("version").asInt()).isEqualTo(2);
        assertThat(ninth.path("realization").path("reviewed").path("requirementVersion").asInt()).isEqualTo(1);
        assertThat(ninth.path("realization").path("state").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(lifecycleRequirement("REQ-10").path("realization").path("state").asString()).isEqualTo("COMPLETE");
        for(String key:List.of("REQ-11","REQ-12")) assertThat(lifecycleRequirement(key).path("realization").path("state").asString()).isEqualTo("OPEN");
    }

    private static tools.jackson.databind.JsonNode lifecycleOverview() {
        Object value=javascript().executeScript("return JSON.stringify(window.TaxonomyArchitectureLifecycle?.state?.() || {})");
        return JsonMapper.builder().build().readTree(String.valueOf(value));
    }

    private static tools.jackson.databind.JsonNode lifecycleRequirement(String key) {
        var requirements=lifecycleOverview().path("requirements");
        for(var requirement:requirements) if(key.equals(requirement.path("requirementKey").asString())) return requirement;
        return JsonMapper.builder().build().createObjectNode();
    }

    private static String lifecycleScope() {
        var context=lifecycleOverview().path("context");
        return "repositoryId="+context.path("repositoryId").asString()+"&workspaceId="+context.path("workspaceScopeKey").asString()
                +"&workspaceScopeKey="+context.path("workspaceScopeKey").asString()+"&branch="+java.net.URLEncoder.encode(context.path("branch").asString(),StandardCharsets.UTF_8);
    }

    private static void openLifecycle() {
        wait.until(browser->!lifecycleOverview().path("context").isMissingNode());
        var context = driver.findElement(By.id("applicationContextDisclosure"));
        if (context.getDomAttribute("open") == null) {
            var summary = context.findElement(By.id("applicationContextSummary"));
            summary.sendKeys(Keys.ENTER);
            wait.until(browser -> context.getDomAttribute("open") != null);
        }
        var disclosure=driver.findElement(By.cssSelector("#architectureLifecycle details"));
        if(disclosure.getDomAttribute("open")==null) click(disclosure.findElement(By.tagName("summary")));
    }

    private static WebElement lifecycleRow(String key) {
        return wait.until(browser->browser.findElements(By.cssSelector("#architectureLifecycle tr[data-requirement-key]"))
                .stream().filter(row->key.equals(row.getAttribute("data-requirement-key"))).findFirst().orElse(null));
    }

    private static void createRealizationDependency(long projectId, String title) {
        wait.until(browser -> !lifecycleRequirement("REQ-1").path("requirementId").isMissingNode());
        String scope = lifecycleScope();
        open("/architecture/editor?lang=en&" + scope, By.id("architectureEditor"));
        click(By.id("editorNew"));
        new Select(driver.findElement(By.id("editorType"))).selectByValue("System");
        fill("editorTitle", title);
        fill("editorRationale", "Record the system used to implement these requirements");
        click(By.id("editorPreviewElement"));
        click(By.id("editorAccept"));
        wait.until(textPresent(By.id("editorTree"), title));
        open("/projects?projectId=" + projectId + "&lang=en&" + scope, By.id("portfolioMain"));
        wait.until(browser -> {
            for (var dependency : lifecycleOverview().path("dependencies")) {
                if ("element".equals(dependency.path("kind").asString()) && title.equals(dependency.path("title").asString())) return true;
            }
            return false;
        });
    }

    private static void reviewRealization(String key,String status,String implementationTitle) {
        wait.until(browser->!lifecycleRequirement(key).path("requirementId").isMissingNode());openLifecycle();
        click(lifecycleRow(key).findElement(By.cssSelector("[data-lifecycle-action='review']")));
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("lifecycleReviewDialog")));
        new Select(driver.findElement(By.id("lifecycleReviewStatus"))).selectByValue(status);
        var dependencies=new Select(driver.findElement(By.id("lifecycleReviewDependencies")));
        dependencies.selectByVisibleText(implementationTitle);
        assertThat(dependencies.getFirstSelectedOption().getAttribute("value")).startsWith("element:");
        fill("lifecycleReviewReason",("COMPLETE".equals(status)?"Complete ":"Partially implement ")+key);
        click(By.id("lifecycleReviewPreview"));
        wait.until(ExpectedConditions.elementToBeClickable(By.id("lifecycleReviewAccept")));click(By.id("lifecycleReviewAccept"));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("lifecycleReviewDialog")));
        wait.until(browser->status.equals(lifecycleRequirement(key).path("realization").path("state").asString()));
    }

    private static void captureLifecycleEvidence(String name) throws Exception {
        Path directory=Files.createDirectories(Path.of("target","coherent-lifecycle","evidence"));
        Files.write(directory.resolve(name+".png"),driver.getScreenshotAs(OutputType.BYTES));
        Files.writeString(directory.resolve(name+".json"),lifecycleOverview().toPrettyString());
    }

    private static void login() {
        driver.get(browserOrigin + contextPath + "/login");
        wait.until(ExpectedConditions.presenceOfElementLocated(By.name("username")))
                .sendKeys("admin");
        driver.findElement(By.name("password")).sendKeys(ADMIN_PASSWORD);
        driver.findElement(By.cssSelector("form")).submit();

        wait.until(currentDriver -> {
            String currentUrl = currentDriver.getCurrentUrl();
            if (currentUrl.contains("/login?error")) {
                throw new AssertionError(
                        "Configured test administrator was rejected after readiness: "
                                + currentUrl);
            }
            return !currentUrl.endsWith("/login");
        });
        assertThat(driver.getCurrentUrl())
                .as("post-login URL (title: %s)", driver.getTitle())
                .doesNotContain("/login")
                .doesNotContain("/change-password");

        // Authentication may return to a saved request. The navigation contract
        // belongs to the application workbench, so open it explicitly.
        driver.get(browserOrigin + contextPath + "/");
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("applicationWorkspaces")));
        wait.until(browser -> Boolean.TRUE.equals(javascript().executeScript(
                "return !!window.TaxonomyRoleSurface?.ready")));
        assertThat(javascript().executeAsyncScript("""
                const done = arguments[arguments.length - 1];
                window.TaxonomyRoleSurface.ready.then(() => {
                    const surface = window.TaxonomyRoleSurface;
                    done(surface.isAdministrator() === true
                        && surface.getContext().administrator === true);
                }, () => done(false));
                """))
                .as("Role bootstrap resolves with the actual authenticated administrator context")
                .isEqualTo(true);
        dismissOnboardingWhenShown();
    }

    private static void open(String path, By readyElement) {
        driver.get(browserOrigin + contextPath + path);
        wait.until(ExpectedConditions.visibilityOfElementLocated(readyElement));
    }

    private static void assertNativeProjectNavigation() {
        WebElement projectList = driver.findElement(By.id("projectList"));
        assertThat(projectList.getAttribute("role")).isNull();
        assertThat(projectList.getAttribute("aria-label")).isEqualTo("Projects");
    }

    private static void createProject(String projectKey) {
        submitModal("projectModal", modal -> {
            fill(modal, "projectKey", projectKey);
            fill(modal, "projectTitle", "JUnit portfolio acceptance");
            fill(modal, "projectDescription",
                    "Created by the Maven/Failsafe Selenium acceptance test.");
        });
        wait.until(textPresent(By.id("selectedProjectKey"), projectKey));
    }

    private static void createRequirement(String key, String title, String text) {
        click(By.cssSelector("[data-bs-target='#requirementModal']"));
        WebElement modal = wait.until(
                ExpectedConditions.visibilityOfElementLocated(By.id("requirementModal")));
        fill(modal, "requirementKey", key);
        fill(modal, "requirementTitle", title);
        new Select(modal.findElement(By.id("requirementType"))).selectByValue("SECURITY");
        fill(modal, "requirementText", text);
        modal.findElement(By.cssSelector("button[type='submit']")).click();
        click(By.cssSelector("#requirementForm [data-intake-choice='NEW']"));
        click(By.cssSelector("#requirementForm button[type='submit']"));
        waitForModalClosed("requirementModal");
        waitUntilPortfolioIdle();
        wait.until(textPresent(By.cssSelector("#requirementsTable tbody"), key));
    }

    private static void captureModalFailure(String modalId, RuntimeException failure) {
        Path directory = Path.of("target", "portfolio-workflow-evidence");
        String name = modalId.replaceAll("[^A-Za-z0-9_-]", "_") + "-" + System.nanoTime();
        try {
            Files.createDirectories(directory);
            Files.writeString(directory.resolve(name + ".html"), driver.getPageSource());
            Files.write(directory.resolve(name + ".png"), driver.getScreenshotAs(OutputType.BYTES));
            String state = (String) javascript().executeScript("""
                    const modal = document.getElementById(arguments[0]);
                    const form = modal?.querySelector('form');
                    const instance = modal && window.bootstrap?.Modal.getInstance(modal);
                    const overview = window.TaxonomyArchitectureLifecycle?.state();
                    const visible = element => Boolean(element.getClientRects().length);
                    return JSON.stringify({
                        url: location.href,
                        scope: window.TaxonomyArchitectureWorkflow?.getScope(),
                        lifecycle: overview && {
                            context: overview.context, source: overview.source,
                            projectionState: overview.projectionState,
                            publicationState: overview.publicationState, mayEdit: overview.mayEdit
                        },
                        project: document.getElementById('selectedProjectKey')?.textContent,
                        busy: document.getElementById('portfolioBusy')?.className,
                        alerts: [...document.querySelectorAll('.alert,[role=alert]')]
                            .filter(visible).map(element => element.textContent),
                        dialog: modal && {id:modal.id, text:modal.innerText, classes:modal.className,
                            shown:instance?._isShown, transitioning:instance?._isTransitioning},
                        intakeCurrent: form?.id === 'requirementForm' && window.TaxonomyRequirementIntake?.isCurrent(form),
                        fields: form && [...form.querySelectorAll('input,textarea,select')]
                            .map(element => ({name:element.name, value:element.value,
                                valid:element.validity.valid, validationMessage:element.validationMessage})),
                        submits: form && [...form.querySelectorAll('[type=submit]')]
                            .map(element => ({label:element.textContent, disabled:element.disabled, visible:visible(element)})),
                        choices: form && [...form.querySelectorAll('[data-intake-choice]')]
                            .map(element => ({choice:element.dataset.intakeChoice,
                                label:element.textContent, disabled:element.disabled, visible:visible(element)}))
                    }, null, 2);
                    """, modalId);
            Files.writeString(directory.resolve(name + ".json"), state);
            failure.addSuppressed(new IllegalStateException("Modal save state: " + state));
        } catch (Exception diagnosticFailure) {
            failure.addSuppressed(diagnosticFailure);
        }
        try {
            String provisioning = (String) javascript().executeAsyncScript("""
                    const done=arguments[arguments.length-1];
                    const url=new URL(window.TaxonomyI18n.resolveUrl('/api/workspace/provisioning-status'),location.href);
                    const scope=window.TaxonomyArchitectureWorkflow?.getScope()||{};
                    if(Object.prototype.hasOwnProperty.call(scope,'workspaceId'))url.searchParams.set('workspaceId',scope.workspaceId);
                    fetch(url,{method:'GET',credentials:'same-origin',signal:AbortSignal.timeout(5000)})
                        .then(async response=>({path:url.pathname+url.search,status:response.status,
                            body:response.headers.get('content-type')?.includes('json')?await response.json():null}))
                        .then(result=>done(JSON.stringify(result,null,2)),error=>done(JSON.stringify({error:error.message})));
                    """);
            Files.createDirectories(directory);
            Files.writeString(directory.resolve(name + ".provisioning.json"), provisioning);
            failure.addSuppressed(new IllegalStateException("Workspace provisioning state: " + provisioning));
        } catch (Exception diagnosticFailure) {
            failure.addSuppressed(diagnosticFailure);
        }
        if (application != null) {
            try {
                Files.createDirectories(directory);
                Files.writeString(directory.resolve(name + ".application.log"), application.getLogs());
            } catch (Exception diagnosticFailure) {
                failure.addSuppressed(diagnosticFailure);
            }
        }
    }

    private static WebElement openCatalogueModal(String tab, String modalId) {
        try {
            click(By.id(tab + "-tab"));
            // Bootstrap selects the tab before its incoming pane finishes fading in.
            String pane = "#" + tab + "Pane.active.show";
            wait.until(browser -> Boolean.TRUE.equals(javascript().executeScript(
                    "const pane = document.querySelector(arguments[0]);"
                            + "return !!pane && getComputedStyle(pane).opacity === '1';", pane)));
            click(By.cssSelector(pane + " [data-bs-target='#" + modalId + "']"));
            return wait.until(ExpectedConditions.visibilityOfElementLocated(By.id(modalId)));
        } catch (RuntimeException failure) {
            captureModalFailure(modalId, failure);
            throw failure;
        }
    }

    private static void createSolution(String solutionKey) {
        WebElement modal = openCatalogueModal("solutions", "solutionModal");
        fill(modal, "solutionKey", solutionKey);
        fill(modal, "solutionTitle", "Secure communication service");
        new Select(modal.findElement(By.id("solutionType"))).selectByValue("SERVICE");
        new Select(modal.findElement(By.id("solutionOperatingModel")))
                .selectByValue("PRIVATE_CLOUD");
        modal.findElement(By.cssSelector("button[type='submit']")).click();
        waitForModalClosed("solutionModal");
        waitUntilPortfolioIdle();
        wait.until(textPresent(By.id("solutionsList"), "Secure communication service"));
    }

    private static void createProduct(String productKey) {
        WebElement modal = openCatalogueModal("products", "productModal");
        fill(modal, "productKey", productKey);
        fill(modal, "productManufacturer", "JUnit Vendor");
        fill(modal, "productName", "JUnit Product");
        fill(modal, "productVersion", "1.0");
        new Select(modal.findElement(By.id("productOperatingModel")))
                .selectByValue("PRIVATE_CLOUD");
        fill(modal, "productSource", "JUnit browser acceptance catalogue source");
        modal.findElement(By.cssSelector("button[type='submit']")).click();
        waitForModalClosed("productModal");
        waitUntilPortfolioIdle();
        wait.until(textPresent(By.id("productsList"), "JUnit Product"));
    }

    private static void verifyNonBlockingAnalysisAndReloadRecovery() {
        click(By.id("requirements-tab"));
        click(By.id("analyzeAllBtn"));

        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("portfolioJobCenter")));
        wait.until(browser -> !browser.findElements(
                By.cssSelector("#portfolioJobList .portfolio-job")).isEmpty());
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("portfolioBusy")));

        click(By.id("products-tab"));
        assertThat(wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.id("productsPane"))).isDisplayed()).isTrue();

        WebDriverWait analysisWait = new WebDriverWait(driver, Duration.ofMinutes(4));
        analysisWait.until(browser -> {
            String text = browser.findElement(By.id("portfolioJobList")).getText();
            return text.contains("Successful") || text.contains("Partial");
        });

        driver.navigate().refresh();
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("portfolioJobCenter")));
        wait.until(browser -> !browser.findElements(
                By.cssSelector("#portfolioJobList .portfolio-job")).isEmpty());
        assertThat(driver.findElements(
                By.cssSelector("#portfolioJobList .portfolio-job"))).isNotEmpty();
    }

    private static void verifyRequirementAndMatrixWorkspaces(long projectId,
                                                              long requirementId) {
        open("/projects/" + projectId + "/requirements/" + requirementId + "?lang=en",
                By.id("requirementMain"));
        wait.until(textPresent(By.id("currentText"), "secure communication"));
        assertThat(driver.findElement(By.id("currentText")).getText())
                .contains("secure communication");
        assertThat(driver.findElements(By.cssSelector("#versionList [data-version-id]")))
                .isNotEmpty();
        assertThat(driver.findElements(By.cssSelector("#snapshotList [data-snapshot-id]")))
                .isNotEmpty();

        // The list is rendered before the first snapshot finishes loading under the busy overlay.
        wait.until(ExpectedConditions.presenceOfElementLocated(
                By.cssSelector("#snapshotList [data-snapshot-id][aria-current='true']")));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("detailBusy")));
        By analysesTab = By.id("analyses-tab");
        click(analysesTab, ExpectedConditions.attributeToBe(analysesTab, "aria-selected", "true"));
        click(By.cssSelector("#snapshotList [data-snapshot-id]"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("snapshotDetail")));
        click(By.id("architecture-tab"));
        wait.until(browser -> !browser.findElements(
                By.cssSelector("#mappingTable tbody tr")).isEmpty());
        assertThat(driver.findElements(By.cssSelector("#mappingTable tbody tr")))
                .isNotEmpty();

        open("/projects/" + projectId + "/matrices?lang=en", By.id("matrixMain"));
        wait.until(browser -> !browser.findElements(
                By.cssSelector("#taxonomyMatrix .matrix-drilldown")).isEmpty());
        int before = driver.findElements(
                By.cssSelector("#taxonomyMatrix .matrix-drilldown")).size();
        fill("matrixSearch", "REQ-001");
        int after = driver.findElements(
                By.cssSelector("#taxonomyMatrix .matrix-drilldown")).size();
        assertThat(after).isBetween(1, before);
        click(By.cssSelector("#taxonomyMatrix .matrix-drilldown"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("cellDetail")));
        assertThat(driver.findElements(By.cssSelector("#cellDetailBody dt")).size())
                .isGreaterThanOrEqualTo(3);
    }

    private static void verifyGuidedImport(long projectId,
                                           long requirementId,
                                           String suffix) throws Exception {
        Path pdf = createRequirementPdf(suffix);
        try {
            open("/projects/" + projectId + "/import?lang=en", By.id("importMain"));
            driver.findElement(By.id("documentFile")).sendKeys(pdf.toAbsolutePath().toString());
            fill("documentTitle", "JUnit portfolio import source");
            click(By.cssSelector("#uploadForm button[type='submit']"));
            wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("reviewStep")));

            while (driver.findElements(By.cssSelector(".candidate-card")).size() < 3) {
                click(By.id("addManualCandidate"));
            }

            WebElement first = candidate(0);
            new Select(first.findElement(By.cssSelector(".candidate-decision")))
                    .selectByValue("VERSION");
            first = candidate(0);
            new Select(first.findElement(By.cssSelector(".candidate-target-requirement")))
                    .selectByValue(Long.toString(requirementId));
            fill(first, ".candidate-text",
                    "The platform shall encrypt communication and retain source provenance.");

            WebElement second = candidate(1);
            new Select(second.findElement(By.cssSelector(".candidate-decision")))
                    .selectByValue("NEW");
            fill(second, ".candidate-key", "REQ-IMP-A-" + suffix);
            fill(second, ".candidate-title", "Imported audit history requirement");
            fill(second, ".candidate-text",
                    "The platform shall retain an auditable history of architecture decisions.");

            WebElement third = candidate(2);
            new Select(third.findElement(By.cssSelector(".candidate-decision")))
                    .selectByValue("NEW");
            fill(third, ".candidate-key", "REQ-IMP-B-" + suffix);
            fill(third, ".candidate-title", "Imported offline operation requirement");
            fill(third, ".candidate-text",
                    "The platform shall continue operating without external connectivity.");

            click(By.id("reviewSummaryButton"));
            wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("summaryStep")));
            assertThat(driver.findElements(By.cssSelector("#importSummary tbody tr")).size())
                    .isGreaterThanOrEqualTo(3);
            click(By.id("confirmImport"));
            wait.until(textPresent(By.id("importInfo"), "imported successfully"));
            wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("portfolioMain")));
            wait.until(textPresent(By.cssSelector("#requirementsTable tbody"),
                    "REQ-IMP-A-" + suffix));
            wait.until(textPresent(By.cssSelector("#requirementsTable tbody"),
                    "REQ-IMP-B-" + suffix));
        } finally {
            Files.deleteIfExists(pdf);
        }
    }

    private static void verifyVersioningAndReports(long projectId) {
        open("/projects/" + projectId + "/versioning?lang=en", By.id("versioningMain"));
        wait.until(browser -> {
            String dsl = browser.findElement(By.id("dslPreview"))
                    .getDomProperty("textContent");
            return dsl != null && dsl.toLowerCase(Locale.ROOT).contains("portfolio");
        });
        assertThat(driver.findElement(By.id("dslPreview")).getDomProperty("textContent"))
                .contains("portfolio");
        assertThat(driver.findElements(By.cssSelector("#portfolioCounts .card"))).hasSize(4);

        String headBefore = driver.findElement(By.id("headCommit")).getText();
        fill("commitMessage", "JUnit reviewed portfolio " + System.nanoTime());
        click(By.cssSelector("#commitForm button[type='submit']"));
        wait.until(browser -> {
            String current = browser.findElement(By.id("headCommit")).getText();
            return !current.isBlank() && !current.equals(headBefore);
        });
        click(By.id("previewMaterialize"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.cssSelector("#materializePreview dl")));
        assertThat(driver.findElements(By.cssSelector("#materializePreview code")))
                .isNotEmpty();

        open("/projects/" + projectId + "/reports?lang=en", By.id("reportsMain"));
        click(By.id("previewReport"));
        WebElement frame = wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.id("reportPreviewFrame")));
        driver.switchTo().frame(frame);
        wait.until(textPresent(By.tagName("body"), "Project portfolio report"));
        driver.switchTo().defaultContent();
        assertThat(driver.findElement(By.id("previewBaseline")).getText()).isNotBlank();
        assertThat(driver.findElements(By.cssSelector("[href*='/reports/'], button[data-format]")))
                .isNotEmpty();
    }

    private static void verifyGuidedConflictDecision(String suffix) {
        open("/projects?lang=en", By.id("portfolioMain"));
        String cloudKey = "REQ-CLOUD-" + suffix;
        String hostingKey = "REQ-HOST-" + suffix;
        createRequirement(cloudKey, "Mandatory public cloud",
                "The solution must use public cloud hosting for all runtime services.");
        createRequirement(hostingKey, "External hosting prohibited",
                "The solution must not use external hosting and must remain on premises.");

        click(By.id("detectConflictsBtn"));
        waitUntilPortfolioIdle();
        click(By.id("conflicts-tab"));
        WebElement card = wait.until(browser -> browser.findElements(
                        By.cssSelector(".portfolio-conflict-card")).stream()
                .filter(WebElement::isDisplayed)
                .filter(element -> element.getText().contains(cloudKey)
                        && element.getText().contains(hostingKey))
                .findFirst().orElse(null));
        click(card.findElement(By.cssSelector(
                ".conflict-review[data-status='CONFIRMED']")));
        WebElement dialog = wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.id("guidedConflictDialog")));
        assertThat(dialog.findElement(By.id("guidedConflictRequirementA")).getText())
                .isNotBlank();
        assertThat(dialog.findElement(By.id("guidedConflictRequirementB")).getText())
                .isNotBlank();
        assertThat(dialog.findElement(By.id("guidedConflictEvidence")).getText())
                .isNotBlank();
        new Select(dialog.findElement(By.id("guidedConflictDecision")))
                .selectByValue("RESOLVED");
        fill(dialog, "guidedConflictResolution",
                "Use a private on-premises cloud; public-cloud wording is superseded.");
        dialog.findElement(By.cssSelector("button[type='submit']")).click();
        waitForModalClosed("guidedConflictDialog");
    }

    private static void verifyTaxonomyPickerAndProductComparison() {
        click(By.id("solutions-tab"));
        WebElement solution = wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.cssSelector(".portfolio-solution-card")));
        WebElement details = solution.findElement(By.cssSelector("details"));
        if (details.getAttribute("open") == null) {
            click(details.findElement(By.cssSelector("summary")));
        }
        WebElement input = solution.findElement(By.cssSelector(".solution-node-code"));
        assertThat(input.getAttribute("list")).isEqualTo("taxonomyNodeOptions");
        input.clear();
        input.sendKeys("secure");
        wait.until(browser -> !browser.findElements(
                By.cssSelector("#taxonomyNodeOptions option")).isEmpty());
        String suggestion = driver.findElement(
                By.cssSelector("#taxonomyNodeOptions option")).getAttribute("value");
        input.clear();
        input.sendKeys(suggestion, Keys.TAB);
        wait.until(browser -> {
            String title = input.getAttribute("title");
            return title != null && title.contains(suggestion);
        });
        assertThat(solution.findElements(By.cssSelector(".product-comparison")))
                .isNotEmpty();
    }

    private static void verifyResponsiveLayout() {
        driver.manage().window().setSize(new Dimension(390, 844));
        assertThat(horizontalOverflow()).isLessThanOrEqualTo(2L);

        driver.manage().window().setSize(new Dimension(1440, 1000));
        javascript().executeScript("document.documentElement.style.fontSize='200%'");
        assertThat(horizontalOverflow()).isLessThanOrEqualTo(2L);
        javascript().executeScript("document.documentElement.style.fontSize=''");
    }

    private static void submitModal(String modalId, Consumer<WebElement> formValues) {
        click(By.cssSelector("[data-bs-target='#" + modalId + "']"));
        WebElement modal = wait.until(
                ExpectedConditions.visibilityOfElementLocated(By.id(modalId)));
        formValues.accept(modal);
        modal.findElement(By.cssSelector("button[type='submit']")).click();
        waitForModalClosed(modalId);
        waitUntilPortfolioIdle();
    }

    private static void waitForModalClosed(String modalId) {
        try {
            wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id(modalId)));
            wait.until(ExpectedConditions.invisibilityOfElementLocated(
                    By.cssSelector(".modal-backdrop.show")));
            wait.until(browser -> {
                String classes = browser.findElement(By.tagName("body")).getAttribute("class");
                return classes == null || !classes.contains("modal-open");
            });
        } catch (RuntimeException failure) {
            captureModalFailure(modalId, failure);
            throw failure;
        }
    }

    private static void waitUntilPortfolioIdle() {
        wait.until(browser -> {
            String classes = browser.findElement(By.id("portfolioBusy")).getAttribute("class");
            return classes != null && classes.contains("d-none");
        });
    }

    /**
     * Performs a real native browser click after scrolling to a stable viewport
     * position. Explicit instant scrolling avoids racing Bootstrap's smooth
     * scrolling with WebDriver's native pointer hit test. Bootstrap may report a
     * trigger as clickable while the fading
     * backdrop still intercepts the pointer; retry only that transient browser
     * condition instead of bypassing it with JavaScript.
     */
    private static void click(By locator) {
        click(locator, null);
    }

    private static void click(By locator, ExpectedCondition<Boolean> activated) {
        wait.until(browser -> {
            var targets=browser.findElements(locator);
            if(!targets.isEmpty() && !targets.getFirst().findElements(By.xpath("ancestor::*[contains(concat(' ', normalize-space(@class), ' '), ' modal ')]")).isEmpty()) return true;
            return browser.findElements(By.cssSelector(".modal-backdrop.show")).isEmpty();
        });
        new WebDriverWait(driver, UI_WAIT_TIMEOUT)
                .ignoring(ElementClickInterceptedException.class)
                .ignoring(StaleElementReferenceException.class)
                .withMessage("Native click on " + locator)
                .until(browser -> {
                    if (activated != null && Boolean.TRUE.equals(activated.apply(browser))) return true;
                    WebElement element = browser.findElement(locator);
                    if (!element.isDisplayed() || !element.isEnabled()) return false;
                    javascript().executeScript(
                            "arguments[0].scrollIntoView({behavior:'instant',block:'center',inline:'nearest'});",
                            element);
                    element.click();
                    return activated == null || Boolean.TRUE.equals(activated.apply(browser));
                });
    }

    private static void click(WebElement element) {
        if(element.findElements(By.xpath("ancestor::*[contains(concat(' ', normalize-space(@class), ' '), ' modal ')]")).isEmpty())
            wait.until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector(".modal-backdrop.show")));
        new WebDriverWait(driver, UI_WAIT_TIMEOUT)
                .ignoring(ElementClickInterceptedException.class)
                .withMessage("Native click on " + element)
                .until(browser -> {
                    if (!element.isDisplayed() || !element.isEnabled()) return false;
                    javascript().executeScript(
                            "arguments[0].scrollIntoView({behavior:'instant',block:'center',inline:'nearest'});",
                            element);
                    element.click();
                    return true;
                });
    }

    private static void fill(String id, String value) {
        WebElement element = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id(id)));
        element.clear();
        element.sendKeys(value);
    }

    private static void fill(WebElement root, String selector, String value) {
        By locator = selector.startsWith(".") || selector.startsWith("#")
                ? By.cssSelector(selector) : By.id(selector);
        WebElement element = root.findElement(locator);
        element.clear();
        element.sendKeys(value);
    }

    private static WebElement candidate(int index) {
        return wait.until(browser -> {
            List<WebElement> candidates = browser.findElements(By.cssSelector(".candidate-card"));
            return candidates.size() > index ? candidates.get(index) : null;
        });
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

    private static Path createRequirementPdf(String suffix) throws Exception {
        Path file = Files.createTempFile("taxonomy-portfolio-" + suffix, ".pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                content.newLineAtOffset(50, 750);
                content.showText("The platform shall encrypt all external communication.");
                content.newLineAtOffset(0, -20);
                content.showText("The platform shall retain auditable architecture decisions.");
                content.newLineAtOffset(0, -20);
                content.showText("The platform shall continue operating without external connectivity.");
                content.endText();
            }
            document.save(file.toFile());
        }
        return file;
    }

    private static ExpectedCondition<Boolean> textPresent(By locator, String expectedText) {
        return browser -> {
            List<WebElement> elements = browser.findElements(locator);
            return !elements.isEmpty()
                    && elements.getFirst().getText().toLowerCase(Locale.ROOT)
                    .contains(expectedText.toLowerCase(Locale.ROOT));
        };
    }

    private static long horizontalOverflow() {
        Number value = (Number) javascript().executeScript("return Math.max(0, "
                + "document.documentElement.scrollWidth-document.documentElement.clientWidth)");
        return value.longValue();
    }

    private static JavascriptExecutor javascript() {
        return driver;
    }

    private static String uniqueSuffix() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private static void dismissOnboardingWhenShown() {
        List<WebElement> dismissButtons = driver.findElements(By.id("onboardingDismiss"));
        if (dismissButtons.isEmpty() || !dismissButtons.getFirst().isDisplayed()) {
            return;
        }
        dismissButtons.getFirst().click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("onboardingOverlay")));
    }
}
