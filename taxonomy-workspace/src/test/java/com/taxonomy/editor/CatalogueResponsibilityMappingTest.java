package com.taxonomy.editor;

import com.taxonomy.dsl.command.ArchitectureCommand.SetCatalogueResponsibility;
import com.taxonomy.dsl.model.ArchitectureOrganization;
import com.taxonomy.dsl.model.CatalogueDefinitionResolver.Node;
import com.taxonomy.dsl.model.CatalogueResponsibility;
import com.taxonomy.editor.ArchitectureEditorController.CatalogueDirectory;
import com.taxonomy.exchange.CatalogueResponsibilityWorkbook.Assignment;
import com.taxonomy.exchange.CatalogueResponsibilityWorkbook.SelectedRow;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CatalogueResponsibilityMappingTest {
    @Test
    void readsLeadingCanonicalCodesAndRejectsUnknownLongerIds() {
        var directory = directory(List.of(unit("ops", "Operations", null)), List.of(),
                "BP", "BP-1000", "BP-1000.1", "IP-1000", "CR-1000", "UA-1000", "CS-1000", "X-99-ABC");
        var plan = CatalogueResponsibilityMapping.plan(directory, List.of(
                new SelectedRow(2, " bp-1000     Payroll", "Operations"),
                new SelectedRow(3, "BP-1000.1: Finance", "ops"),
                new SelectedRow(4, "ip-1000 — Data", "operations"),
                new SelectedRow(5, "CR-1000. Certificate", "ops"),
                new SelectedRow(6, "BP-10001 Parent code is valid", "ops"),
                new SelectedRow(7, "BP-1000x", "ops"),
                new SelectedRow(8, "BP-9999", "ops"),
                new SelectedRow(9, "Title before BP-1000", "ops"),
                new SelectedRow(10, "", "ops"),
                new SelectedRow(11, "BP", "   "),
                new SelectedRow(12, "ua-1000:Beschreibung", "ops"),
                new SelectedRow(13, "CS-1000-Beschreibung", "ops"),
                new SelectedRow(14, "X-99-ABC–Beschreibung", "ops"),
                new SelectedRow(15, "BP-1000-7", "ops"),
                new SelectedRow(16, "BP-UNKNOWN", "ops")));
        assertThat(plan.assignments()).extracting(SetCatalogueResponsibility::code)
                .containsExactly("BP-1000", "BP-1000.1", "IP-1000", "CR-1000", "UA-1000", "CS-1000", "X-99-ABC");
        assertThat(plan.issues()).extracting(CatalogueResponsibilityMapping.Issue::rowNumber)
                .containsExactly(6, 7, 8, 9, 10, 15, 16);
        assertThat(plan.newOrganizations()).isEmpty();
        assertThat(plan.skipped()).isEmpty();
    }

    @Test
    void explicitSkipKeepsKnownAssignmentsAndDoesNotCreateOrganizationsForUnknownRows() {
        var directory = directory(List.of(unit("agency", "Agency", null)),
                List.of(new CatalogueResponsibility("BP-1017", "agency")), "BP", "BP-1016", "BP-1017");
        var rows = List.of(
                new SelectedRow(2, "BP-1001 ACC Friendly and Enemy Situation Assessment", "Unused / New team"),
                new SelectedRow(3, " bp-1016 Existing catalogue process", "Agency / Planning"),
                new SelectedRow(4, "BP-1002 ACC Information Requirements and OA Plan Development", "Unused / New team"),
                new SelectedRow(5, "BP-1017", "agency"));

        var strict = CatalogueResponsibilityMapping.plan(directory, rows);
        assertThat(strict.issues()).extracting(CatalogueResponsibilityMapping.Issue::rowNumber).containsExactly(2, 4);
        assertThat(strict.skipped()).isEmpty();
        assertThat(CatalogueResponsibilityMapping.plan(directory, rows, false)).isEqualTo(strict);

        var plan = CatalogueResponsibilityMapping.plan(directory, rows, true);
        assertThat(plan.issues()).isEmpty();
        assertThat(plan.skipped()).containsExactlyElementsOf(strict.issues());
        assertThat(plan.assignments()).extracting(SetCatalogueResponsibility::code).containsExactly("BP-1016");
        assertThat(plan.unchanged()).isEqualTo(1);
        assertThat(plan.newOrganizations()).extracting(ArchitectureOrganization::title).containsExactly("Planning");
        assertThat(plan.newOrganizations().getFirst().parentId()).isEqualTo("agency");
        assertThat(plan.changes()).extracting(CatalogueResponsibilityMapping.Change::organization)
                .containsExactly("Agency / Planning");
    }

    @Test
    void onlyUnknownRowsDoNotCreateAssignmentsOrganizationsOrFallbackToTheRoot() {
        var directory = directory(List.of(), List.of(), "BP", "BP-1000");
        var plan = CatalogueResponsibilityMapping.plan(directory, List.of(
                new SelectedRow(8, "BP-1002 ACC Information Requirements and OA Plan Development", "Unused / Child"),
                new SelectedRow(2, "BP-1001 ACC Friendly and Enemy Situation Assessment", "Unused / Child")), true);

        assertThat(plan.skipped()).extracting(CatalogueResponsibilityMapping.Issue::rowNumber).containsExactly(2, 8);
        assertThat(plan.skipped()).extracting(CatalogueResponsibilityMapping.Issue::code)
                .containsOnly("UNKNOWN_TAXONOMY_ID");
        assertThat(plan.issues()).isEmpty();
        assertThat(plan.assignments()).isEmpty();
        assertThat(plan.newOrganizations()).isEmpty();
        assertThat(plan.changes()).isEmpty();
        assertThat(plan.unchanged()).isZero();
    }

    @Test
    void skipOptionDoesNotSuppressAmbiguousTaxonomyOrganizationsOrConflictingAssignments() {
        var directory = directory(List.of(unit("ops", "Operations", null),
                unit("west", "Team", null), unit("east", "Team", null)), List.of(),
                "BP-1000", "bp-1000", "IP-1000", "CR-1000");
        var plan = CatalogueResponsibilityMapping.plan(directory, List.of(
                new SelectedRow(2, "Bp-1000 Mixed case is ambiguous", "Operations"),
                new SelectedRow(3, "IP-1000", "Team"),
                new SelectedRow(4, "CR-1000", "Operations"),
                new SelectedRow(5, "CR-1000", "west"),
                new SelectedRow(6, "BP-1001 ACC Friendly and Enemy Situation Assessment", "Unused / Child")), true);

        assertThat(plan.issues()).extracting(CatalogueResponsibilityMapping.Issue::code)
                .containsExactly("AMBIGUOUS_TAXONOMY_ID", "AMBIGUOUS_ORGANIZATION", "CONFLICTING_ASSIGNMENTS");
        assertThat(plan.skipped()).containsExactly(new CatalogueResponsibilityMapping.Issue(6,
                "UNKNOWN_TAXONOMY_ID", "BP-1001 ACC Friendly and Enemy Situation Assessment"));
        assertThat(plan.newOrganizations()).isEmpty();
    }

    @Test
    void createsMissingHierarchyOnceAndReportsConflictingDuplicateAssignments() {
        var directory = directory(List.of(unit("agency", "Agency", null)), List.of(), "BP", "IP", "CR");
        var rows = List.of(new SelectedRow(3, "BP", "Agency / Planning"),
                new SelectedRow(4, "IP", "Planning"), new SelectedRow(5, "BP", "agency / PLANNING"),
                new SelectedRow(6, "CR", "Support / IT/OT"), new SelectedRow(7, "IP", "agency"));
        var plan = CatalogueResponsibilityMapping.plan(directory, rows);
        assertThat(plan.newOrganizations()).extracting(ArchitectureOrganization::title)
                .containsExactly("Planning", "Support", "IT/OT");
        var planning = plan.newOrganizations().getFirst();
        assertThat(planning.parentId()).isEqualTo("agency");
        assertThat(plan.newOrganizations().get(2).parentId()).isEqualTo(plan.newOrganizations().get(1).id());
        assertThat(plan.assignments()).containsExactly(
                new SetCatalogueResponsibility("BP", planning.id()), new SetCatalogueResponsibility("IP", planning.id()),
                new SetCatalogueResponsibility("CR", plan.newOrganizations().get(2).id()));
        assertThat(plan.changes()).extracting(CatalogueResponsibilityMapping.Change::organization)
                .containsExactly("Agency / Planning", "Agency / Planning", "Support / IT/OT");
        assertThat(plan.issues()).containsExactly(new CatalogueResponsibilityMapping.Issue(7, "CONFLICTING_ASSIGNMENTS", "IP"));
        assertThat(CatalogueResponsibilityMapping.plan(directory, rows)).isEqualTo(plan);
    }

    @Test
    void bareNameSeesAllHierarchyPathsEvenWhenItAppearsFirst() {
        var directory = directory(List.of(), List.of(), "BP", "IP", "CR");
        var bare = new SelectedRow(2, "BP", "Personnel");
        var explicit = new SelectedRow(3, "IP", "West / Personnel");
        var other = new SelectedRow(4, "CR", "East / Personnel");
        var unique = CatalogueResponsibilityMapping.plan(directory, List.of(bare, explicit));
        assertThat(unique.issues()).isEmpty();
        assertThat(unique.newOrganizations()).extracting(ArchitectureOrganization::title)
                .containsExactly("West", "Personnel");
        assertThat(unique.assignments()).extracting(SetCatalogueResponsibility::organizationId)
                .containsOnly(unique.newOrganizations().getLast().id());

        var ambiguous = CatalogueResponsibilityMapping.plan(directory, List.of(bare, explicit, other));
        var reversed = CatalogueResponsibilityMapping.plan(directory, List.of(other, explicit, bare));
        assertThat(ambiguous.issues()).containsExactly(new CatalogueResponsibilityMapping.Issue(2, "AMBIGUOUS_ORGANIZATION", "Personnel"));
        assertThat(reversed.issues()).isEqualTo(ambiguous.issues());
        assertThat(reversed.newOrganizations()).containsExactlyInAnyOrderElementsOf(ambiguous.newOrganizations());
    }

    @Test
    void directExportRoundTripsEvenWhenTitlesMirrorPathsOrIds() {
        var units = List.of(unit("west", "West", null), unit("east", "East", null),
                unit("west-it", "IT", "west"), unit("east-it", "IT", "east"),
                unit("literal", "West / IT", null), unit("namesake", "east", null));
        var existing = List.of(new CatalogueResponsibility("BP", "west-it"),
                new CatalogueResponsibility("CR", "literal"), new CatalogueResponsibility("IP", "east-it"),
                new CatalogueResponsibility("UA", "namesake"));
        var directory = directory(units, existing, "BP", "IP", "CR", "UA", "BP-1000");
        var output = CatalogueResponsibilityMapping.export(units, existing);
        assertThat(output).containsExactly(new Assignment("BP", "west-it"), new Assignment("CR", "literal"),
                new Assignment("IP", "East / IT"), new Assignment("UA", "namesake"));
        var rows = output.stream().map(a -> new SelectedRow(2, a.taxonomyId(), a.organization())).toList();
        var plan = CatalogueResponsibilityMapping.plan(directory, rows);
        assertThat(plan.unchanged()).isEqualTo(existing.size());
        assertThat(plan.newOrganizations()).isEmpty();
        assertThat(plan.assignments()).isEmpty();
        assertThat(plan.issues()).isEmpty();

        var invalid = CatalogueResponsibilityMapping.plan(directory, List.of(
                new SelectedRow(10, "BP", "IT"), new SelectedRow(11, "BP", "West / IT"),
                new SelectedRow(12, "IP", "X".repeat(8001))));
        assertThat(invalid.issues()).extracting(CatalogueResponsibilityMapping.Issue::code)
                .containsExactly("AMBIGUOUS_ORGANIZATION", "AMBIGUOUS_ORGANIZATION", "INVALID_ORGANIZATION");
    }

    private static ArchitectureOrganization unit(String id, String title, String parentId) {
        return new ArchitectureOrganization(id, title, parentId);
    }

    private static CatalogueDirectory directory(List<ArchitectureOrganization> organizations,
                                                List<CatalogueResponsibility> assignments, String... codes) {
        var catalogue = Arrays.stream(codes).map(c -> new Node(c, null, null, null, null, null)).toList();
        return new CatalogueDirectory(null, true, organizations, assignments, catalogue);
    }
}
