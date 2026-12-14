package com.taxonomy;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess;
import com.tngtech.archunit.core.domain.JavaFieldAccess;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Ratchets direct class dependencies between the bounded contexts that are
 * candidates for extraction from {@code taxonomy-app}.
 *
 * <p>The baseline is intentionally structural rather than a list of currently
 * "allowed" directions. Any new cross-context class edge, any growth of an
 * existing package-to-package edge, and any reduction that has not yet been
 * recorded in the baseline fails the test. This keeps improvements monotonic
 * while the physical Maven-module extraction is performed incrementally.</p>
 *
 * <p>Every production Java package below the application, workspace and templates module
 * package roots must be classified by the checked context map. Root-package composition classes
 * are listed explicitly and belong to the composition context. This prevents
 * new code or composition wiring from evading the ratchet through an unmapped
 * package or root-level class.</p>
 */
class ArchitectureContextDependencyRatchetTest {

    private static final List<String> SOURCE_MODULES = List.of("taxonomy-app", "taxonomy-workspace", "taxonomy-templates", "taxonomy-interop", "taxonomy-knowledge", "taxonomy-architecture", "taxonomy-reporting", "taxonomy-analysis", "taxonomy-portfolio");

    private static final Comparator<PackageEdge> EDGE_ORDER = Comparator
            .comparing(PackageEdge::fromContext)
            .thenComparing(PackageEdge::fromPackage)
            .thenComparing(PackageEdge::toContext)
            .thenComparing(PackageEdge::toPackage);

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void sharedDomainPortsAreNotMistakenForApplicationImplementations() throws Exception {
        ContextPolicy policy = readAndValidateContextPolicy(
                findRepositoryRoot().resolve(".github/architecture-contexts.json"));
        var imported = new ClassFileImporter().importClasses(
                com.taxonomy.backup.BackupWriteBarrier.class,
                com.taxonomy.backup.BackupScope.class,
                com.taxonomy.backup.snapshot.BackupMaintenanceLease.class);
        assertThat(contextFor(imported.get(com.taxonomy.backup.BackupWriteBarrier.class), policy)).isNull();
        assertThat(contextFor(imported.get(com.taxonomy.backup.BackupScope.class), policy)).isNull();
        assertThat(contextFor(imported.get(com.taxonomy.backup.snapshot.BackupMaintenanceLease.class), policy).id())
                .isEqualTo("app-composition");
    }

    @Test
    void extensionSdkAndApplicationRegistryHaveDifferentPhysicalOwners() throws Exception {
        ContextPolicy policy = readAndValidateContextPolicy(findRepositoryRoot().resolve(".github/architecture-contexts.json"));
        var imported = new ClassFileImporter().importClasses(com.taxonomy.shared.extension.ExtensionKind.class,
                com.taxonomy.shared.extension.TaxonomyExtension.class, com.taxonomy.shared.extension.runtime.ExtensionRegistry.class);
        assertThat(contextFor(imported.get(com.taxonomy.shared.extension.ExtensionKind.class), policy)).isNull();
        assertThat(contextFor(imported.get(com.taxonomy.shared.extension.TaxonomyExtension.class), policy)).isNull();
        assertThat(contextFor(imported.get(com.taxonomy.shared.extension.runtime.ExtensionRegistry.class), policy).id()).isEqualTo("app-composition");
    }

    @Test
    void managedContextDependenciesMatchReviewedBaseline() throws Exception {
        Path repositoryRoot = findRepositoryRoot();
        ContextPolicy policy = readAndValidateContextPolicy(
                repositoryRoot.resolve(".github/architecture-contexts.json"));
        validateSourceCoverage(repositoryRoot, policy);

        SortedMap<PackageEdge, Integer> actual = collectDependencies(policy);
        Path baselinePath = repositoryRoot.resolve(".github/architecture-dependency-baseline.json");
        if (!Files.isRegularFile(baselinePath)) {
            throw new AssertionError("Architecture dependency baseline is missing. Review and add this generated baseline:\n"
                    + renderBaseline(actual));
        }

        SortedMap<PackageEdge, Integer> expected = readBaseline(baselinePath, policy.contexts());
        List<String> differences = compare(expected, actual);
        assertThat(differences)
                .withFailMessage(() -> "Cross-context dependency ratchet changed:\n- "
                        + String.join("\n- ", differences)
                        + "\n\nIf the change is intentional, review the dependency direction and update the baseline to:\n"
                        + renderBaseline(actual))
                .isEmpty();
    }

    @Test
    void mailAnalysisBridgeRetainsOnlyItsReviewedCrossContextDependencies() throws Exception {
        ContextPolicy policy = readAndValidateContextPolicy(
                findRepositoryRoot().resolve(".github/architecture-contexts.json"));
        var classes = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.taxonomy.mail");
        Set<String> pairs = new TreeSet<>();
        for (JavaClass origin : classes) {
            assertThat(contextFor(origin, policy).id()).isEqualTo("app-composition");
            for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                JavaClass target = dependency.getTargetClass();
                ContextDefinition context = contextFor(target, policy);
                if (context != null && !"app-composition".equals(context.id())) {
                    pairs.add(origin.getSimpleName() + " -> " + target.getName());
                }
            }
        }

