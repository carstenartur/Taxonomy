package com.taxonomy.composition.architecture;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.Definition;
import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.model.CatalogueDefinitionResolver;
import com.taxonomy.editor.ArchitectureCommandPort.*;
import com.taxonomy.editor.EditorPersistenceFixture;
import com.taxonomy.security.config.AuthorizationRulesConfigurer;
import com.taxonomy.shared.config.I18nConfig;
import com.taxonomy.shared.controller.I18nApiController;
import com.taxonomy.testsupport.BrowserSession;
import com.taxonomy.workspace.model.*;
import com.taxonomy.workspace.repository.UserWorkspaceRepository;
import com.taxonomy.workspace.service.*;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.*;
import org.springframework.web.util.HtmlUtils;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Native UI -> real session/CSRF/MVC -> source Git -> semantic journal, without a full application boot. */
@Tag("browser")
@Tag("ci-app-shard-browser")
@SpringJUnitWebConfig(ArchitectureBuildingBlockBrowserTest.Fixture.class)
class ArchitectureBuildingBlockBrowserTest {
    private static final RepositoryContext TARGET = RepositoryContext.workspace("consumer", "copy", "draft", "alice");
    private static final RepositoryContext SOURCE = RepositoryContext.centralRead("publisher", "draft", "alice");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    @Autowired WebApplicationContext context;
    @Autowired EditorPersistenceFixture persistence;
    @Autowired ArchitectureBuildingBlockService blocks;
    @TempDir Path temporary;

    @Test void authenticatedBrowserInstallsUpdatesAndProtectsLocalChangesAcrossRepositories() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var evidence = Path.of("target", "building-block-browser").toAbsolutePath();
        Files.createDirectories(evidence);
        try (var bridge = new MvcHttpBridge(mvc)) {
            BrowserSession managed = null;
            try {
                String origin = "http://localhost:" + bridge.port(), cdp = "";
                // CI retains the established Selenium/container runtime; local validation may name a native binary.
                if (System.getenv("CHROMIUM_EXECUTABLE") == null) {
                    managed = BrowserSession.open(bridge.port(), temporary);
                    origin = managed.origin();
                    Object endpoint = managed.driver().getCapabilities().getCapability("se:cdp");
                    if (endpoint != null) cdp = endpoint.toString();
                    else {
                        @SuppressWarnings("unchecked") var chrome = (Map<String,Object>) managed.driver().getCapabilities().getCapability("goog:chromeOptions");
                        cdp = "http://" + chrome.get("debuggerAddress");
                    }
                }
                String node = System.getProperty("taxonomy.node.executable");
                assertThat(node).as("Maven-owned Node runtime").isNotBlank();
                Path log = evidence.resolve("driver.log"), result = evidence.resolve("result.json");
                var process = new ProcessBuilder(node, Path.of("src/test/js/building-block-browser-probe.mjs").toAbsolutePath().toString(),
                        origin, cdp, result.toString(), evidence.toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
                try {
                    assertThat(process.waitFor(120, TimeUnit.SECONDS)).as("native browser terminates: " + log).isTrue();
                    assertThat(process.exitValue()).as(Files.readString(log)).isZero();
                } finally { if (process.isAlive()) process.destroyForcibly(); }
                var observed = JSON.readTree(Files.readString(result));
                assertThat(observed.path("loginSucceeded").asBoolean()).isTrue();
                assertThat(observed.path("sourceOptions").toString()).contains("publisher").doesNotContain("forbidden");
                assertThat(observed.path("firstReview").asText()).contains("Reviewed capability", "block-instance-procurement");
                assertThat(observed.path("interfaceOptions").asText()).contains("Local implementation");
                assertThat(observed.path("firstRevision").asLong()).isEqualTo(1);
                assertThat(observed.path("secondRevision").asLong()).isEqualTo(2);
                assertThat(observed.path("conflict").asText()).contains("local changes");
                assertThat(observed.path("conflictAcceptDisabled").asBoolean()).isTrue();
                assertThat(observed.path("publicationReceipt").asText()).contains("checkpoint", "publish");
                assertThat(observed.path("browserErrors").isEmpty()).isTrue();
                assertThat(bridge.failures).isEmpty();
                assertThat(bridge.requests.stream().filter(r -> r.equals("POST /api/architecture/editor/building-blocks/installations 200")))
                        .as("two explicit instance writes; conflict preview issues none").hasSize(2);
                assertThat(bridge.requests.stream().filter(r -> r.equals("POST /api/architecture/editor/building-blocks/publications 200")))
                        .hasSize(1);
            } finally { if (managed != null) managed.close(); }
        }
        var inventory = blocks.inventory(TARGET, null, null);
        assertThat(inventory.installations()).singleElement().satisfies(instance -> {
            assertThat(instance.source().repositoryId()).isEqualTo("publisher");
            assertThat(instance.source().version()).isEqualTo("2");
            assertThat(instance.interfaceBindings()).containsExactlyEntriesOf(Map.of("service", "local"));
        });
        var document = persistence.service.read(TARGET, null);
        assertThat(document.context().revision()).isEqualTo(4);
        assertThat(document.dsl()).contains("Local decision retained");
        assertThat(ArchitectureBuildingBlocks.publications(document.dsl())).extracting(ArchitectureBuildingBlocks.Published::blockId)
                .containsExactly("consumer-fragment");
        assertThat(blocks.catalogue(TARGET, "consumer", "draft", null).blocks()).isEmpty();
        assertThat(persistence.journal.read(TARGET).operations()).hasSize(4);
    }

