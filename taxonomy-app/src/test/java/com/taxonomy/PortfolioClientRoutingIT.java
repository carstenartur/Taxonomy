package com.taxonomy;

import com.sun.net.httpserver.HttpServer;
import com.taxonomy.composition.architecture.ArchitectureLifecycleService;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.ContextMode;
import com.taxonomy.dto.ContextRef;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.WorkspaceInfo;
import com.taxonomy.editor.ArchitectureCommandPort.Context;
import com.taxonomy.portfolio.dto.PortfolioDtos;
import com.taxonomy.portfolio.model.PortfolioTypes;
import com.taxonomy.shared.config.I18nConfig;
import com.taxonomy.shared.controller.I18nApiController;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.NoAlertPresentException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Maven/Failsafe-owned routing contracts against actual browser modules,
 * Thymeleaf templates, native DOM events and a real HTTP fixture server.
 */
@Tag("browser")
@Tag("ui-acceptance")
@Tag("ci-app-shard-browser")
class PortfolioClientRoutingIT {
    @ParameterizedTest
    @ValueSource(strings = {"en", "de"})
    void contextualHelpOpensTheGraphSectionInANewTabAndPreservesWork(String language) throws Exception {
        String prefix = "/taxonomy";
        page.clearRoutes();
        routeCurrentContext(prefix);
        // The full workspace loads capabilities on startup; a missing response opens
        // the export-error dialog and correctly blocks interaction with the page beneath it.
        page.route("GET", prefix + "/api/capabilities", request -> PortfolioClientTestPage.json(200,
                Map.of("revision", "contextual-help-fixture", "features", List.of("architecture", "portfolio"),
                        "exports", List.of(), "reports", List.of())));
        page.route("GET", prefix + "/help", request -> PortfolioClientTestPage.json(200,
                List.of(Map.of("filename", "USER_GUIDE", "title", "Guide", "icon", "", "audience", "Everyone"))));
        page.route("GET", prefix + "/help/USER_GUIDE", request -> {
            var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
            try {
                org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.forLanguageTag(language));
                var response = new com.taxonomy.shared.controller.HelpController(new I18nConfig().messageSource()).getDoc("USER_GUIDE");
                return new PortfolioClientTestPage.Response(response.getStatusCode().value(), "text/html; charset=utf-8", response.getBody());
            } finally {
                org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous);
            }
        });
        page.open("index", prefix, "/", language, "localStorage.setItem('taxonomy_onboarded', 'true');");
        awaitTranslationContinuations();
        // Onboarding rearranges the task surface after its asynchronous account lookup.
        // Wait for that UI to exist, then use the same native click path as other client contracts.
        wait.until(ExpectedConditions.presenceOfElementLocated(By.id("analysisTaskProgress")));
        click(By.id("businessText"));
        driver.findElement(By.id("businessText")).clear();
        driver.findElement(By.id("businessText")).sendKeys("Unsaved contextual-help requirement");
        click(By.cssSelector("#applicationTools > summary"));
        click(By.cssSelector("#applicationTools [data-page='graph']"));
        String original = driver.getWindowHandle();
        var windows = driver.getWindowHandles();
        click(By.cssSelector("#tab-graph .context-help"));
        wait.until(web -> web.getWindowHandles().size() == windows.size() + 1);
        String help = driver.getWindowHandles().stream().filter(handle -> !windows.contains(handle)).findFirst().orElseThrow();
        try {
            driver.switchTo().window(help);
            wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("#helpDocBody p:has(> #guide-section-8) + h2")));
            assertThat(driver.getCurrentUrl()).endsWith("/taxonomy/?lang=" + language + "#help/USER_GUIDE/guide-section-8");
            assertThat(driver.findElement(By.id("tab-help")).isDisplayed()).isTrue();
            assertThat(driver.findElement(By.id("tab-analyze")).isDisplayed()).isFalse();
            assertThat(driver.executeScript("return document.activeElement.tagName")).isEqualTo("H2");
            assertThat(driver.executeScript("const r = document.activeElement.getBoundingClientRect(); return r.top >= 0 && r.top < innerHeight;")).isEqualTo(true);
            assertThat(driver.findElement(By.tagName("html")).getDomAttribute("lang")).isEqualTo(language);
        } finally {
            driver.close();
            driver.switchTo().window(original);
        }
        assertThat(driver.findElement(By.id("businessText")).getDomProperty("value")).isEqualTo("Unsaved contextual-help requirement");
        assertThat(driver.getCurrentUrl()).endsWith("#graph");
    }

    private static final List<String> PREFIXES = List.of("", "/taxonomy", "/teams/blue/taxonomy");
    private static final List<PageContract> PAGES = List.of(
            new PageContract("requirement-detail", "/requirements/7", "requirementHeading", "detailError"),
            new PageContract("portfolio-reports", "/reports", "reportsProject", "reportsError"),
            new PageContract("portfolio-versioning", "/versioning", "versioningProject", "versioningError"),
            new PageContract("portfolio-matrices", "/matrices", "matrixProject", "matrixError"),
            new PageContract("portfolio-import", "/import", "importProject", "importError"));
    private static final List<String> BRANCHES = List.of("main", "review/portfolio", "release/2026.10");
    private static final String JOB_STORAGE = "taxonomy.portfolio.analysisJobs.v2";
    private static final Instant LABEL_TIME = Instant.parse("2026-10-07T09:00:00Z");
    private static final String LABEL_TITLE = "ACTIVE <pump> & \"Planning\"";
    private static final String PORTFOLIO_REPOSITORY = "portfolio-architecture";
    private static final String PORTFOLIO_WORKSPACE = "portfolio-workspace";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, Object> JOB = Map.of("id", "job-7", "status", "SUCCESS", "items", List.of());
    private static final String OBSERVE_FETCH = """
            window.portfolioContractRequests = [];
            const observedFetch = window.fetch.bind(window);
            window.fetch = function (input, init) {
                window.portfolioContractRequests.push({
                    url: input instanceof Request ? input.url : String(input),
                    method: String(init?.method || (input instanceof Request ? input.method : 'GET')).toUpperCase(),
                    credentials: init?.credentials || (input instanceof Request ? input.credentials : '')
                });
                return observedFetch(input, init);
            };
            """;

    @TempDir static Path downloads;
    private static PortfolioClientTestPage page;
    private static RemoteWebDriver driver;
    private static WebDriverWait wait;
    private static HttpServer otherApplication;
    private static final AtomicInteger otherApplicationRequests = new AtomicInteger();
    private static String otherOrigin;

    @BeforeAll static void startBrowserAndOtherApplication() throws Exception {
        // A second local origin proves that the production fetch adapter never
        // intercepts another application's 202, without contacting the Internet.
        otherApplication = HttpServer.create(new InetSocketAddress("0.0.0.0", 0), 0);
        otherApplication.createContext("/", exchange -> {
            otherApplicationRequests.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            byte[] body = JSON.writeValueAsBytes(JOB);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
            exchange.getResponseHeaders().set("Access-Control-Expose-Headers", "Location");
            exchange.getResponseHeaders().set("Location", "/taxonomy/api/projects/42/analysis-jobs/job-7");
            exchange.sendResponseHeaders(202, body.length);
            try (var output = exchange.getResponseBody()) { output.write(body); }
        });
        otherApplication.start();
        String runtime = System.getProperty("taxonomy.test.browser", "");
        boolean local = runtime.equals("local") || (runtime.isBlank()
                && !System.getProperty("webdriver.chrome.driver", "").isBlank());
        if (!local) Testcontainers.exposeHostPorts(otherApplication.getAddress().getPort());
        page = new PortfolioClientTestPage(downloads);
        driver = page.driver();
        driver.manage().window().setSize(new Dimension(1440, 1000));
        wait = new WebDriverWait(driver, Duration.ofSeconds(20));
        otherOrigin = "http://" + URI.create(page.origin()).getHost() + ":" + otherApplication.getAddress().getPort();
    }

    @AfterAll static void stopBrowserAndOtherApplication() throws Exception {
        try { if (page != null) page.close(); }
        finally { if (otherApplication != null) otherApplication.stop(0); }
    }

    @Test void everyStandalonePageLoadsTheSharedUrlBootstrapBeforeFeatureCode() throws Exception {
        Map<String, String> features = new LinkedHashMap<>();
        features.put("projects", "taxonomy-portfolio");
        PAGES.forEach(contract -> features.put(contract.template(), contract.template()));
        for (var entry : features.entrySet()) {
            String html;
            try (var source = new ClassPathResource("templates/" + entry.getKey() + ".html").getInputStream()) {
                html = new String(source.readAllBytes(), StandardCharsets.UTF_8);
            }
            int bootstrap = html.indexOf("@{/js/taxonomy-i18n.js}");
            assertThat(bootstrap).as("%s uses the existing URL bootstrap", entry.getKey()).isNotNegative();
            assertThat(bootstrap).isLessThan(html.indexOf("@{/js/api/portfolio-api.js}"));
            assertThat(bootstrap).isLessThan(html.indexOf("@{/js/portfolio/" + entry.getValue() + ".js}"));
        }
    }

    @ParameterizedTest(name = "About resource links stay under [{0}]")
    @MethodSource("prefixes")
    void aboutResourceLinksStayWithinTheirMountedContext(String prefix) {
        installRoutes(prefix);
        open("index", prefix, "/", "localStorage.setItem('taxonomy_onboarded', 'true');");
        assertAboutResourceLinks(prefix);
    }

    @ParameterizedTest(name = "Late About resource links stay under [{0}]")
    @MethodSource("prefixes")
    void aboutResourceLinksWaitForTheirTemplateSection(String prefix) {
        installRoutes(prefix);
        open("index", prefix, "/", "localStorage.setItem('taxonomy_onboarded', 'true');");
        wait.until(ignored -> Boolean.TRUE.equals(driver.executeScript("""
                return document.readyState === 'complete'
                    && document.querySelectorAll('#aboutModal a[href^="/"]').length === 6;
                """)));
        // Exercise the real rendered section becoming available after document readiness.
        driver.executeScript("""
                const section = document.getElementById('aboutModal');
                section.remove();
                window.setTimeout(() => document.body.appendChild(section), 250);
                """);
        assertAboutResourceLinks(prefix);
    }

    private static void assertAboutResourceLinks(String prefix) {
        String expectedUrl = page.origin() + prefix + "/?lang=de";
        List<WebElement> links = new WebDriverWait(driver, Duration.ofSeconds(20))
                .withMessage(PortfolioClientRoutingIT::aboutResourceState)
                .until(browser -> {
                    if (!browser.getCurrentUrl().split("#", 2)[0].equals(expectedUrl)) return null;
                    List<WebElement> current = browser.findElements(By.cssSelector("#aboutModal a[href^='/']"));
                    return current.size() == 6 ? current : null;
                });
        assertThat(links)
                .as(PortfolioClientRoutingIT::aboutResourceState)
                .extracting(link -> link.getDomAttribute("href"))
                .containsExactly(prefix + "/LICENSE", prefix + "/swagger-ui.html",
                        prefix + "/THIRD-PARTY-NOTICES.md", prefix + "/NOTICE",
                        prefix + "/LICENSE", prefix + "/THIRD-PARTY-NOTICES.md");
    }

    private static String aboutResourceState() {
        try {
            String state = String.valueOf(driver.executeScript("""
                    return JSON.stringify({url:location.href, readyState:document.readyState,
                        modal:!!document.getElementById('aboutModal'),
                        hrefs:[...document.querySelectorAll('#aboutModal a[href^="/"]')]
                            .map(link => link.getAttribute('href'))});
                    """));
            return state.substring(0, Math.min(1200, state.length()));
        } catch (RuntimeException unavailable) {
            return "About resource state unavailable: " + unavailable.getClass().getSimpleName();
        }
    }

    @ParameterizedTest(name = "{1} initializes its project under [{0}]")
    @MethodSource("prefixesAndPages")
    void standalonePagesInitializeUnderTheirMountedContext(String prefix, PageContract contract) {
        installRoutes(prefix);
        open(contract.template(), prefix, "/projects/42" + contract.suffix(), """
                window.renderedErgonomicsStylesheet = document.querySelector(
                    'link[rel~="stylesheet"][href$="/css/taxonomy-ergonomics.css"]');
                """);
        if (contract.template().equals("requirement-detail")) {
            wait.until(ignored -> text("requirementKey").equals("REQ-7")
                    && text(contract.heading()).equals(requirement().get("title")) && hidden("detailBusy"));
        } else {
            wait.until(ignored -> text(contract.heading()).contains("P-42"));
        }
        assertThat(text(contract.error())).as("The initializer completes without a hidden page error").isEmpty();
        var stylesheets = driver.findElements(By.cssSelector(
                "link[rel~='stylesheet'][href$='/css/taxonomy-ergonomics.css']"));
        assertThat(stylesheets).as("Shared utilities reuse the rendered ergonomics stylesheet").hasSize(1);
        WebElement stylesheet = stylesheets.getFirst();
        assertThat(stylesheet.getDomAttribute("href")).isEqualTo(prefix + "/css/taxonomy-ergonomics.css");
        assertThat(driver.executeScript("return arguments[0] === window.renderedErgonomicsStylesheet;", stylesheet))
                .as("The original Thymeleaf stylesheet remains in the document").isEqualTo(true);
        assertThat(driver.executeScript("return arguments[0].sheet !== null && arguments[0].sheet.cssRules.length > 0;", stylesheet))
                .as("The context-aware stylesheet loaded successfully in the native browser").isEqualTo(true);
        assertThat(requests("GET", prefix + "/css/taxonomy-ergonomics.css"))
                .as("The stylesheet is fetched once from the mounted application").hasSize(1);
        if (!prefix.isEmpty()) {
            assertThat(requests("GET", "/css/taxonomy-ergonomics.css"))
                    .as("A prefixed deployment never requests the stylesheet from the server root").isEmpty();
        }
        assertThat(requests("GET", prefix + "/api/projects/42")).hasSize(1);
        if (List.of("portfolio-import", "portfolio-matrices", "portfolio-reports").contains(contract.template())) {
            assertThat(requests("GET", prefix + "/api/architecture/lifecycle"))
                    .as("Project navigation does not start an unrelated architecture lifecycle read").isEmpty();
        }
        assertProjectReturn(prefix, null);
        assertThat(driver.findElements(By.id("portfolioBack"))).isEmpty();
        if (contract.template().equals("requirement-detail")) {
            assertThat(href("matrixLink")).isEqualTo(prefix + "/projects/42/matrices?lang=de");
        }
        if (contract.template().equals("portfolio-reports")) {
            assertThat(href("versioningLink")).isEqualTo(prefix + "/projects/42/versioning?lang=de");
        }
        if (contract.template().equals("portfolio-versioning")) {
            assertThat(href("reportsLink")).isEqualTo(prefix + "/projects/42/reports?lang=de");
        }
    }

    @ParameterizedTest(name = "selected snapshot handoff retains workspace [{1}] under [{0}]")
    @MethodSource("prefixesAndWorkspaces")
    void workbenchLinkKeepsTheExactSelectedImmutableSnapshot(String prefix, String workspaceId) {
        installRoutes(prefix);
        var snapshots = List.of("snapshot-current", "snapshot-previous").stream().map(id ->
                new PortfolioDtos.SnapshotSummary(id, 42L, 7L, "REQ-7", 11L, 1, "job-7",
                        PortfolioTypes.AnalysisStatus.SUCCESS, "mock", "fixture-model", "catalogue-fixture",
                        "prompt-fixture", workspaceId, "main", "0123456789012345678901234567890123456789",
                        LABEL_TIME, 1L, 0, null)).toList();
        page.route("GET", prefix + "/api/projects/42/requirements/7/snapshots", request ->
                PortfolioClientTestPage.json(200, snapshots));
        var element = new RequirementElementView();
        element.setNodeCode("BP-1000");
        var architecture = new RequirementArchitectureView();
        architecture.setIncludedElements(List.of(element));
        var analysis = new AnalysisResult();
        analysis.setArchitectureView(architecture);
        for (var snapshot : snapshots) {
            var detail = new PortfolioDtos.SnapshotDetail(snapshot, analysis, null, null, null, List.of(), List.of());
            page.route("GET", prefix + "/api/projects/42/snapshots/" + snapshot.id(), request ->
                    PortfolioClientTestPage.json(200, detail));
        }
        open("requirement-detail", prefix, "/projects/42/requirements/7", workspaceSetup(workspaceId));
        By workbenchLink = By.cssSelector("#snapshotResultOverview a[href*='/architecture/workbench']");
        wait.until(ignored -> !driver.findElements(workbenchLink).isEmpty() && hidden("detailBusy"));
        click(By.id("analyses-tab"));
        String workspaceQuery = workspaceId == null ? null : "workspaceId=" + workspaceId + workspaceScopeAssertion(workspaceId);
        for (String snapshotId : List.of("snapshot-current", "snapshot-previous")) {
            if (snapshotId.equals("snapshot-previous")) {
                click(By.cssSelector("#snapshotList [data-snapshot-id='snapshot-previous']"));
            }
            wait.until(ignored -> hidden("detailBusy") && !driver.findElements(By.cssSelector(
                    "#snapshotList [data-snapshot-id='" + snapshotId + "'][aria-current='true']")).isEmpty());
            assertThat(text("detailError")).isEmpty();
            assertThat(driver.findElement(workbenchLink).getDomAttribute("href"))
                    .isEqualTo(prefix + "/architecture/workbench?projectId=42&snapshotId=" + snapshotId
                            + "&lang=de" + (workspaceQuery == null ? "" : "&" + workspaceQuery));
            assertThat(href("architectureWorkbenchLink")).isEqualTo(driver.findElement(workbenchLink).getDomAttribute("href"));
            assertThat(requests("GET", prefix + "/api/projects/42/snapshots/" + snapshotId)).singleElement()
                    .extracting(request -> queryPairs(request.query())).isEqualTo(queryPairs(workspaceQuery));
        }
    }

    @ParameterizedTest(name = "RepositoryState string branches render at [{0}]")
    @ValueSource(strings = {"", "/taxonomy", "/teams/blue/taxonomy"})
    void versioningRendersRealRepositoryStateBranchStrings(String prefix) {
        installRoutes(prefix);
        open("portfolio-versioning", prefix, "/projects/42/versioning", "");
        wait.until(ignored -> text("versioningProject").contains("P-42") && hidden("versioningBusy"));
        assertThat(text("versioningError")).isEmpty();
        assertThat(requests("GET", prefix + "/api/git/state")).hasSize(1);
        for (String id : List.of("commitBranch", "materializeBranch", "mergeSource", "mergeTarget")) {
            assertThat(new Select(element(id)).getOptions())
                    .extracting(option -> List.of(option.getText(), option.getDomProperty("value")))
                    .as("%s exposes every backend string as its visible label and submitted value", id)
                    .containsExactlyElementsOf(BRANCHES.stream().map(branch -> List.of(branch, branch)).toList());
        }
        assertThat(text("activeBranch")).isEqualTo("main");
        assertThat(href("reportsLink")).isEqualTo(prefix + "/projects/42/reports?lang=de");
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "de"})
    void projectGapReviewPreservesFrozenEvidenceAndExpectedRevision(String language) {
        String prefix = "/taxonomy";
        installRoutes(prefix);
        String key = "a".repeat(64);
        String fingerprint = "b".repeat(64);
        var candidate = Map.of("code", "IP-P", "assessedScore", 18.5, "recordedScore", 0, "reason", "Frozen reason");
        var observation = Map.of("snapshotId", "saved-1", "requirementKey", "REQ-7", "requirementVersion", 1,
                "minimumSuitabilityScore", 50, "reason", "Coverage gap", "candidates", List.of(candidate));
        var initial = Map.of("reviewKey", key, "familyCode", "IP-F", "familyName", "Family", "catalogueFingerprint", "archived",
                "evidenceFingerprint", fingerprint, "revision", 0, "classification", "UNDECIDED",
                "observations", List.of(observation), "history", List.of());
        page.route("GET", prefix + "/api/projects/42/product-gaps", request -> PortfolioClientTestPage.json(200, List.of(initial)));
        var command = new java.util.concurrent.atomic.AtomicReference<String>();
        page.route("POST", prefix + "/api/projects/42/product-gaps/" + key + "/reviews", request -> {
            command.set(request.body());
            var revised = new java.util.HashMap<String,Object>(initial);
            revised.put("revision", 1); revised.put("classification", "PROCURE");
            revised.put("history", List.of(Map.of("revision", 1, "classification", "PROCURE", "reviewer", "architect",
                    "reviewedAt", "2026-11-12T00:00:00Z", "rationale", "Supplier evidence", "evidenceFingerprint", fingerprint)));
            return PortfolioClientTestPage.json(200, revised);
        });
        page.open("portfolio-reports", prefix, "/projects/42/reports", language, "localStorage.clear();");
        wait.until(ignored -> text("reportsProject").contains("P-42") && hidden("reportsBusy"));
        element("projectProductGaps").findElement(By.tagName("summary")).sendKeys(org.openqa.selenium.Keys.ENTER);
        wait.until(ignored -> text("productGapFamilies").contains("IP-F"));
        var group = element("productGapFamilies").findElement(By.tagName("details"));
        group.findElement(By.tagName("summary")).sendKeys(org.openqa.selenium.Keys.ENTER);
        group.findElement(By.tagName("details")).findElement(By.tagName("summary")).click();
        assertThat(text("productGapFamilies")).contains("IP-P", "saved-1", "archived", "Frozen reason");
        new Select(element("class-" + key)).selectByValue("PROCURE");
        element("reason-" + key).sendKeys("Supplier evidence");
        click(By.cssSelector("#productGapFamilies form button[type=submit]"));
        wait.until(ignored -> text("productGapFamilies").contains("Supplier evidence"));
        assertThat(command.get()).contains("\"expectedRevision\":0", fingerprint, "PROCURE");
        assertThat(text("productGapStatus")).contains("1");
        element("productGapFilter").sendKeys("unrelated");
        wait.until(ignored -> element("productGapFamilies").getDomProperty("childElementCount").equals("0"));
    }

    @ParameterizedTest(name = "report downloads and matrix detail navigation retain [{0}]")
    @ValueSource(strings = {"", "/taxonomy", "/teams/blue/taxonomy"})
    void reportDownloadAndMatrixDetailNavigationRetainContext(String prefix) throws Exception {
        installRoutes(prefix);
        String filename = "portfolio-contract-" + Integer.toUnsignedString(prefix.hashCode()) + ".csv";
        page.route("GET", prefix + "/api/projects/42/reports/csv", request ->
                new PortfolioClientTestPage.Response(200, "text/csv", "requirement,coverage\nREQ-7,80\n")
                        .withHeader("Content-Disposition", "attachment; filename=" + filename));
        page.route("GET", prefix + "/api/projects/42/reports/html", request ->
                new PortfolioClientTestPage.Response(200, "text/html", "<!doctype html><title>Reviewed report</title><p>REQ-7</p>"));
        open("portfolio-reports", prefix, "/projects/42/reports", "");
        wait.until(ignored -> text("reportsProject").contains("P-42") && hidden("reportsBusy"));
        new Select(element("reportScope")).selectByValue("requirement");
        new Select(element("reportRequirement")).selectByValue("7");
        click(By.cssSelector(".report-download[data-format='csv']"));
        wait.until(ignored -> !requests("GET", prefix + "/api/projects/42/reports/csv").isEmpty());
        assertThat(requests("GET", prefix + "/api/projects/42/reports/csv").getFirst().query())
                .isEqualTo("requirementId=7&matrix=taxonomy");
        wait.until(ignored -> page.browser().downloadedFiles().contains(filename));
        assertThat(Files.readString(page.browser().download(filename))).contains("REQ-7,80");
        assertThat(driver.getCurrentUrl()).isEqualTo(page.origin() + prefix + "/projects/42/reports?lang=de");
        click(By.id("previewReport"));
        wait.until(ignored -> element("printReport").isEnabled());
        assertThat(requests("GET", prefix + "/api/projects/42/reports/html")).hasSize(1);
        assertThat(requests("GET", prefix + "/api/projects/42/reports/html").getFirst().query()).isEqualTo("requirementId=7");
        assertSameOriginCredentials(prefix + "/api/projects/42/reports/html?requirementId=7");

        open("portfolio-matrices", prefix, "/projects/42/matrices", "");
        wait.until(ignored -> text("matrixProject").contains("P-42") && hidden("matrixBusy"));
        click(By.cssSelector("#taxonomyMatrix table .matrix-drilldown[data-row='REQ-7'][data-column='NODE-1']"));
        WebElement link = wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("#cellDetailBody a")));
        assertThat(link.getDomAttribute("href")).isEqualTo(prefix + "/projects/42/requirements/7?lang=de");
    }

    @ParameterizedTest(name = "selected-project tools and requirement links retain [{0}]")
    @ValueSource(strings = {"", "/taxonomy", "/teams/blue/taxonomy"})
    void selectedProjectToolsAndRequirementLinksKeepContext(String prefix) {
        installRoutes(prefix);
        page.route("GET", prefix + "/api/projects", request -> PortfolioClientTestPage.json(200, List.of()));
        openPortfolio(prefix, "de", "");
        wait.until(ignored -> hidden("portfolioBusy"));
        assertThat(hidden("projectTools")).isTrue();
        assertThat(page.requests()).filteredOn(request -> List.of(prefix + "/api/workspace/current",
                        prefix + "/api/architecture/lifecycle", prefix + "/api/projects").contains(request.path()))
                .extracting(PortfolioClientTestPage.Request::path)
                .containsExactly(prefix + "/api/workspace/current", prefix + "/api/architecture/lifecycle", prefix + "/api/projects");
        assertThat(requests("GET", prefix + "/api/architecture/lifecycle")).singleElement().satisfies(request -> {
            assertThat(request.query()).isEqualTo("workspaceId=" + PORTFOLIO_WORKSPACE);
            assertThat(request.header("X-Taxonomy-Workspace-Id")).isEqualTo(PORTFOLIO_WORKSPACE);
        });
        page.route("GET", prefix + "/api/projects", request -> PortfolioClientTestPage.json(200, List.of(project(42), project(63))));
        openPortfolio(prefix, "de", "");
        for (int id : List.of(42, 63)) {
            if (id == 63) click(By.cssSelector(".project-select[data-project-id='63']"));
            wait.until(ignored -> text("selectedProjectKey").equals("P-" + id) && hidden("portfolioBusy"));
            assertThat(hidden("projectTools")).isFalse();
            Map.of("Import", "import", "Matrices", "matrices", "Reports", "reports", "Versioning", "versioning")
                    .forEach((name, path) -> assertPortfolioLink(href("project" + name + "Link"),
                            prefix + "/projects/" + id + "/" + path));
            WebElement row = driver.findElement(By.cssSelector("#requirementsTable tbody tr"));
            WebElement link = row.findElement(By.tagName("a"));
            assertPortfolioLink(link.getDomAttribute("href"), prefix + "/projects/" + id + "/requirements/7");
            assertThat(link.getText()).isEqualTo("Stop <pump> & \"verify\"");
            assertThat(link.getDomAttribute("aria-label")).contains("REQ-7");
            assertThat(link.findElements(By.tagName("pump"))).isEmpty();
            for (String action : List.of("requirement-analyze", "requirement-snapshots", "requirement-confirm")) {
                assertThat(row.findElements(By.className(action))).as("%s remains available", action).hasSize(1);
            }
        }
        // A failed project switch must clear the previously rendered targets
        // through the actual project-select UI.
        page.route("GET", prefix + "/api/projects/42/portfolio", request ->
                PortfolioClientTestPage.json(503, Map.of("detail", "Project read unavailable")));
        click(By.cssSelector(".project-select[data-project-id='42']"));
        wait.until(ignored -> text("portfolioError").contains("Project read unavailable") && hidden("portfolioBusy"));
        assertThat(hidden("projectTools")).isTrue();
        assertThat(href("projectImportLink")).as("A stale selected-project target is removed").isNull();
    }

    @ParameterizedTest(name = "import completion retains project and workspace [{1}] under [{0}]")
    @MethodSource("prefixesAndWorkspaces")
    void importCompletionStoresAUsableAnalysisJobAndReturnsToContext(String prefix, String workspaceId) {
        installRoutes(prefix);
        prepareImport(prefix, "/api/projects/42/analysis-jobs/job-7", workspaceId);
        String workspaceQuery = workspaceId == null ? null : "workspaceId=" + workspaceId + workspaceScopeAssertion(workspaceId);
        String portfolioReturn = prefix + "/projects?projectId=42&lang=de"
                + (workspaceQuery == null ? "" : "&" + workspaceQuery);
        assertProjectReturn(prefix, workspaceId);
        assertThat(requests("GET", prefix + "/api/projects/42")).singleElement()
                .extracting(request -> queryPairs(request.query())).isEqualTo(queryPairs(workspaceQuery));
        click(By.id("confirmImport"));
        wait.until(ignored -> !hidden("importInfo") && hidden("importBusy"));
        assertThat(text("importError")).isEmpty();
        assertThat(requests("POST", prefix + "/api/projects/42/requirements/import-review")).singleElement()
                .extracting(request -> queryPairs(request.query())).isEqualTo(queryPairs(workspaceQuery));
        JsonNode stored = readJobs();
        assertThat(stored.size()).isEqualTo(1);
        assertThat(stored.get(0).path("url").asText()).isEqualTo(page.origin() + prefix + "/api/projects/42/analysis-jobs/job-7");
        assertThat(stored.get(0).path("projectId").asInt()).isEqualTo(42);
        awaitImportReturn(portfolioReturn);
    }

    @ParameterizedTest(name = "analysis-job registration and real polling stay within [{0}]")
    @ValueSource(strings = {"", "/taxonomy", "/teams/blue/taxonomy"})
    void analysisJobRegistrationAndPollingStayInsideTheirApplication(String prefix) {
        installRoutes(prefix);
        openJobPage(prefix, "");
        assertThat(registerJob("/api/projects/42/analysis-jobs/job-7", runningJob())).isTrue();
        assertThat(readJobs().get(0).path("url").asText()).isEqualTo(page.origin() + prefix + "/api/projects/42/analysis-jobs/job-7");
        assertThat(readJobs().get(0).path("projectId").asInt()).isEqualTo(42);
        wait.until(ignored -> readJobs().get(0).path("job").path("status").asText().equals("SUCCESS"));
        assertThat(requests("GET", prefix + "/api/projects/42/analysis-jobs/job-7"))
                .singleElement().satisfies(request -> {
                    assertThat(request.query()).isEqualTo("workspaceId=");
                    assertThat(request.header("X-Taxonomy-Workspace-Id")).isEmpty();
                });
        assertSameOriginCredentials(prefix + "/api/projects/42/analysis-jobs/job-7?workspaceId=");
    }

    @Test void leavingPortfolioAbortsItsPendingJobReadAndRetainsTheServerJob() {
        String prefix="/taxonomy";
        installRoutes(prefix);
        page.route("GET",prefix + "/left-job-page",request -> new PortfolioClientTestPage.Response(200,"text/html; charset=utf-8",
                "<!doctype html><html lang=\"en\"><body><h1 id=\"leftJobPage\">Left portfolio</h1></body></html>"));
        openJobPage(prefix,"""
                sessionStorage.removeItem('portfolioPendingBody');sessionStorage.removeItem('portfolioReadAborted');
                const jobFetch=window.fetch.bind(window);
                window.fetch=async function(input,init){
                    const response=await jobFetch(input,init);
                    if(new URL(input instanceof Request?input.url:String(input),location.href).pathname.endsWith('/analysis-jobs/job-7')){
                        init?.signal?.addEventListener('abort',()=>sessionStorage.setItem('portfolioReadAborted','true'),{once:true});
                        const readBody=response.json.bind(response);
                        response.json=async function(){
                            sessionStorage.setItem('portfolioPendingBody','true');
                            // Hold consumption after the actual HTTP response, so the
                            // native departure deterministically owns an unfinished read.
                            await new Promise(()=>{});return readBody();
                        };
                    }
                    return response;
                };
                const leave=document.createElement('a');leave.id='leaveJobPage';leave.href='/taxonomy/left-job-page';
                leave.textContent='Leave portfolio';document.body.append(leave);
                """);
        assertThat(registerJob("/api/projects/42/analysis-jobs/job-7",runningJob())).isTrue();
        wait.until(ignored -> "true".equals(driver.executeScript("return sessionStorage.getItem('portfolioPendingBody');")));
        click(By.id("leaveJobPage"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("leftJobPage")));
        assertThat(driver.executeScript("return sessionStorage.getItem('portfolioReadAborted');"))
                .as("Native navigation aborts the pending portfolio job read").isEqualTo("true");
        assertThat(readJobs().get(0).path("job").path("id").asText()).isEqualTo("job-7");
        assertThat(readJobs().get(0).path("job").path("status").asText()).isEqualTo("RUNNING");
        assertThat(readJobs().get(0).has("lastPollError")).isFalse();
        assertThat(requests("GET",prefix + "/api/projects/42/analysis-jobs/job-7")).hasSize(1);
    }

    @Test void routeMatchingRemovesOnlyTheExactMountedPrefix() {
        for (PageContract contract : PAGES) {
            for (String path : List.of("/projects/42" + contract.suffix(),
                    "/taxonomy-other/projects/42" + contract.suffix(),
                    "/elsewhere/taxonomy/projects/42" + contract.suffix(),
                    "/taxonomy/projects/42" + contract.suffix() + "/extra")) {
                installRoutes("/taxonomy");
                page.openAt(contract.template(), "/taxonomy", path, "de", "localStorage.clear();" + OBSERVE_FETCH);
                assertThat(driver.executeScript("return window.TaxonomyI18n.getBasePath();")).isEqualTo("/taxonomy");
                awaitTranslationContinuations();
                assertThat(driver.executeScript("""
                        return window.portfolioContractRequests.filter(request =>
                            request.url === '/taxonomy/api/projects/42');
                        """))
                        .as("%s cannot initiate its project fetch for %s", contract.template(), path)
                        .isEqualTo(List.of());
                assertThat(requests("GET", "/taxonomy/api/projects/42"))
                        .as("%s must not initialize for %s", contract.template(), path).isEmpty();
                if (!contract.template().equals("requirement-detail")) assertThat(text(contract.heading())).isBlank();
            }
        }
    }

    @Test void backgroundSubmissionsRecognizeLegacyRootAndMountedPathsOnly() {
        String prefix = "/taxonomy";
        installRoutes(prefix);
        List<String> paths = List.of("/api/projects/42/analyses", "/taxonomy/api/projects/42/analyses",
                "/taxonomy/api/projects/42/requirements/7/analyses");
        for (String path : List.of(prefix + "/api/projects/42/analyses", prefix + "/api/projects/42/requirements/7/analyses",
                prefix + "/taxonomy-other/api/projects/42/analyses")) {
            page.route("POST", path, request -> PortfolioClientTestPage.json(202, JOB)
                    .withHeader("Location", prefix + "/api/projects/42/analysis-jobs/job-7"));
        }
        openJobPage(prefix, "");
        for (String path : paths) {
            assertThat(postStatus(path)).as("Accepted same-application work reaches the nonblocking adapter").isEqualTo(200L);
            assertThat(readJobs().get(0).path("projectId").asInt()).isEqualTo(42);
        }
        int previous = otherApplicationRequests.get();
        assertThat(postStatus(otherOrigin + "/taxonomy/api/projects/42/analyses")).isEqualTo(202L);
        assertThat(otherApplicationRequests.get()).isEqualTo(previous + 1);
        assertThat(postStatus("/taxonomy-other/api/projects/42/analyses")).isEqualTo(202L);
    }

    @Test void recoverySelectionSurvivesAnotherJobPollAndExpiresOnSnapshotChange() {
        String prefix = "/taxonomy";
        String jobs = "/api/projects/42/analysis-jobs/";
        String item = prefix + jobs + "stopped/items/27";
        installRoutes(prefix);
        page.route("GET", prefix + "/api/account/me", request -> PortfolioClientTestPage.json(200,
                Map.of("architectureMutationAllowed", true, "analysisExecutionAllowed", true)));
        page.route("GET", item + "/continuation", request -> PortfolioClientTestPage.json(200,
                Map.of("snapshotId", "saved-v1", "available", false, "reason", "MEMORY_PRESSURE: Test")));
        page.route("GET", item + "/recovery", request -> PortfolioClientTestPage.json(200,
                Map.of("itemId", 27, "attempt", 1, "requirementVersionId", 8, "continuationId", "journal",
                        "continuationVersion", 3, "available", true, "actions", List.of("SKIP", "RETRY"),
                        "questions", List.of(Map.of("key", "q1", "outcomeUncertain", true, "attempts", 1)))));
        page.route("GET", prefix + jobs + "neighbour", request -> PortfolioClientTestPage.json(200,
                Map.of("id", "neighbour", "projectId", 42, "status", "SUCCESS", "items", List.of())));
        openJobPage(prefix, "");
        var stoppedItem = new LinkedHashMap<String, Object>(Map.of("id", 27, "status", "PARTIAL",
                "requirementId", 7, "requirementKey", "RET-7", "requirementVersionId", 8,
                "requirementVersionNumber", 1, "attempt", 1, "snapshotId", "saved-v1"));
        var stopped = Map.<String, Object>of("id", "stopped", "projectId", 42,
                "status", "PARTIAL", "items", List.of(stoppedItem));
        assertThat(registerJob(jobs + "stopped", stopped)).isTrue();
        click(By.cssSelector(".job-toggle"));
        click(By.cssSelector(".job-continue"));
        var check = wait.until(ExpectedConditions.elementToBeClickable(By.cssSelector("#portfolioJobRecovery input")));
        wait.until(d -> check.equals(d.switchTo().activeElement()));
        check.sendKeys(Keys.SPACE);
        assertThat(check.isSelected()).isTrue();
        assertThat(registerJob(jobs + "neighbour", Map.of("id", "neighbour", "projectId", 42,
                "status", "RUNNING", "items", List.of()))).isTrue();
        wait.until(d -> !requests("GET", prefix + jobs + "neighbour").isEmpty()
                && d.findElements(By.cssSelector(".portfolio-job [role=progressbar][aria-valuetext]")).isEmpty());
        assertThat(check.isDisplayed()).isTrue();
        assertThat(check.isSelected()).isTrue();
        assertThat(driver.switchTo().activeElement()).isEqualTo(check);
        assertThat(requests("GET", item + "/recovery")).hasSize(1);
        stoppedItem.put("snapshotId", "saved-v2");
        assertThat(registerJob(jobs + "stopped", stopped)).isTrue();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("portfolioJobRecovery")));
        assertThat(driver.findElements(By.cssSelector("#portfolioJobRecovery [data-recovery-action]"))).isEmpty();
        assertThat(requests("POST", item + "/recover")).isEmpty();
    }

    @Test void externalSiblingAndMalformedJobLocationsAreNotStoredOrPolled() {
        String prefix = "/taxonomy";
        installRoutes(prefix);
        openJobPage(prefix, "");
        int externalRequests = otherApplicationRequests.get();
        for (String location : invalidJobLocations()) {
            assertThat(registerJob(location, JOB)).as("Reject job location %s", location).isFalse();
        }
        driver.executeAsyncScript("window.setTimeout(arguments[arguments.length - 1], 1700);");
        assertThat(readJobs().size()).isZero();
        assertThat(page.requests().stream().filter(request -> request.path().contains("/analysis-jobs/"))).isEmpty();
        assertThat(otherApplicationRequests.get()).as("Rejected locations cannot schedule a background poll")
                .isEqualTo(externalRequests);

        // The importer must apply the same URL boundary plus this page's own
        // project identity. Exercise its real confirm control and Location header.
        for (String location : Stream.concat(invalidJobLocations().stream(),
                Stream.of("/taxonomy/api/projects/63/analysis-jobs/job-7")).toList()) {
            installRoutes(prefix);
            prepareImport(prefix, location);
            click(By.id("confirmImport"));
            wait.until(ignored -> !hidden("importInfo") && hidden("importBusy"));
            assertThat(readJobs().size()).as("An imported job must belong to this project and application: %s", location).isZero();
            // Keep this fixture's review saved before opening the next case.
            // The redirect itself is verified separately across prefixes and workspaces.
            driver.executeScript("localStorage.setItem(arguments[0], arguments[1]);",
                    "taxonomy.portfolio.importDraft.42", PortfolioClientTestPage.json(importDraft()));
        }
    }

    @Test void restoredJobHistoryValidatesApplicationAndRecoversProjectIdentityBeforePolling() {
        String prefix = "/taxonomy";
        installRoutes(prefix);
        String valid = page.origin() + prefix + "/api/projects/42/analysis-jobs/job-7";
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("url", valid); entry.put("projectId", null); entry.put("job", runningJob());
        String stored = PortfolioClientTestPage.json(List.of(entry,
                Map.of("url", otherOrigin + prefix + "/api/projects/42/analysis-jobs/job-7", "job", runningJob())));
        int externalRequests = otherApplicationRequests.get();
        openJobPage(prefix, "localStorage.setItem(" + PortfolioClientTestPage.json(JOB_STORAGE) + ", "
                + PortfolioClientTestPage.json(stored) + ");");
        wait.until(ignored -> readJobs().size() == 1 && readJobs().get(0).path("job").path("status").asText().equals("SUCCESS"));
        assertThat(readJobs().get(0).path("projectId").asInt()).isEqualTo(42);
        assertThat(readJobs().get(0).path("url").asText()).isEqualTo(valid);
        assertThat(requests("GET", prefix + "/api/projects/42/analysis-jobs/job-7")).hasSize(1);
        assertThat(otherApplicationRequests.get()).as("Invalid restored history cannot poll another origin").isEqualTo(externalRequests);
    }

    @Test void jobProjectIdentityComesFromTheResourceAfterTheExactApplicationPrefix() {
        String prefix = "/api/projects/99/analysis-jobs/tenant";
        installRoutes(prefix);
        openJobPage(prefix, "");
        assertThat(registerJob("/api/projects/42/analysis-jobs/job-7", JOB)).isTrue();
        assertThat(readJobs().get(0).path("projectId").asInt()).isEqualTo(42);
    }

    @Test void projectNavigationUsesOneCompactLabelledToolbarDisclosure() {
        installRoutes("");
        page.route("GET", "/api/projects", request -> PortfolioClientTestPage.json(200, List.of()));
        openPortfolio("", "de", "");
        wait.until(ignored -> hidden("portfolioBusy"));
        assertThat(hidden("projectTools")).isTrue();
        assertThat(element("projectTools").getDomAttribute("class")).contains("dropdown");
        assertThat(element("projectToolsToggle").getDomAttribute("data-bs-toggle")).isEqualTo("dropdown");
        assertThat(driver.findElements(By.cssSelector("#projectTools .dropdown-menu"))).hasSize(1);
        assertThat(driver.findElement(By.cssSelector("#projectTools .dropdown-menu")).getDomAttribute("aria-labelledby"))
                .isEqualTo("projectToolsToggle");
        for (String name : List.of("Import", "Matrices", "Reports", "Versioning")) {
            assertThat(driver.findElements(By.cssSelector("#projectTools #project" + name + "Link"))).hasSize(1);
        }
    }

    @ParameterizedTest(name = "Project counts use localized singular/plural labels [{0}]")
    @MethodSource("projectCountLabels")
    void projectCountsUseLocalizedSingularAndPlural(String locale, List<String> expected) {
        String prefix = "/taxonomy";
        installRoutes(prefix);
        var projects = List.of(
                labelProject(40, PortfolioTypes.ProjectStatus.ACTIVE, 0, 0),
                labelProject(41, PortfolioTypes.ProjectStatus.ACTIVE, 1, 2),
                labelProject(42, PortfolioTypes.ProjectStatus.ACTIVE, 2, 1));
        page.route("GET", prefix + "/api/projects", request -> PortfolioClientTestPage.json(200, projects));
        for (var project : projects) {
            page.route("GET", prefix + "/api/projects/" + project.id() + "/portfolio", request ->
                    PortfolioClientTestPage.json(200, labelPortfolio(project, List.of(), List.of(), List.of())));
            page.route("GET", prefix + "/api/projects/" + project.id() + "/analysis-jobs", request ->
                    PortfolioClientTestPage.json(200, List.of()));
        }
        openPortfolio(prefix, locale, "");
        wait.until(ignored -> text("selectedProjectKey").equals("P-40") && hidden("portfolioBusy"));
        assertThat(driver.findElements(By.cssSelector("#projectList .project-select > .small.opacity-75")))
                .extracting(WebElement::getText)
                .as("Counts preserve noun capitalization and distinguish zero, one and two")
                .containsExactlyElementsOf(expected);
        assertThat(text("portfolioError")).isEmpty();
    }

    @ParameterizedTest(name = "Project statuses use shared translations without changing user data [{0}]")
    @MethodSource("projectStatusLabels")
    void projectStatusesUseSharedTranslationsWithoutChangingData(String locale, List<String> expected) {
        String prefix = "/taxonomy";
        installRoutes(prefix);
        var projects = new ArrayList<Object>();
        for (var status : PortfolioTypes.ProjectStatus.values()) {
            var project = labelProject(40 + status.ordinal(), status, 0, 0);
            projects.add(project);
            page.route("GET", prefix + "/api/projects/" + project.id() + "/portfolio", request ->
                    PortfolioClientTestPage.json(200, labelPortfolio(project, List.of(), List.of(), List.of())));
            page.route("GET", prefix + "/api/projects/" + project.id() + "/analysis-jobs", request ->
                    PortfolioClientTestPage.json(200, List.of()));
        }
        var future = labelProject(45, PortfolioTypes.ProjectStatus.ACTIVE, 0, 0);
        ObjectNode futureProject = (ObjectNode) JSON.readTree(PortfolioClientTestPage.json(future));
        futureProject.put("status", "FUTURE_REVIEW");
        ObjectNode futurePortfolio = (ObjectNode) JSON.readTree(
                PortfolioClientTestPage.json(labelPortfolio(future, List.of(), List.of(), List.of())));
        futurePortfolio.set("project", futureProject);
        projects.add(futureProject);
        page.route("GET", prefix + "/api/projects/45/portfolio", request ->
                PortfolioClientTestPage.json(200, futurePortfolio));
        page.route("GET", prefix + "/api/projects/45/analysis-jobs", request ->
                PortfolioClientTestPage.json(200, List.of()));
        page.route("GET", prefix + "/api/projects", request -> PortfolioClientTestPage.json(200, projects));

        openPortfolio(prefix, locale, "");
        wait.until(ignored -> text("selectedProjectKey").equals("P-40") && hidden("portfolioBusy"));
        assertThat(driver.findElements(By.cssSelector("#projectList .project-select .taxonomy-status[data-state][data-tone]")))
                .extracting(WebElement::getText).containsExactlyElementsOf(expected);
        assertThat(driver.findElements(By.cssSelector("#projectList .taxonomy-status")))
                .extracting(element -> element.getDomAttribute("data-state"))
                .containsExactly("PLANNING", "ACTIVE", "ON_HOLD", "COMPLETED", "ARCHIVED", "FUTURE_REVIEW");
        assertThat(driver.findElements(By.cssSelector("#projectList .taxonomy-entity-key")))
                .extracting(WebElement::getText).containsExactly("P-40", "P-41", "P-42", "P-43", "P-44", "P-45");
        assertThat(driver.findElements(By.cssSelector("#projectList .project-select > .small.mt-1:not(.opacity-75)")))
                .extracting(WebElement::getText).containsOnly(LABEL_TITLE);
        assertThat(driver.findElements(By.cssSelector("#projectList pump"))).isEmpty();

        for (int index = 0; index < expected.size(); index++) {
            int projectId = 40 + index;
            click(By.cssSelector(".project-select[data-project-id='" + projectId + "']"));
            wait.until(ignored -> text("selectedProjectKey").equals("P-" + projectId) && hidden("portfolioBusy"));
            assertThat(text("selectedProjectStatus")).isEqualTo(expected.get(index));
            assertThat(driver.findElement(By.id("selectedProjectKey")).getDomAttribute("class")).contains("taxonomy-entity-key");
            assertThat(text("selectedProjectTitle")).isEqualTo(LABEL_TITLE);
            assertThat(driver.findElements(By.cssSelector("#selectedProjectTitle pump"))).isEmpty();
        }
        assertThat(text("portfolioError")).isEmpty();
    }

    @ParameterizedTest(name = "Portfolio enum labels retain their machine values [{0}]")
    @ValueSource(strings = {"de", "en"})
    void portfolioEnumsUseSharedLabelsAndKeepTheirMachineValues(String locale) {
        String prefix = "/taxonomy";
        boolean german = locale.equals("de");
        installRoutes(prefix);
        var project = labelProject(42, PortfolioTypes.ProjectStatus.ACTIVE, 3, 1);
        var requirements = Stream.of(PortfolioTypes.ReviewStatus.values())
                .map(status -> labelRequirement(7 + status.ordinal(), status)).toList();
        var product = labelProduct();
        var solution = labelSolution(product);
        var conflict = labelConflict();
        page.route("GET", prefix + "/api/projects", request -> PortfolioClientTestPage.json(200, List.of(project)));
        page.route("GET", prefix + "/api/projects/42/portfolio", request ->
                PortfolioClientTestPage.json(200, labelPortfolio(project, requirements, List.of(solution), List.of(conflict))));
        page.route("GET", prefix + "/api/products", request -> PortfolioClientTestPage.json(200, List.of(product)));
        openPortfolio(prefix, locale, "");
        wait.until(ignored -> text("selectedProjectKey").equals("P-42") && hidden("portfolioBusy"));

        assertThat(driver.findElements(By.cssSelector("#requirementsTable tbody td:nth-child(5) .taxonomy-status[data-state][data-tone]")))
                .extracting(WebElement::getText)
                .containsExactlyElementsOf(german
                        ? List.of("Vorgeschlagen", "Bestätigt", "Verworfen")
                        : List.of("Proposed", "Confirmed", "Rejected"));
        assertThat(driver.findElements(By.cssSelector("#requirementsTable tbody td:nth-child(5) .taxonomy-status")))
                .extracting(element -> element.getDomAttribute("data-state"))
                .containsExactly("PROPOSED", "CONFIRMED", "REJECTED");

        click(By.id("solutions-tab"));
        wait.until(ignored -> driver.findElement(By.cssSelector("#solutionsList .portfolio-solution-card")).isDisplayed());
        assertThat(driver.findElement(By.cssSelector("#solutionsList h4")).getText()).isEqualTo(LABEL_TITLE);
        assertThat(driver.findElements(By.cssSelector("#solutionsList pump"))).isEmpty();
        assertThat(driver.findElements(By.cssSelector("#solutionsList .portfolio-card-meta strong")))
                .extracting(WebElement::getText)
                .containsExactlyElementsOf(german ? List.of("Wiederverwenden", "Ausgewählt") : List.of("Reuse", "Selected"));
        var action = new Select(driver.findElement(By.cssSelector(".solution-action-select")));
        assertThat(action.getOptions()).extracting(WebElement::getText)
                .containsExactlyElementsOf(german
                        ? List.of("Unentschieden", "Bereits erfüllt", "Wiederverwenden", "Ändern", "Erstellen", "Beschaffen",
                                "Organisatorisch", "Stilllegen oder ersetzen")
                        : List.of("Undecided", "Satisfied As Is", "Reuse", "Change", "Create", "Procure",
                                "Organizational", "Retire Or Replace"));
        assertThat(action.getOptions()).extracting(option -> option.getDomProperty("value"))
                .containsExactly("UNDECIDED", "SATISFIED_AS_IS", "REUSE", "CHANGE", "CREATE", "PROCURE",
                        "ORGANIZATIONAL", "RETIRE_OR_REPLACE");
        action.selectByValue("PROCURE");
        assertThat(action.getFirstSelectedOption().getDomProperty("value")).isEqualTo("PROCURE");

        String candidateDetails = "#solutionsList details:has(> form.add-product-candidate[data-project-solution-id='61'])";
        assertThat(driver.findElements(By.cssSelector(candidateDetails))).hasSize(1);
        click(By.cssSelector(candidateDetails + " > summary"));
        wait.until(ignored -> driver.findElement(By.cssSelector(candidateDetails + " .product-candidate-review")).isDisplayed());
        assertThat(driver.findElement(By.cssSelector(candidateDetails + " .taxonomy-status[data-state][data-tone]")).getText())
                .isEqualTo(german ? "Bestätigt" : "Confirmed");
        assertThat(driver.findElement(By.cssSelector(candidateDetails + " .small.text-body-secondary")).getText())
                .isEqualTo(german ? "80% · In engerer Auswahl" : "80% · Shortlisted");

        click(By.id("products-tab"));
        wait.until(ignored -> driver.findElement(By.cssSelector("#productsList .portfolio-product-card")).isDisplayed());
        assertThat(driver.findElement(By.cssSelector("#productsList .taxonomy-status[data-state][data-tone]")).getText())
                .isEqualTo(german ? "Support beendet" : "End Of Support");
        assertThat(driver.findElement(By.cssSelector("#productsList .portfolio-card-meta strong")).getText())
                .isEqualTo(german ? "SaaS" : "Saas");
        click(By.cssSelector("#productsList details > summary"));
        assertThat(driver.findElement(By.cssSelector("#productsList details[open]")).getText())
                .contains(german ? "80% · Verworfen" : "80% · Rejected");

        click(By.id("conflicts-tab"));
        wait.until(ignored -> driver.findElement(By.cssSelector("#conflictsList .portfolio-conflict-card")).isDisplayed());
        assertThat(driver.findElements(By.cssSelector("#conflictsList .taxonomy-status[data-state][data-tone]"))).extracting(WebElement::getText)
                .containsExactlyElementsOf(german ? List.of("Datenstandort", "Gelöst") : List.of("Data Location", "Resolved"));
        assertThat(driver.findElement(By.cssSelector("#conflictsList .conflict-assessment")).getText())
                .contains(german ? "Regelgewicht" : "Rule weight")
                .contains("80 / 100");
        String assessment = driver.findElement(By.cssSelector("#conflictsList .conflict-assessment")).getText();
        assertThat(assessment).contains(german ? "keine gemessene Wahrscheinlichkeit" : "not a measured probability");
        click(By.cssSelector("#conflictsList .conflict-review[data-status='CONFIRMED']"));
        wait.until(ignored -> driver.findElement(By.id("guidedConflictConfidence")).isDisplayed());
        assertThat(text("guidedConflictConfidence").replaceAll("\\s+", " "))
                .isEqualTo(assessment.replaceAll("\\s+", " "));
        assertThat(text("guidedConflictEvidence")).isEqualTo("Recorded evidence");
        assertThat(driver.findElement(By.id("guidedConflictDecision")).getDomProperty("value")).isEqualTo("CONFIRMED");
        assertThat(text("portfolioError")).isEmpty();
    }

    @ParameterizedTest(name = "Conflict rule weight retains missing/invalid/zero state [{0}]")
    @ValueSource(strings = {"undefined", "null", "NaN", "Infinity", "-0.1", "1.1", "'0.88'", "unknown-basis", "zero"})
    void conflictWeightStatesRemainDistinctInTheActualBrowser(String state) {
        installRoutes("");
        var project = labelProject(42, PortfolioTypes.ProjectStatus.ACTIVE, 0, 0);
        page.route("GET", "/api/projects", request -> PortfolioClientTestPage.json(200, List.of(project)));
        page.route("GET", "/api/projects/42/portfolio", request -> PortfolioClientTestPage.json(200,
                labelPortfolio(project, List.of(), List.of(), List.of(labelConflict()))));
        String mutation = switch (state) {
            case "unknown-basis" -> "payload.conflicts[0].confidenceBasis = 'UNRECORDED';";
            case "zero" -> "payload.conflicts[0].confidence = 0;";
            default -> "payload.conflicts[0].confidence = " + state + ";";
        };
        // Trusted fixture input after HTTP decoding also exercises JS-only NaN/Infinity.
        // The template, feature scripts, DOM, modal and browser remain unchanged.
        String fixtureInput = """
                const fixtureJson = Response.prototype.json;
                Response.prototype.json = async function () {
                    const payload = await fixtureJson.call(this);
                    if (new URL(this.url, location.href).pathname === '/api/projects/42/portfolio') {
                        %s
                    }
                    return payload;
                };
                """.formatted(mutation);
        openPortfolio("", "en", fixtureInput);
        wait.until(ignored -> text("selectedProjectKey").equals("P-42") && hidden("portfolioBusy"));
        click(By.id("conflicts-tab"));
        wait.until(ignored -> driver.findElement(By.cssSelector("#conflictsList .conflict-assessment")).isDisplayed());
        String assessment = driver.findElement(By.cssSelector("#conflictsList .conflict-assessment")).getText();
        if (state.equals("zero")) assertThat(assessment).contains("0 / 100");
        else assertThat(assessment).contains("—").doesNotContain("/ 100", "NaN", "Infinity", "%");
        assertThat(text("portfolioError")).isEmpty();
    }

    @Test void persistedJobsAreDiscoveredAfterDelayedTranslationsWithoutLosingFormDrafts() {
        String prefix = "/taxonomy";
        installRoutes(prefix);
        var releaseDictionary = new CountDownLatch(1);
        var releaseDiscovery = new CountDownLatch(1);
        var translations = new I18nApiController(new I18nConfig().messageSource()).getTranslations("de");
        page.route("GET", prefix + "/api/i18n/de", request -> {
            awaitFixtureResponse(releaseDictionary, "German dictionary");
            return PortfolioClientTestPage.json(200, translations);
        });
        page.route("GET", prefix + "/api/projects/42/analysis-jobs", request -> {
            awaitFixtureResponse(releaseDiscovery, "persisted project job list");
            return PortfolioClientTestPage.json(200, List.of(persistedJob(42)));
        });

        try {
            openPortfolio(prefix, "de", "");
            wait.until(ignored -> !requests("GET", prefix + "/api/i18n/de").isEmpty());
            double domReady = ((Number) driver.executeScript(
                    "return performance.getEntriesByType('navigation')[0].domContentLoadedEventEnd;")).doubleValue();
            assertThat(domReady).as("The actual document reached DOMContentLoaded").isPositive();
            awaitDiscoveryWindowElapsed(domReady);
            assertThat(driver.executeScript("return window.TaxonomyI18n.isLoaded();")).isEqualTo(false);
            assertThat(driver.executeScript("return localStorage.getItem('taxonomy.portfolio.projectId');")).isNull();
            assertThat(requests("GET", prefix + "/api/projects/42/analysis-jobs"))
                    .as("No project has been selected while the real dictionary response is held").isEmpty();
            assertThat(element("portfolioBusy").isDisplayed())
                    .as("Loading feedback remains visible during a slow dictionary").isTrue();
            for (String formId : List.of("projectForm", "requirementForm", "solutionForm", "productForm",
                    "guidedConflictForm", "portfolioDecisionForm")) {
                assertThat(element(formId).findElements(By.cssSelector("button[type='submit']")))
                        .as("Submit protection for %s during a slow dictionary", formId)
                        .isNotEmpty().noneMatch(WebElement::isEnabled);
            }
            assertThat(driver.getCurrentUrl()).isEqualTo(page.origin() + prefix + "/projects?lang=de");
            assertThat(page.requests()).filteredOn(request ->
                            !request.method().equals("GET") && !request.method().equals("HEAD"))
                    .as("Startup does not submit a form or write portfolio data").isEmpty();

            releaseDictionary.countDown();
            wait.until(ignored -> text("selectedProjectKey").equals("P-42") && hidden("portfolioBusy"));
            assertThat(text("selectedProjectStatus")).isEqualTo("Aktiv");
            click(By.cssSelector("[data-bs-target='#projectModal']"));
            wait.until(ignored -> element("projectTitle").isDisplayed());
            String draft = "Unsaved ACTIVE planning draft";
            element("projectTitle").sendKeys(draft);
            releaseDiscovery.countDown();
            click(By.cssSelector("#projectModal .btn-close"));
            wait.until(ignored -> !element("projectModal").isDisplayed());

            awaitPersistedJob(prefix, 42, "stored-42");
            assertThat(requests("GET", prefix + "/api/projects/42/analysis-jobs")).isNotEmpty();
            assertThat(element("projectTitle").getDomProperty("value")).isEqualTo(draft);
            assertThat(text("portfolioError")).isEmpty();
        } finally {
            releaseDictionary.countDown();
            releaseDiscovery.countDown();
            awaitTranslationContinuations();
            wait.until(ignored -> text("selectedProjectKey").equals("P-42") && hidden("portfolioBusy"));
        }
    }

    @Test void selectingAnotherProjectDiscoversItsPersistedJobsAfterStartup() {
        String prefix = "";
        installRoutes(prefix);
        for (int projectId : List.of(42, 63)) {
            page.route("GET", prefix + "/api/projects/" + projectId + "/analysis-jobs", request ->
                    PortfolioClientTestPage.json(200, List.of(persistedJob(projectId))));
        }
        openPortfolio(prefix, "de", "");
        wait.until(ignored -> text("selectedProjectKey").equals("P-42") && hidden("portfolioBusy"));
        awaitPersistedJob(prefix, 42, "stored-42");
        double firstSelection = ((Number) driver.executeScript("return performance.now();")).doubleValue();
        awaitDiscoveryWindowElapsed(firstSelection);

        element("projectFilter").sendKeys("Emergency");
        click(By.cssSelector(".project-select[data-project-id='63']"));
        wait.until(ignored -> text("selectedProjectKey").equals("P-63") && hidden("portfolioBusy"));
        awaitPersistedJob(prefix, 63, "stored-63");
        assertThat(requests("GET", prefix + "/api/projects/63/analysis-jobs")).isNotEmpty();
        assertThat(element("projectFilter").getDomProperty("value")).isEqualTo("Emergency");
        assertThat(text("portfolioError")).isEmpty();
    }

    @Test void savingProjectDuringItsOpeningTransitionClosesOnlyThatOpening() {
        installRoutes("");
        var created = new java.util.concurrent.atomic.AtomicBoolean();
        page.route("GET", "/api/projects", request -> PortfolioClientTestPage.json(200,
                created.get() ? List.of(project(42), project(99)) : List.of(project(42))));
        page.route("POST", "/api/projects", request -> {
            created.set(true);
            return PortfolioClientTestPage.json(201, project(99));
        });
        page.route("GET", "/api/projects/99/portfolio", request -> PortfolioClientTestPage.json(200, portfolio(99)));
        page.route("GET", "/api/projects/99/analysis-jobs", request -> PortfolioClientTestPage.json(200, List.of()));
        openPortfolio("", "de", """
                const timing = document.createElement('style');
                timing.textContent = '#projectModal.fade .modal-dialog { transition-duration: 5s !important; }';
                document.head.append(timing);
                window.projectModalEvents = [];
                ['show.bs.modal','shown.bs.modal','hidden.bs.modal'].forEach(name => {
                    document.addEventListener(name, event => {
                        if (event.target.id === 'projectModal') window.projectModalEvents.push(name);
                    }, true);
                });
                const requestProject = window.fetch.bind(window);
                window.fetch = function(input, options) {
                    return requestProject(input, options).then(response => {
                        if (String(options?.method).toUpperCase() === 'POST'
                                && new URL(response.url, location.href).pathname === '/api/projects') {
                            window.projectResponseBeforeShown = !window.projectModalEvents.includes('shown.bs.modal');
                        }
                        return response;
                    });
                };
                """);
        wait.until(ignored -> text("selectedProjectKey").equals("P-42") && hidden("portfolioBusy"));
        click(By.cssSelector("[data-bs-target='#projectModal']"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("projectModal")));
        element("projectKey").sendKeys("P-99");
        element("projectTitle").sendKeys("A fast saved project");
        element("projectDescription").sendKeys("The real response arrives during the real opening transition.");
        click(By.cssSelector("#projectForm button[type='submit']"));
        wait.until(ignored -> text("selectedProjectKey").equals("P-99") && hidden("portfolioBusy"));
        assertThat(driver.executeScript("return window.projectResponseBeforeShown;"))
                .as("The successful real HTTP response arrived before Bootstrap's public shown event").isEqualTo(true);
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("projectModal")));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector(".modal-backdrop.show")));
        assertThat(requests("POST", "/api/projects")).hasSize(1);

        click(By.cssSelector("[data-bs-target='#projectModal']"));
        wait.until(ignored -> ((Number) driver.executeScript("""
                return window.projectModalEvents.filter(name => name === 'shown.bs.modal').length;
                """)).intValue() == 2);
        assertThat(element("projectModal").isDisplayed()).as("A later opening must not inherit the previous close intent").isTrue();
        assertThat(element("projectTitle").getDomProperty("value")).isEmpty();
        assertThat(requests("POST", "/api/projects")).hasSize(1);
        click(By.cssSelector("#projectModal .btn-close"));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("projectModal")));
    }

    private static Stream<Arguments> projectCountLabels() {
        return Stream.of(
                Arguments.of("de", List.of("0 Anforderungen · 0 Lösungen", "1 Anforderung · 2 Lösungen", "2 Anforderungen · 1 Lösung")),
                Arguments.of("en", List.of("0 requirements · 0 solutions", "1 requirement · 2 solutions", "2 requirements · 1 solution")));
    }

    private static Stream<Arguments> projectStatusLabels() {
        return Stream.of(
                Arguments.of("de", List.of("In Planung", "Aktiv", "Pausiert", "Abgeschlossen", "Archiviert", "Future Review")),
                Arguments.of("en", List.of("Planning", "Active", "On Hold", "Completed", "Archived", "Future Review")));
    }

    private static PortfolioDtos.ProjectView labelProject(long id, PortfolioTypes.ProjectStatus status,
                                                         int requirements, int solutions) {
        return new PortfolioDtos.ProjectView(id, "P-" + id, LABEL_TITLE, "Reviewed portfolio",
                status, "qa-reviewer", "shared", null, null, null, null, LABEL_TIME, LABEL_TIME,
                requirements, solutions, 0);
    }

    private static PortfolioDtos.ConflictView labelConflict() {
        return new PortfolioDtos.ConflictView(51L, 42L, 7L, "REQ-7", 8L, "REQ-8",
                PortfolioTypes.ConflictType.DATA_LOCATION, PortfolioTypes.ConflictStatus.RESOLVED,
                "Reviewed data location", "Recorded evidence", 0.8, "Reviewed resolution",
                LABEL_TIME, "qa-reviewer", LABEL_TIME,
                PortfolioDtos.ConflictConfidenceBasis.UNCALIBRATED_RULE_WEIGHT);
    }

    private static PortfolioDtos.ProjectPortfolioView labelPortfolio(
            PortfolioDtos.ProjectView project, List<PortfolioDtos.RequirementView> requirements,
            List<PortfolioDtos.ProjectSolutionView> solutions, List<PortfolioDtos.ConflictView> conflicts) {
        var matrix = new PortfolioDtos.MatrixView(List.of(), List.of(), Map.of());
        return new PortfolioDtos.ProjectPortfolioView(project,
                new PortfolioDtos.PortfolioMetrics(requirements.size(), 0, 0, requirements.size(),
                        solutions.size(), Map.of(), 0, 0, conflicts.size(), 0),
                requirements, List.of(), solutions, conflicts, matrix, matrix, matrix);
    }

    private static PortfolioDtos.RequirementView labelRequirement(long id, PortfolioTypes.ReviewStatus review) {
        var version = new PortfolioDtos.RequirementVersionView(id + 100, 1, "Stop the pump safely.",
                "content-hash-" + id, "Reviewed text", "qa-reviewer", LABEL_TIME, null);
        return new PortfolioDtos.RequirementView(id, 42L, "REQ-" + id, LABEL_TITLE,
                PortfolioTypes.RequirementStatus.APPROVED, 60, PortfolioTypes.Criticality.MEDIUM,
                PortfolioTypes.RequirementType.FUNCTIONAL, review, "qa-reviewer", version.id(),
                null, LABEL_TIME, LABEL_TIME, version);
    }

    private static PortfolioDtos.ProductView labelProduct() {
        var coverage = new PortfolioDtos.TaxonomyCoverageView(91L, "CP-1", 80,
                "Recorded coverage evidence", PortfolioTypes.ReviewStatus.REJECTED, "qa-reviewer", LABEL_TIME);
        return new PortfolioDtos.ProductView(71L, "PRODUCT-71", "Example", "Control", "Reviewed product", "1.0",
                PortfolioTypes.ProductStatus.END_OF_SUPPORT, null, "Reviewed license", PortfolioTypes.OperatingModel.SAAS,
                "Reviewed platform", "Reviewed security", "Reviewed compliance", null, null, null,
                "Recorded source", LABEL_TIME, "qa-reviewer", LABEL_TIME, LABEL_TIME, List.of(coverage));
    }

    private static PortfolioDtos.ProjectSolutionView labelSolution(PortfolioDtos.ProductView product) {
        var solution = new PortfolioDtos.SolutionView(31L, "SOLUTION-31", LABEL_TITLE, "Reviewed solution",
                PortfolioTypes.SolutionType.APPLICATION, PortfolioTypes.OperatingModel.SAAS,
                PortfolioTypes.LifecycleStatus.ACTIVE, 3, "qa-reviewer", "Example",
                null, null, null, null, Map.of(), LABEL_TIME, LABEL_TIME, List.of());
        var candidate = new PortfolioDtos.SolutionProductCandidateView(81L, 61L, product, 80,
                null, "Reviewed strengths", null, null, 0.8, PortfolioTypes.ReviewStatus.CONFIRMED,
                PortfolioTypes.ProductSelectionStatus.SHORTLISTED, "qa-reviewer", LABEL_TIME);
        return new PortfolioDtos.ProjectSolutionView(61L, 42L, solution,
                PortfolioTypes.ProjectSolutionStatus.SELECTED, PortfolioTypes.ActionStatus.REUSE, 60,
                "Reviewed rationale", "qa-reviewer", LABEL_TIME, LABEL_TIME, List.of(), List.of(candidate));
    }

    private static void awaitDiscoveryWindowElapsed(double since) {
        wait.until(ignored -> Boolean.TRUE.equals(driver.executeScript(
                "return performance.now() - arguments[0] > 4500;", since)));
    }

    private static void awaitFixtureResponse(CountDownLatch gate, String resource) {
        try {
            if (!gate.await(20, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting to release " + resource);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while holding " + resource, interrupted);
        }
    }

    private static void awaitPersistedJob(String prefix, int projectId, String jobId) {
        String expected = page.origin() + prefix + "/api/projects/" + projectId + "/analysis-jobs/" + jobId;
        try {
            new WebDriverWait(driver, Duration.ofSeconds(6))
                    .until(ignored -> renderedJobUrls().contains(expected));
        } catch (TimeoutException absent) {
            // Report missing rendered content as the contract assertion below.
        }
        assertThat(renderedJobUrls()).as("The selected project's persisted job is rendered").contains(expected);
    }

    private static List<String> renderedJobUrls() {
        Object result = driver.executeScript("""
                return [...document.querySelectorAll('#portfolioJobList .portfolio-job')].filter(card => {
                    const rect = card.getBoundingClientRect();
                    const style = getComputedStyle(card);
                    return rect.width > 0 && rect.height > 0
                        && style.display !== 'none' && style.visibility !== 'hidden';
                }).map(card => card.dataset.jobUrl);
                """);
        return ((List<?>) result).stream().map(String.class::cast).toList();
    }

    private static PortfolioDtos.AnalysisJobView persistedJob(int projectId) {
        var item = new PortfolioDtos.AnalysisJobItemView(701L, 7L, "REQ-7", 11L, 1,
                PortfolioTypes.AnalysisStatus.SUCCESS, "stored-snapshot-" + projectId, 1,
                LABEL_TIME, LABEL_TIME, null);
        return new PortfolioDtos.AnalysisJobView("stored-" + projectId, (long) projectId,
                PortfolioTypes.AnalysisStatus.SUCCESS, "persisted-" + projectId, null, 25,
                "qa-reviewer", PORTFOLIO_WORKSPACE, LABEL_TIME, LABEL_TIME, LABEL_TIME,
                1, 1, 0, 0, null, List.of(item));
    }

    private static Stream<String> prefixes() {
        return PREFIXES.stream();
    }

    private static Stream<Arguments> prefixesAndPages() {
        return Stream.concat(PREFIXES.stream(), Stream.of("/css"))
                .flatMap(prefix -> PAGES.stream().map(contract -> Arguments.of(prefix, contract)));
    }

    private static Stream<Arguments> prefixesAndWorkspaces() {
        // No pin follows the current session; an empty pin explicitly selects shared scope.
        return PREFIXES.stream().flatMap(prefix -> Stream.<String>of(null, "", "private-source")
                .map(workspaceId -> Arguments.of(prefix, workspaceId)));
    }

    private static void open(String template, String prefix, String path, String setup) {
        page.open(template, prefix, path, "de", "localStorage.clear();\n" + OBSERVE_FETCH + setup);
    }

    private static void openPortfolio(String prefix, String locale, String setup) {
        var workspace = new WorkspaceInfo(PORTFOLIO_WORKSPACE, "qa-reviewer", "Portfolio workspace",
                "main", "main", false, null, LABEL_TIME, LABEL_TIME,
                "READY", "INTERNAL_SHARED", PORTFOLIO_REPOSITORY, null, false, true);
        var context = new Context(PORTFOLIO_REPOSITORY, PORTFOLIO_WORKSPACE, "main",
                (String) repository().get("headCommit"), 1, "qa-reviewer", "PRIVATE_WORKSPACE");
        page.route("GET", prefix + "/api/workspace/current", request -> PortfolioClientTestPage.json(200, workspace));
        page.route("GET", prefix + "/api/architecture/lifecycle", request -> PortfolioClientTestPage.json(200,
                new ArchitectureLifecycleService.Overview(context, "Portfolio architecture", "WORKSPACE_REVISION",
                        "READY", "CHECKPOINTED", true, List.of(), List.of(), List.of())));
        page.open("projects", prefix, "/projects", locale, "localStorage.clear();\n" + OBSERVE_FETCH + setup);
    }

    private static void openJobPage(String prefix, String setup) {
        String html = """
                <!doctype html><html lang="de"><head><meta charset="utf-8"><title>Portfolio job URL contract</title></head>
                <body><main><section aria-labelledby="portfolioMetricsHeading"><h1 id="portfolioMetricsHeading">Jobs</h1></section></main>
                <div id="portfolioStatus" role="status"></div><div id="portfolioInfo"></div><div id="portfolioError" role="alert"></div>
                <script>localStorage.clear();%s%s</script>
                <script src="%s/js/taxonomy-i18n.js"></script>
                <script src="%s/js/shared/taxonomy-utils.js"></script>
                <script src="%s/js/api/taxonomy-api-client.js"></script>
                <script src="%s/js/api/portfolio-api.js"></script>
                <script src="%s/js/portfolio/portfolio-journal-recovery.js"></script>
                <script src="%s/js/portfolio/taxonomy-portfolio-async.js"></script></body></html>
                """.formatted(OBSERVE_FETCH, setup, prefix, prefix, prefix, prefix, prefix, prefix);
        page.openHtml(prefix, "/projects", html);
        wait.until(ignored -> Boolean.TRUE.equals(driver.executeScript("return typeof window.taxonomyPortfolioRegisterJob === 'function';")));
    }

    private static void prepareImport(String prefix, String location) {
        prepareImport(prefix, location, null);
    }

    private static void prepareImport(String prefix, String location, String workspaceId) {
        page.route("POST", prefix + "/api/projects/42/requirements/import-review", request ->
                PortfolioClientTestPage.json(200, Map.of("analysisJob", JOB)).withHeader("Location", location));
        open("portfolio-import", prefix, "/projects/42/import", workspaceSetup(workspaceId) + "localStorage.setItem('taxonomy.portfolio.importDraft.42', "
                + PortfolioClientTestPage.json(PortfolioClientTestPage.json(importDraft())) + ");");
        wait.until(ignored -> text("importProject").contains("P-42") && !hidden("restoreDraft"));
        click(By.id("restoreDraft"));
        wait.until(ignored -> !hidden("reviewStep"));
        click(By.id("reviewSummaryButton"));
        wait.until(ignored -> !hidden("summaryStep"));
    }

    private static String workspaceScopeAssertion(String workspaceId) {
        return "&workspaceScopeKey=" + (workspaceId.isEmpty() ? "__shared__" : workspaceId);
    }

    private static List<String> queryPairs(String query) {
        // Parameter order is not part of the scope contract. Preserve every pair,
        // including duplicates or empty values, so extra or missing scope is rejected.
        return query == null ? List.of() : Stream.of(query.split("&", -1)).sorted().toList();
    }

    private static String workspaceSetup(String workspaceId) {
        return workspaceId == null ? "" : """
                const contractPageUrl = new URL(window.location.href);
                contractPageUrl.searchParams.set('workspaceId', %s);
                window.history.replaceState(null, '', contractPageUrl);
                """.formatted(PortfolioClientTestPage.json(workspaceId));
    }

    private static void awaitImportReturn(String expectedPath) {
        // An actual beforeunload dialog, if shown, belongs to the native browser;
        // accepting it allows the production 1200ms return navigation to finish.
        try { new WebDriverWait(driver, Duration.ofSeconds(3)).until(ExpectedConditions.alertIsPresent()).accept(); }
        catch (TimeoutException | NoAlertPresentException absent) { /* Navigation may complete without a dialog. */ }
        wait.until(ignored -> driver.getCurrentUrl().equals(page.origin() + expectedPath));
    }

    private static Map<String, Object> importDraft() {
        return Map.of("projectId", 42, "fileName", "reviewed-requirements.docx", "totalPages", 1, "warnings", List.of(),
                "candidates", List.of(Map.of("id", 1, "key", "REQ-8", "title", "Close valve", "text", "Close the valve.",
                        "type", "FUNCTIONAL", "priority", 60, "criticality", "MEDIUM", "decision", "NEW", "origin", "RULE")));
    }

    private static List<String> invalidJobLocations() {
        String authority = page.origin().substring("http://".length());
        return List.of(otherOrigin + "/taxonomy/api/projects/42/analysis-jobs/job-7",
                "//elsewhere.example.test/api/projects/42/analysis-jobs/job-7",
                "/taxonomy-other/api/projects/42/analysis-jobs/job-7",
                page.origin() + "/api/projects/42/analysis-jobs/job-7",
                "/taxonomy/api/projects/42/analysis-jobs/job-7/retry-failed",
                "/taxonomy/api/projects/42/analysis-jobs/job-7?next=/outside",
                "/taxonomy/api/projects/42/analysis-jobs/job-7#fragment",
                "http://user:secret@" + authority + "/taxonomy/api/projects/42/analysis-jobs/job-7",
                "https://[", "/taxonomy/api/projects/42/analysis-jobs/job%2Foutside");
    }

    private static boolean registerJob(String location, Map<String, Object> job) {
        return Boolean.TRUE.equals(driver.executeScript("return window.taxonomyPortfolioRegisterJob(arguments[0], arguments[1]);", location, job));
    }

    private static long postStatus(String path) {
        Object value = driver.executeAsyncScript("""
                const complete = arguments[arguments.length - 1];
                fetch(arguments[0], {method: 'POST'}).then(response => complete(response.status),
                    error => complete(String(error)));
                """, path);
        assertThat(value).as("A real HTTP request completed for %s", path).isInstanceOf(Number.class);
        return ((Number) value).longValue();
    }

    private static JsonNode readJobs() {
        return JSON.readTree((String) driver.executeScript("return localStorage.getItem(arguments[0]) || '[]';", JOB_STORAGE));
    }

    private static void assertSameOriginCredentials(String url) {
        Object credentials = driver.executeScript("""
                return window.portfolioContractRequests.filter(request => request.url === arguments[0])
                    .map(request => request.credentials);
                """, url);
        assertThat(credentials).isEqualTo(List.of("same-origin"));
    }

    private static void awaitTranslationContinuations() {
        Object result = driver.executeAsyncScript("""
                const complete = arguments[arguments.length - 1];
                window.TaxonomyI18n.ready().then(() => queueMicrotask(() => complete(true)),
                    error => complete(String(error)));
                """);
        assertThat(result).as("Existing asynchronous page initialization has passed its i18n readiness boundary").isEqualTo(true);
    }

    private static List<PortfolioClientTestPage.Request> requests(String method, String path) {
        return page.requests().stream().filter(request -> request.method().equals(method) && request.path().equals(path)).toList();
    }

    private static void click(By selector) {
        new WebDriverWait(driver, Duration.ofSeconds(20))
                .ignoring(ElementClickInterceptedException.class)
                .ignoring(StaleElementReferenceException.class)
                .withMessage(() -> "Native click on " + selector + "; " + interactionState(selector))
                .until(browser -> {
                    WebElement control = browser.findElement(selector);
                    if (!control.isDisplayed() || !control.isEnabled()) return false;
                    driver.executeScript("arguments[0].scrollIntoView({behavior:'instant',block:'center',inline:'nearest'});", control);
                    if (!Boolean.TRUE.equals(driver.executeScript("""
                            const element = arguments[0], bounds = element.getBoundingClientRect();
                            const target = document.elementFromPoint(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
                            return target === element || element.contains(target);
                            """, control))) return false;
                    control.click();
                    return true;
                });
    }

    private static String interactionState(By selector) {
        var matches = driver.findElements(selector);
        if (matches.isEmpty()) return "target missing at " + driver.getCurrentUrl();
        return String.valueOf(driver.executeScript("""
                const element = arguments[0], bounds = element.getBoundingClientRect();
                const describe = node => node && ({tag: node.tagName, id: node.id, classes: node.className,
                    hidden: node.hidden, inert: node.inert, disabled: node.disabled,
                    display: getComputedStyle(node).display, visibility: getComputedStyle(node).visibility,
                    bounds: node.getBoundingClientRect().toJSON()});
                const ancestors = []; for (let node = element; node; node = node.parentElement) ancestors.push(describe(node));
                return JSON.stringify({hash: location.hash, active: describe(document.activeElement), ancestors,
                    covering: describe(document.elementFromPoint(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2)),
                    dialogs: Array.from(document.querySelectorAll('dialog[open], .modal.show')).map(describe)});
                """, matches.getFirst()));
    }

    private static WebElement element(String id) { return driver.findElement(By.id(id)); }
    private static String text(String id) { return element(id).getDomProperty("textContent"); }
    private static String href(String id) { return element(id).getDomAttribute("href"); }
    private static void assertPortfolioLink(String href, String path) {
        var target = URI.create(href);
        assertThat(href).as("The link keeps its exact application-relative path without an authority or fragment")
                .isEqualTo(path + "?" + target.getRawQuery());
        assertThat(queryPairs(target.getRawQuery())).containsExactlyInAnyOrder("lang=de",
                "repositoryId=" + PORTFOLIO_REPOSITORY, "workspaceId=" + PORTFOLIO_WORKSPACE,
                "workspaceScopeKey=" + PORTFOLIO_WORKSPACE, "branch=main");
    }

    private static void assertProjectReturn(String prefix, String workspaceId) {
        var target = org.springframework.web.util.UriComponentsBuilder.fromUriString(href("applicationProjectsLink")).build();
        assertThat(target.getPath()).isEqualTo(prefix + "/projects");
        assertThat(target.getQueryParams().getFirst("projectId")).isEqualTo("42");
        assertThat(target.getQueryParams().getFirst("lang")).isEqualTo("de");
        if (workspaceId != null) {
            assertThat(target.getQueryParams().getFirst("workspaceId")).isEqualTo(workspaceId);
            assertThat(target.getQueryParams().getFirst("workspaceScopeKey"))
                    .isEqualTo(workspaceId.isEmpty() ? "__shared__" : workspaceId);
        }
    }
    private static boolean hidden(String id) { return List.of(element(id).getDomAttribute("class").split("\\s+")).contains("d-none"); }

    private static Map<String, Object> project(int id) {
        return Map.of("id", id, "projectKey", "P-" + id, "title", "Emergency control", "status", "ACTIVE",
                "requirementCount", 1, "solutionCount", 0);
    }

    private static Map<String, Object> requirement() {
        return Map.of("id", 7, "requirementKey", "REQ-7", "title", "Stop <pump> & \"verify\"", "reviewStatus", "PROPOSED",
                "currentVersion", Map.of("id", 11, "versionNumber", 1, "text", "Stop the pump before closing the valve."));
    }

    private static Map<String, Object> portfolio(int id) {
        return Map.of("project", project(id), "requirements", List.of(requirement()), "metrics", Map.of(),
                "requirementTaxonomyMatrix", Map.of("rows", List.of("REQ-7"), "columns", List.of("NODE-1"),
                        "values", Map.of("REQ-7", Map.of("NODE-1", 80))));
    }

    private static Map<String, Object> runningJob() { return Map.of("id", "job-7", "status", "RUNNING", "items", List.of()); }

    private static void installRoutes(String prefix) {
        page.clearRoutes();
        page.clearRequests();
        routeCurrentContext(prefix);
        Map<String, Object> routes = new LinkedHashMap<>();
        routes.put("/api/projects", List.of(project(42), project(63)));
        routes.put("/api/account/me", Map.of("architectureMutationAllowed", true));
        routes.put("/api/products", List.of());
        for (int id : List.of(42, 63)) {
            routes.put("/api/projects/" + id, project(id));
            routes.put("/api/projects/" + id + "/portfolio", portfolio(id));
            routes.put("/api/projects/" + id + "/requirements", List.of(requirement()));
            routes.put("/api/projects/" + id + "/analysis-jobs", List.of());
        }
        routes.put("/api/projects/42/requirements/7", requirement());
        for (String suffix : List.of("versions", "snapshots", "reformulations")) {
            routes.put("/api/projects/42/requirements/7/" + suffix, List.of());
        }
        routes.put("/api/projects/42/analysis-jobs/job-7", JOB);
        routes.put("/api/git/state", repository());
        routes.put("/api/projects/git/export", Map.of("workspaceId", "shared", "username", "qa-reviewer",
                "activeBranch", "main", "headCommit", "0123456789012345678901234567890123456789", "dsl", "project P-42",
                "projectCount", 1, "requirementCount", 1, "solutionCount", 0, "productCount", 0,
                "exportedAt", "2026-10-07T09:00:00Z"));
        routes.forEach((path, body) -> page.route("GET", prefix + path, request -> PortfolioClientTestPage.json(200, body)));
    }

    private static void routeCurrentContext(String prefix) {
        // Use the same main/head stand as this owner's Git-state fixture.
        page.route("GET", prefix + "/api/context/current", request -> PortfolioClientTestPage.json(200,
                new ContextRef("context-portfolio-main", "main", String.valueOf(repository().get("headCommit")),
                        LABEL_TIME, ContextMode.EDITABLE, null, null, null, null, null, false)));
    }

    private static Map<String, Object> repository() {
        // RepositoryState.branches is List<String>; object-shaped fixtures hide
        // the actual DTO mismatch that this browser regression must detect.
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("currentBranch", "main");
        result.put("headCommit", "0123456789012345678901234567890123456789");
        result.put("headTimestamp", "2026-10-07T09:00:00Z");
        result.put("headAuthor", "qa-reviewer");
        result.put("headMessage", "Reviewed portfolio");
        result.put("branches", BRANCHES);
        result.put("operationInProgress", false); result.put("operationKind", null);
        result.put("projectionCommit", result.get("headCommit")); result.put("projectionBranch", "main");
        result.put("projectionTimestamp", result.get("headTimestamp")); result.put("projectionStale", false);
        result.put("indexCommit", result.get("headCommit")); result.put("indexStale", false);
        result.put("totalCommits", 3); result.put("databaseBacked", false);
        return result;
    }

    private record PageContract(String template, String suffix, String heading, String error) {
        @Override public String toString() { return template; }
    }
}
