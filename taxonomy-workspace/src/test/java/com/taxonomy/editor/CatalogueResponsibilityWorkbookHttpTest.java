package com.taxonomy.editor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taxonomy.dsl.model.CanonicalArchitectureModel;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dsl.model.CatalogueDefinitionResolver;
import com.taxonomy.dsl.model.CatalogueDefinitionResolver.Node;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.editor.ArchitectureCommandPort.Metadata;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class CatalogueResponsibilityWorkbookHttpTest {
    private static final String BASE = "/api/architecture/editor";
    private static final String DIRECTORY = BASE + "/catalogue-responsibilities";
    private static final String SCOPE = "?repositoryId=repo-a&workspaceScopeKey=workspace-a&branch=draft";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String INITIAL_ETAG = "\"workspace-revision-0\"";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SOURCE = """
            organization office {
              title: "Fachbereich";
            }
            catalogueResponsibility BP-1000 {
              organization: office;
            }
            """;

    @Test
    void exportsPreviewsAndAcceptsAssignmentsInOneRevisionAndRejectsAStaleWorkbook() throws Exception {
        usingEditor((mvc, fixture, scope) -> {
            byte[] initial = export(mvc);
            assertThat(assignments(initial)).containsEntry("BP-1000", "Fachbereich");
            var context = JSON.readTree(mvc.perform(get(DIRECTORY + SCOPE)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsByteArray()).required("context");
            byte[] edited = edit(initial, "Informationsdienst");
            mvc.perform(upload("inspect", context, edited)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.columnCount").value(3))
                    .andExpect(jsonPath("$.rows[2].cells[2]").value("ip-1000 – Informationsprodukt"));

            mvc.perform(upload("preview", context, edited).param("idColumn", "1")
                            .param("organizationColumn", "0").param("header", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.issues.length()").value(2))
                    .andExpect(jsonPath("$.command").isEmpty());
            var reviewed = preview(mvc, context, edited);
            var stale = preview(mvc, context, edit(initial, "Veraltetes Referat"));
            assertThat(fixture.journal.read(scope)).isNull();
            assertThat(assignments(export(mvc))).isEqualTo(assignments(initial));

            mvc.perform(post(BASE + "/commands" + SCOPE).header(HttpHeaders.IF_MATCH, INITIAL_ETAG)
                            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(reviewed)))
                    .andExpect(status().is2xxSuccessful()).andExpect(jsonPath("$.context.revision").value(1));
            mvc.perform(post(BASE + "/commands" + SCOPE).header(HttpHeaders.IF_MATCH, INITIAL_ETAG)
                            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(stale)))
                    .andExpect(status().isPreconditionFailed());
            var document = fixture.service.read(scope, null);
            assertThat(document.history()).hasSize(1);
            assertThat(document.dsl()).contains("Informationsdienst").doesNotContain("Veraltetes Referat");
            var reexported = export(mvc);
            assertThat(assignments(reexported)).containsExactlyInAnyOrderEntriesOf(
                    Map.of("BP-1000", "Fachbereich", "IP-1000", "Informationsdienst"));
            var german = mvc.perform(get(DIRECTORY + ".xlsx" + SCOPE).locale(Locale.GERMANY).param("revision", "0"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            assertThat(assignments(german)).isEqualTo(assignments(initial));
            try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(german))) {
                assertThat(workbook.getSheetName(0)).isEqualTo("Zuständigkeiten");
                var notes = workbook.getSheet("Exporthinweise");
                assertThat(notes.getRow(1).getCell(1).getStringCellValue()).isEqualTo("draft");
                assertThat(notes.getRow(2).getCell(0).getStringCellValue()).isEqualTo("Arbeitsrevision");
                assertThat(notes.getRow(2).getCell(1).getStringCellValue()).isEqualTo("0");
            }
            var current = JSON.valueToTree(document.context());
            mvc.perform(upload("preview", current, reexported).param("idColumn", "0")
                            .param("organizationColumn", "1").param("header", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.changed").value(0))
                    .andExpect(jsonPath("$.unchanged").value(2)).andExpect(jsonPath("$.command").isEmpty());
        });
    }

    @Test
    void explicitSkipImportsKnownRowsAsOneUndoableChangeAndReportsEveryOmittedRow() throws Exception {
        usingEditor((mvc, fixture, scope) -> {
            byte[] initial = export(mvc);
            var context = context(mvc);
            byte[] mixed = appendRows(edit(initial, "Informationsdienst"), List.of(
                    List.of("Nicht übernehmen / Neues Team", "Fehlt im ausgewählten Katalog",
                            "BP-1001 ACC Friendly and Enemy Situation Assessment")));
            mvc.perform(selectedUpload(context, mixed))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.issues.length()").value(1))
                    .andExpect(jsonPath("$.issues[0].code").value("UNKNOWN_TAXONOMY_ID"))
                    .andExpect(jsonPath("$.skipped").isEmpty()).andExpect(jsonPath("$.command").isEmpty());
            mvc.perform(selectedUpload(context, mixed).param("skipUnknownTaxonomyIds", "false"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.issues.length()").value(1))
                    .andExpect(jsonPath("$.command").isEmpty());
            var response = mvc.perform(selectedUpload(context, mixed).param("skipUnknownTaxonomyIds", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.issues").isEmpty())
                    .andExpect(jsonPath("$.changed").value(1)).andExpect(jsonPath("$.unchanged").value(1))
                    .andExpect(jsonPath("$.newOrganizations.length()").value(1))
                    .andExpect(jsonPath("$.newOrganizations[0]").value("Informationsdienst"))
                    .andExpect(jsonPath("$.skipped.length()").value(1))
                    .andExpect(jsonPath("$.skipped[0].rowNumber").value(4))
                    .andExpect(jsonPath("$.skipped[0].code").value("UNKNOWN_TAXONOMY_ID"))
                    .andExpect(jsonPath("$.skipped[0].value").value("BP-1001 ACC Friendly and Enemy Situation Assessment"))
                    .andReturn().getResponse();
            var reviewed = JSON.readTree(response.getContentAsByteArray()).required("command");
            assertThat(fixture.journal.read(scope)).isNull();
            assertThat(assignments(export(mvc))).isEqualTo(assignments(initial));
            var stale = preview(mvc, context, edit(initial, "Veraltetes Referat"));

            mvc.perform(post(BASE + "/commands" + SCOPE).header(HttpHeaders.IF_MATCH, INITIAL_ETAG)
                            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(reviewed)))
                    .andExpect(status().is2xxSuccessful()).andExpect(jsonPath("$.context.revision").value(1));
            mvc.perform(post(BASE + "/commands" + SCOPE).header(HttpHeaders.IF_MATCH, INITIAL_ETAG)
                            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(stale)))
                    .andExpect(status().isPreconditionFailed());
            var document = fixture.service.read(scope, null);
            assertThat(document.history()).hasSize(1);
            assertThat(document.dsl()).contains("Informationsdienst")
                    .doesNotContain("Veraltetes Referat", "Nicht übernehmen", "Neues Team", "BP-1001");
            assertThat(assignments(export(mvc))).containsExactlyInAnyOrderEntriesOf(
                    Map.of("BP-1000", "Fachbereich", "IP-1000", "Informationsdienst"));

            var undoId = UUID.randomUUID().toString();
            var undo = Map.of("context", document.context(),
                    "metadata", new Metadata(undoId, undoId, undoId, "Undo reviewed Excel import"),
                    "kind", "UNDO", "targetOperationId", document.history().getFirst().operationId());
            mvc.perform(post(BASE + "/commands" + SCOPE).header(HttpHeaders.IF_MATCH, "\"workspace-revision-1\"")
                            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(undo)))
                    .andExpect(status().is2xxSuccessful()).andExpect(jsonPath("$.context.revision").value(2));
            assertThat(assignments(export(mvc))).isEqualTo(assignments(initial));
            assertThat(fixture.service.read(scope, null).dsl()).doesNotContain("Informationsdienst", "Nicht übernehmen", "Neues Team");
        });
    }

    @Test
    void skippingUnknownIdsLeavesConflictingAssignmentsBlocking() throws Exception {
        usingEditor((mvc, fixture, scope) -> {
            var context = context(mvc);
            byte[] conflicting = workbook(List.of(
                    List.of("Organisation", "Bemerkung", "Taxonomieelement"),
                    List.of("Fachbereich", "", "BP-1000"),
                    List.of("Andere Einheit", "Konflikt", "BP-1000"),
                    List.of("Nicht übernehmen / Neues Team", "", "BP-1001 ACC Friendly and Enemy Situation Assessment")));
            mvc.perform(selectedUpload(context, conflicting).param("skipUnknownTaxonomyIds", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.issues.length()").value(1))
                    .andExpect(jsonPath("$.issues[0].code").value("CONFLICTING_ASSIGNMENTS"))
                    .andExpect(jsonPath("$.skipped.length()").value(1)).andExpect(jsonPath("$.command").isEmpty());
            assertThat(fixture.journal.read(scope)).isNull();
        });
    }

    @Test
    void onlySkippedAndUnchangedRowsDoNotCreateAnEmptyImportOrNewOrganizations() throws Exception {
        usingEditor((mvc, fixture, scope) -> {
            var context = context(mvc);
            byte[] unknownOnly = workbook(List.of(
                    List.of("Organisation", "Bemerkung", "Taxonomieelement"),
                    List.of("Nicht übernehmen / Neues Team", "", "BP-1001 ACC Friendly and Enemy Situation Assessment")));
            mvc.perform(selectedUpload(context, unknownOnly).param("skipUnknownTaxonomyIds", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.issues").isEmpty())
                    .andExpect(jsonPath("$.changed").value(0)).andExpect(jsonPath("$.unchanged").value(0))
                    .andExpect(jsonPath("$.skipped.length()").value(1)).andExpect(jsonPath("$.newOrganizations").isEmpty())
                    .andExpect(jsonPath("$.command").isEmpty());
            byte[] unchangedAndUnknown = appendRows(unknownOnly, List.of(List.of("Fachbereich", "", "BP-1000")));
            mvc.perform(selectedUpload(context, unchangedAndUnknown).param("skipUnknownTaxonomyIds", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.issues").isEmpty())
                    .andExpect(jsonPath("$.changed").value(0)).andExpect(jsonPath("$.unchanged").value(1))
                    .andExpect(jsonPath("$.skipped.length()").value(1)).andExpect(jsonPath("$.newOrganizations").isEmpty())
                    .andExpect(jsonPath("$.command").isEmpty());
            assertThat(fixture.journal.read(scope)).isNull();
        });
    }

    @FunctionalInterface
    private interface EditorScenario {
        void run(MockMvc mvc, EditorPersistenceFixture fixture, RepositoryContext scope) throws Exception;
    }

    private static void usingEditor(EditorScenario scenario) throws Exception {
        var scope = RepositoryContext.workspace("repo-a", "workspace-a", "draft", "alice");
        var previousSecurity = SecurityContextHolder.getContext();
        try (var fixture = new EditorPersistenceFixture("jdbc:hsqldb:mem:responsibilities-" + UUID.randomUUID())) {
            var auth = SecurityContextHolder.createEmptyContext();
            auth.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("alice", "unused",
                    AuthorityUtils.createAuthorityList("ROLE_ARCHITECT")));
            SecurityContextHolder.setContext(auth);
            var resolver = mock(WorkspaceResolver.class);
            when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
            when(resolver.resolveCurrentRepositoryContextForRead()).thenReturn(scope);
            fixture.repositories.resolveRepository(scope).commitDsl("draft", SOURCE, "alice", "Initial assignment");
            fixture.service.setCatalogueDefinitionResolver(new CatalogueDefinitionResolver() {
                @Override public CatalogueDefinition forModel(CanonicalArchitectureModel model) { return CatalogueDefinition.standard(); }
                @Override public List<Node> catalogueNodes(CanonicalArchitectureModel model) {
                    return List.of(new Node("BP-1000", "BP", null, "Business process", null, 1),
                            new Node("IP-1000", "IP", null, "Information product", null, 2));
                }
            });
            var controller = new ArchitectureEditorController(fixture.service,
                    new ArchitectureEditorProjection(new LayeredDiagramLayoutService()), resolver);
            var mvc = standaloneSetup(controller).build();

            scenario.run(mvc, fixture, scope);
        } finally {
            SecurityContextHolder.setContext(previousSecurity);
        }
    }

    private static JsonNode context(MockMvc mvc) throws Exception {
        return JSON.readTree(mvc.perform(get(DIRECTORY + SCOPE)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray()).required("context");
    }

    private static byte[] export(MockMvc mvc) throws Exception {
        return mvc.perform(get(DIRECTORY + ".xlsx" + SCOPE)).andExpect(status().isOk())
                .andExpect(content().contentType(XLSX)).andReturn().getResponse().getContentAsByteArray();
    }

    private static JsonNode preview(MockMvc mvc, JsonNode context, byte[] workbook) throws Exception {
        var response = mvc.perform(selectedUpload(context, workbook))
                .andExpect(status().isOk()).andExpect(jsonPath("$.issues").isEmpty())
                .andExpect(jsonPath("$.changed").value(1)).andExpect(jsonPath("$.unchanged").value(1))
                .andReturn().getResponse();
        return JSON.readTree(response.getContentAsByteArray()).required("command");
    }

    private static MockMultipartHttpServletRequestBuilder selectedUpload(JsonNode context, byte[] workbook)
            throws IOException {
        return upload("preview", context, workbook).param("idColumn", "2")
                .param("organizationColumn", "0").param("header", "true");
    }

    private static byte[] workbook(List<List<String>> rows) throws IOException {
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            workbook.createSheet("Zuordnungen");
            appendRows(workbook, rows);
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private static byte[] appendRows(byte[] original, List<List<String>> rows) throws IOException {
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(original)); var output = new ByteArrayOutputStream()) {
            appendRows(workbook, rows);
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private static void appendRows(XSSFWorkbook workbook, List<List<String>> rows) {
        var sheet = workbook.getSheetAt(0);
        for (var values : rows) {
            var row = sheet.createRow(sheet.getPhysicalNumberOfRows());
            for (int i = 0; i < values.size(); i++) row.createCell(i).setCellValue(values.get(i));
        }
    }

    private static MockMultipartHttpServletRequestBuilder upload(String action, JsonNode context, byte[] workbook)
            throws IOException {
        return multipart(DIRECTORY + "/workbook/" + action + SCOPE)
                .file(new MockMultipartFile("file", "zuständigkeiten.xlsx", XLSX, workbook))
                .file(new MockMultipartFile("context", "context.json", MediaType.APPLICATION_JSON_VALUE,
                        JSON.writeValueAsBytes(context)))
                .header(HttpHeaders.IF_MATCH, "\"workspace-revision-" + context.required("revision").asLong() + "\"");
    }

    private static Map<String, String> assignments(byte[] bytes) throws IOException {
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var sheet = workbook.getSheetAt(0);
            var assignments = new LinkedHashMap<String, String>();
            for (var row : sheet) {
                if (row.getRowNum() > 0 && row.getCell(1) != null && !row.getCell(1).getStringCellValue().isEmpty()) {
                    assignments.put(row.getCell(0).getStringCellValue(), row.getCell(1).getStringCellValue());
                }
            }
            return assignments;
        }
    }

    private static byte[] edit(byte[] exported, String newOwner) throws IOException {
        var existingOwner = assignments(exported).get("BP-1000");
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(exported)); var output = new ByteArrayOutputStream()) {
            var sheet = workbook.getSheetAt(0);
            for (int i = sheet.getLastRowNum(); i >= 0; i--) sheet.removeRow(sheet.getRow(i));
            for (var values : List.of(List.of("Organisation", "Bemerkung", "Taxonomieelement"),
                    List.of(existingOwner, "Bestehender Eintrag", "bp-1000 Geschäftsprozess"),
                    List.of(newOwner, "Neu zuordnen", "ip-1000 – Informationsprodukt"))) {
                var row = sheet.createRow(sheet.getPhysicalNumberOfRows());
                for (int i = 0; i < values.size(); i++) row.createCell(i).setCellValue(values.get(i));
            }
            workbook.write(output);
            return output.toByteArray();
        }
    }
}