    @Configuration @EnableWebMvc @EnableWebSecurity
    @Import({ArchitectureBuildingBlockController.class, AuthorizationRulesConfigurer.class, HarnessController.class})
    static class Fixture implements WebMvcConfigurer {
        @Bean(destroyMethod = "close") EditorPersistenceFixture persistence() throws Exception {
            var fixture = new EditorPersistenceFixture("jdbc:hsqldb:mem:blocks-browser-" + UUID.randomUUID());
            var commands = new ArchitectureDslCommands();
            String source = """
                    element cap type Capability {
                      title: "Reviewed capability";
                    }
                    element service type CoreService {
                      title: "Existing public service";
                    }
                    relation service FULFILLS cap {
                      status: proposed;
                    }
                    """;
            for (String version : List.of("1", "2")) {
                if (version.equals("2")) source = commands.apply(source,
                        new UpdateArchitectureElement("cap", null, Map.of("title", "Updated capability"))).dsl();
                source = commands.apply(source, new PublishBuildingBlock(new Definition("case-service", version,
                        "Case service", "Reviewed reusable structure", List.of("cap", "service"),
                        List.of(new RelationKey("service", "FULFILLS", "cap")), Set.of("service")))).dsl();
                fixture.repositories.resolveRepository(SOURCE).commitDsl("draft", source, "alice", "Publish block " + version);
            }
            String target = """
                    element local type CoreService {
                      title: "Local implementation";
                    }
                    """;
            fixture.repositories.resolveRepository(TARGET).commitDsl("draft", target, "alice", "Initial working copy");
            fixture.repositories.resolveRepository(RepositoryContext.centralRead("consumer", "draft", "alice"))
                    .commitDsl("draft", target, "alice", "Initial central architecture");
            return fixture;
        }
        @Bean ArchitectureBuildingBlockService service(EditorPersistenceFixture fixture) {
            var workspaces = mock(UserWorkspaceRepository.class);
            var repositories = mock(SystemRepositoryService.class);
            var membership = mock(RepositoryMembershipService.class);
            var workspace = new UserWorkspace();
            workspace.setWorkspaceId("copy"); workspace.setUsername("alice"); workspace.setSourceRepositoryId("consumer");
            workspace.setCurrentBranch("draft"); workspace.setProvisioningStatus(WorkspaceProvisioningStatus.READY);
            when(workspaces.findByWorkspaceId("copy")).thenReturn(Optional.of(workspace));
            var all = new ArrayList<SystemRepository>();
            for (String id : List.of("publisher", "consumer", "forbidden")) {
                var repository = new SystemRepository(); repository.setRepositoryId(id); repository.setDisplayName(id);
                repository.setDefaultBranch("draft"); repository.setLifecycleState(RepositoryLifecycleState.ACTIVE);
                when(repositories.getRepository(id)).thenReturn(repository);
                when(membership.canRead(repository, "alice")).thenReturn(!id.equals("forbidden")); all.add(repository);
            }
            when(repositories.listActiveRepositories()).thenReturn(all);
            return new ArchitectureBuildingBlockService(fixture.service, workspaces, repositories, membership);
        }
        @Bean WorkspaceResolver resolver() {
            var resolver = mock(WorkspaceResolver.class);
            when(resolver.resolveCurrentRepositoryContext()).thenAnswer(invocation -> RepositoryContext.workspace(
                    "consumer", "copy", "draft", SecurityContextHolder.getContext().getAuthentication().getName()));
            return resolver;
        }
        @Bean CatalogueDefinitionResolver catalogueDefinitionResolver() { return CatalogueDefinitionResolver.standard(); }
        @Bean InMemoryUserDetailsManager users() {
            return new InMemoryUserDetailsManager(User.withUsername("alice").password("{noop}browser-password").roles("ARCHITECT").build());
        }
        @Bean SecurityFilterChain chain(HttpSecurity http, AuthorizationRulesConfigurer rules) throws Exception {
            return http.authorizeHttpRequests(rules::configure).formLogin(login -> login.defaultSuccessUrl("/", true)).build();
        }
        @Override public void addResourceHandlers(ResourceHandlerRegistry registry) {
            registry.addResourceHandler("/js/**").addResourceLocations("classpath:/static/js/");
            registry.addResourceHandler("/css/**").addResourceLocations("classpath:/static/css/");
        }
    }

