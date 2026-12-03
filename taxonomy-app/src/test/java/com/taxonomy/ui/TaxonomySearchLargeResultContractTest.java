package com.taxonomy.ui;

import org.attoparser.MarkupParser;
import org.attoparser.config.ParseConfiguration;
import org.attoparser.dom.DOMBuilderMarkupHandler;
import org.attoparser.dom.Element;
import org.attoparser.dom.INestableNode;
import org.attoparser.dom.INode;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Fast source contract for the bounded search-result workspace. */
class TaxonomySearchLargeResultContractTest {

    @Test
    void largeResultsUseAWindowAndExposeOrientationControls() throws Exception {
        String search = resource("/static/js/shared/taxonomy-search.js");

        assertThat(search)
                .contains("const RESULT_WINDOW_SIZE = 50")
                .contains("function renderResultWindow()")
                .contains("navigationButton('previous'")
                .contains("navigationButton('next'")
                .contains("navigationButton('summary'")
                .contains("data-search-result-nav=\"")
                .contains("id=\"searchResultSummary\"")
                .contains("id=\"searchActiveFilters\"")
                .contains("id=\"searchCurrentPath\"")
                .contains("orientationText('navigation')")
                .contains("orientationText('results')")
                .contains("aria-posinset")
                .contains("aria-setsize")
                .contains("search-result-name text-truncate flex-grow-1")
                .contains("area.dataset.renderedResults")
                .contains("resultDiagnostics")
                .doesNotContain("nodes.forEach(function (node)");
    }

    @Test
    void everySearchOpensTheCompleteNestedWorkspace() throws Exception {
        String search = resource("/static/js/shared/taxonomy-search.js");
        String workspace = between(search, "function openSearchWorkspace() {",
                "function checkEmbeddingStatus() {");

        assertThat(workspace)
                .contains("document.getElementById('searchPanel')")
                .contains("document.getElementById('leftPanel')")
                .contains("catalogue.classList.contains('d-none')")
                .contains("typeof window.navigateToPage === 'function'")
                .contains("window.navigateToPage('analyze')")
                .containsPattern("(?s)var ancestor = panel;\\s*while \\(ancestor\\) \\{\\s*"
                        + "if \\(String\\(ancestor.tagName\\).toLowerCase\\(\\) === 'details'\\) ancestor.open = true;\\s*"
                        + "ancestor = ancestor.parentElement;\\s*\\}")
                .contains("return panel;")
                .doesNotContain("analysisSecondaryTools");

        // Parse the actual template with Thymeleaf's existing HTML parser. The
        // search disclosure belongs to the catalogue, not to unrelated tools.
        var handler = new DOMBuilderMarkupHandler();
        new MarkupParser(ParseConfiguration.htmlConfiguration())
                .parse(resource("/templates/index.html"), handler);
        Element panel = elementWithId(handler.getDocument(), "searchPanel");
        assertThat(panel).as("the template contains the search disclosure").isNotNull();
        assertThat(panel.getElementName()).isEqualTo("details");
        assertThat(ancestorIds(panel)).contains("leftPanel").doesNotContain("analysisSecondaryTools");
        assertThat(elementWithId(panel, "searchInput"))
                .as("the search input is inside the disclosure opened by both entry points").isNotNull();

        assertThat(search).contains("var panel = openSearchWorkspace()");
        assertThat(search.lines()
                .map(String::strip)
                .filter("openSearchWorkspace();"::equals)
                .count())
                .as("ordinary search opens the search panel and its actual disclosure ancestors")
                .isEqualTo(1);
        assertThat(count(search, "openSearchWorkspace()"))
                .as("definition, ordinary search and Find Similar use one authority")
                .isEqualTo(3);
    }

    @Test
    void resultPositionsDoNotOverrideTheActionableLinkRole() throws Exception {
        String search = resource("/static/js/shared/taxonomy-search.js");

        assertThat(search)
                .contains("class=\"search-result-position\" role=\"listitem\"")
                .contains("<a href=\"#\" class=\"list-group-item list-group-item-action")
                .contains("html += '</a></div>'")
                .doesNotContain("search-result-item\" data-code=\"'\n"
                        + "                + escapeHtml(node.code) + '\" data-result-index=\"' + index + '\" '\n"
                        + "                + 'role=\"listitem\"");
    }