        // The mailbox adapter reuses the catalogue, unpublished analysis and export entry points.
        // Its data source is scoped to the readable primary branch, without workspace persistence access.
        assertThat(pairs).containsExactly(
                "MailAnalysisCommandClassifier -> com.taxonomy.analysis.service.LlmCompletionOptions",
                "MailAnalysisCommandClassifier -> com.taxonomy.analysis.service.LlmService",
                "MailAnalysisCommandClassifier -> com.taxonomy.analysis.service.PromptTemplateService",
                "MailAnalysisCommandClassifier -> com.taxonomy.catalog.model.TaxonomyNode",
                "MailAnalysisCommandClassifier -> com.taxonomy.catalog.service.TaxonomyService",
                "MailAnalysisProcessor -> com.taxonomy.analysis.service.AnalysisRuntimeSettings",
                "MailAnalysisProcessor -> com.taxonomy.analysis.usecase.AnalyzeRequirementCommand",
                "MailAnalysisProcessor -> com.taxonomy.analysis.usecase.AnalyzeRequirementResult",
                "MailAnalysisProcessor -> com.taxonomy.analysis.usecase.AnalyzeRequirementUseCase",
                "MailAnalysisProcessor -> com.taxonomy.architecture.decision.DecisionRationaleReportService",
                "MailAnalysisProcessor -> com.taxonomy.architecture.decision.DecisionRationaleReportService$DecisionAnalysisInput",
                "MailAnalysisProcessor -> com.taxonomy.architecture.decision.DecisionRationaleScoreSemanticsAdapter",
                "MailAnalysisProcessor -> com.taxonomy.architecture.service.ArchitectureReportService",
                "MailAnalysisProcessor -> com.taxonomy.catalog.service.TaxonomyService",
                "MailAnalysisProcessor -> com.taxonomy.export.service.ExportFacade",
                "MailAnalysisProcessor -> com.taxonomy.workspace.model.SystemRepository",
                "MailAnalysisProcessor -> com.taxonomy.workspace.service.RepositoryMembershipService",
                "MailAnalysisProcessor -> com.taxonomy.workspace.service.SystemRepositoryService",
                "MailAnalysisProcessor -> com.taxonomy.workspace.service.WorkspaceContext",
                "MailAnalysisRenderers -> com.taxonomy.export.service.ExportFormatExtensionRegistry",
                "MailAnalysisRenderers -> com.taxonomy.reporting.render.document.ReportRendererRegistry",
                "MailRequestParser -> com.taxonomy.provenance.service.DocumentLimitException",
                "MailRequestParser -> com.taxonomy.provenance.service.DocumentParserService",
                "MailTransportConfiguration -> com.taxonomy.provenance.service.DocumentParserService");
    }

    @Test
    void briefScopeAndDeliveryRecoveryUseOnlyTheirReviewedEditorContracts() {
        var classes = new ClassFileImporter().importClasses(
                com.taxonomy.composition.architecture.ArchitectureLifecycleService.ScopeRequest.class,
                com.taxonomy.composition.architecture.ArchitectureLifecycleService.ScopePreview.class,
                com.taxonomy.composition.architecture.ArchitectureAdmbwPreparationService.class);
        Set<String> pairs = new TreeSet<>();
        for (JavaClass origin : classes) {
            for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                JavaClass target = dependency.getTargetClass();
                if (target.getName().startsWith("com.taxonomy.editor.")) {
                    pairs.add(origin.getSimpleName() + " -> " + target.getName());
                }
            }
        }
        assertThat(pairs).containsExactly(
                "ArchitectureAdmbwPreparationService -> com.taxonomy.editor.ArchitectureCommandPort$CheckpointAccepted",
                "ArchitectureAdmbwPreparationService -> com.taxonomy.editor.ArchitectureCommandPort$Context",
                "ArchitectureAdmbwPreparationService -> com.taxonomy.editor.ArchitectureCommandPort$Metadata",
                "ArchitectureAdmbwPreparationService -> com.taxonomy.editor.ArchitectureEditorService",
                "ArchitectureAdmbwPreparationService -> com.taxonomy.editor.ArchitectureEditorService$Document",
                "ArchitectureAdmbwPreparationService -> com.taxonomy.editor.ArchitectureEditorService$IntegrationReceipt",
                "ScopePreview -> com.taxonomy.editor.ArchitectureCommandPort$Context",
                "ScopeRequest -> com.taxonomy.editor.ArchitectureCommandPort$Context",
                "ScopeRequest -> com.taxonomy.editor.ArchitectureCommandPort$Metadata");
    }

    @Test
    void organizationBlocksRetainOnlyTheReviewedAdmissionPortPairs() throws Exception {
        String port = "com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort$OrganizationBlocks";
        var classes = new ClassFileImporter().importClasses(
                Class.forName("com.taxonomy.composition.analysis.SelectedArchitectureAdmissionModel"),
                Class.forName("com.taxonomy.composition.analysis.OrganizationBlockSuggestions"));
        Set<String> pairs = new TreeSet<>();
        for (JavaClass origin : classes) {
            for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                if (dependency.getTargetClass().getName().equals(port))
                    pairs.add(origin.getName() + " -> " + port);
            }
        }
        assertThat(pairs).containsExactly(
                "com.taxonomy.composition.analysis.OrganizationBlockSuggestions -> " + port,
                "com.taxonomy.composition.analysis.SelectedArchitectureAdmissionModel -> " + port);
    }

    @ParameterizedTest
    @MethodSource("organizationBlockFragmentGuardSources")
    void organizationBlockCompositionUsesOnlyTheReviewedFragmentPredicate(String source) throws Exception {
        String predicate = "com.taxonomy.catalog.snapshot.RetainedCataloguePreview";
        JavaClass origin = new ClassFileImporter().importClass(Class.forName(source));
        Set<String> calls = new TreeSet<>();
        for (var access : origin.getCodeUnitAccessesFromSelf()) {
            if (access.getTargetOwner().getName().equals(predicate)) calls.add(callSignature(access));
        }
        assertThat(calls).as("%s must only inspect fragment eligibility, never open a catalogue", source)
                .containsExactly(predicate + ".permitsArchitectureFragments(com.taxonomy.dto.AnalysisModelBinding)");
        assertThat(origin.getFieldAccessesFromSelf())
                .as("%s has no catalogue predicate state access", source)
                .noneMatch(access -> access.getTargetOwner().getName().equals(predicate));
    }

    private static java.util.stream.Stream<String> organizationBlockFragmentGuardSources() {
        return java.util.stream.Stream.of("com.taxonomy.composition.analysis.OrganizationBlockSuggestions",
                "com.taxonomy.composition.architecture.AnalysisSnapshotAdoptionService");
    }

    @Test
    void snapshotAdoptionBridgeRetainsOnlyItsReviewedPortfolioAndWorkspaceEdges() throws Exception {
        ContextPolicy policy = readAndValidateContextPolicy(
                findRepositoryRoot().resolve(".github/architecture-contexts.json"));
        String compositionPackage = "com.taxonomy.composition.architecture.";
        var classes = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.taxonomy.composition.architecture");
        Set<String> pairs = new TreeSet<>();
        for (JavaClass origin : classes) {
            if (!origin.getName().startsWith(compositionPackage + "AnalysisSnapshotAdoption")) {
                continue;
            }
            for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                JavaClass target = dependency.getTargetClass();
                ContextDefinition targetContext = contextFor(target, policy);
                if (targetContext != null && !targetContext.id().equals("app-composition")) {
                    pairs.add(origin.getName().substring(compositionPackage.length()) + " -> " + target.getName());
                }
            }
        }
        // Composition reads retained portfolio evidence and workspace authorization, checks
        // the stateless fragment predicate, then uses the editor command boundary and its
        // reviewed checkpoint receipts. A same-count substitution must not admit portfolio
        // repositories, direct journal writes, catalogue opening, storage or model execution.
        assertThat(pairs).containsExactly(
                "AnalysisSnapshotAdoptionController -> com.taxonomy.editor.ArchitectureCommandPort$Accepted",
                "AnalysisSnapshotAdoptionController -> com.taxonomy.editor.ArchitectureCommandPort$CheckpointAccepted",
                "AnalysisSnapshotAdoptionController -> com.taxonomy.editor.ArchitectureCommandPort$Context",
                "AnalysisSnapshotAdoptionController -> com.taxonomy.editor.ArchitectureCommandPort$Preview",
                "AnalysisSnapshotAdoptionController -> com.taxonomy.editor.persistence.EditorJournal$RevisionConflict",
                "AnalysisSnapshotAdoptionController -> com.taxonomy.portfolio.controller.PortfolioExceptionHandler",
                "AnalysisSnapshotAdoptionController -> com.taxonomy.portfolio.service.PortfolioException",
                "AnalysisSnapshotAdoptionController -> com.taxonomy.workspace.service.WorkspaceResolver",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.catalog.snapshot.RetainedCataloguePreview",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.editor.ArchitectureCommandPort$Command",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.editor.ArchitectureCommandPort$Context",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.editor.ArchitectureCommandPort$Metadata",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.editor.ArchitectureCommandPort$SemanticCommand",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.editor.ArchitectureCommandPort$SnapshotAdoptionReview",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.editor.ArchitectureEditorService",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.editor.ArchitectureEditorService$Document",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.portfolio.dto.PortfolioDtos$RequirementVersionView",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotDetail",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.portfolio.model.PortfolioTypes$AnalysisStatus",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.portfolio.service.ProjectPortfolioService",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.workspace.model.UserWorkspace",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.workspace.model.WorkspaceProvisioningStatus",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.workspace.repository.UserWorkspaceRepository",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.workspace.service.RepositoryContext",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.workspace.service.RepositoryMembershipService",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.workspace.service.RepositoryScope",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.workspace.service.SystemRepositoryService",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.workspace.service.WorkspaceActorAccess",
                "AnalysisSnapshotAdoptionService -> com.taxonomy.workspace.service.WorkspaceContext",
                "AnalysisSnapshotAdoptionService$Adopted -> com.taxonomy.editor.ArchitectureCommandPort$Accepted",
                "AnalysisSnapshotAdoptionService$Adopted -> com.taxonomy.editor.ArchitectureCommandPort$CheckpointAccepted",
                "AnalysisSnapshotAdoptionService$PreviewResult -> com.taxonomy.editor.ArchitectureCommandPort$Preview",
                "AnalysisSnapshotAdoptionService$PreviewResult -> com.taxonomy.editor.ArchitectureCommandPort$SnapshotCheckpointReview",
                "AnalysisSnapshotAdoptionService$Request -> com.taxonomy.editor.ArchitectureCommandPort$Context",
                "AnalysisSnapshotAdoptionService$Request -> com.taxonomy.editor.ArchitectureCommandPort$Metadata");
    }

    @Test
    void buildingBlockBridgeRetainsOnlyReviewedWorkspaceReadsAndEditorCommands() throws Exception {
        ContextPolicy policy = readAndValidateContextPolicy(
                findRepositoryRoot().resolve(".github/architecture-contexts.json"));
        String compositionPackage = "com.taxonomy.composition.architecture.";
        String blockPrefix = compositionPackage + "ArchitectureBuildingBlock";
        String editorService = "com.taxonomy.editor.ArchitectureEditorService";
        var classes = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.taxonomy.composition.architecture");
        Set<String> pairs = new TreeSet<>(), calls = new TreeSet<>(), compositionTargets = new TreeSet<>();
        Set<String> directPersistence = new TreeSet<>(), editorWriteOrigins = new TreeSet<>();
        Map<String, Set<String>> localCalls = new TreeMap<>();
        List<String> persistencePackages = List.of("jakarta.persistence.", "java.sql.", "javax.sql.",
                "org.hibernate.", "org.springframework.data.", "org.springframework.jdbc.", "org.eclipse.jgit.");
        for (JavaClass origin : classes) {
            // Include the request/receipt records: their CommandPort types are part of this boundary.
            if (!origin.getName().startsWith(blockPrefix)) continue;
            assertThat(contextFor(origin, policy).id()).isEqualTo("app-composition");
            for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                JavaClass target = dependency.getTargetClass();
                if (persistencePackages.stream().anyMatch(target.getName()::startsWith))
                    directPersistence.add(origin.getName() + " -> " + target.getName());
                ContextDefinition targetContext = contextFor(target, policy);
                if (targetContext == null || target.getName().startsWith(blockPrefix)) continue;
                if (targetContext.id().equals("app-composition")) compositionTargets.add(target.getName());
                else pairs.add(origin.getName().substring(compositionPackage.length()) + " -> " + target.getName());
            }
            // Ordinary calls and method/constructor references must obey the same contract.
            for (var access : origin.getCodeUnitAccessesFromSelf()) {
                if (access.getTargetOwner().getName().startsWith(blockPrefix)) {
                    localCalls.computeIfAbsent(access.getOrigin().getFullName(), ignored -> new TreeSet<>())
                            .add(access.getTarget().getFullName());
                } else if (contextFor(access.getTargetOwner(), policy) != null) calls.add(callSignature(access));
                if (access.getTargetOwner().getName().equals(editorService) && access.getName().equals("execute"))
                    editorWriteOrigins.add(access.getOrigin().getFullName());
            }
            for (var access : origin.getFieldAccessesFromSelf()) {
                if (!access.getTargetOwner().getName().startsWith(blockPrefix)
                        && contextFor(access.getTargetOwner(), policy) != null)
                    assertThat(access.getAccessType()).as("building blocks must not mutate retained workspace objects: %s", access)
                            .isEqualTo(JavaFieldAccess.AccessType.GET);
            }
        }
        // Authorization and retained source reads belong to workspace; all accepted changes
        // use semantic editor commands. RevisionConflict is only an HTTP error translation.
        assertThat(pairs).containsExactlyInAnyOrder(
                "ArchitectureBuildingBlockController -> com.taxonomy.editor.ArchitectureCommandPort$Accepted",
                "ArchitectureBuildingBlockController -> com.taxonomy.editor.ArchitectureCommandPort$Context",
                "ArchitectureBuildingBlockController -> com.taxonomy.editor.persistence.EditorJournal$RevisionConflict",
                "ArchitectureBuildingBlockController -> com.taxonomy.workspace.service.RepositoryContext",
                "ArchitectureBuildingBlockController -> com.taxonomy.workspace.service.WorkspaceResolver",
                "ArchitectureBuildingBlockService -> com.taxonomy.editor.ArchitectureCommandPort$Command",
                "ArchitectureBuildingBlockService -> com.taxonomy.editor.ArchitectureCommandPort$Context",
                "ArchitectureBuildingBlockService -> com.taxonomy.editor.ArchitectureCommandPort$Metadata",
                "ArchitectureBuildingBlockService -> com.taxonomy.editor.ArchitectureCommandPort$SemanticCommand",
                "ArchitectureBuildingBlockService -> com.taxonomy.editor.ArchitectureEditorService",
                "ArchitectureBuildingBlockService -> com.taxonomy.editor.ArchitectureEditorService$Document",
                "ArchitectureBuildingBlockService -> com.taxonomy.workspace.model.RepositoryLifecycleState",
                "ArchitectureBuildingBlockService -> com.taxonomy.workspace.model.SystemRepository",
                "ArchitectureBuildingBlockService -> com.taxonomy.workspace.model.UserWorkspace",
                "ArchitectureBuildingBlockService -> com.taxonomy.workspace.model.WorkspaceProvisioningStatus",
                "ArchitectureBuildingBlockService -> com.taxonomy.workspace.repository.UserWorkspaceRepository",
                "ArchitectureBuildingBlockService -> com.taxonomy.workspace.service.RepositoryContext",
                "ArchitectureBuildingBlockService -> com.taxonomy.workspace.service.RepositoryMembershipService",
                "ArchitectureBuildingBlockService -> com.taxonomy.workspace.service.RepositoryScope",
                "ArchitectureBuildingBlockService -> com.taxonomy.workspace.service.SystemRepositoryService",
                "ArchitectureBuildingBlockService -> com.taxonomy.workspace.service.WorkspaceActorAccess",
                "ArchitectureBuildingBlockService$Applied -> com.taxonomy.editor.ArchitectureCommandPort$Accepted",
                "ArchitectureBuildingBlockService$InstallationRequest -> com.taxonomy.editor.ArchitectureCommandPort$Context",
                "ArchitectureBuildingBlockService$InstallationRequest -> com.taxonomy.editor.ArchitectureCommandPort$Metadata",
                "ArchitectureBuildingBlockService$PolicyRequest -> com.taxonomy.editor.ArchitectureCommandPort$Context",
                "ArchitectureBuildingBlockService$PolicyRequest -> com.taxonomy.editor.ArchitectureCommandPort$Metadata",
                "ArchitectureBuildingBlockService$Prepared -> com.taxonomy.editor.ArchitectureCommandPort$Command",
                "ArchitectureBuildingBlockService$PreviewResult -> com.taxonomy.editor.ArchitectureCommandPort$Preview",
                "ArchitectureBuildingBlockService$PublicationRequest -> com.taxonomy.editor.ArchitectureCommandPort$Context",
                "ArchitectureBuildingBlockService$PublicationRequest -> com.taxonomy.editor.ArchitectureCommandPort$Metadata");
        assertThat(compositionTargets).as("building blocks must not delegate writes through another composition service").isEmpty();
        assertThat(directPersistence).as("building blocks must not bypass the semantic editor with direct persistence").isEmpty();
        assertThat(calls).containsExactlyInAnyOrder(
                "com.taxonomy.editor.ArchitectureCommandPort$Accepted.context()",
                "com.taxonomy.editor.ArchitectureCommandPort$Command.<init>(com.taxonomy.editor.ArchitectureCommandPort$Context,com.taxonomy.editor.ArchitectureCommandPort$Metadata,com.taxonomy.editor.ArchitectureCommandPort$Operation)",
                "com.taxonomy.editor.ArchitectureCommandPort$Context.actor()",
                "com.taxonomy.editor.ArchitectureCommandPort$Context.branch()",
                "com.taxonomy.editor.ArchitectureCommandPort$Context.commit()",
                "com.taxonomy.editor.ArchitectureCommandPort$Context.equals(java.lang.Object)",
                "com.taxonomy.editor.ArchitectureCommandPort$Context.of(com.taxonomy.workspace.service.RepositoryContext,java.lang.String)",
                "com.taxonomy.editor.ArchitectureCommandPort$Context.of(com.taxonomy.workspace.service.RepositoryContext,java.lang.String,long)",
                "com.taxonomy.editor.ArchitectureCommandPort$Context.repositoryId()",
                "com.taxonomy.editor.ArchitectureCommandPort$Context.revision()",
                "com.taxonomy.editor.ArchitectureCommandPort$Context.workspaceScopeKey()",
                "com.taxonomy.editor.ArchitectureCommandPort$Context.writeMode()",
                "com.taxonomy.editor.ArchitectureCommandPort$Metadata.causationId()",
                "com.taxonomy.editor.ArchitectureCommandPort$Metadata.commandId()",
                "com.taxonomy.editor.ArchitectureCommandPort$Metadata.correlationId()",
                "com.taxonomy.editor.ArchitectureCommandPort$Metadata.rationale()",
                "com.taxonomy.editor.ArchitectureCommandPort$SemanticCommand.<init>(com.taxonomy.dsl.command.ArchitectureCommand)",
                "com.taxonomy.editor.ArchitectureEditorService$Document.context()",
                "com.taxonomy.editor.ArchitectureEditorService$Document.dsl()",
                "com.taxonomy.editor.ArchitectureEditorService.execute(com.taxonomy.workspace.service.RepositoryContext,com.taxonomy.editor.ArchitectureCommandPort$Command)",
                "com.taxonomy.editor.ArchitectureEditorService.preview(com.taxonomy.workspace.service.RepositoryContext,com.taxonomy.editor.ArchitectureCommandPort$Command)",
                "com.taxonomy.editor.ArchitectureEditorService.readSource(com.taxonomy.workspace.service.RepositoryContext,java.lang.String,java.lang.Long)",
                "com.taxonomy.editor.persistence.EditorJournal$RevisionConflict.actual()",
                "com.taxonomy.editor.persistence.EditorJournal$RevisionConflict.expected()",
                "com.taxonomy.workspace.model.SystemRepository.getDefaultBranch()",
                "com.taxonomy.workspace.model.SystemRepository.getDisplayName()",
                "com.taxonomy.workspace.model.SystemRepository.getLifecycleState()",
                "com.taxonomy.workspace.model.SystemRepository.getRepositoryId()",
                "com.taxonomy.workspace.model.UserWorkspace.getCurrentBranch()",
                "com.taxonomy.workspace.model.UserWorkspace.getProvisioningStatus()",
                "com.taxonomy.workspace.model.UserWorkspace.getSourceRepositoryId()",
                "com.taxonomy.workspace.model.UserWorkspace.isArchived()",
                "com.taxonomy.workspace.model.UserWorkspace.isCollaborative()",
                "com.taxonomy.workspace.model.UserWorkspace.isShared()",
                "com.taxonomy.workspace.repository.UserWorkspaceRepository.findByWorkspaceId(java.lang.String)",
                "com.taxonomy.workspace.service.RepositoryContext.branch()",
                "com.taxonomy.workspace.service.RepositoryContext.centralRead(java.lang.String,java.lang.String,java.lang.String)",
                "com.taxonomy.workspace.service.RepositoryContext.collaborative()",
                "com.taxonomy.workspace.service.RepositoryContext.repositoryId()",
                "com.taxonomy.workspace.service.RepositoryContext.scope()",
                "com.taxonomy.workspace.service.RepositoryContext.username()",
                "com.taxonomy.workspace.service.RepositoryContext.workspaceId()",
                "com.taxonomy.workspace.service.RepositoryMembershipService.canCollaborate(com.taxonomy.workspace.model.SystemRepository,java.lang.String)",
                "com.taxonomy.workspace.service.RepositoryMembershipService.canRead(com.taxonomy.workspace.model.SystemRepository,java.lang.String)",
                "com.taxonomy.workspace.service.SystemRepositoryService.getRepository(java.lang.String)",
                "com.taxonomy.workspace.service.SystemRepositoryService.listActiveRepositories()",
                "com.taxonomy.workspace.service.WorkspaceActorAccess.owns(java.lang.String,com.taxonomy.workspace.model.UserWorkspace)",
                "com.taxonomy.workspace.service.WorkspaceActorAccess.requireActive(java.lang.String)",
                "com.taxonomy.workspace.service.WorkspaceActorAccess.unavailable()",
                "com.taxonomy.workspace.service.WorkspaceResolver.resolveCurrentRepositoryContext()");

        // A read/preview must not reach execute indirectly through an otherwise allowed local helper.
        var readEntries = classes.get(blockPrefix + "Service").getMethods().stream()
                .filter(method -> Set.of("sources", "catalogue", "inventory", "previewPublication", "previewInstallation", "previewPolicy")
                        .contains(method.getName())).toList();
        assertThat(readEntries).hasSize(6);
        for (var entry : readEntries) {
            var pending = new ArrayList<>(List.of(entry.getFullName()));
            var visited = new HashSet<String>();
            while (!pending.isEmpty()) {
                String current = pending.removeLast();
                if (!visited.add(current)) continue;
                assertThat(editorWriteOrigins).as("read/preview entry point %s must not reach an editor write", entry.getName())
                        .doesNotContain(current);
                pending.addAll(localCalls.getOrDefault(current, Set.of()));
            }
        }
    }

    @Test
    void sourceFocusBridgeRetainsOnlyItsReviewedReadOnlyBoundaries() throws Exception {
        ContextPolicy policy = readAndValidateContextPolicy(
                findRepositoryRoot().resolve(".github/architecture-contexts.json"));
        String compositionPackage = "com.taxonomy.composition.architecture.";
        String sourcePrefix = compositionPackage + "ArchitectureSourceFocus";
        var classes = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.taxonomy.composition.architecture");
        Set<String> pairs = new TreeSet<>();
        Set<String> compositionTargets = new TreeSet<>();
        Set<String> calls = new TreeSet<>();
        Set<String> directPersistence = new TreeSet<>();
        List<String> persistencePackages = List.of("jakarta.persistence.", "java.sql.", "javax.sql.",
                "org.hibernate.", "org.springframework.data.", "org.springframework.jdbc.", "org.eclipse.jgit.");
        for (JavaClass origin : classes) {
            if (!origin.getName().startsWith(sourcePrefix)) continue;
            for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                JavaClass target = dependency.getTargetClass();
                if (persistencePackages.stream().anyMatch(target.getName()::startsWith)) {
                    directPersistence.add(origin.getName() + " -> " + target.getName());
                }
                ContextDefinition targetContext = contextFor(target, policy);
                if (targetContext == null || target.getName().startsWith(sourcePrefix)) continue;
                if (targetContext.id().equals("app-composition")) compositionTargets.add(target.getName());
                else pairs.add(origin.getName().substring(compositionPackage.length()) + " -> " + target.getName());
            }
            // Include method/constructor references as well as ordinary calls. A mutation
            // on an already reviewed class must fail even when every package count stays equal.
            for (var access : origin.getCodeUnitAccessesFromSelf()) {
                if (!access.getTargetOwner().getName().startsWith(sourcePrefix)
                        && contextFor(access.getTargetOwner(), policy) != null) calls.add(callSignature(access));
            }
            for (var access : origin.getFieldAccessesFromSelf()) {
                if (!access.getTargetOwner().getName().startsWith(sourcePrefix)
                        && contextFor(access.getTargetOwner(), policy) != null) {
                    assertThat(access.getAccessType()).as("read-only retained source: %s", access)
                            .isEqualTo(JavaFieldAccess.AccessType.GET);
                }
            }
        }
        assertThat(pairs).containsExactlyInAnyOrder(
                "ArchitectureSourceFocusController -> com.taxonomy.workspace.service.WorkspaceResolver",
                "ArchitectureSourceFocusService -> com.taxonomy.analysis.cluster.ClusterAnalysisObservation",
                "ArchitectureSourceFocusService -> com.taxonomy.analysis.cluster.ClusterAnalysisObservation$RecoveryInput",
                "ArchitectureSourceFocusService -> com.taxonomy.analysis.cluster.ClusterAnalysisView$ObservationScope",
                "ArchitectureSourceFocusService -> com.taxonomy.analysis.recovery.AnalysisContinuationService",
                "ArchitectureSourceFocusService -> com.taxonomy.analysis.recovery.AnalysisContinuationStore$Snapshot",
                "ArchitectureSourceFocusService -> com.taxonomy.analysis.session.AnalysisDraftDtos$AnalysisDraftView",
                "ArchitectureSourceFocusService -> com.taxonomy.analysis.session.AnalysisWorkingDraftService",
                "ArchitectureSourceFocusService -> com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotDetail",
                "ArchitectureSourceFocusService -> com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary",
                "ArchitectureSourceFocusService -> com.taxonomy.portfolio.model.PortfolioTypes$AnalysisStatus",
                "ArchitectureSourceFocusService -> com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService",
                "ArchitectureSourceFocusService -> com.taxonomy.workspace.model.UserWorkspace",
                "ArchitectureSourceFocusService -> com.taxonomy.workspace.repository.UserWorkspaceRepository",
                "ArchitectureSourceFocusService -> com.taxonomy.workspace.service.RepositoryContext",
                "ArchitectureSourceFocusService -> com.taxonomy.workspace.service.RepositoryMembershipService",
                "ArchitectureSourceFocusService -> com.taxonomy.workspace.service.SystemRepositoryService",
                "ArchitectureSourceFocusService -> com.taxonomy.workspace.service.WorkspaceActorAccess",
                "ArchitectureSourceFocusService -> com.taxonomy.workspace.service.WorkspaceContext");
        assertThat(compositionTargets).containsExactlyInAnyOrder(
                compositionPackage + "AnalysisSnapshotAdoptionService",
                compositionPackage + "ArchitectureFocusSuggestionService",
                compositionPackage + "ArchitectureFocusSuggestionService$EngineResult",
                compositionPackage + "ArchitectureFocusSuggestionService$Suggestion",
                "com.taxonomy.shared.features.ConditionalOnFeature");
        assertThat(directPersistence).as("source focus must not bypass its reviewed read APIs").isEmpty();
        assertThat(calls).containsExactlyInAnyOrder(
                "com.taxonomy.analysis.cluster.ClusterAnalysisObservation.request(java.lang.String,java.lang.String,com.taxonomy.workspace.service.WorkspaceContext)",
                "com.taxonomy.analysis.cluster.ClusterAnalysisObservation.result(java.lang.String,java.lang.String,com.taxonomy.workspace.service.WorkspaceContext)",
                "com.taxonomy.analysis.cluster.ClusterAnalysisObservation$RecoveryInput.businessText()",
                "com.taxonomy.analysis.cluster.ClusterAnalysisObservation$RecoveryInput.operationId()",
                "com.taxonomy.analysis.cluster.ClusterAnalysisObservation$RecoveryInput.scope()",
                "com.taxonomy.analysis.cluster.ClusterAnalysisView$ObservationScope.branch()",
                "com.taxonomy.analysis.cluster.ClusterAnalysisView$ObservationScope.repositoryId()",
                "com.taxonomy.analysis.cluster.ClusterAnalysisView$ObservationScope.workspaceId()",
                "com.taxonomy.analysis.recovery.AnalysisContinuationService.readEvidence(java.lang.String,java.lang.String,com.taxonomy.workspace.service.WorkspaceContext)",
                "com.taxonomy.analysis.recovery.AnalysisContinuationStore$Snapshot.clusterOperationId()",
                "com.taxonomy.analysis.recovery.AnalysisContinuationStore$Snapshot.recovery()",
                "com.taxonomy.analysis.recovery.AnalysisContinuationStore$Snapshot.request()",
                "com.taxonomy.analysis.recovery.AnalysisContinuationStore$Snapshot.result()",
                "com.taxonomy.analysis.session.AnalysisDraftDtos$AnalysisDraftView.branch()",
                "com.taxonomy.analysis.session.AnalysisDraftDtos$AnalysisDraftView.payload()",
                "com.taxonomy.analysis.session.AnalysisDraftDtos$AnalysisDraftView.version()",
                "com.taxonomy.analysis.session.AnalysisDraftDtos$AnalysisDraftView.workspaceId()",
                "com.taxonomy.analysis.session.AnalysisWorkingDraftService.read(java.lang.String,java.lang.String)",
                "com.taxonomy.composition.architecture.AnalysisSnapshotAdoptionService.requirementText(java.lang.Long,java.lang.Long,java.lang.Long,java.lang.String,com.taxonomy.workspace.service.WorkspaceContext)",
                "com.taxonomy.composition.architecture.ArchitectureFocusSuggestionService.investigateModel(com.taxonomy.dsl.model.CanonicalArchitectureModel,com.taxonomy.dsl.model.CatalogueDefinition,com.taxonomy.dto.AnalysisModelBinding,com.taxonomy.dto.RelationSearchReport,java.lang.String,java.lang.String,int,boolean,java.lang.String,java.lang.String,java.util.Map,java.lang.Class,java.util.function.Function,java.util.function.BooleanSupplier)",
                "com.taxonomy.composition.architecture.ArchitectureFocusSuggestionService$EngineResult.candidateCount()",
                "com.taxonomy.composition.architecture.ArchitectureFocusSuggestionService$EngineResult.method()",
                "com.taxonomy.composition.architecture.ArchitectureFocusSuggestionService$EngineResult.modelCalls()",
                "com.taxonomy.composition.architecture.ArchitectureFocusSuggestionService$EngineResult.outcome()",
                "com.taxonomy.composition.architecture.ArchitectureFocusSuggestionService$EngineResult.suggestions()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotDetail.analysis()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotDetail.summary()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.branchName()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.commitSha()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.createdAt()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.id()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.modelName()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.projectId()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.provider()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.requirementId()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.requirementVersionId()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.status()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.taxonomyFingerprint()",
                "com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary.workspaceId()",
                "com.taxonomy.portfolio.model.PortfolioTypes$AnalysisStatus.name()",
                "com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService.getSnapshot(java.lang.Long,java.lang.String,java.lang.String,com.taxonomy.workspace.service.WorkspaceContext)",
                "com.taxonomy.workspace.model.UserWorkspace.getCurrentBranch()",
                "com.taxonomy.workspace.model.UserWorkspace.getSourceRepositoryId()",
                "com.taxonomy.workspace.model.UserWorkspace.isArchived()",
                "com.taxonomy.workspace.model.UserWorkspace.isCollaborative()",
                "com.taxonomy.workspace.model.UserWorkspace.isShared()",
                "com.taxonomy.workspace.repository.UserWorkspaceRepository.findByWorkspaceId(java.lang.String)",
                "com.taxonomy.workspace.service.RepositoryContext.repositoryId()",
                "com.taxonomy.workspace.service.RepositoryContext.username()",
                // Compare the resolved request workspace with the retained source before reading evidence.
                "com.taxonomy.workspace.service.RepositoryContext.workspaceId()",
                "com.taxonomy.workspace.service.RepositoryMembershipService.canRead(com.taxonomy.workspace.model.SystemRepository,java.lang.String)",
                "com.taxonomy.workspace.service.RepositoryMembershipService.canCollaborate(com.taxonomy.workspace.model.SystemRepository,java.lang.String)",
                "com.taxonomy.workspace.service.SystemRepositoryService.getRepository(java.lang.String)",
                "com.taxonomy.workspace.service.WorkspaceActorAccess.requireActive(java.lang.String)",
                "com.taxonomy.workspace.service.WorkspaceActorAccess.owns(java.lang.String,com.taxonomy.workspace.model.UserWorkspace)",
                "com.taxonomy.workspace.service.WorkspaceActorAccess.unavailable()",
                "com.taxonomy.workspace.service.WorkspaceContext.<init>(java.lang.String,java.lang.String,java.lang.String,java.lang.String)",
                "com.taxonomy.workspace.service.WorkspaceContext.username()",
                "com.taxonomy.workspace.service.WorkspaceContext.workspaceId()",
                "com.taxonomy.workspace.service.WorkspaceResolver.resolveCurrentRepositoryContext()");
    }

    @Test
    void snapshotRedirectRetainsOnlyItsReviewedWorkspaceNavigationBoundary() throws Exception {
        ContextPolicy policy = readAndValidateContextPolicy(
                findRepositoryRoot().resolve(".github/architecture-contexts.json"));
        String controller = "com.taxonomy.portfolio.workbench.ArchitectureWorkbenchController";
        var classes = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.taxonomy.portfolio.workbench", "com.taxonomy.editor");
        Set<String> pairs = new TreeSet<>();
        Set<String> calls = new TreeSet<>();
        for (JavaClass origin : classes) {
            if (!origin.getName().equals(controller) && !origin.getName().startsWith(controller + "$")) continue;
            for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                ContextDefinition target = contextFor(dependency.getTargetClass(), policy);
                if (target != null && !target.id().equals("portfolio")) {
                    pairs.add(origin.getName() + " -> " + dependency.getTargetClass().getName());
                }
            }
            for (var access : origin.getCodeUnitAccessesFromSelf()) {
                ContextDefinition target = contextFor(access.getTargetOwner(), policy);
                if (target != null && !target.id().equals("portfolio")) calls.add(callSignature(access));
            }
        }
        assertThat(pairs).containsExactlyInAnyOrder(
                controller + " -> com.taxonomy.editor.ArchitectureWorkspaceRedirect",
                controller + " -> com.taxonomy.workspace.service.WorkspaceContext",
                controller + " -> com.taxonomy.workspace.service.WorkspaceResolver",
                controller + "$RequestScope -> com.taxonomy.workspace.service.WorkspaceContext");
        assertThat(calls).containsExactlyInAnyOrder(
                "com.taxonomy.editor.ArchitectureWorkspaceRedirect.snapshot(org.springframework.util.MultiValueMap)",
                "com.taxonomy.workspace.service.WorkspaceContext.currentBranch()",
                "com.taxonomy.workspace.service.WorkspaceContext.repositoryId()",
                "com.taxonomy.workspace.service.WorkspaceContext.workspaceId()",
                "com.taxonomy.workspace.service.WorkspaceResolver.resolveCurrentContext()",
                "com.taxonomy.workspace.service.WorkspaceResolver.resolveCurrentUsername()");
        var helper = classes.get(com.taxonomy.editor.ArchitectureWorkspaceRedirect.class);
        assertThat(helper.getFields()).as("the shared legacy redirect helper must remain stateless").isEmpty();
        assertThat(helper.getDirectDependenciesFromSelf().stream()
                .map(dependency -> dependency.getTargetClass().getName())
                .filter(name -> name.startsWith("com.taxonomy.") && !name.equals(helper.getName())))
                .as("the redirect helper must not reach feature services or application composition").isEmpty();
    }

    @Test
    void workbenchPublishesExternalEvidenceOnlyThroughTheDedicatedPostAndLedger() {
        // The manifest carries the selected readable checkpoint and detached evidence receipts.
        // Only the explicit POST records a receipt; expanding package counts alone cannot protect this distinction.
        String workbench = "com.taxonomy.portfolio.workbench";
        String service = workbench + ".SourceCoverageManifestService";
        String ledger = "com.taxonomy.workspace.service.WorkspaceVerificationLedger";
        var classes = new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages(workbench);
        Set<String> ledgerOperations = new TreeSet<>();
        Set<String> publishers = new TreeSet<>();
        for (var origin : classes) {
            assertThat(origin.getDirectDependenciesFromSelf()).as("%s uses workspace ports for checkpoint access", origin.getName())
                    .noneMatch(edge -> edge.getTargetClass().getPackageName().startsWith("com.taxonomy.workspace.storage")
                            || edge.getTargetClass().getPackageName().startsWith("org.eclipse.jgit"));
            for (var access : origin.getCodeUnitAccessesFromSelf()) {
                String target = access.getTargetOwner().getName();
                if (target.equals(ledger)) {
                    ledgerOperations.add(access.getOriginOwner().getName() + "." + access.getOrigin().getName()
                            + " -> " + access.getName());
                }
                if (target.equals(service) && access.getName().equals("recordExternalVerification")) {
                    // Even a call through an existing class pair must not make a read or export publish evidence.
                    assertThat(access.getOrigin().isAnnotatedWith(org.springframework.web.bind.annotation.PostMapping.class)).isTrue();
                    publishers.add(access.getOriginOwner().getName() + "." + access.getOrigin().getName());
                }
            }
        }
        assertThat(ledgerOperations).containsExactlyInAnyOrder(service + ".externalVerifications -> list",
                service + ".recordExternalVerification -> append");
        assertThat(publishers).containsExactly(workbench + ".SourceCoverageManifestController.recordExternalVerification");
    }

    private static String callSignature(JavaCodeUnitAccess<?> access) {
        return access.getTargetOwner().getName() + "." + access.getName() + "("
                + String.join(",", access.getTarget().getRawParameterTypes().stream().map(JavaClass::getName).toList()) + ")";
    }

    @Test
    void followUpProviderRetainsOnlyItsReviewedWorkspaceIdentityEdges() {
        // Both the resolver API and retained pin must bind the original workspace;
        // neither may depend on mutable workspace services or persistence implementations.
        var classes = new ClassFileImporter().importClasses(
                com.taxonomy.analysis.service.AnalysisFollowUpProviders.class,
                java.util.Arrays.stream(com.taxonomy.analysis.service.AnalysisFollowUpProviders.class.getDeclaredClasses())
                        .filter(type -> type.getSimpleName().equals("Pin")).findFirst().orElseThrow());
        Set<String> pairs = new TreeSet<>();
        for (JavaClass origin : classes) {
            for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                if (dependency.getTargetClass().getPackageName().equals("com.taxonomy.workspace.service")) {
                    pairs.add(origin.getName() + " -> " + dependency.getTargetClass().getName());
                }
            }
        }
        assertThat(pairs).containsExactly(
                "com.taxonomy.analysis.service.AnalysisFollowUpProviders -> com.taxonomy.workspace.service.WorkspaceContext",
                "com.taxonomy.analysis.service.AnalysisFollowUpProviders$Pin -> com.taxonomy.workspace.service.WorkspaceContext");
    }

    @Test
    void portfolioAdmissionReadsOnlyItsReviewedAnalysisConfigurationPorts() {
        var admission = new ClassFileImporter().importClasses(
                com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService.class)
                .get(com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService.class);
        Set<String> targets = new TreeSet<>();
        for (Dependency dependency : admission.getDirectDependenciesFromSelf()) {
            if (dependency.getTargetClass().getPackageName().equals("com.taxonomy.analysis.service")) {
                targets.add(dependency.getTargetClass().getName());
            }
        }
        // Admission captures the request language once; workers consume the persisted value.
        // This exact boundary does not admit gateways, prompt execution or persistence internals.
        assertThat(targets).containsExactly(
                "com.taxonomy.analysis.service.AnalysisLanguageContext",
                "com.taxonomy.analysis.service.AnalysisRuntimeSettings",
                "com.taxonomy.analysis.service.LlmProviderConfig");
    }

    @Test
    void relationsOnlyExecutionReadsOnlyItsReviewedFrozenCatalogueBoundary() {
        var useCase = new ClassFileImporter().importClasses(
                com.taxonomy.analysis.usecase.AnalyzeRequirementUseCase.class)
                .get(com.taxonomy.analysis.usecase.AnalyzeRequirementUseCase.class);
        Set<String> targets = new TreeSet<>();
        for (Dependency dependency : useCase.getDirectDependenciesFromSelf()) {
            if (dependency.getTargetClass().getPackageName().equals("com.taxonomy.catalog.snapshot")) {
                targets.add(dependency.getTargetClass().getName());
            }
        }
        assertThat(targets).containsExactly(
                "com.taxonomy.catalog.snapshot.CatalogueSnapshotService",
                "com.taxonomy.catalog.snapshot.CatalogueSourceIdentity",
                "com.taxonomy.catalog.snapshot.FrozenCatalogueContext$Scope");
    }

    @Test
    void inventoryRetainsOnlyItsReviewedCompositionAndWorkspaceBoundaries() throws Exception {
        ContextPolicy policy = readAndValidateContextPolicy(
                findRepositoryRoot().resolve(".github/architecture-contexts.json"));
        var classes = new ClassFileImporter().importClasses(
                com.taxonomy.composition.interop.InventoryEvidenceAdapter.class,
                com.taxonomy.interop.backup.IntegrationBackupContributor.class,
                com.taxonomy.interop.inventory.InventoryJournal.class,
                com.taxonomy.portfolio.controller.InventoryComparisonController.class,
                com.taxonomy.portfolio.inventory.InventoryComparisonService.class,
                com.taxonomy.portfolio.service.PortfolioDecisionGitContributor.class);
        Set<String> pairs = new TreeSet<>();
        for (JavaClass origin : classes) {
            ContextDefinition originContext = contextFor(origin, policy);
            for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                JavaClass target = dependency.getTargetClass();
                ContextDefinition targetContext = contextFor(target, policy);
                if (targetContext != null && !originContext.id().equals(targetContext.id())) {
                    pairs.add(origin.getName() + " -> " + target.getName());
                }
            }
        }
        // Composition alone joins the interop journal/source host to the neutral port.
        // Feature cross-context access is limited to canonical backup scope,
        // tenant identity, authenticated request context resolution and the public
        // repository mutation fence; feature code cannot substitute owner persistence.
        assertThat(pairs).containsExactly(
                "com.taxonomy.composition.interop.InventoryEvidenceAdapter -> com.taxonomy.interop.IntegrationJson",
                "com.taxonomy.composition.interop.InventoryEvidenceAdapter -> com.taxonomy.interop.IntegrationProblem",
                "com.taxonomy.composition.interop.InventoryEvidenceAdapter -> com.taxonomy.interop.inventory.InventoryJournal",
                "com.taxonomy.composition.interop.InventoryEvidenceAdapter -> com.taxonomy.interop.inventory.InventorySourceHost",
                "com.taxonomy.interop.backup.IntegrationBackupContributor -> com.taxonomy.workspace.backup.BackupRowScope",
                "com.taxonomy.interop.backup.IntegrationBackupContributor -> com.taxonomy.workspace.model.RepositoryTenantIdentity",
                "com.taxonomy.interop.inventory.InventoryJournal -> com.taxonomy.workspace.service.RepositoryMutationFence",
                "com.taxonomy.portfolio.controller.InventoryComparisonController -> com.taxonomy.workspace.service.WorkspaceResolver",
                "com.taxonomy.portfolio.inventory.InventoryComparisonService -> com.taxonomy.workspace.service.WorkspaceContext",
                "com.taxonomy.portfolio.service.PortfolioDecisionGitContributor -> com.taxonomy.workspace.service.RepositoryMutationFence",
                "com.taxonomy.portfolio.service.PortfolioDecisionGitContributor -> com.taxonomy.workspace.service.WorkspaceContext");
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("featureModuleRootSources")
    void rejectsRootPackageSourcesInFeatureModules(
            String module, String fileName, @TempDir Path fixture) throws Exception {
        ContextPolicy policy = readAndValidateContextPolicy(
                findRepositoryRoot().resolve(".github/architecture-contexts.json"));
        for (String sourceModule : SOURCE_MODULES) {
            Path root = Files.createDirectories(fixture.resolve(
                    sourceModule + "/src/main/java/com/taxonomy"));
            if ("taxonomy-app".equals(sourceModule)) {
                for (String compositionFile : policy.rootCompositionClasses()) {
                    Files.writeString(root.resolve(compositionFile), "package com.taxonomy;\n");
                }
            } else {
                String context = "taxonomy-knowledge".equals(sourceModule)
                        ? "catalog" : "taxonomy-reporting".equals(sourceModule) ? "reporting.render" : sourceModule.substring("taxonomy-".length());
                Path packageRoot = Files.createDirectories(root.resolve(context));
                Files.writeString(packageRoot.resolve("Sample.java"),
                        "package com.taxonomy." + context + ";\n");
            }
        }
        // The application allow-list and classified feature packages remain valid.
        validateSourceCoverage(fixture, policy);
        Files.writeString(fixture.resolve(
                module + "/src/main/java/com/taxonomy/" + fileName), "package com.taxonomy;\n");
        assertThatExceptionOfType(AssertionError.class)
                .isThrownBy(() -> validateSourceCoverage(fixture, policy))
                .withMessageContaining(module)
                .withMessageContaining(fileName);
    }

    private static java.util.stream.Stream<Arguments> featureModuleRootSources() {
        return SOURCE_MODULES.stream()
                .filter(module -> !"taxonomy-app".equals(module))
                .flatMap(module -> java.util.stream.Stream.of(
                                "UnexpectedRoot.java", "AppConfig.java", "package-info.java")
                        .map(fileName -> Arguments.of(module, fileName)));
    }

    private ContextPolicy readAndValidateContextPolicy(Path policyPath) throws Exception {
        JsonNode root = objectMapper.readTree(Files.readString(policyPath));
        assertThat(root.path("schemaVersion").asInt()).isEqualTo(1);
        String compositionModule = requiredText(root, "compositionModule");
        assertThat(compositionModule).isEqualTo("taxonomy-app");
        assertThat(root.path("catchAllAdapterModuleAllowed").isBoolean()).isTrue();
        assertThat(root.path("catchAllAdapterModuleAllowed").asBoolean()).isFalse();

        JsonNode rootClassNodes = root.path("rootCompositionClasses");
        assertThat(rootClassNodes.isArray()).isTrue();
        Set<String> rootCompositionClasses = new LinkedHashSet<>();
        for (JsonNode rootClassNode : rootClassNodes) {
            String fileName = rootClassNode.asText();
            assertThat(fileName).as("root composition class file").isNotBlank().endsWith(".java");
            assertThat(fileName).as("root composition class must be a file name").doesNotContain("/", "\\");
            assertThat(rootCompositionClasses.add(fileName))
                    .as("duplicate root composition class %s", fileName)
                    .isTrue();
        }
        assertThat(rootCompositionClasses).isNotEmpty();

        JsonNode contextNodes = root.path("contexts");
        assertThat(contextNodes.isArray()).isTrue();

        List<ContextDefinition> contexts = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        Set<String> targetModules = new LinkedHashSet<>();
        Set<String> patterns = new LinkedHashSet<>();
        for (JsonNode contextNode : contextNodes) {
            String id = requiredText(contextNode, "id");
            assertThat(ids.add(id)).as("duplicate architecture context %s", id).isTrue();

            JsonNode targetModuleNode = contextNode.path("targetModule");
            String targetModule = targetModuleNode.isNull() || targetModuleNode.isMissingNode()
                    ? null : targetModuleNode.asText();
            if (targetModule != null) {
                assertThat(targetModule).as("target module for %s", id).isNotBlank();
                assertThat(targetModules.add(targetModule))
                        .as("target module %s must belong to only one context", targetModule)
                        .isTrue();
            }

            JsonNode packageNodes = contextNode.path("packages");
            assertThat(packageNodes.isArray()).as("packages for %s", id).isTrue();
            List<String> contextPatterns = new ArrayList<>();
            for (JsonNode packageNode : packageNodes) {
                String pattern = packageNode.asText();
                assertThat(pattern)
                        .as("package pattern for %s must name a package or subtree", id)
                        .matches("com\\.taxonomy(?:\\.[A-Za-z_][A-Za-z0-9_]*)+(?:\\.\\.)?");
                assertThat(patterns.add(pattern)).as("duplicate package pattern %s", pattern).isTrue();
                contextPatterns.add(pattern);
            }
            assertThat(contextPatterns).as("packages for %s", id).isNotEmpty();
            contexts.add(new ContextDefinition(id, targetModule, List.copyOf(contextPatterns)));
        }

        for (int left = 0; left < contexts.size(); left++) {
            for (int right = left + 1; right < contexts.size(); right++) {
                for (String leftPattern : contexts.get(left).packages()) {
                    for (String rightPattern : contexts.get(right).packages()) {
                        assertThat(patternsOverlap(leftPattern, rightPattern))
                                .as("context package patterns must not overlap: %s and %s",
                                        leftPattern, rightPattern)
                                .isFalse();
                    }
                }
            }
        }

        List<ContextDefinition> compositionContexts = contexts.stream()
                .filter(context -> compositionModule.equals(context.targetModule()))
                .toList();
        assertThat(compositionContexts)
                .as("exactly one context must own the composition module %s", compositionModule)
                .hasSize(1);
        return new ContextPolicy(
                List.copyOf(contexts),
                Set.copyOf(rootCompositionClasses),
                compositionContexts.getFirst());
    }

    private static void validateSourceCoverage(Path repositoryRoot, ContextPolicy policy) throws Exception {
        Path packageRoot = repositoryRoot.resolve("taxonomy-app/src/main/java/com/taxonomy");
        assertThat(Files.isDirectory(packageRoot)).as("taxonomy-app production package root").isTrue();

        Set<String> actualRootJavaFiles;
        try (var rootSources = Files.list(packageRoot)) {
            actualRootJavaFiles = rootSources
                    .filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(fileName -> fileName.endsWith(".java"))
                    .collect(java.util.stream.Collectors.toCollection(TreeSet::new));
        }
        assertThat(actualRootJavaFiles)
                .withFailMessage(() -> "Root-package Java classes must be explicitly listed as composition classes in "
                        + ".github/architecture-contexts.json. Expected " + policy.rootCompositionClasses()
                        + " but found " + actualRootJavaFiles)
                .containsExactlyInAnyOrderElementsOf(policy.rootCompositionClasses());

        Set<String> unclassifiedPackages = new TreeSet<>();
        for (String module : SOURCE_MODULES) {
            Path contextRoot = repositoryRoot.resolve(module + "/src/main/java/com/taxonomy");
            assertThat(contextRoot).as("production context root %s", module).isDirectory();
            if (!"taxonomy-app".equals(module)) {
                try (var rootSources = Files.list(contextRoot)) {
                    assertThat(rootSources.filter(Files::isRegularFile)
                            .map(path -> path.getFileName().toString())
                            .filter(fileName -> fileName.endsWith(".java"))
                            .sorted().toList())
                            .as("Root-package Java files are reserved for taxonomy-app, not %s", module)
                            .isEmpty();
                }
            }
            try (var sources = Files.walk(contextRoot)) {
                unclassifiedPackages.addAll(sources
                        .filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().endsWith(".java"))
                        .map(Path::getParent)
                        .map(contextRoot::relativize)
                        .map(Path::toString)
                        .filter(relativePackage -> !relativePackage.isEmpty())
                        .map(relativePackage -> "com.taxonomy." + relativePackage.replace('\\', '.').replace('/', '.'))
                        .filter(packageName -> contextFor(packageName, policy.contexts()) == null)
                        .distinct()
                        .sorted()
                        .toList());
            }

        }

        assertThat(unclassifiedPackages)
                .withFailMessage(() -> "Production packages are missing from .github/architecture-contexts.json: "
                        + String.join(", ", unclassifiedPackages))
                .isEmpty();
    }

    private SortedMap<PackageEdge, Integer> collectDependencies(ContextPolicy policy) {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.taxonomy");

        Map<PackageEdge, Set<ClassPair>> classPairsByEdge = new TreeMap<>(EDGE_ORDER);
        for (JavaClass origin : classes) {
            ContextDefinition originContext = contextFor(origin, policy);
            if (originContext == null) {
                continue;
            }
            for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                JavaClass target = dependency.getTargetClass();
                ContextDefinition targetContext = contextFor(target, policy);
                if (targetContext == null || originContext.id().equals(targetContext.id())) {
                    continue;
                }
                PackageEdge edge = new PackageEdge(
                        originContext.id(), origin.getPackageName(),
                        targetContext.id(), target.getPackageName());
                classPairsByEdge.computeIfAbsent(edge, ignored -> new HashSet<>())
                        .add(new ClassPair(origin.getName(), target.getName()));
            }
        }

        SortedMap<PackageEdge, Integer> counts = new TreeMap<>(EDGE_ORDER);
        classPairsByEdge.forEach((edge, classPairs) -> counts.put(edge, classPairs.size()));
        return counts;
    }

    private SortedMap<PackageEdge, Integer> readBaseline(
            Path baselinePath, List<ContextDefinition> contexts) throws Exception {
        JsonNode root = objectMapper.readTree(Files.readString(baselinePath));
        assertThat(root.path("schemaVersion").asInt()).isEqualTo(1);
        JsonNode edgeNodes = root.path("edges");
        assertThat(edgeNodes.isArray()).isTrue();

        Set<String> contextIds = new HashSet<>();
        contexts.forEach(context -> contextIds.add(context.id()));
        SortedMap<PackageEdge, Integer> baseline = new TreeMap<>(EDGE_ORDER);
        for (JsonNode edgeNode : edgeNodes) {
            PackageEdge edge = new PackageEdge(
                    requiredText(edgeNode, "fromContext"),
                    requiredText(edgeNode, "fromPackage"),
                    requiredText(edgeNode, "toContext"),
                    requiredText(edgeNode, "toPackage"));
            assertThat(contextIds).as("known source context for %s", edge).contains(edge.fromContext());
            assertThat(contextIds).as("known target context for %s", edge).contains(edge.toContext());
            assertThat(edge.fromContext()).as("cross-context baseline edge %s", edge)
                    .isNotEqualTo(edge.toContext());
            int count = edgeNode.path("classDependencyCount").asInt();
            assertThat(count).as("positive dependency count for %s", edge).isPositive();
            assertThat(baseline.put(edge, count)).as("duplicate baseline edge %s", edge).isNull();
        }
        return baseline;
    }

    private static List<String> compare(
            SortedMap<PackageEdge, Integer> expected, SortedMap<PackageEdge, Integer> actual) {
        Set<PackageEdge> allEdges = new TreeSet<>(EDGE_ORDER);
        allEdges.addAll(expected.keySet());
        allEdges.addAll(actual.keySet());

        List<String> differences = new ArrayList<>();
        for (PackageEdge edge : allEdges) {
            Integer previous = expected.get(edge);
            Integer current = actual.get(edge);
            if (previous == null) {
                differences.add("NEW " + describe(edge) + ": 0 -> " + current);
            } else if (current == null) {
                differences.add("IMPROVED " + describe(edge) + ": " + previous
                        + " -> 0; lower the reviewed baseline so the dependency cannot return");
            } else if (current > previous) {
                differences.add("GREW " + describe(edge) + ": " + previous + " -> " + current);
            } else if (current < previous) {
                differences.add("IMPROVED " + describe(edge) + ": " + previous + " -> " + current
                        + "; lower the reviewed baseline so the dependency cannot regrow");
            }
        }
        return differences;
    }

    private static ContextDefinition contextFor(JavaClass javaClass, ContextPolicy policy) {
        // Physical SDK ownership wins over a namespace also used by runtime adapters.
        // Never hide a source in a managed module; the whole-reactor gate also rejects duplicate ownership.
        Path repository = findRepositoryRoot();
        if (!ArchitectureSourceOwnership.belongsTo(repository, javaClass, SOURCE_MODULES.toArray(String[]::new))
                && ArchitectureSourceOwnership.belongsTo(repository, javaClass,
                "taxonomy-domain", "taxonomy-extension-api", "taxonomy-reporting-api", "taxonomy-templates-api")) return null;
        ContextDefinition packageContext = contextFor(javaClass.getPackageName(), policy.contexts());
        if (packageContext != null || !"com.taxonomy".equals(javaClass.getPackageName())) {
            return packageContext;
        }

        String binaryName = javaClass.getName().substring("com.taxonomy.".length());
        int nestedSeparator = binaryName.indexOf('$');
        String sourceFile = (nestedSeparator < 0 ? binaryName : binaryName.substring(0, nestedSeparator)) + ".java";
        return policy.rootCompositionClasses().contains(sourceFile) ? policy.compositionContext() : null;
    }

    private static ContextDefinition contextFor(String packageName, List<ContextDefinition> contexts) {
        ContextDefinition match = null;
        for (ContextDefinition context : contexts) {
            for (String pattern : context.packages()) {
                if (matches(pattern, packageName)) {
                    if (match != null && !match.id().equals(context.id())) {
                        throw new IllegalStateException("Package " + packageName
                                + " matches both architecture contexts " + match.id() + " and " + context.id());
                    }
                    match = context;
                }
            }
        }
        return match;
    }

    private static boolean matches(String pattern, String packageName) {
        String prefix = packagePrefix(pattern);
        return packageName.equals(prefix)
                || (pattern.endsWith("..") && packageName.startsWith(prefix + "."));
    }

    private static String packagePrefix(String pattern) {
        return pattern.endsWith("..") ? pattern.substring(0, pattern.length() - 2) : pattern;
    }

    private static boolean patternsOverlap(String left, String right) {
        return matches(left, packagePrefix(right)) || matches(right, packagePrefix(left));
    }

    private static String requiredText(JsonNode node, String field) {
        String value = node.path(field).asText();
        assertThat(value).as("field %s must be present and non-blank", field).isNotBlank();
        return value;
    }

    private static String renderBaseline(SortedMap<PackageEdge, Integer> counts) {
        StringBuilder result = new StringBuilder("{\n  \"schemaVersion\": 1,\n  \"edges\": [\n");
        int index = 0;
        for (Map.Entry<PackageEdge, Integer> entry : counts.entrySet()) {
            PackageEdge edge = entry.getKey();
            if (index++ > 0) {
                result.append(",\n");
            }
            result.append("    {\n")
                    .append("      \"fromContext\": \"").append(edge.fromContext()).append("\",\n")
                    .append("      \"fromPackage\": \"").append(edge.fromPackage()).append("\",\n")
                    .append("      \"toContext\": \"").append(edge.toContext()).append("\",\n")
                    .append("      \"toPackage\": \"").append(edge.toPackage()).append("\",\n")
                    .append("      \"classDependencyCount\": ").append(entry.getValue()).append("\n")
                    .append("    }");
        }
        return result.append("\n  ]\n}\n").toString();
    }

    private static String describe(PackageEdge edge) {
        return edge.fromContext() + "/" + edge.fromPackage()
                + " -> " + edge.toContext() + "/" + edge.toPackage();
    }

    private static Path findRepositoryRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(".github/architecture-contexts.json"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Unable to locate repository root");
    }

    private record ContextPolicy(
            List<ContextDefinition> contexts,
            Set<String> rootCompositionClasses,
            ContextDefinition compositionContext) {}

    private record ContextDefinition(String id, String targetModule, List<String> packages) {}

    private record PackageEdge(String fromContext, String fromPackage, String toContext, String toPackage) {}

    private record ClassPair(String originClass, String targetClass) {}
}
