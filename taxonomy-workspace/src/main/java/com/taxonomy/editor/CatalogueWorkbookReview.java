package com.taxonomy.editor;

import com.taxonomy.dsl.command.ArchitectureCommand.ImportCatalogueResponsibilities;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.model.ArchitectureOrganization;
import com.taxonomy.editor.ArchitectureCommandPort.Command;
import com.taxonomy.editor.ArchitectureCommandPort.Context;
import com.taxonomy.editor.ArchitectureCommandPort.Metadata;
import com.taxonomy.editor.ArchitectureCommandPort.SemanticCommand;
import com.taxonomy.workspace.service.RepositoryContext;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/** Review counts cover the entire worksheet. Only a valid, nonempty review can be accepted. */
public record CatalogueWorkbookReview(ReviewedCommand command, int changed, int unchanged,
                                      List<String> newOrganizations, List<CatalogueResponsibilityMapping.Issue> issues,
                                      List<CatalogueResponsibilityMapping.Change> changes,
                                      List<CatalogueResponsibilityMapping.Issue> skipped) {
    public record ReviewedCommand(Context context, Metadata metadata, String kind,
                                  ImportCatalogueResponsibilities catalogueImport) {}

    static CatalogueWorkbookReview prepare(ArchitectureEditorService service, RepositoryContext repository,
                                           Context context, CatalogueResponsibilityMapping.Mapping mapping) throws IOException {
        ReviewedCommand reviewed = null;
        if (mapping.issues().isEmpty() && !mapping.assignments().isEmpty()) {
            String id = UUID.randomUUID().toString();
            var metadata = new Metadata(id, id, id, "Import catalogue responsibilities from Excel");
            var operation = new ImportCatalogueResponsibilities(mapping.newOrganizations(), mapping.assignments());
            var preview = service.preview(repository, new Command(context, metadata, new SemanticCommand(operation)));
            var generation = new ArchitectureDslCommands().model(preview.change().dsl()).responsibilityCatalogueRevision();
            reviewed = new ReviewedCommand(context, metadata, "IMPORT_CATALOGUE_RESPONSIBILITIES",
                    new ImportCatalogueResponsibilities(mapping.newOrganizations(), mapping.assignments(), generation));
        }
        return new CatalogueWorkbookReview(reviewed, mapping.assignments().size(), mapping.unchanged(),
                mapping.newOrganizations().stream().map(ArchitectureOrganization::title).toList(), mapping.issues(),
                mapping.changes(), mapping.skipped());
    }
}
