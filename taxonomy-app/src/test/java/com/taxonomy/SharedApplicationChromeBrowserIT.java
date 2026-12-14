package com.taxonomy;

import com.taxonomy.dto.ContextMode;
import com.taxonomy.dto.ContextRef;
import com.taxonomy.portfolio.dto.CopilotDtos.AiAutomationStatus;
import com.taxonomy.portfolio.model.AiCostPolicy;
import com.taxonomy.portfolio.model.AnalysisAutomationProfile;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.chromium.HasCdp;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.remote.Augmenter;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static com.taxonomy.PortfolioClientTestPage.json;
import static org.assertj.core.api.Assertions.assertThat;

/** Shared chrome contracts use the production Thymeleaf, translations and native browser. */
@Tag("browser")
@Tag("ci-app-shard-browser")
class SharedApplicationChromeBrowserIT {
    private static PortfolioClientTestPage page;
    private static WebDriverWait wait;
    private static final Duration BROWSER_TIMEOUT = Duration.ofSeconds(20);
    private static final String REQUIREMENT_LOAD_ERROR =
            "No fixture response for GET /taxonomy/api/projects/42/requirements/7/versions";
    private static final String PINS = "projectId=42&repositoryId=architecture-a&workspaceId=private-a"
            + "&workspaceScopeKey=private-a&branch=review%2Fcurrent&sourceProjectId=12"
            + "&sourceRequirementId=7&sourceRequirementVersionId=9&sourceSnapshotId=frozen-7"
            + "&sourceRepositoryId=architecture-source&sourceWorkspaceId=source-space"
            + "&sourceWorkspaceScopeKey=source-space&sourceBranch=review%2Fsource";

    record View(String template, String path, String active, String retainedControl) { }

    static Stream<Object[]> views() {
        return Stream.of(
                new View("index", "/", "analysis", "fileMenuButton"),
                new View("projects", "/projects", "projects", "projectFilter"),
                new View("requirement-detail", "/projects/42/requirements/7", "analysis", "newVersionButton"),
                new View("architecture-workbench", "/architecture/workbench", "architecture", "printArchitectureView"),
                new View("architecture-editor", "/architecture/editor", "architecture", "editorRefresh"),
                new View("portfolio-import", "/projects/42/import", "projects", "documentFile"),
                new View("portfolio-matrices", "/projects/42/matrices", "projects", "matrixSearch"),
                new View("portfolio-reports", "/projects/42/reports", "projects", "previewReport"),
                new View("portfolio-versioning", "/projects/42/versioning", "projects", "commitMessage"))
                .flatMap(view -> Stream.of(new Object[]{view, "en", 1440}, new Object[]{view, "de", 390}));
    }

    @BeforeAll static void openBrowser(@TempDir Path downloads) throws Exception {
        page = new PortfolioClientTestPage(downloads);
        wait = new WebDriverWait(page.driver(), BROWSER_TIMEOUT);
    }

    @AfterAll static void closeBrowser() { if (page != null) page.close(); }

    @ParameterizedTest
    @ValueSource(strings = {"index", "projects"})
    void configuredCustomerStylesheetAppliesOnBothMainWorkAreas(String template) {
        page.clearRoutes();
        page.clearRequests();
        page.route("GET", "/taxonomy/css/customer-theme.css", request ->
                new PortfolioClientTestPage.Response(200, "text/css; charset=utf-8",
                        ":root { --taxonomy-navigation-background: rgb(14, 64, 124); "
                                + "--taxonomy-surface-background: rgb(232, 239, 247); "
                                + "--taxonomy-panel-background: rgb(246, 243, 238); "
                                + "--taxonomy-canvas-background: rgb(238, 244, 248); } "
                                + "body { border-top: 9px solid rgb(14, 64, 124) !important; }"));
        page.route("GET", "/taxonomy/api/projects", request -> json(200, List.of()));
        page.route("GET", "/taxonomy/api/capabilities", request -> json(200, Map.of("features", List.of("portfolio", "architecture"))));
        if (template.equals("index")) routeCurrentContext("context-customer-shared", "draft", null);
        String path = template.equals("index") ? "/taxonomy/" : "/taxonomy/projects";
        page.openAt(template, "/taxonomy", path, "de", "localStorage.setItem('taxonomy_onboarded','true');",
                Map.of("customerStylesheetEnabled", true));
        wait.until(driver -> "9px".equals(page.driver().executeScript("return getComputedStyle(document.body).borderTopWidth")));
        assertThat(page.driver().executeScript("return getComputedStyle(document.body).borderTopColor"))
                .isEqualTo("rgb(14, 64, 124)");
        assertThat(page.driver().executeScript("return getComputedStyle(document.querySelector('#applicationNavigation')).backgroundColor"))
                .isEqualTo("rgb(14, 64, 124)");
        if (template.equals("index")) {
            for (String selector : List.of("#architectureWorkingSource", "#architectureSnapshotSource")) {
                assertThat(page.driver().executeScript("return getComputedStyle(document.querySelector(arguments[0])).backgroundColor", selector))
                        .isEqualTo("rgb(232, 239, 247)");
            }
            for (String selector : List.of("#architectureWorkingSource .editor-columns > section", "#architectureSnapshotSource .workbench-canvas-panel")) {
                assertThat(page.driver().executeScript("return getComputedStyle(document.querySelector(arguments[0])).backgroundColor", selector))
                        .isEqualTo("rgb(246, 243, 238)");
            }
            for (String selector : List.of("#editorGraph", "#architectureSnapshotSource .architecture-canvas-shell")) {
                assertThat(page.driver().executeScript("return getComputedStyle(document.querySelector(arguments[0])).backgroundColor", selector))
                        .isEqualTo("rgb(238, 244, 248)");
            }
        }
        assertThat(page.requests().stream().filter(request -> request.path().equals("/taxonomy/css/customer-theme.css"))).hasSize(1);
    }

    private static void viewport(int width, int height) {
        var cdp = (HasCdp) new Augmenter().augment(page.driver());
        cdp.executeCdpCommand("Emulation.setDeviceMetricsOverride", Map.of(
                "width", width, "height", height, "deviceScaleFactor", 1, "mobile", false));
        assertThat(page.driver().executeScript("return [innerWidth,innerHeight];"))
                .as("The layout contract uses CSS viewport pixels, independent of browser window decorations")
                .isEqualTo(List.of((long) width, (long) height));
    }

    private static void open(View view, String locale, int width) {
        open(view, locale, width, List.of("portfolio", "architecture"));
    }

    static Stream<Object[]> compactAnalysisWidths() {
        return Stream.of(new Object[]{"de", 1200}, new Object[]{"de", 1280},
                new Object[]{"de", 1366}, new Object[]{"en", 1200}, new Object[]{"en", 1366});
    }