    @Test
    void resultNavigationPublishesOnlyConfirmedStableFocus() throws Exception {
        String search = resource("/static/js/shared/taxonomy-search.js");
        Path root = findRepositoryRoot();
        String integration = Files.readString(
                root.resolve("taxonomy-app/src/test/java/com/taxonomy/"
                        + "TaxonomyLargeResultBudgetIT.java"),
                StandardCharsets.UTF_8);

        assertThat(search)
                .contains("const NAVIGATION_COMPLETE_EVENT = '")
                .contains("taxonomy:search-navigation-complete")
                .contains("const MAX_FOCUS_ATTEMPTS = 4")
                .contains("function completeNavigationFocus(options)")
                .contains("resultState.focusRequestId !== options.requestId")
                .contains("document.activeElement === stableTarget")
                .contains("area.dataset.navigationFocusConfirmed = String(confirmed)")
                .contains("document.dispatchEvent(new CustomEvent(")
                .contains("var focusTarget = restoreResultFocus ? 'result' : 'tree'")
                .contains("focusTarget: focusTarget")
                .contains("focusTarget: 'summary'")
                .contains("'taxonomy:view-rendered', onViewRendered")
                .contains("tree.dataset.viewRendered === 'list'")
                .contains("previous.disabled = total === 0 || resultState.currentIndex <= 0")
                .contains("next.disabled = total === 0 || resultState.currentIndex >= total - 1")
                .doesNotContain("if (item && restoreResultFocus)");
        assertThat(integration)
                .contains("NAVIGATION_COMPLETE_EVENT")
                .contains("document.addEventListener(eventName, onComplete)")
                .contains("event.detail.focusConfirmed === true")
                .contains("interactionFocusConfirmed")
                .contains("returnFocusConfirmed")
                .doesNotContain(
                        "requestAnimationFrame(() => requestAnimationFrame(() =>");
    }

    @Test
    void concurrentSearchResponsesCannotOverwriteNewerState() throws Exception {
        String search = resource("/static/js/shared/taxonomy-search.js");
        Path root = findRepositoryRoot();
        String integration = Files.readString(
                root.resolve("taxonomy-app/src/test/java/com/taxonomy/"
                        + "TaxonomyLargeResultBudgetIT.java"),
                StandardCharsets.UTF_8);

        assertThat(search)
                .contains("let searchGeneration = 0")
                .contains("activeSearchController.abort()")
                .contains("function beginSearchRequest(mode)")
                .contains("const options = { contextSensitive: mode === 'graph' }")
                .contains("if (activeSearchController) options.signal = activeSearchController.signal;")
                .contains("current: window.TaxonomyApiClient.captureContext(options)")
                .contains("function isCurrentSearch(request)")
                .contains("function shouldIgnoreSearchError(error, request)")
                .contains("error.name === 'AbortError'")
                .contains("window.TaxonomySearchApi.search(query, mode, maxResults, request.options)")
                .contains("window.TaxonomySearchApi.similar(code, 10, request.options)")
                .doesNotContain("fetch(")
                .contains("if (!isCurrentSearch(request)) return;");
        assertThat(count(search, "var request = beginSearchRequest(mode);"))
                .as("full-text/semantic search starts exactly one mode-scoped request")
                .isEqualTo(1);
        assertThat(count(search, "var request = beginSearchRequest('similar');"))
                .as("Find Similar starts exactly one separately scoped request")
                .isEqualTo(1);
        assertThat(integration)
                .contains("newestSearchOwnsResultsAcrossStaleSuccessAndFailure")
                .contains("race-slow-success")
                .contains("race-slow-failure")
                .contains("race-fast");
    }

    @Test
    void newSearchClearsStaleHighlightAndKeepsOneTabStopInTheTargetTree() throws Exception {
        String search = resource("/static/js/shared/taxonomy-search.js");

        assertThat(search)
                .contains("function resetResultState()")
                .contains("document.querySelectorAll('.search-highlight')")
                .contains("var tree = node.closest('[role=\"tree\"]')")
                .contains("tree.querySelectorAll('[role=\"treeitem\"][tabindex=\"0\"]')")
                .contains("item.setAttribute('tabindex', '-1')")
                .contains("header.setAttribute('tabindex', '0')")
                .doesNotContain("#taxonomyTree [role=\"treeitem\"][tabindex=\"0\"]");
    }