    /** Test host composes the unchanged panel and transport; all building-block routes are production controllers. */
    @RestController
    static class HarnessController {
        private final EditorPersistenceFixture fixture;
        HarnessController(EditorPersistenceFixture fixture) { this.fixture = fixture; }
        @GetMapping(value = "/", produces = "text/html;charset=UTF-8") String page(HttpServletRequest request) throws IOException {
            String template = new ClassPathResource("templates/architecture-editor.html").getContentAsString(StandardCharsets.UTF_8);
            String panel = Objects.requireNonNull(Jsoup.parse(template).getElementById("editorBuildingBlocksPanel")).outerHtml();
            var csrf = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
            String messages = JSON.writeValueAsString(new I18nApiController(new I18nConfig().messageSource()).getTranslations("en"));
            return "<!doctype html><html lang='en'><head><meta charset='utf-8'><meta name='_csrf' content='"
                    + HtmlUtils.htmlEscape(csrf.getToken()) + "'><meta name='_csrf_header' content='" + csrf.getHeaderName()
                    + "'><link rel='stylesheet' href='/css/architecture-editor.css'></head><body><main id='fixture' class='architecture-editor-surface'>"
                    + panel + "</main><script>window.blockMessages=" + messages.replace("<", "\\u003c") + ";</script>"
                    + "<script src='/js/api/taxonomy-api-client.js'></script><script src='/js/api/architecture-editor-api.js'></script>"
                    + "<script src='/js/architecture-building-blocks.js'></script><script>" + """
                    const t=(key,...args)=>args.reduce((message,value,index)=>message.replaceAll('{'+index+'}',value),window.blockMessages[key]||key);
                    window.TaxonomyI18n={t,resolveUrl:path=>path,getBasePath:()=>''};
                    document.querySelectorAll('[data-i18n]').forEach(node=>node.textContent=t(node.dataset.i18n));
                    async function reload(){
                      window.blockView=await TaxonomyApiClient.getJson('/fixture/view');
                      window.blockPanel.update(window.blockView,true);
                    }
                    window.blockPanel=TaxonomyBuildingBlocks.create({root:document.getElementById('fixture'),api:ArchitectureEditorApi,t,
                      lock:()=>{},newMetadata:rationale=>({commandId:crypto.randomUUID(),correlationId:crypto.randomUUID(),causationId:crypto.randomUUID(),rationale}),
                      report:(error,node)=>{node.textContent=error.detail||error.message;node.hidden=false;},onAccepted:reload});
                    window.reloadBlockView=reload; reload();
                    """ + "</script></body></html>";
        }
        @GetMapping("/fixture/view") Map<String,Object> view() throws IOException {
            var document = fixture.service.read(TARGET, null);
            return Map.of("document", document, "model", new ArchitectureDslCommands().model(document.dsl()), "mayEdit", true, "displayTitles", Map.of());
        }
        @PostMapping("/fixture/local-edit") Map<String,Object> edit() throws IOException {
            var document = fixture.service.read(TARGET, null);
            String id = ArchitectureBuildingBlocks.installations(document.dsl()).getFirst().elementIds().get("cap");
            fixture.service.execute(TARGET, new Command(document.context(), new Metadata(UUID.randomUUID().toString(),
                    UUID.randomUUID().toString(), UUID.randomUUID().toString(), "Keep a local architecture decision"),
                    new SemanticCommand(new UpdateArchitectureElement(id, null, Map.of("description", "Local decision retained")))));
            return view();
        }
    }