    @ParameterizedTest(name = "analysis navigation with operational status in {0} at {1}px")
    @MethodSource("compactAnalysisWidths")
    void analysisNavigationWithStatusFitsOnOneRow(String locale, int width) {
        open(new View("index", "/", "analysis", "fileMenuButton"), locale, width);
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("#operationalContextDetails > summary")));
        var geometry = (Map<?, ?>) page.driver().executeScript("""
                const nav=document.getElementById('applicationNavigation');
                const selectors=['.taxonomy-app-brand','#fileMenuButton','#applicationEdit > summary',
                    '#applicationView > summary','#applicationTools > summary','#applicationHelp > summary'];
                const boxes=selectors.map(selector=>{
                    const r=nav.querySelector(selector).getBoundingClientRect();
                    return {selector,left:r.left,right:r.right,top:r.top,height:r.height};
                });
                const center=box=>box.top+box.height/2;
                return {height:nav.getBoundingClientRect().height,width:innerWidth,boxes,
                    valid:nav.getBoundingClientRect().height<=64 && boxes.every(box=>box.height>0
                        && box.left>=0 && box.right<=innerWidth+1 && Math.abs(center(box)-center(boxes[0]))<=2)};
                """);
        assertThat(geometry.get("valid")).as("Command categories share one row: %s", geometry).isEqualTo(true);
        assertThat(page.driver().findElement(By.cssSelector("#applicationHelp > summary")).getAccessibleName()).isNotBlank();
    }

    @ParameterizedTest @ValueSource(strings = {"en", "de"})
    void scoreLegendStaysVisibleAndCompactAfterTaskInitialization(String locale) {
        open(new View("index", "/", "analysis", "fileMenuButton"), locale, 1440);
        var legend = page.driver().findElement(By.id("analysisScoreLegend"));
        assertThat(page.driver().findElement(By.cssSelector("#leftPanel .card-body:has(> #taxonomyTree) > #analysisScoreLegend")))
                .isEqualTo(legend);
        var swatches = legend.findElements(By.className("legend-box"));
        assertThat(legend.getAriaRole()).isEqualTo("group");
        assertThat(legend.getAccessibleName()).isNotBlank();
        assertThat(swatches).hasSize(5).allMatch(swatch -> swatch.isDisplayed(),
                "all scores are readable without expanding a disclosure");
        assertThat(swatches).extracting(swatch -> swatch.getText())
                .containsExactly("0%", "25%", "50%", "75%", "100%");
        assertThat(swatches).allSatisfy(swatch -> assertThat(swatch.getDomAttribute("title")).isNotBlank());
        assertThat(legend.getRect().getHeight()).as("single-row legend height").isLessThanOrEqualTo(40);
        var cdp = (HasCdp) new Augmenter().augment(page.driver());
        try {
            viewport(320, 1000);
            for (String theme : List.of("light", "dark", "forced-colors")) {
                page.driver().executeScript("document.documentElement.dataset.bsTheme = arguments[0]", theme);
                cdp.executeCdpCommand("Emulation.setEmulatedMedia", Map.of("features", List.of(
                        Map.of("name", "forced-colors", "value", theme.equals("forced-colors") ? "active" : "none"))));
                assertThat(page.driver().executeScript("return matchMedia('(forced-colors: active)').matches"))
                        .isEqualTo(theme.equals("forced-colors"));
                assertThat(swatches).allMatch(swatch -> swatch.isDisplayed());
                assertThat(page.driver().executeScript("""
                        const legend = arguments[0], bounds = legend.getBoundingClientRect();
                        return bounds.left >= 0 && bounds.right <= innerWidth
                            && [...legend.querySelectorAll('.legend-box')].every(swatch => {
                                const rect = swatch.getBoundingClientRect();
                                return rect.left >= bounds.left && rect.right <= bounds.right
                                    && rect.top >= bounds.top && rect.bottom <= bounds.bottom;
                            }) && document.documentElement.scrollWidth <= innerWidth;
                        """, legend)).as("score labels reflow without overflow in %s/%s", locale, theme).isEqualTo(true);
            }
        } finally {
            cdp.executeCdpCommand("Emulation.setEmulatedMedia", Map.of("features", List.of()));
            page.driver().executeScript("document.documentElement.dataset.bsTheme = 'light'");
        }
    }

    @ParameterizedTest @ValueSource(ints = {700, 900, 992, 1024})
    void workNavigationStaysVisibleWithResponsiveCommands(int width) {
        open(new View("index", "/", "analysis", "fileMenuButton"), "de", width);
        var menu = page.driver().findElement(By.id("applicationNavigationMenu"));
        assertThat(menu.getDomProperty("open")).isEqualTo(width < 1024 ? "false" : "true");
        assertThat(page.driver().findElement(By.id("applicationNavigation")).getRect().getHeight()).isLessThanOrEqualTo(64);
        assertThat(page.driver().findElement(By.id("applicationArchitectureLink")).isDisplayed()).isTrue();
    }

    @ParameterizedTest @ValueSource(ints = {1440, 390})
    void keyboardUsersCanLeaveCommandMenusAndUseTheAccountActions(int width) {
        page.clearRoutes();
        page.clearRequests();
        viewport(width, 1000);
        page.route("GET", "/taxonomy/api/projects", request -> json(200, List.of()));
        page.route("GET", "/taxonomy/api/capabilities", request -> json(200, Map.of("features", List.of("portfolio", "architecture"))));
        page.openAt("projects", "/taxonomy", "/taxonomy/projects", "de", "",
                Map.of("applicationAccount", Map.of("displayName", "Testkonto", "singleSignOn", false)));
        wait.until(driver -> Boolean.TRUE.equals(page.driver().executeScript("return !!window.TaxonomyAppChrome && TaxonomyI18n.isLoaded();")));

        var file = page.driver().findElement(By.id("applicationFile"));
        var fileSummary = file.findElement(By.tagName("summary"));
        var launcher = page.driver().findElement(By.cssSelector("#applicationNavigationMenu > summary"));
        if (launcher.isDisplayed()) launcher.sendKeys(Keys.ENTER);
        fileSummary.sendKeys(Keys.END);
        assertThat(file.getDomProperty("open")).isEqualTo("true");
        assertThat(file.findElements(By.cssSelector(".application-menu-content a[href], .application-menu-content button:enabled")))
                .contains(page.driver().switchTo().activeElement());
        new Actions(page.driver()).sendKeys(Keys.TAB).perform();
        assertThat(page.driver().switchTo().activeElement()).isEqualTo(page.driver().findElement(By.cssSelector("#applicationEdit > summary")));
        assertThat(file.getDomProperty("open")).isEqualTo("false");

        fileSummary.sendKeys(Keys.HOME);
        new Actions(page.driver()).keyDown(Keys.SHIFT).sendKeys(Keys.TAB).keyUp(Keys.SHIFT).perform();
        assertThat(page.driver().switchTo().activeElement()).isEqualTo(fileSummary);
        assertThat(file.getDomProperty("open")).isEqualTo("true");
        new Actions(page.driver()).keyDown(Keys.SHIFT).sendKeys(Keys.TAB).keyUp(Keys.SHIFT).perform();
        assertThat(file.getDomProperty("open")).isEqualTo("false");
        assertThat(page.driver().switchTo().activeElement()).isEqualTo(launcher.isDisplayed() ? launcher
                : page.driver().findElement(By.cssSelector(".taxonomy-app-brand")));

        var account = page.driver().findElement(By.id("applicationAccount"));
        var summary = account.findElement(By.tagName("summary"));
        var logout = account.findElement(By.cssSelector("button[type=submit]"));
        assertThat(logout.isEnabled()).as("Portfolio loading must leave sign-out available").isTrue();
        summary.sendKeys(Keys.ARROW_DOWN);
        assertThat(account.getDomProperty("open")).isEqualTo("true");
        assertThat(page.driver().switchTo().activeElement()).isEqualTo(logout);
        new Actions(page.driver()).sendKeys(Keys.ESCAPE).perform();
        assertThat(account.getDomProperty("open")).isEqualTo("false");
        assertThat(page.driver().switchTo().activeElement()).isEqualTo(summary);
    }

    @Test void readOnlyImportKeepsSignOutAvailable() {
        page.clearRoutes();
        page.clearRequests();
        viewport(1440, 1000);
        page.route("GET", "/taxonomy/api/projects/42", request -> json(200, Map.of("id", 42, "projectKey", "QA", "title", "Import")));
        page.route("GET", "/taxonomy/api/projects/42/requirements", request -> json(200, List.of()));
        page.route("GET", "/taxonomy/api/account/me", request -> json(200, Map.of("architectureMutationAllowed", false)));
        page.openAt("portfolio-import", "/taxonomy", "/taxonomy/projects/42/import", "en", "",
                Map.of("applicationAccount", Map.of("displayName", "Reader", "singleSignOn", false)));
        wait.until(driver -> !driver.findElement(By.cssSelector("#uploadForm button[type=submit]")).isEnabled());
        assertThat(page.driver().findElement(By.cssSelector("#applicationLogoutForm button")).isEnabled()).isTrue();
    }

    private static void open(View view, String locale, int width, List<String> features) {
        open(view, locale, width, features, false);
    }

    private static void open(View view, String locale, int width, List<String> features, boolean failVersions) {
        page.clearRoutes();
        page.clearRequests();
        viewport(width, 1000);
        page.route("GET", "/taxonomy/api/projects", request -> json(200, List.of()));
        page.route("GET", "/taxonomy/api/capabilities", request -> json(200, Map.of("features", features)));
        if (view.template().equals("index")) routeCurrentContext("context-private-a", "review/current", "a".repeat(40));
        if (view.template().equals("requirement-detail")) {
            // The explicit error case fails only history; normal navigation has a complete source.
            var currentVersion = PortfolioRequirementFixture.version(9, 1, "Retain this requirement while its history is unavailable.");
            var requirement = Map.ofEntries(
                    Map.entry("id", 7), Map.entry("projectId", 42), Map.entry("requirementKey", "REQ-7"),
                    Map.entry("title", "Requirement with unavailable history"), Map.entry("status", "DRAFT"),
                    Map.entry("reviewStatus", "PROPOSED"), Map.entry("requirementType", "FUNCTIONAL"),
                    Map.entry("criticality", "HIGH"), Map.entry("ownerUsername", "fixture"),
                    Map.entry("currentVersionId", 9), Map.entry("currentVersion", currentVersion));
            page.route("GET", "/taxonomy/api/projects/42", request -> json(200,
                    Map.of("id", 42, "projectKey", "FIXTURE", "title", "Requirement navigation fixture", "status", "ACTIVE")));
            page.route("GET", "/taxonomy/api/projects/42/requirements/7", request -> json(200, requirement));
            page.route("GET", "/taxonomy/api/projects/42/requirements/7/versions", request -> failVersions
                    ? json(404, Map.of("error", REQUIREMENT_LOAD_ERROR))
                    : json(200, List.of(currentVersion)));
            page.route("GET", "/taxonomy/api/projects/42/requirements/7/snapshots", request -> json(200, List.of()));
            page.route("GET", "/taxonomy/api/projects/42/portfolio", request -> json(200,
                    Map.of("requirements", List.of(requirement), "solutions", List.of())));
            page.route("GET", "/taxonomy/api/account/me", request -> json(200,
                    Map.of("username", "fixture", "architectureMutationAllowed", false)));
            page.route("GET", "/taxonomy/api/projects/42/requirements/7/reformulations", request -> json(200, List.of()));
            page.route("GET", "/taxonomy/api/projects/42/requirements/7/copilot/latest", request ->
                    new PortfolioClientTestPage.Response(204, "application/json", ""));
            page.route("GET", "/taxonomy/api/ai-automation", request -> json(200, new AiAutomationStatus(
                    AiCostPolicy.METERED, false, false, false, false, null, null,
                    AnalysisAutomationProfile.FULL, AnalysisAutomationProfile.FULL, 1, 1, 100,
                    "No provider configured for this browser fixture.", List.of(), List.of("Human review remains required."))));
            page.route("GET", "/taxonomy/api/architecture/lifecycle", request -> json(200, Map.of(
                    "context", Map.of("repositoryId", "architecture-a", "workspaceScopeKey", "private-a",
                            "branch", "review/current", "commit", "a".repeat(40), "revision", 1),
                    "architectureTitle", "Requirement navigation fixture", "source", "WORKSPACE_REVISION",
                    "projectionState", "CURRENT", "publicationState", "CURRENT", "mayEdit", false,
                    "projects", List.of(), "requirements", List.of(), "dependencies", List.of())));
        }
        page.openAt(view.template(), "/taxonomy", "/taxonomy" + view.path(), locale,
                """
                (function () {
                    const selected=new URL(location.href);
                    if (!selected.searchParams.has('repositoryId')) { localStorage.clear();sessionStorage.clear(); }
                    new URLSearchParams('%s').forEach((value,key) => {
                        if (!selected.searchParams.has(key)) selected.searchParams.set(key,value);
                    });
                    if (!selected.hash) selected.hash='retained-selection';
                    history.replaceState(null,'',selected);
                }());
                """.formatted(PINS),
                Map.of("projectId", 42, "snapshotId", "frozen-7"));
        wait.until(driver -> Boolean.TRUE.equals(page.driver().executeScript(
                "return !!window.TaxonomyI18n && TaxonomyI18n.isLoaded();")));
        if (view.template().equals("requirement-detail")) {
            if (failVersions) {
                wait.until(ExpectedConditions.textToBe(By.id("detailError"), "HTTP 404: " + REQUIREMENT_LOAD_ERROR));
            }
            wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("detailBusy")));
            if (!failVersions) {
                Number originalScrollY = (Number) page.driver().executeScript("return scrollY;");
                page.driver().executeScript("arguments[0].scrollIntoView({behavior:'instant',block:'start'});",
                        page.driver().findElement(By.id("reformulationOffers")));
                wait.until(ExpectedConditions.attributeToBe(By.id("reformulationOffers"), "aria-busy", "false"));
                wait.until(ExpectedConditions.presenceOfElementLocated(By.cssSelector("#reformulationList > p")));
                wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("copilotPolicy"),
                        "No provider configured for this browser fixture."));
                assertThat(page.driver().findElement(By.id("copilotError")).isDisplayed()).isFalse();
                page.driver().executeScript("window.scrollTo({top:arguments[0],behavior:'instant'});", originalScrollY);
            }
        }
        if (view.template().equals("index")) {
            // Complete the real first-run dialog before testing the page behind it.
            wait.until(ExpectedConditions.elementToBeClickable(By.id("onboardingDismiss"))).click();
            wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("onboardingOverlay")));
        }
    }

    @ParameterizedTest(name = "{0} shares navigation in {1} at {2}px")
    @MethodSource("views")
    void existingViewsShareAccessibleNavigationWithoutLosingTheirControls(View view, String locale, int width) throws IOException {
        open(view, locale, width);
        assertSharedNavigation(view, locale, width);
    }

    @ParameterizedTest
    @CsvSource({"en, 1440", "de, 390"})
    void failedRequirementReadWrapsWithoutLosingNavigationOrStartingDependentReads(String locale, int width) throws IOException {
        var view = new View("requirement-detail", "/projects/42/requirements/7", "analysis", "newVersionButton");
        open(view, locale, width, List.of("portfolio", "architecture"), true);
        String expectedError = "HTTP 404: " + REQUIREMENT_LOAD_ERROR;
        assertThat(page.driver().findElement(By.id("detailError")).isDisplayed()).isTrue();
        assertThat(page.driver().executeAsyncScript("""
                const expected=arguments[0],done=arguments[arguments.length-1];
                TaxonomyRequirementDetail.whenReady().then(()=>done(false),error=>
                    done(error.status===404 && error.message===expected));
                """, expectedError)).as("A failed source cannot admit dependent detail reads").isEqualTo(true);
        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("reformulationStatus"), expectedError));
        wait.until(ExpectedConditions.textToBe(By.id("copilotError"), expectedError));
        assertThat(page.driver().findElement(By.id("copilotError")).isDisplayed()).isTrue();
        assertThat(page.driver().switchTo().activeElement().getDomAttribute("id"))
                .as("A dependent panel reporting the same failure leaves focus on the requirement error")
                .isEqualTo("detailError");
        assertThat(page.requests().stream().filter(request -> request.path().endsWith("/reformulations")
                || request.path().endsWith("/copilot/latest") || request.path().endsWith("/api/ai-automation")))
                .as("Failed detail readiness must not start the dependent proposal or Copilot reads").isEmpty();
        assertThat(page.requests().stream().filter(request -> request.method().equals("POST"))).isEmpty();
        assertSharedNavigation(view, locale, width);
        assertThat(page.driver().executeScript("""
                const error=document.getElementById('detailError'),box=error.getBoundingClientRect(),range=document.createRange();
                range.selectNodeContents(error);
                return [...range.getClientRects()].every(r=>r.left>=box.left && r.right<=box.right
                    && r.top>=box.top && r.bottom<=box.bottom && r.right<=innerWidth);
                """)).as("The complete failed-read message wraps visibly inside its alert, without clipping the URL").isEqualTo(true);
    }

    private static void assertSharedNavigation(View view, String locale, int width) throws IOException {
        var navigation = page.driver().findElements(By.id("applicationNavigation"));
        assertThat(navigation).as("Every existing view has the same application navigation").hasSize(1);
        assertThat(navigation.getFirst().getAccessibleName()).isNotBlank();
        wait.until(driver -> Boolean.TRUE.equals(page.driver().executeScript(
                "return !!window.TaxonomyRoleSurface")));
        page.driver().executeAsyncScript("TaxonomyRoleSurface.ready.then(arguments[arguments.length-1]);");
        assertThat(page.driver().executeScript("""
                return [...document.scripts].filter(script => script.src
                    && new URL(script.src).pathname.endsWith('/js/security/taxonomy-role-surface.js')).length;
                """)).as("Shared account authority must load once, including dynamically owned UI surfaces").isEqualTo(1L);

        if (width == 390) {
            var menu = page.driver().findElement(By.id("applicationNavigationMenu"));
            var launcher = menu.findElement(By.tagName("summary"));
            assertThat(menu.getDomProperty("open")).isEqualTo("false");
            assertThat(navigation.getFirst().getRect().getHeight()).isLessThanOrEqualTo(64);
            assertThat(launcher.getAccessibleName()).isNotBlank();
            launcher.click();
            assertThat(menu.getDomProperty("open")).isEqualTo("true");
        }
        var links = page.driver().findElements(By.cssSelector("#applicationWorkspaces [data-app-route]"));
        assertThat(links).extracting(link -> link.getDomAttribute("data-app-route"))
                .containsExactly("projects", "analysis", "architecture");
        assertThat(page.driver().findElements(By.cssSelector("[data-app-route='architecture']")))
                .as("Architecture has one primary destination in every application view").hasSize(1);
        assertThat(page.driver().findElement(By.cssSelector("#applicationWorkspaces [data-app-route='" + view.active() + "']"))
                .getDomAttribute("aria-current")).isEqualTo("page");
        for (var link : links) {
            assertThat(link.isDisplayed()).isTrue();
            assertThat(link.getAccessibleName()).isNotBlank();
            assertThat(link.getDomAttribute("href"))
                    .startsWith("/taxonomy/")
                    .contains("repositoryId=architecture-a", "workspaceId=private-a", "workspaceScopeKey=private-a",
                            "branch=review%2Fcurrent", "sourceSnapshotId=frozen-7", "sourceRepositoryId=architecture-source",
                            "sourceBranch=review%2Fsource", "lang=" + locale);
        }
        assertThat(links.get(2).getDomAttribute("href")).startsWith("/taxonomy/?").endsWith("#architecture");
        assertThat(page.driver().findElements(By.id(view.retainedControl()))).hasSize(1);
        var navigationGeometry = (Map<?, ?>) page.driver().executeAsyncScript("""
                const done=arguments[arguments.length-1];
                (async()=>{
                    const nav=document.getElementById('applicationWorkspaces');
                    for (const link of nav.querySelectorAll('a')) {
                        // Keyboard focus must reveal every destination even inside a scrolling header.
                        link.focus();
                        const deadline=performance.now()+1500;
                        let bounds;
                        do {
                            await new Promise(resolve=>requestAnimationFrame(resolve));
                            bounds=link.getBoundingClientRect();
                        } while ((bounds.left<0 || bounds.right>innerWidth+1) && performance.now()<deadline);
                        const hit=document.elementFromPoint(bounds.left+bounds.width/2,bounds.top+bounds.height/2);
                        if (document.activeElement!==link || bounds.width<44 || bounds.height<44
                                || bounds.left<0 || bounds.right>innerWidth+1 || bounds.top<0 || bounds.bottom>innerHeight
                                || !(hit===link || link.contains(hit))) return {valid:false,
                            route:link.dataset.appRoute,focused:document.activeElement===link,
                            left:bounds.left,right:bounds.right,top:bounds.top,bottom:bounds.bottom,
                            width:bounds.width,height:bounds.height,viewport:innerWidth,hit:hit?.id || hit?.className};
                    }
                    const right=nav.getBoundingClientRect().right,scrollWidth=document.documentElement.scrollWidth;
                    const overflow=scrollWidth>innerWidth+1 ? [...document.body.querySelectorAll('*')]
                        .filter(element=>element.getClientRects().length && element.getBoundingClientRect().right>innerWidth+1)
                        .slice(0,30).map(element=>{
                            const r=element.getBoundingClientRect(),css=getComputedStyle(element);
                            return {tag:element.tagName,id:element.id,classes:element.className,
                                left:r.left,right:r.right,width:r.width,display:css.display,
                                minWidth:css.minWidth,whiteSpace:css.whiteSpace,overflowX:css.overflowX};
                        }) : [];
                    return {valid:right<=innerWidth+1 && scrollWidth<=innerWidth+1,right,scrollWidth,viewport:innerWidth,overflow};
                })().then(done);
                """);
        if (!Boolean.TRUE.equals(navigationGeometry.get("valid"))) {
            Path evidence = Path.of("target", "shared-application-chrome", view.template() + "-" + locale + "-" + width);
            Files.createDirectories(evidence);
            Files.write(evidence.resolve("viewport.png"), page.driver().getScreenshotAs(OutputType.BYTES));
            Files.writeString(evidence.resolve("geometry.json"), json(navigationGeometry));
        }
        assertThat(navigationGeometry.get("valid"))
                .as("Every focused navigation destination remains fully visible with a 44px target and no page overflow: %s", navigationGeometry)
                .isEqualTo(true);
        if (view.template().equals("index")) {
            assertThat(page.driver().findElements(By.cssSelector("#docImportUploadBtn #docImportSpinner")))
                    .as("Translation preserves the native document-import progress indicator").hasSize(1);
            assertThat(page.driver().findElements(By.id("applicationProjectsLink"))).hasSize(1);
            assertThat(page.driver().findElements(By.id("projectMenuButton"))).isEmpty();
            assertThat(page.driver().findElements(By.cssSelector("#analysisNextSteps #projectNewAction"))).hasSize(1);
            assertThat(page.driver().findElements(By.cssSelector("#analysisNextSteps #projectAddRequirementAction"))).hasSize(1);
            assertThat(page.driver().findElements(By.id("mainNavTabs"))).isEmpty();
            assertThat(page.driver().findElement(By.cssSelector("#applicationHelp .context-help")).getDomAttribute("href"))
                    .as("Analysis help reuses the existing documented section")
                    .endsWith("#help/USER_GUIDE/guide-section-4");
        }
        if (view.template().equals("architecture-workbench")) {
            assertThat(page.driver().findElements(By.id("architectureExportOptions"))).hasSize(1);
        }
    }

    @ParameterizedTest @ValueSource(ints = {1440, 390})
    void expandedRequirementsKeepWorkbenchControlsReachable(int width) {
        open(new View("architecture-workbench", "/architecture/workbench", "architecture", "printArchitectureView"), "en", width);
        var requirements = java.util.stream.IntStream.rangeClosed(1, 12).mapToObj(number -> Map.<String, Object>ofEntries(
                Map.entry("id", "requirement-" + number), Map.entry("projectId", 42), Map.entry("projectKey", "P"),
                Map.entry("requirementId", number), Map.entry("requirementKey", "REQ-" + number),
                Map.entry("title", "Communication requirement " + number), Map.entry("version", 1), Map.entry("versionId", 100 + number),
                Map.entry("contentHash", "fixture-hash-" + number), Map.entry("text", "Authored layout fixture " + number),
                Map.entry("realization", Map.of("state", "OPEN")), Map.entry("contributors", List.of()), Map.entry("links", List.of()))).toList();
        page.route("GET", "/taxonomy/api/architecture/lifecycle", request -> json(200, Map.of(
                "context", Map.of("repositoryId", "architecture-a", "workspaceScopeKey", "private-a", "branch", "review/current", "commit", "a".repeat(40), "revision", 4),
                "architectureTitle", "Communication architecture", "source", "WORKSPACE_AND_PORTFOLIO", "projectionState", "READY",
                "publicationState", "CHECKPOINTED", "mayEdit", false,
                "projects", List.of(), "dependencies", List.of(), "requirements", requirements)));
        wait.until(driver -> !driver.findElements(By.cssSelector("#architectureLifecycle > details > summary")).isEmpty());
        page.driver().executeAsyncScript("const done=arguments[arguments.length-1];TaxonomyArchitectureLifecycle.refresh().then(done);");
        page.driver().findElement(By.cssSelector("#architectureLifecycle > details > summary")).click();
        assertThat(page.driver().findElements(By.cssSelector("#architectureLifecycle tbody tr"))).hasSize(12);
        assertThat(page.driver().executeScript("""
                const controls=document.querySelector('.architecture-controls').getBoundingClientRect();
                const main=document.querySelector('.workbench-grid').getBoundingClientRect();
                return controls.top>=0 && controls.bottom<=innerHeight && main.height>=200;
                """)).as("Expanded requirement history leaves the architecture controls in the viewport").isEqualTo(true);
        var last = page.driver().findElement(By.cssSelector("#architectureLifecycle [data-requirement-key='REQ-12'] [data-lifecycle-action='history']"));
        page.driver().executeScript("arguments[0].scrollIntoView({block:'nearest',behavior:'instant'});", last);
        assertThat(page.driver().executeScript("const r=arguments[0].getBoundingClientRect();return r.top>=0&&r.bottom<=innerHeight;", last))
                .as("The last requirement remains reachable in the bounded header").isEqualTo(true);
    }

    @Test void forcedColorsKeepAnalysisMenuTextReadable() {
        var cdp = (HasCdp) new Augmenter().augment(page.driver());
        cdp.executeCdpCommand("Emulation.setEmulatedMedia", Map.of("features",
                List.of(Map.of("name", "forced-colors", "value", "active"))));
        try {
            open(new View("index", "/", "analysis", "fileMenuButton"), "en", 1366);
            assertThat(page.driver().executeScript("return matchMedia('(forced-colors: active)').matches;")).isEqualTo(true);
            for (String id : List.of("fileMenuButton", "applicationProjectsLink", "applicationHelp")) {
                var button = page.driver().findElement(By.id(id));
                assertThat(button.isDisplayed()).as("%s remains visible in forced colors", id).isTrue();
                Number ratio = (Number) page.driver().executeScript("""
                        const element=arguments[0],style=getComputedStyle(element);
                        const luminance=color=>{
                            const rgb=color.match(/[\\d.]+/g).slice(0,3).map(Number).map(v=>{
                                v/=255;return v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4);
                            });
                            return rgb[0]*.2126+rgb[1]*.7152+rgb[2]*.0722;
                        };
                        let parent=element,background=style.backgroundColor;
                        while(parent.parentElement && (background==='transparent' || background==='rgba(0, 0, 0, 0)')) {
                            parent=parent.parentElement;background=getComputedStyle(parent).backgroundColor;
                        }
                        const first=luminance(style.color),second=luminance(background);
                        return (Math.max(first,second)+.05)/(Math.min(first,second)+.05);
                        """, button);
                assertThat(ratio.doubleValue()).as("%s foreground/background contrast", id).isGreaterThanOrEqualTo(4.5);
            }
        } finally {
            cdp.executeCdpCommand("Emulation.setEmulatedMedia", Map.of("features",
                    List.of(Map.of("name", "forced-colors", "value", "none"))));
        }
    }

    @ParameterizedTest @ValueSource(ints = {1366, 1024, 390})
    void loadedGermanAnalysisKeepsTheEmptyInputAndPrimaryActionInTheViewport(int width) throws IOException {
        page.clearRoutes(); page.clearRequests();
        viewport(width, width == 390 ? 844 : 768);
        page.route("GET", "/taxonomy/api/capabilities", request -> json(200, Map.of("features", List.of("portfolio", "architecture", "analysis"))));
        page.route("GET", "/taxonomy/api/projects", request -> json(200, List.of()));
        page.route("GET", "/taxonomy/api/taxonomy", request -> json(200, List.of(
                Map.of("code", "BP", "name", "Business Processes", "children", List.of(
                        Map.of("code", "BP-1000", "name", "Business Processes", "children", List.of()))))));
        page.route("GET", "/taxonomy/api/ai-status", request -> json(200,
                Map.of("available", false, "provider", "NONE", "availableProviders", List.of())));
        page.route("GET", "/taxonomy/api/architecture/lifecycle", request -> json(200, Map.of(
                "context", Map.of("repositoryId", COMPACT_REPOSITORY, "workspaceScopeKey", "__shared__",
                        "branch", "draft", "commit", COMPACT_COMMIT, "revision", 0),
                "architectureTitle", "Shared Architecture Repository", "source", "GIT_CHECKPOINT", "projectionState", "READY",
                "publicationState", "CHECKPOINTED", "mayEdit", false,
                "projects", List.of(), "dependencies", List.of(), "requirements", List.of())));
        routeCurrentContext("context-compact-shared", "draft", COMPACT_COMMIT);
        page.open("index", "/taxonomy", "/", "de", """
                localStorage.clear();sessionStorage.clear();
                history.replaceState(null,'','?lang=de&repositoryId=%s&workspaceId=&workspaceScopeKey=__shared__&branch=draft#analyze');
                """.formatted(COMPACT_REPOSITORY));
        wait.until(ExpectedConditions.elementToBeClickable(By.id("onboardingDismiss"))).click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("onboardingOverlay")));
        wait.until(driver -> Boolean.TRUE.equals(page.driver().executeScript("""
                return window.TaxonomyAppChrome?.getContext()?.architecture?.title==='Shared Architecture Repository'
                    && document.getElementById('copilotBtn').classList.contains('analysis-primary-action')
                    && window.TaxonomyState?.taxonomyData?.length===1;
                """)));
        var input = page.driver().findElement(By.id("businessText"));
        assertThat(input.getDomProperty("value")).isEmpty();
        page.driver().executeScript("scrollTo(0,0);");
        var geometry = (Map<?, ?>) page.driver().executeScript("""
                const bounds=selector=>{const r=document.querySelector(selector).getBoundingClientRect();
                    return {top:r.top,bottom:r.bottom,left:r.left,right:r.right,height:r.height};};
                const input=bounds('#businessText'),action=bounds('#copilotBtn'),progress=bounds('#analysisTaskProgress');
                return {innerWidth,innerHeight,input,action,progress,header:bounds('.taxonomy-app-chrome'),
                    valid:input.top+80<innerHeight && action.bottom<=innerHeight && action.height>=44
                        && progress.height<200 && document.documentElement.scrollWidth<=innerWidth+1};
                """);
        if (!Boolean.TRUE.equals(geometry.get("valid"))) {
            Path evidence = Path.of("target", "coherent-lifecycle", "loaded-analysis-" + width);
            Files.createDirectories(evidence);
            Files.write(evidence.resolve("viewport.png"), page.driver().getScreenshotAs(OutputType.BYTES));
            Files.writeString(evidence.resolve("geometry.json"), PortfolioClientTestPage.json(geometry));
            Files.writeString(evidence.resolve("page.html"), page.driver().getPageSource());
        }
        assertThat(geometry.get("valid")).as("The loaded German analysis preserves the existing CI useful-input and primary-action viewport gates: %s", geometry).isEqualTo(true);
        assertThat(page.driver().executeScript("""
                const source=TaxonomyAppChrome.getContext().architecture;
                return source.repositoryId===arguments[0] && source.branch==='draft'
                    && [source.modelStand,source.commit,source.revision].every(value=>value==null);
                """, COMPACT_REPOSITORY))
                .as("Analysis metadata identifies its repository and branch without claiming the working model's stand").isEqualTo(true);
        var context = page.driver().findElement(By.id("applicationContextDisclosure"));
        if (width == 390) {
            assertThat(context.getDomProperty("open")).isEqualTo("false");
            var summary = page.driver().findElement(By.id("applicationContextSummary"));
            assertThat(summary.getText()).contains("Shared Architecture Repository", "draft").doesNotContain(COMPACT_COMMIT.substring(0, 12));
            assertThat(summary.findElement(By.cssSelector(".taxonomy-status[data-state='READ_ONLY']")).isDisplayed()).isTrue();
            summary.sendKeys(Keys.ENTER);
            assertThat(context.getDomProperty("open")).isEqualTo("true");
            assertThat(page.driver().findElement(By.id("applicationCurrentContext")).isDisplayed()).isTrue();
            assertThat(page.driver().findElement(By.id("architectureLifecycle")).isDisplayed())
                    .as("Working-model lifecycle controls belong to the Working architecture source").isFalse();
            var technical = page.driver().findElement(By.id("applicationTechnicalContext"));
            technical.findElement(By.tagName("summary")).sendKeys(Keys.ENTER);
            assertThat(technical.getText()).contains(COMPACT_REPOSITORY).doesNotContain(COMPACT_COMMIT);
            summary.sendKeys(Keys.ENTER);
            assertThat(context.getDomProperty("open")).isEqualTo("false");
            assertThat(page.driver().switchTo().activeElement()).isEqualTo(summary);
        } else assertThat(context.getDomProperty("open")).isEqualTo("false");
        assertThat(page.requests()).noneMatch(request -> request.method().equals("POST")
                && (request.path().endsWith("/api/analyze") || request.path().endsWith("/api/copilot")));
    }

    @ParameterizedTest @ValueSource(ints = {503, 404})
    void collapsedContextShowsUnavailableStandWithoutReusingTheLastLoadedCommit(int status) {
        String locale = status == 503 ? "en" : "de";
        var view = status == 503 ? new View("projects", "/projects", "projects", "projectFilter")
                : new View("index", "/", "analysis", "fileMenuButton");
        open(view, locale, 390);
        page.route("GET", "/taxonomy/api/architecture/lifecycle", request -> json(200, Map.of(
                "context", Map.of("repositoryId", "architecture-a", "workspaceScopeKey", "private-a",
                        "branch", "review/current", "commit", COMPACT_COMMIT, "revision", 4),
                "architectureTitle", "Loaded architecture A", "source", "GIT_CHECKPOINT", "projectionState", "READY",
                "publicationState", "CHECKPOINTED", "mayEdit", false,
                "projects", List.of(), "dependencies", List.of(), "requirements", List.of(Map.ofEntries(
                        Map.entry("id", "authored-requirement-7"), Map.entry("projectId", 42), Map.entry("projectKey", "P-42"),
                        Map.entry("requirementId", 7), Map.entry("requirementKey", "REQ-7"), Map.entry("title", "Access requirement"),
                        Map.entry("version", 2), Map.entry("versionId", 22), Map.entry("contentHash", "fixture-hash"),
                        Map.entry("text", "Authored fixture requirement"), Map.entry("realization", Map.of("state", "INVALID_EVIDENCE")),
                        Map.entry("contributors", List.of()), Map.entry("links", List.of()))))));
        if (status == 404) {
            // A failed working stand belongs to the explicit working source;
            // Analysis must never inherit this commit as its evidence identity.
            var workingContext = Map.of("repositoryId", "architecture-a", "workspaceScopeKey", "private-a",
                    "branch", "review/current", "commit", COMPACT_COMMIT, "revision", 4,
                    "actor", "acceptance", "writeMode", "READ_ONLY");
            page.route("GET", "/taxonomy/api/architecture/editor", request -> json(200, Map.of(
                    "document", Map.of("context", workingContext, "source", "GIT_CHECKPOINT", "projectionState", "READY",
                            "dsl", "", "history", List.of(), "versions", List.of()), "mayEdit", false,
                    "model", Map.of("elements", List.of(), "relations", List.of(), "evidence", List.of(),
                            "packages", List.of(), "views", List.of(), "requirements", List.of()),
                    "scene", Map.of("nodes", List.of(), "edges", List.of(), "width", 1000, "height", 420),
                    "searchIndex", List.of(), "schema", Map.of("elementTypes", List.of("capability"), "relationTypes", List.of("SUPPORTS"),
                            "relationStatuses", List.of("proposed"), "layoutStrategy", "stable", "layoutRevision", 0))));
            assertThat(page.driver().executeAsyncScript("""
                    const done=arguments[arguments.length-1];
                    TaxonomyArchitectureWorkspace.open('working',{source:{repositoryId:'architecture-a',
                        workspaceScopeKey:'private-a',branch:'review/current'}}).then(done);
                    """)).isEqualTo(true);
            assertThat(page.driver().findElement(By.id("editorError")).isDisplayed()).isFalse();
        }
        page.driver().executeAsyncScript("""
                const done=arguments[arguments.length-1];
                TaxonomyAppChrome.updateContext({requirement:{id:7,key:'REQ-7',title:'Access requirement',version:2}},
                    window.TaxonomyArchitectureWorkspace?.isActive()?'working':undefined);
                TaxonomyArchitectureLifecycle.refresh().then(done);
                """);
        var context = page.driver().findElement(By.id("applicationContextDisclosure"));
        var summary = page.driver().findElement(By.id("applicationContextSummary"));
        assertThat(context.getDomProperty("open")).isEqualTo("false");
        assertThat(summary.getText()).contains("Loaded architecture A", COMPACT_COMMIT.substring(0, 12));
        String loadedStates = page.driver().findElement(By.id("applicationContextSummaryStates")).getText();

        page.route("GET", "/taxonomy/api/architecture/lifecycle", request -> json(status,
                Map.of("error", status == 404 ? "Selected architecture does not exist" : "Architecture service unavailable")));
        page.driver().executeAsyncScript("""
                const done=arguments[arguments.length-1];TaxonomyArchitectureLifecycle.refresh().then(done);
                """);
        assertThat(page.driver().executeScript("return TaxonomyAppChrome.getContext().architecture.modelStand;")).isNull();
        assertThat(context.getDomProperty("open")).isEqualTo("false");
        org.assertj.core.api.SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(summary.getText()).as("A failed GET cannot present the previous commit as the selected stand")
                    .doesNotContain(COMPACT_COMMIT.substring(0, 12));
            softly.assertThat(page.driver().findElement(By.id("applicationContextSummaryStates")).getText())
                    .as("The unavailable stand stays visible while the business context is collapsed")
                    .contains(status == 503 ? "Publication: Unavailable" : "Veröffentlichung: Nicht verfügbar");
            softly.assertThat(loadedStates).as("Invalid review evidence is a visible localized problem before the read failure")
                    .contains(status == 503 ? "Realization: Invalid evidence" : "Realisierung: Ungültige Nachweise");
        });
        summary.sendKeys(Keys.ENTER);
        var technical = page.driver().findElement(By.id("applicationTechnicalContext"));
        technical.findElement(By.tagName("summary")).sendKeys(Keys.ENTER);
        assertThat(technical.getText()).as("Last observed raw identities remain available in technical details")
                .contains(COMPACT_COMMIT, status == 503 ? "Last observed commit" : "Zuletzt beobachteter Commit",
                        status == 503 ? "Last observed workspace revision" : "Zuletzt beobachtete Workspace-Revision");
        assertThat(page.driver().findElement(By.id("applicationCurrentContext")).getText())
                .doesNotContain(COMPACT_COMMIT.substring(0, 12));
        assertThat(page.driver().findElements(By.cssSelector("#applicationContextSummaryStates .taxonomy-status[data-state='UNAVAILABLE']")))
                .singleElement().satisfies(badge -> assertThat(badge.isDisplayed()).isTrue());
    }

    private static void openLoadedWorkbench(int width) {
        openWorkbench(width, "");
        awaitLoadedWorkbench();
    }

    private static void openWorkbench(int width, String bootstrap) {
        page.clearRoutes(); page.clearRequests();
        viewport(width, width == 1920 ? 1080 : width == 390 ? 844 : 768);
        page.route("GET", "/taxonomy/api/capabilities", request -> json(200, Map.of("features", List.of("portfolio", "architecture"))));
        var project = Map.of("id", 42, "projectKey", "QA-PROJECT", "title", "Communication architecture contribution", "status", "ACTIVE");
        page.route("GET", "/taxonomy/api/projects", request -> json(200, List.of(project)));
        // Explicitly pin the live context; a missing /api/context/current fixture can race the
        // architecture workbench loader and clear its otherwise valid current/source context.
        routeCurrentContext("qa-context-workspace", "qa-context-main", "a".repeat(40));
        page.route("GET", "/taxonomy/api/architecture/lifecycle", request -> json(200, Map.of(
                "context", Map.of("repositoryId", "qa-architecture", "workspaceScopeKey", "qa-context-workspace",
                        "branch", "qa-context-main", "commit", "a".repeat(40), "revision", 4),
                "architectureTitle", "Communication architecture", "source", "WORKSPACE_AND_PORTFOLIO", "projectionState", "READY",
                "publicationState", "CHECKPOINTED", "mayEdit", false,
                "projects", List.of(project), "dependencies", List.of(), "requirements", List.of())));
        page.route("GET", "/taxonomy/api/projects/42/architecture-workbench/qa-locale", request -> json(200, Map.ofEntries(
                Map.entry("projectId", 42), Map.entry("projectKey", "QA-PROJECT"), Map.entry("requirementId", 7),
                Map.entry("requirementKey", "QA-REQ-7"), Map.entry("requirementTitle", "Communication access requirement"),
                Map.entry("requirementVersionNumber", 1), Map.entry("snapshotId", "qa-locale"), Map.entry("snapshotStatus", "SUCCESS"),
                Map.entry("requirementText", "Original English requirement\n" + "Original authored requirement detail\n".repeat(80)),
                Map.entry("provider", "QA"), Map.entry("policyTitleKey", "archview.policy.title.defaultImpact"),
                Map.entry("branchName", "qa-verifikation"), Map.entry("commitSha", "0123456789".repeat(4)),
                Map.entry("workspaceId", "qa-context-workspace"),
                Map.entry("exportProvenance", Map.of("repositoryId", "qa-architecture", "requirementVersionId", 11)),
                Map.entry("scene", Map.of("title", "archview.policy.title.defaultImpact", "nodes", List.of(
                        Map.of("id", "QA-01", "label", "Original English architecture title", "type", "BP", "layer", "BP",
                                "x", 40, "y", 80, "width", 260, "height", 90, "relevance", .9, "anchor", true),
                        Map.of("id", "QA-02", "label", "Original distant architecture title", "type", "BP", "layer", "BP",
                                "x", 2200, "y", 1800, "width", 260, "height", 90, "relevance", .7, "anchor", false)), "edges", List.of())),
                Map.entry("elements", Map.of("QA-01", Map.of("directScore", 90, "reviewStatus", "PROPOSED", "presenceReason", "Original English evidence"))),
                Map.entry("relations", Map.of()))));
        page.openAt("architecture-workbench", "/taxonomy", "/taxonomy/architecture/workbench", "de", """
                localStorage.clear();sessionStorage.clear();
                history.replaceState(null,'','?projectId=42&snapshotId=qa-locale&repositoryId=qa-architecture&workspaceId=qa-context-workspace&workspaceScopeKey=qa-context-workspace&branch=qa-context-main&lang=de');
                """ + bootstrap, Map.of("projectId", 42, "snapshotId", "qa-locale"));
    }

    private static void awaitLoadedWorkbench() {
        var loaded = new WebDriverWait(page.driver(), BROWSER_TIMEOUT)
                .withMessage(SharedApplicationChromeBrowserIT::workbenchFailure);
        loaded.until(ExpectedConditions.presenceOfElementLocated(By.cssSelector("#architectureCanvas .architecture-node")));
        loaded.until(driver -> Boolean.TRUE.equals(page.driver().executeScript("""
                const c=window.TaxonomyAppChrome?.getContext();
                return c?.architecture?.title==='Communication architecture' && c?.source?.snapshotId==='qa-locale';
                """)));
        assertThat(page.driver().findElement(By.id("architectureAlert")).isDisplayed()).isFalse();
    }

    private static String workbenchFailure() {
        var state = (Map<?, ?>) page.driver().executeScript("""
                return {width:innerWidth, context:window.TaxonomyAppChrome?.getContext() ?? null,
                    nodes:document.querySelectorAll('#architectureCanvas .architecture-node').length,
                    lifecycle:document.querySelector('[data-lifecycle-status]')?.textContent ?? null};
                """);
        var requests = page.requests().stream().filter(request -> request.path().startsWith("/taxonomy/api/"))
                .map(request -> request.method() + " " + request.path()).toList();
        String details = PortfolioClientTestPage.json(Map.of("state", state, "requests", requests));
        Path evidence = Path.of("target", "coherent-lifecycle", "loaded-workbench-" + state.get("width"));
        try {
            Files.createDirectories(evidence);
            Files.write(evidence.resolve("viewport.png"), page.driver().getScreenshotAs(OutputType.BYTES));
            Files.writeString(evidence.resolve("page.html"), page.driver().getPageSource());
            Files.writeString(evidence.resolve("context.json"), details);
        } catch (IOException error) {
            return details + " (could not write " + evidence + ": " + error.getMessage() + ")";
        }
        return details;
    }

    @Test
    void standaloneSnapshotRetainsTheCurrentArchitectureWhenItsOverviewArrivesLate() {
        openWorkbench(1366, """
                const nativeFetch = window.fetch.bind(window);
                const overviewGate = new Promise(resolve => { window.releaseOverview = resolve; });
                const diagramRendered = new Promise(resolve =>
                    document.addEventListener('taxonomy:architecture-diagram-updated', resolve, {once:true}));
                window.fetch = function(input, options) {
                    const path = new URL(input.url || input, location.href).pathname;
                    const response = nativeFetch(input, options);
                    if (path === '/taxonomy/api/architecture/lifecycle') {
                        window.overviewPending = true;
                        return response.then(async value => {
                            await overviewGate;
                            return value;
                        });
                    }
                    if (path === '/taxonomy/api/projects/42/architecture-workbench/qa-locale') {
                        window.pendingSnapshotRender = diagramRendered;
                    }
                    return response;
                };
                """);
        wait.until(driver -> Boolean.TRUE.equals(page.driver().executeScript("return window.overviewPending;")));
        // Both readers start after translations. If the snapshot is already loading,
        // let it publish its source before delivering the delayed architecture response.
        page.driver().executeAsyncScript("""
                const done = arguments[0];
                window.TaxonomyI18n.ready().then(() => window.pendingSnapshotRender).then(() => {
                    window.releaseOverview();
                    done();
                });
                """);
        awaitLoadedWorkbench();
    }

    @ParameterizedTest @ValueSource(ints = {1920, 1366, 1024, 390})
    void loadedWorkbenchReservesDiagramSpaceWithCurrentAndSourceContext(int width) throws IOException {
        openLoadedWorkbench(width);
        var geometry = (Map<?, ?>) page.driver().executeScript("""
                const rect=selector=>{const r=document.querySelector(selector).getBoundingClientRect();
                    return {top:r.top,bottom:r.bottom,left:r.left,right:r.right,width:r.width,height:r.height};};
                const canvas=rect('#architectureCanvasShell'),details=rect('.workbench-detail-panel');
                const desktop=innerWidth>900;
                return {innerWidth,innerHeight,canvas,details,header:rect('.taxonomy-app-chrome'),
                    valid:document.documentElement.scrollWidth<=innerWidth+1 && (desktop
                        ? canvas.height>=innerHeight*.5 && canvas.bottom<=innerHeight+1 && details.bottom<=innerHeight+1
                        : canvas.top<=innerHeight*.7 && [...document.querySelectorAll('.architecture-control,.architecture-toggle,.architecture-search,#architectureLayer')]
                            .filter(e=>!e.hidden).every(e=>e.getBoundingClientRect().height>=44))};
                """);
        if (!Boolean.TRUE.equals(geometry.get("valid"))) {
            Path evidence = Path.of("target", "coherent-lifecycle", "loaded-workbench-" + width);
            Files.createDirectories(evidence);
            Files.write(evidence.resolve("viewport.png"), page.driver().getScreenshotAs(OutputType.BYTES));
            Files.writeString(evidence.resolve("geometry.json"), PortfolioClientTestPage.json(geometry));
            Files.writeString(evidence.resolve("page.html"), page.driver().getPageSource());
        }
        assertThat(geometry.get("valid")).as("The fully loaded snapshot keeps the existing CI diagram and inspector viewport gates: %s", geometry).isEqualTo(true);
        assertThat(page.driver().findElement(By.id("requirementText")).getText()).contains("Original authored requirement detail");
        assertThat(page.driver().findElement(By.id("architectureProvenance")).getText()).contains("qa-locale");
    }

    @Test void workbenchExportMenuStaysOnscreenAndEveryFormatRemainsKeyboardReachable() throws IOException {
        openLoadedWorkbench(1024);
        page.driver().executeScript("""
                const disclosure=document.getElementById('architectureExportOptions');
                window.__exportOpeningFrames=[];
                disclosure.addEventListener('toggle',()=>{
                    if(!disclosure.open)return;
                    const menu=disclosure.querySelector('.workbench-export-content'),r=menu.getBoundingClientRect();
                    window.__exportOpeningFrames.push({left:r.left,right:r.right,top:r.top,bottom:r.bottom,
                        innerWidth,innerHeight,inlineLeft:menu.style.left,inlineTop:menu.style.top,
                        preferredLeft:menu.style.getPropertyValue('--workbench-export-preferred-left'),
                        preferredTop:menu.style.getPropertyValue('--workbench-export-preferred-top'),
                        valid:r.left>=0 && r.right<=innerWidth && r.top>=0 && r.bottom<=innerHeight});
                },true);
                """);
        int opening = 0;
        for (int[] size : List.of(new int[]{1024, 844}, new int[]{390, 844}, new int[]{320, 844}, new int[]{320, 450})) {
            int width = size[0], height = size[1];
            viewport(width, height);
            var navigationMenu = page.driver().findElement(By.id("applicationNavigationMenu"));
            var navigationToggle = navigationMenu.findElement(By.tagName("summary"));
            if (navigationToggle.isDisplayed() && "false".equals(navigationMenu.getDomProperty("open"))) navigationToggle.click();
            var disclosure = page.driver().findElement(By.id("architectureExportOptions"));
            var summary = disclosure.findElement(By.tagName("summary"));
            summary.sendKeys(Keys.ENTER);
            wait.until(driver -> "true".equals(disclosure.getDomProperty("open")));
            int expectedOpening = ++opening;
            wait.until(driver -> Boolean.TRUE.equals(page.driver().executeScript(
                    "return window.__exportOpeningFrames.length===arguments[0];", expectedOpening)));
            var firstFrame = (Map<?, ?>) page.driver().executeScript(
                    "return window.__exportOpeningFrames[arguments[0]];", opening - 1);
            var geometry = (Map<?, ?>) page.driver().executeScript("""
                    const r=document.querySelector('.workbench-export-content').getBoundingClientRect();
                    return {left:r.left,right:r.right,top:r.top,bottom:r.bottom,innerWidth,innerHeight,
                        valid:r.left>=0 && r.right<=innerWidth && r.top>=0 && r.bottom<=innerHeight};
                    """);
            if (!Boolean.TRUE.equals(firstFrame.get("valid")) || !Boolean.TRUE.equals(geometry.get("valid"))) {
                Path evidence = Path.of("target", "coherent-lifecycle", "workbench-exports-" + width + "x" + height);
                Files.createDirectories(evidence);
                Files.write(evidence.resolve("viewport.png"), page.driver().getScreenshotAs(OutputType.BYTES));
                Files.writeString(evidence.resolve("geometry.json"), PortfolioClientTestPage.json(
                        Map.of("firstFrame", firstFrame, "afterToggle", geometry)));
                Files.writeString(evidence.resolve("page.html"), page.driver().getPageSource());
            }
            assertThat(firstFrame.get("valid"))
                    .as("The first opening frame fits before the asynchronous positioning handler, including a closed viewport resize: %s", firstFrame)
                    .isEqualTo(true);
            assertThat(geometry.get("valid")).as("The export popup fits the viewport independently of the wrapped trigger: %s", geometry).isEqualTo(true);
            var profile = disclosure.findElement(By.id("workbenchReportProfile"));
            assertThat(profile.findElements(By.tagName("option"))).extracting(option -> option.getDomAttribute("value"))
                    .containsExactly("STANDARD", "FULL");
            var controls = disclosure.findElements(By.cssSelector(":is(select, input, button):enabled"));
            assertThat(controls).extracting(control -> control.getDomAttribute("id")).containsExactly(
                    "workbenchDocumentLanguage", "workbenchReportProfile", "downloadArchitectureSvg", "downloadArchitecturePdf",
                    "downloadArchitectureExcel", "downloadArchitectureCsv", "downloadArchitectureWord", "downloadDecisionWord", "sourceCoverageCheckpoint", "downloadSourceCoverage",
                    "downloadArchitectureArchiMate", "downloadArchitectureVisio");
            for (var control : controls) {
                new Actions(page.driver()).sendKeys(Keys.TAB).perform();
                assertThat(page.driver().switchTo().activeElement()).isEqualTo(control);
                assertThat(page.driver().executeScript("""
                        const r=arguments[0].getBoundingClientRect(),hit=document.elementFromPoint(r.left+r.width/2,r.top+r.height/2);
                        return r.top>=0 && r.bottom<=innerHeight && (hit===arguments[0] || arguments[0].contains(hit));
                        """, control)).as("%s is reachable through the real popup scroll area at %spx", control.getDomAttribute("id"), width).isEqualTo(true);
            }
            new Actions(page.driver()).sendKeys(Keys.ESCAPE).perform();
            assertThat(disclosure.getDomProperty("open")).isEqualTo("false");
            assertThat(page.driver().switchTo().activeElement()).isEqualTo(summary);
            if (navigationToggle.isDisplayed()) {
                new Actions(page.driver()).sendKeys(Keys.ESCAPE).perform();
                assertThat(page.driver().findElement(By.id("applicationNavigationMenu")).getDomProperty("open")).isEqualTo("false");
            }
        }
    }

    @Test void snapshotMenuExportReusesTheLoadedExportControlAndCannotEditTheSnapshot() {
        openLoadedWorkbench(1366);
        page.route("GET", "/taxonomy/api/projects/42/architecture-workbench/qa-locale.svg", request ->
                new PortfolioClientTestPage.Response(200, "image/svg+xml", "<svg xmlns=\"http://www.w3.org/2000/svg\"/>")
                        .withHeader("Content-Disposition", "attachment; filename=\"menu-architecture.svg\""));
        var owner = page.driver().findElement(By.id("downloadArchitectureSvg"));
        assertThat(owner.isEnabled()).isTrue();
        page.driver().executeScript("""
                window.menuExportActivations=0;
                document.getElementById('downloadArchitectureSvg').addEventListener('click',()=>menuExportActivations++);
                """);
        page.driver().findElement(By.id("fileMenuButton")).click();
        var export = page.driver().findElement(By.cssSelector("[data-app-command='export-svg']"));
        wait.until(driver -> export.isEnabled());
        export.click();
        assertThat(page.driver().executeScript("return menuExportActivations")).isEqualTo(1L);
        assertThat(page.driver().findElement(By.id("applicationFile")).getDomProperty("open")).isEqualTo("false");
        page.driver().findElement(By.cssSelector("#applicationEdit > summary")).click();
        assertThat(page.driver().findElements(By.cssSelector("#applicationEdit button")))
                .noneMatch(button -> button.isEnabled());
        page.driver().executeScript("document.getElementById('downloadArchitectureSvg').disabled=true");
        wait.until(driver -> !export.isEnabled());
    }

    @Test void languageAndSourceReturnKeepTheCompleteSelection() {
        open(new View("architecture-editor", "/architecture/editor", "architecture", "editorRefresh"), "en", 390);
        var german = page.driver().findElements(By.cssSelector("#applicationNavigation a[hreflang='de']"));
        assertThat(german).hasSize(1);
        assertThat(german.getFirst().getDomAttribute("href"))
                .contains("projectId=42", "repositoryId=architecture-a", "workspaceId=private-a",
                        "sourceSnapshotId=frozen-7", "sourceRequirementVersionId=9", "lang=de")
                .endsWith("#retained-selection");
        page.driver().findElement(By.cssSelector("#applicationNavigationMenu > summary")).click();
        page.driver().findElement(By.cssSelector("#applicationTools > summary")).click();
        german.getFirst().click();
        wait.until(ExpectedConditions.urlContains("lang=de"));
        assertThat(page.driver().getCurrentUrl()).contains("sourceSnapshotId=frozen-7", "lang=de")
                .endsWith("#retained-selection");
        Object source = page.driver().executeScript("return TaxonomyArchitectureWorkflow.editorSourceLinks().snapshot;");
        assertThat(source.toString()).contains("projectId=12", "snapshotId=frozen-7", "repositoryId=architecture-source",
                "workspaceId=source-space", "branch=review%2Fsource");
    }

    @Test void lifecycleReadsReceiveAllScopePinsAndExplicitOtherContextsStayUntouched() {
        open(new View("architecture-editor", "/architecture/editor", "architecture", "editorRefresh"), "en", 1440);
        Object scoped = page.driver().executeScript("""
                return TaxonomyArchitectureWorkflow.scopeUrl('/taxonomy/api/architecture/lifecycle?projectId=42');
                """);
        assertThat(scoped.toString()).contains("repositoryId=architecture-a", "workspaceId=private-a",
                "workspaceScopeKey=private-a", "branch=review%2Fcurrent");
        Object different = page.driver().executeScript("""
                return TaxonomyArchitectureWorkflow.scopeUrl('/taxonomy/api/architecture/editor/context?repositoryId=another');
                """);
        assertThat(different).isEqualTo("/taxonomy/api/architecture/editor/context?repositoryId=another");
        page.route("GET", "/taxonomy/api/architecture/lifecycle", request -> json(200, Map.of()));
        page.driver().executeAsyncScript("""
                const done=arguments[arguments.length-1];
                fetch('/api/architecture/lifecycle?projectId=42').then(r=>r.json()).then(done);
                """);
        assertThat(page.requests().stream().filter(request -> request.path().endsWith("/architecture/lifecycle")).toList())
                .isNotEmpty().allSatisfy(request -> assertThat(request.query()).contains("repositoryId=architecture-a",
                        "workspaceId=private-a", "workspaceScopeKey=private-a", "branch=review%2Fcurrent"));
    }

    @Test void editorAndPortfolioStateSpellingsUseTheSameGermanStatusLabel() {
        open(new View("architecture-editor", "/architecture/editor", "architecture", "editorRefresh"), "de", 1440);
        page.driver().executeScript("""
                const host=document.createElement('section');host.id='german-entity-status';document.body.append(host);
                TaxonomyAppChrome.renderEntity(host,{kind:'element',key:'authored-element',title:'Autorisierter Entwurf',status:'draft'});
                """);
        assertThat(page.driver().findElement(By.cssSelector("#german-entity-status .taxonomy-entity-status")).getText())
                .as("The editor's lowercase state uses the same German label as the portfolio enum")
                .isEqualTo("Entwurf");
    }

    @Test void primaryNavigationHonorsTheExistingOptionalFeatureAvailability() {
        open(new View("index", "/", "analysis", "fileMenuButton"), "en", 1440, List.of());
        wait.until(driver -> "true".equals(page.driver().findElement(By.id("projectNewAction")).getDomProperty("hidden")));
        assertThat(page.driver().findElement(By.cssSelector("[data-app-route='projects']")).isDisplayed())
                .as("The shared project destination follows portfolio availability")
                .isFalse();
        assertThat(page.driver().findElement(By.cssSelector("[data-app-route='architecture']")).isDisplayed()).isFalse();
        assertThat(page.driver().findElement(By.id("applicationRequirementLink")).isDisplayed()).isTrue();
        assertThat(page.driver().findElement(By.id("fileMenuButton")).isDisplayed()).isTrue();
    }

    @Test void selectingProjectSnapshotsSeparatesCurrentTextFromEvidenceAndClearsPreviousSource() {
        page.clearRoutes(); page.clearRequests();
        viewport(1440, 1000);
        var first = Map.of("id", 42, "projectKey", "P-42", "title", "Current contribution", "status", "ACTIVE",
                "requirementCount", 2, "solutionCount", 0);
        var later = Map.of("id", 63, "projectKey", "P-63", "title", "Later contribution", "status", "ACTIVE",
                "requirementCount", 0, "solutionCount", 0);
        var requirement = Map.of("id", 7, "requirementKey", "REQ-7", "title", "Access requirement", "reviewStatus", "PROPOSED",
                "currentVersion", Map.of("id", 22, "versionNumber", 2, "text", "Changed current requirement"));
        var other = Map.of("id", 8, "requirementKey", "REQ-8", "title", "Separate requirement", "reviewStatus", "PROPOSED",
                "currentVersion", Map.of("id", 33, "versionNumber", 3, "text", "Separate current requirement"));
        var summary = Map.of("id", "frozen-7", "projectId", 42, "requirementId", 7, "requirementVersionId", 11,
                "requirementVersionNumber", 1, "status", "SUCCESS", "workspaceId", "private-a", "branchName", "review/current");
        page.route("GET", "/taxonomy/api/architecture/lifecycle", request -> json(200, Map.of(
                "context", Map.of("repositoryId", "architecture-a", "workspaceScopeKey", "private-a",
                        "branch", "review/current", "actor", "qa-client", "commit", "a".repeat(40), "revision", 1),
                "architectureTitle", "Snapshot selection fixture", "source", "WORKSPACE_REVISION",
                "projectionState", "READY", "publicationState", "CHECKPOINTED", "mayEdit", false,
                "projects", List.of(first, later), "requirements", List.of(), "dependencies", List.of())));
        page.route("GET", "/taxonomy/api/projects", request -> json(200, List.of(first, later)));
        page.route("GET", "/taxonomy/api/products", request -> json(200, List.of()));
        page.route("GET", "/taxonomy/api/projects/42/portfolio", request -> json(200,
                Map.of("project", first, "requirements", List.of(requirement, other), "metrics", Map.of())));
        page.route("GET", "/taxonomy/api/projects/63/portfolio", request -> json(200,
                Map.of("project", later, "requirements", List.of(), "metrics", Map.of())));
        page.route("GET", "/taxonomy/api/projects/42/requirements/7/snapshots", request -> json(200, List.of(summary)));
        page.route("GET", "/taxonomy/api/projects/42/requirements/8/snapshots", request -> json(200, List.of()));
        page.route("GET", "/taxonomy/api/projects/42/snapshots/frozen-7", request -> json(200,
                Map.of("summary", summary, "elementMappings", List.of())));
        page.open("projects", "/taxonomy", "/projects", "en", """
                localStorage.clear();sessionStorage.clear();
                history.replaceState(null,'','?lang=en&projectId=42&requirementId=7&requirementVersionId=22&repositoryId=architecture-a&workspaceId=private-a&workspaceScopeKey=private-a&branch=review%2Fcurrent');
                """);
        wait.until(ExpectedConditions.textToBe(By.id("selectedProjectKey"), "P-42"));
        click(By.cssSelector(".requirement-snapshots[data-requirement-id='7']"));
        wait.until(ExpectedConditions.presenceOfElementLocated(By.id("inventoryComparison")));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("portfolioBusy")));
        assertThat(page.driver().executeScript("""
                const c=TaxonomyAppChrome.getContext();
                return [c.requirement?.id,c.requirement?.key,c.requirement?.version,
                    c.source?.requirementVersionId,c.source?.requirementVersion,c.source?.snapshotId].join('|');
                """)).isEqualTo("7|REQ-7|2|11|1|frozen-7");
        assertThat(page.driver().findElement(By.cssSelector("[data-app-route='architecture']")).getDomAttribute("href"))
                .contains("sourceSnapshotId=frozen-7", "sourceRequirementVersionId=11");
        click(By.id("requirements-tab"));
        click(By.cssSelector(".requirement-snapshots[data-requirement-id='8']"));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("portfolioBusy")));
        assertThat(page.driver().executeScript("return TaxonomyAppChrome.getContext().requirement?.key;")).isEqualTo("REQ-8");
        assertThat(page.driver().executeScript("return TaxonomyAppChrome.getContext().source;")).isNull();
        assertThat(page.driver().findElement(By.id("snapshotDetail")).getText()).doesNotContain("frozen-7");
        click(By.cssSelector(".project-select[data-project-id='63']"));
        wait.until(ExpectedConditions.textToBe(By.id("selectedProjectKey"), "P-63"));
        assertThat(page.driver().executeScript("return TaxonomyAppChrome.getContext().requirement;")).isNull();
        assertThat(page.driver().findElement(By.cssSelector("[data-app-route='architecture']")).getDomAttribute("href"))
                .contains("projectId=63").doesNotContain("sourceSnapshotId", "sourceRequirementId", "requirementId=", "requirementVersionId=");
    }

    private static void click(By locator) {
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("portfolioBusy")));
        var element = wait.until(ExpectedConditions.elementToBeClickable(locator));
        page.driver().executeScript("arguments[0].scrollIntoView({block:'center',behavior:'instant'});", element);
        element.click();
    }

    @Test void sharedEntityDetailsKeepCurrentStateSeparateFromFrozenEvidenceAndRetainDraftFocus() {
        open(new View("portfolio-versioning", "/projects/42/versioning", "projects", "commitMessage"), "en", 1440);
        assertThat(page.driver().executeScript("return !!window.TaxonomyAppChrome;"))
                .as("Existing pages expose a common entity and context renderer").isEqualTo(true);
        var draft = page.driver().findElement(By.id("commitMessage"));
        draft.sendKeys("Keep this unsaved description");
        page.driver().executeScript("""
                TaxonomyAppChrome.updateContext({
                    architecture:{repositoryId:'architecture-a',branch:'review/current',workspaceScopeKey:'private-a',modelStand:'revision-14'},
                    project:{id:42,key:'PROJECT-42',title:'Later contribution'},
                    requirement:{id:7,key:'REQ-7',title:'Access requirement',version:2},
                    editable:true,
                    source:{projectId:12,requirementId:7,requirementVersionId:9,requirementVersion:1,snapshotId:'frozen-7'}
                });
                const host=document.createElement('section');host.id='entity-contract';document.body.append(host);
                TaxonomyAppChrome.renderEntity(host,{kind:'requirement',key:'REQ-7',title:'Access requirement',
                    status:'REVIEW_REQUIRED',version:2,details:[{label:'Reviewed version',value:'1'}]});
                """);
        assertThat(draft.getDomProperty("value")).isEqualTo("Keep this unsaved description");
        assertThat(page.driver().switchTo().activeElement()).isEqualTo(draft);
        assertThat(page.driver().findElement(By.id("applicationCurrentContext")).getText())
                .contains("architecture-a", "review/current", "revision-14", "PROJECT-42", "REQ-7", "2");
        assertThat(page.driver().findElement(By.id("applicationSourceContext")).getText())
                .contains("frozen-7", "1").doesNotContain("revision-14");
        assertThat(page.driver().findElement(By.id("entity-contract")).getText())
                .contains("REQ-7", "Access requirement", "Review required", "Reviewed version", "1");
        assertThat(page.driver().findElements(By.cssSelector("#entity-contract dl dt"))).isNotEmpty();
        assertThat(page.driver().executeScript("""
                let changes=0;
                const listener=()=>changes++;
                document.addEventListener('taxonomy:entity-context-changed',listener);
                const copy=TaxonomyAppChrome.getContext();
                copy.requirement.title='A caller must not mutate displayed state';
                TaxonomyAppChrome.updateContext({requirement:{version:2}});
                TaxonomyAppChrome.updateContext({requirement:{version:3}});
                TaxonomyAppChrome.updateContext({requirement:{version:3}});
                document.removeEventListener('taxonomy:entity-context-changed',listener);
                return changes===1 && TaxonomyAppChrome.getContext().requirement.title==='Access requirement';
                """)).as("Only genuine state changes notify feature integrations").isEqualTo(true);
        page.driver().executeScript("document.querySelector('[data-app-route=projects]').focus();");
        new Actions(page.driver()).sendKeys(Keys.TAB).perform();
        assertThat(page.driver().switchTo().activeElement().getDomAttribute("data-app-route")).isEqualTo("analysis");
    }

    private static void routeCurrentContext(String contextId, String branch, String commit) {
        // Repository/workspace identity remains in each page's explicit pins and lifecycle response.
        page.route("GET", "/taxonomy/api/context/current", request -> json(200,
                new ContextRef(contextId, branch, commit, Instant.parse("2026-10-07T09:00:00Z"),
                        ContextMode.READ_ONLY, null, null, null, null, null, false)));
    }

    private static final String COMPACT_REPOSITORY = "05f0a13b-7669-492d-a3e8-f10ce133dacf";
    private static final String COMPACT_WORKSPACE = "01737bd0-9d7f-466c-be5b-5fbc0c1fbdb7";
    private static final String COMPACT_SOURCE_WORKSPACE = "b85f3485-151a-46c3-9506-4597f3bb67fb";
    private static final String COMPACT_SNAPSHOT = "b3de5cd8-2d12-44ab-8185-c8784a879bdd";
    private static final String COMPACT_COMMIT = "ab".repeat(20);

    @ParameterizedTest @ValueSource(strings = {"en", "de"})
    void requirementBusinessContextKeepsTechnicalIdentityBehindItsDisclosure(String locale) {
        openCompactRequirement(locale, 1366, true);
        var current = page.driver().findElement(By.id("applicationCurrentContext"));
        var source = page.driver().findElement(By.id("applicationSourceContext"));
        assertThat(current.getText())
                .as("Business context names the selected architecture, project and current requirement version")
                .contains("Control architecture", "PROJECT", "REQ-2", "2")
                .doesNotContain(COMPACT_REPOSITORY, COMPACT_WORKSPACE, COMPACT_COMMIT, "912345");
        assertThat(source.getText())
                .as("The older analysis remains visibly separate from the current requirement")
                .contains("PROJECT", "REQ-2", "1")
                .doesNotContain(COMPACT_SOURCE_WORKSPACE, COMPACT_SNAPSHOT, "812345", COMPACT_COMMIT);
        var technical = page.driver().findElement(By.id("applicationTechnicalContext"));
        assertThat(technical.isDisplayed()).as("Full identities remain available on demand").isTrue();
        assertThat(technical.getDomProperty("open")).isEqualTo("false");
        var summary = technical.findElement(By.tagName("summary"));
        assertThat(summary.getAccessibleName()).isNotBlank();
        summary.sendKeys(Keys.ENTER);
        assertThat(technical.getDomProperty("open")).isEqualTo("true");
        assertThat(page.driver().findElement(By.id("applicationTechnicalDetails")).getText())
                .contains(COMPACT_REPOSITORY, COMPACT_WORKSPACE, COMPACT_COMMIT, "912345",
                        COMPACT_SOURCE_WORKSPACE, COMPACT_SNAPSHOT, "812345");
        summary.sendKeys(Keys.ENTER);
        assertThat(technical.getDomProperty("open")).isEqualTo("false");
        assertThat(page.driver().switchTo().activeElement()).isEqualTo(summary);
    }

    @ParameterizedTest @ValueSource(ints = {1366, 390})
    void collapsedLifecycleLeavesTheSelectedRequirementAsThePrimaryWork(int width) throws IOException {
        openCompactRequirement("en", width, false);
        var lifecycle = page.driver().findElement(By.id("architectureLifecycle"));
        var disclosure = lifecycle.findElement(By.xpath("./details"));
        var summary = disclosure.findElement(By.xpath("./summary"));
        assertThat(disclosure.getDomProperty("open")).isEqualTo("false");
        assertThat(lifecycle.findElements(By.tagName("button")))
                .as("Current-state lifecycle commands belong to the closed disclosure, not a second toolbar")
                .noneMatch(button -> button.isDisplayed());
        var geometry = (Map<?, ?>) page.driver().executeScript("""
                const summary=arguments[0].getBoundingClientRect();
                const heading=document.getElementById('requirementHeading').getBoundingClientRect();
                const action=document.getElementById('newVersionButton').getBoundingClientRect();
                const valid=summary.height>=44 && action.height>=44
                    && document.documentElement.scrollWidth<=innerWidth+1
                    && scrollY===0 && (innerWidth<1000 ||
                        (heading.top>=0 && heading.top<=innerHeight/2 && heading.bottom<=innerHeight
                            && action.top>=0 && action.bottom<=innerHeight));
                const bounds=element=>{
                    const r=element.getBoundingClientRect(),s=getComputedStyle(element);
                    return {tag:element.tagName,id:element.id,classes:element.className,
                        top:r.top,bottom:r.bottom,left:r.left,right:r.right,width:r.width,height:r.height,
                        minWidth:s.minWidth,minHeight:s.minHeight,overflowX:s.overflowX,
                        whiteSpace:s.whiteSpace,position:s.position,font:s.font};
                };
                return {valid,innerWidth,innerHeight,outerWidth,outerHeight,scrollX,scrollY,
                    documentWidth:document.documentElement.scrollWidth,bodyWidth:document.body.scrollWidth,
                    active:document.activeElement?.id||document.activeElement?.tagName,
                    summary:bounds(arguments[0]),heading:bounds(document.getElementById('requirementHeading')),
                    action:bounds(document.getElementById('newVersionButton')),
                    regions:['applicationNavigation','applicationContext','architectureLifecycle','requirementMain']
                        .map(id=>bounds(document.getElementById(id))),
                    overflowing:[...document.body.querySelectorAll('*')].filter(element=>{
                        const r=element.getBoundingClientRect();
                        return r.width>0 && r.height>0 && (r.right>innerWidth+1 || r.left< -1);
                    }).slice(0,30).map(bounds)};
                """, summary);
        if (!Boolean.TRUE.equals(geometry.get("valid"))) {
            Path evidence = Path.of("target", "coherent-lifecycle", "chrome-layout-" + width);
            Files.createDirectories(evidence);
            Files.write(evidence.resolve("viewport.png"), page.driver().getScreenshotAs(OutputType.BYTES));
            Files.writeString(evidence.resolve("geometry.json"), PortfolioClientTestPage.json(geometry));
            Files.writeString(evidence.resolve("page.html"), page.driver().getPageSource());
        }
        assertThat(geometry.get("valid"))
                .as("The compact context leaves the selected requirement and its action visible without shrinking touch targets: %s", geometry)
                .isEqualTo(true);
        summary.sendKeys(Keys.ENTER);
        assertThat(disclosure.getDomProperty("open")).isEqualTo("true");
        assertThat(lifecycle.findElements(By.cssSelector("tbody tr"))).hasSize(19);
        var create = lifecycle.findElement(By.cssSelector("[data-lifecycle-action='new-architecture']"));
        assertThat(create.isDisplayed()).isTrue();
        assertThat(page.driver().executeScript("""
                return arguments[0].getBoundingClientRect().height>=44
                    && document.documentElement.scrollWidth<=innerWidth+1;
                """, create)).as("Expanded commands remain full-size and do not create mobile page overflow").isEqualTo(true);
        summary.sendKeys(Keys.ENTER);
        assertThat(disclosure.getDomProperty("open")).isEqualTo("false");
        assertThat(create.isDisplayed()).isFalse();
        assertThat(page.driver().switchTo().activeElement()).isEqualTo(summary);
    }

    private static void openCompactRequirement(String locale, int width, boolean withSource) {
        var fixture = new PortfolioRequirementFixture(page);
        viewport(width, width < 1000 ? 844 : 768);
        var currentVersion = PortfolioRequirementFixture.version(912345, 2, "Current control requirement");
        var previousVersion = PortfolioRequirementFixture.version(812345, 1, "Earlier control requirement");
        var requirement = new java.util.LinkedHashMap<>(fixture.requirement.get());
        requirement.put("currentVersionId", 912345);
        requirement.put("currentVersion", currentVersion);
        fixture.requirement.set(requirement);
        fixture.versions.set(List.of(currentVersion, previousVersion));
        page.route("GET", "/api/ai-automation", request -> json(200, new AiAutomationStatus(
                AiCostPolicy.METERED, false, false, false, false, null, null,
                AnalysisAutomationProfile.FULL, AnalysisAutomationProfile.FULL, 1, 1, 100,
                "No provider configured for this browser fixture.", List.of(), List.of("Human review remains required."))));
        page.route("GET", PortfolioRequirementFixture.REQUIREMENT + "/copilot/latest", request ->
                new PortfolioClientTestPage.Response(204, "application/json", ""));
        var requirements = java.util.stream.IntStream.rangeClosed(1, 19).mapToObj(number -> Map.<String, Object>ofEntries(
                Map.entry("id", "control-requirement-" + number), Map.entry("projectId", 1), Map.entry("projectKey", "PROJECT"),
                Map.entry("requirementId", number), Map.entry("requirementKey", "REQ-" + number),
                Map.entry("title", number == 2 ? "Pump control" : "Control requirement " + number),
                Map.entry("version", 2), Map.entry("versionId", number == 2 ? 912345 : 1000 + number),
                Map.entry("contentHash", "fixture-hash-" + number), Map.entry("text", "Authored browser fixture " + number),
                Map.entry("realization", Map.of("state", "REVIEW_REQUIRED")), Map.entry("contributors", List.of()), Map.entry("links", List.of()))).toList();
        page.route("GET", "/api/architecture/lifecycle", request -> json(200, Map.of(
                "context", Map.of("repositoryId", COMPACT_REPOSITORY, "workspaceScopeKey", COMPACT_WORKSPACE,
                        "branch", "draft", "actor", "qa-client", "writeMode", "WORKSPACE",
                        "commit", COMPACT_COMMIT, "revision", 4),
                "architectureTitle", "Control architecture", "source", "WORKSPACE_AND_PORTFOLIO", "projectionState", "READY",
                "publicationState", "CHECKPOINTED", "mayEdit", true,
                "projects", List.of(PortfolioRequirementFixture.project()), "dependencies", List.of(), "requirements", requirements)));
        if (withSource) {
            var snapshot = Map.ofEntries(
                    Map.entry("id", COMPACT_SNAPSHOT), Map.entry("projectId", 1), Map.entry("requirementId", 2),
                    Map.entry("requirementVersionId", 812345), Map.entry("requirementVersionNumber", 1),
                    Map.entry("status", "SUCCESS"), Map.entry("workspaceId", COMPACT_SOURCE_WORKSPACE),
                    Map.entry("branchName", "review/source"), Map.entry("provider", "fixture"),
                    Map.entry("createdAt", "2026-10-07T09:00:00Z"));
            page.route("GET", PortfolioRequirementFixture.REQUIREMENT + "/snapshots", request -> json(200, List.of(snapshot)));
            page.route("GET", PortfolioRequirementFixture.ROOT + "/snapshots/" + COMPACT_SNAPSHOT, request ->
                    json(200, Map.of("summary", snapshot, "elementMappings", List.of(), "relations", List.of())));
        }
        page.open("requirement-detail", "", "/projects/1/requirements/2", locale, """
                localStorage.clear();sessionStorage.clear();
                history.replaceState(null,'','?lang=%s&repositoryId=%s&workspaceId=%s&workspaceScopeKey=%s&branch=draft');
                """.formatted(locale, COMPACT_REPOSITORY, COMPACT_WORKSPACE, COMPACT_WORKSPACE));
        wait.until(ExpectedConditions.textToBe(By.id("requirementHeading"), "Pump control"));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("detailBusy")));
        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("copilotPolicy"),
                "No provider configured for this browser fixture."));
        assertThat(page.driver().findElement(By.id("copilotError")).isDisplayed())
                .as("The complete read fixture does not create an unrelated startup error or move focus").isFalse();
        wait.until(driver -> Boolean.TRUE.equals(page.driver().executeScript("""
                const c=window.TaxonomyAppChrome?.getContext();
                return c?.architecture?.title==='Control architecture' && c?.requirement?.versionId===912345
                    && !!window.TaxonomyArchitectureLifecycle?.state()?.requirements?.length;
                """)));
        if (withSource) wait.until(driver -> Boolean.TRUE.equals(page.driver().executeScript(
                "return TaxonomyAppChrome.getContext().source?.snapshotId===arguments[0];", COMPACT_SNAPSHOT)));
        assertThat(page.driver().findElement(By.id("detailError")).isDisplayed()).isFalse();
    }
}