    @Test
    void browserEvidenceUsesRealNodesGeometryAndBrowserMetrics() throws Exception {
        Path root = findRepositoryRoot();
        String integration = Files.readString(
                root.resolve("taxonomy-app/src/test/java/com/taxonomy/"
                        + "TaxonomyLargeResultBudgetIT.java"),
                StandardCharsets.UTF_8);
        String budget = Files.readString(
                root.resolve(".github/large-result-budget.json"),
                StandardCharsets.UTF_8);

        assertThat(integration)
                .contains("window.__taxonomyBudgetRealCode")
                .contains("realTaxonomyCode")
                .contains("selectedCode")
                .contains("highlightedCode")
                .contains(".isEqualTo(realTaxonomyCode)")
                .contains("name.scrollWidth > name.clientWidth")
                .contains("clippedNames")
                .contains("maxNameOverflowPx")
                .contains("Emulation.setDeviceMetricsOverride")
                .contains("measuredDevicePixelRatio")
                .contains("horizontalOverflowPx")
                .doesNotContain("document.documentElement.style.fontSize")
                .doesNotContain(".contains(\"BUDGET-0001\")");
        assertThat(budget)
                .contains("\"responsiveProfiles\"")
                .contains("\"mobile-portrait\"")
                .contains("\"mobile-landscape\"")
                .contains("\"zoom-200\"")
                .contains("\"zoom-400\"")
                .contains("\"deviceScaleFactor\": 4.0");
    }

    @Test
    void searchPanelGuttersStayInsideTheResponsiveContainer() throws Exception {
        Path root = findRepositoryRoot();
        String index = Files.readString(
                root.resolve("taxonomy-app/src/main/resources/templates/index.html"),
                StandardCharsets.UTF_8);
        int panelStart = index.indexOf("<details id=\"searchPanel\"");
        int panelEnd = index.indexOf("</details>", panelStart);

        assertThat(panelStart).isGreaterThanOrEqualTo(0);
        assertThat(panelEnd).isGreaterThan(panelStart);
        assertThat(index.substring(panelStart, panelEnd))
                .contains("<div class=\"row g-2 mx-0 mb-2\">")
                .doesNotContain("<div class=\"row g-2 mb-2\">");
    }

    private static int count(String value, String needle) {
        return value.split(java.util.regex.Pattern.quote(needle), -1).length - 1;
    }

    private static Element elementWithId(INestableNode root, String id) {
        if (root instanceof Element element && id.equals(element.getAttributeValue("id"))) return element;
        for (INode child : root.getChildren()) {
            if (child instanceof INestableNode parent) {
                Element match = elementWithId(parent, id);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static List<String> ancestorIds(Element element) {
        var ids = new ArrayList<String>();
        for (INode parent = element.getParent(); parent != null; parent = parent.getParent()) {
            if (parent instanceof Element ancestor && ancestor.hasAttribute("id")) {
                ids.add(ancestor.getAttributeValue("id"));
            }
        }
        return ids;
    }

    private static String between(String source, String startMarker, String endMarker) {
        int start = source.indexOf(startMarker);
        int end = source.indexOf(endMarker, start + startMarker.length());
        assertThat(start).as("start marker %s", startMarker).isGreaterThanOrEqualTo(0);
        assertThat(end).as("end marker %s", endMarker).isGreaterThan(start);
        return source.substring(start, end);
    }

    private static String resource(String path) throws Exception {
        try (InputStream input = TaxonomySearchLargeResultContractTest.class
                .getResourceAsStream(path)) {
            assertThat(input).as("classpath resource %s", path).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Path findRepositoryRoot() {
        Path current = Path.of(System.getProperty("user.dir"))
                .toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("pom.xml"))
                    && Files.isRegularFile(current.resolve(
                            "taxonomy-app/pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Unable to locate Taxonomy repository root");
    }
}