    /** Network adapter only: Spring retains authentication, session fixation, CSRF, routing and JSON conversion. */
    private static final class MvcHttpBridge implements AutoCloseable {
        private final HttpServer server;
        private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        private final Map<String,MockHttpSession> sessions = new ConcurrentHashMap<>();
        final List<String> requests = new CopyOnWriteArrayList<>();
        final List<Throwable> failures = new CopyOnWriteArrayList<>();
        MvcHttpBridge(MockMvc mvc) throws IOException {
            server = HttpServer.create(new InetSocketAddress("0.0.0.0", 0), 0);
            server.createContext("/", exchange -> handle(mvc, exchange)); server.setExecutor(executor); server.start();
        }
        int port() { return server.getAddress().getPort(); }
        private void handle(MockMvc mvc, HttpExchange exchange) throws IOException {
            try (exchange) {
                try {
                    var uri = exchange.getRequestURI();
                    var builder = request(HttpMethod.valueOf(exchange.getRequestMethod()), URI.create(uri.toString()));
                    exchange.getRequestHeaders().forEach((name, values) -> values.forEach(value -> builder.header(name, value)));
                    String cookie = exchange.getRequestHeaders().getFirst("Cookie");
                    if (cookie != null) for (String pair : cookie.split(";")) {
                        String[] parts = pair.strip().split("=", 2);
                        if (parts.length == 2) {
                            builder.cookie(new Cookie(parts[0], parts[1]));
                            if (parts[0].equals("JSESSIONID")) {
                                var session = sessions.get(parts[1]);
                                if (session != null && !session.isInvalid()) builder.session(session);
                            }
                        }
                    }
                    byte[] body = exchange.getRequestBody().readAllBytes(); builder.content(body);
                    if (Objects.toString(exchange.getRequestHeaders().getFirst("Content-Type"), "").startsWith("application/x-www-form-urlencoded")) {
                        for (String pair : new String(body, StandardCharsets.UTF_8).split("&")) {
                            String[] parts = pair.split("=", 2);
                            builder.param(URLDecoder.decode(parts[0], StandardCharsets.UTF_8), parts.length == 2 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
                        }
                    }
                    String host = URI.create("http://" + exchange.getRequestHeaders().getFirst("Host")).getHost();
                    builder.with(request -> { request.setServerName(host); request.setServerPort(port()); return request; });
                    var result = mvc.perform(builder).andReturn(); var response = result.getResponse();
                    var session = (MockHttpSession) result.getRequest().getSession(false);
                    if (session != null && !session.isInvalid()) {
                        sessions.put(session.getId(), session);
                        exchange.getResponseHeaders().add("Set-Cookie", "JSESSIONID=" + session.getId() + "; Path=/; HttpOnly; SameSite=Lax");
                    }
                    for (String name : response.getHeaderNames()) if (!name.equalsIgnoreCase("Content-Length"))
                        response.getHeaders(name).forEach(value -> exchange.getResponseHeaders().add(name, value));
                    requests.add(exchange.getRequestMethod() + " " + uri.getPath() + " " + response.getStatus());
                    byte[] bytes = response.getContentAsByteArray(); exchange.sendResponseHeaders(response.getStatus(), bytes.length == 0 ? -1 : bytes.length);
                    if (bytes.length > 0) exchange.getResponseBody().write(bytes);
                } catch (Exception failure) {
                    failures.add(failure); byte[] detail = failure.toString().getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(500, detail.length); exchange.getResponseBody().write(detail);
                }
            }
        }
        @Override public void close() { server.stop(0); executor.shutdownNow(); }
    }
}
