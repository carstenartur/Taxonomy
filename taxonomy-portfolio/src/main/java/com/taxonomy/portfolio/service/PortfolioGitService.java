package com.taxonomy.portfolio.service;

import com.taxonomy.dsl.ast.BlockAst;
import com.taxonomy.dsl.ast.DocumentAst;
import com.taxonomy.dsl.ast.MetaAst;
import com.taxonomy.dsl.ast.PropertyAst;
import com.taxonomy.dsl.ast.SourceLocation;
import com.taxonomy.dsl.command.ArchitectureSemanticPatch;
import com.taxonomy.dsl.requirements.RequirementRealization;
import com.taxonomy.dsl.requirements.RequirementTrace;
import com.taxonomy.dsl.parser.TaxDslParser;
import com.taxonomy.dsl.serializer.TaxDslSerializer;
import com.taxonomy.workspace.service.WorkspacePortfolioDocumentPort.DocumentHandle;
import com.taxonomy.workspace.service.WorkspacePortfolioDocumentPort;
import com.taxonomy.workspace.service.BranchHeadConflictException;
import com.taxonomy.portfolio.dto.PortfolioDtos.CreateProjectRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.CreateRequirementRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.CreateRequirementVersionRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.ProjectView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementView;
import com.taxonomy.portfolio.dto.PortfolioDtos.SourceReference;
import com.taxonomy.portfolio.dto.PortfolioDtos.UpdateProjectRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.UpdateRequirementRequest;
import com.taxonomy.portfolio.model.ArchitectureProject;
import com.taxonomy.portfolio.model.PortfolioTypes.Criticality;
import com.taxonomy.portfolio.model.PortfolioTypes.MappingOrigin;
import com.taxonomy.portfolio.model.PortfolioTypes.ProjectStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.RequirementStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.RequirementType;
import com.taxonomy.portfolio.model.PortfolioTypes.ReviewStatus;
import com.taxonomy.portfolio.model.ProjectRequirement;
import com.taxonomy.portfolio.model.ProjectRequirementVersion;
import com.taxonomy.portfolio.repository.ArchitectureProjectRepository;
import com.taxonomy.portfolio.repository.CurrentPortfolioElementMappingRow;
import com.taxonomy.portfolio.repository.ProjectRequirementRepository;
import com.taxonomy.portfolio.repository.ProjectRequirementVersionRepository;
import com.taxonomy.portfolio.repository.RequirementElementMappingRepository;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Projects the durable project/requirement portfolio into the canonical Git DSL
 * and materializes merged DSL blocks back into a workspace projection.
 *
 * <p>Operational analysis jobs and large immutable snapshot payloads remain in
 * the database. Stable project identities, requirement versions and current
 * requirement-to-taxonomy decisions are Git-native and can be merged between
 * contributors.</p>
 */
@Service
public class PortfolioGitService {

    public static final String PROJECT_BLOCK = "project";
    public static final String REQUIREMENT_BLOCK = "projectRequirement";
    public static final String VERSION_BLOCK = "requirementVersion";
    public static final String MANAGED_PROPERTY = "x-portfolio-managed";

    private static final Set<String> OWNED_BLOCKS =
            Set.of(PROJECT_BLOCK, REQUIREMENT_BLOCK, VERSION_BLOCK);
    private static final Map<String, Set<String>> OWNED_PROPERTIES = Map.of(
            PROJECT_BLOCK, Set.of("title", "description", "status", "owner", "workspaceId", "targetArchitecture",
                    "targetDate", "budgetAmount", "budgetCurrency", MANAGED_PROPERTY),
            REQUIREMENT_BLOCK, Set.of("title", "status", "priority", "criticality", "requirementType", "reviewStatus", "owner",
                    "currentVersionId", "currentVersionNumber", "currentSnapshotId", MANAGED_PROPERTY),
            VERSION_BLOCK, Set.of("text", "contentHash", "changeReason", "createdBy", "createdAt", "sourceArtifactId",
                    "sourceVersionId", "sourceFragmentIds", "sectionReference", "pageNumber", "originalText", MANAGED_PROPERTY),
            "requirement", Set.of("title", "text", MANAGED_PROPERTY, "x-project-key", "x-requirement-key", "x-version",
                    "x-content-hash", "x-review-status", "x-owner"),
            "mapping", Set.of("score", "source", MANAGED_PROPERTY, "x-relevance", "x-confidence", "x-origin", "x-review-status",
                    "x-action-status", "x-evidence", "x-decision-by", "x-decision-at", "x-decision-comment"));
    private static final SourceLocation GENERATED =
            new SourceLocation("portfolio-projection", 1, 1);

    private final ProjectPortfolioService projectService;
    private final ArchitectureProjectRepository projectRepository;
    private final ProjectRequirementRepository requirementRepository;
    private final ProjectRequirementVersionRepository versionRepository;
    private final RequirementElementMappingRepository elementMappingRepository;
    private final WorkspacePortfolioDocumentPort repositoryFactory;
    private final TaxDslParser parser = new TaxDslParser();
    private final TaxDslSerializer serializer = new TaxDslSerializer();

    public PortfolioGitService(ProjectPortfolioService projectService,
                               ArchitectureProjectRepository projectRepository,
                               ProjectRequirementRepository requirementRepository,
                               ProjectRequirementVersionRepository versionRepository,
                               RequirementElementMappingRepository elementMappingRepository,
                               WorkspacePortfolioDocumentPort repositoryFactory) {
        this.projectService = projectService;
        this.projectRepository = projectRepository;
        this.requirementRepository = requirementRepository;
        this.versionRepository = versionRepository;
        this.elementMappingRepository = elementMappingRepository;
        this.repositoryFactory = repositoryFactory;
    }

    /** Return a standalone deterministic DSL document for the current workspace portfolio. */
    @Transactional(readOnly = true)
    public String exportPortfolio(String username, WorkspaceContext context) {
        return exportPortfolio(username, context, VersionSelection.HISTORY);
    }

    /** Current owner projection: exact saved version only, without loading historical bodies. */
    protected String exportCurrentPortfolio(String username, WorkspaceContext context) {
        return exportPortfolio(username, context, VersionSelection.CURRENT);
    }

    private String exportPortfolio(String username, WorkspaceContext context, VersionSelection selection) {
        DocumentAst document = new DocumentAst(
                new MetaAst(MetaAst.LANGUAGE_ID, MetaAst.CURRENT_VERSION,
                        "portfolio", GENERATED),
                portfolioBlocks(username, context, selection));
        return serializer.serialize(document);
    }

    /** Replace only portfolio-owned blocks while preserving the remaining architecture DSL. */
    @Transactional(readOnly = true)
    public String contributeTo(String existingDsl, String username, WorkspaceContext context) {
        DocumentAst existing = parseOrEmpty(existingDsl);
        Map<String, BlockAst> sourceBlocks = ArchitectureSemanticPatch.index(existingDsl);
        List<BlockAst> blocks = new ArrayList<>();
        for (BlockAst block : existing.getBlocks()) {
            if (!isPortfolioManaged(block)) blocks.add(block);
        }
        List<BlockAst> contributed = portfolioBlocks(username, context);
        Map<String, String> identities = new LinkedHashMap<>();
        for (BlockAst block : contributed) if ("requirement".equals(block.getKind())) {
            String identity = resolveRequirementIdentity(block.property("x-project-key"), block.property("x-requirement-key"), existing.getBlocks(), contributed);
            identities.put(block.getHeaderTokens().getFirst(), identity);
        }
        for (BlockAst block : contributed) {
            if (Set.of("requirement", "mapping").contains(block.getKind())) {
                List<String> header = new ArrayList<>(block.getHeaderTokens());
                header.set(0, identities.getOrDefault(header.getFirst(), header.getFirst()));
                block = new BlockAst(block.getKind(), header, block.getProperties(), block.getChildren(), block.getExtensions(), null);
            }
            BlockAst old = sourceBlocks.get(ArchitectureSemanticPatch.key(block));
            if ("requirement".equals(block.getKind())) {
                block = com.taxonomy.dsl.planning.PlanningInformation.retain(block, old);
                block = RequirementRealization.retain(block, old);
                block = RequirementTrace.retain(block, old);
            }
            block = retainUnownedProperties(block, old);
            blocks.add(block);
        }
        MetaAst meta = existing.getMeta() != null
                ? existing.getMeta()
                : new MetaAst(MetaAst.LANGUAGE_ID, MetaAst.CURRENT_VERSION,
                        "default", GENERATED);
        String projected = serializer.serialize(new DocumentAst(meta, blocks));
        return existingDsl == null || existingDsl.isBlank() ? projected : ArchitectureSemanticPatch.applyProjection(existingDsl, projected);
    }

    /** Portfolio text owns its declared fields; imported/source annotations retain their original values. */
    private static BlockAst retainUnownedProperties(BlockAst generated, BlockAst existing) {
        if (existing == null) return generated;
        Set<String> generatedKeys = generated.getProperties().stream().map(PropertyAst::key).collect(java.util.stream.Collectors.toSet());
        Set<String> owned = OWNED_PROPERTIES.getOrDefault(generated.getKind(), Set.of());
        List<PropertyAst> values = new ArrayList<>(generated.getProperties());
        existing.getProperties().stream().filter(p -> !owned.contains(p.key()) && !generatedKeys.contains(p.key())).forEach(values::add);
        Map<String, String> extensions = new LinkedHashMap<>(generated.getExtensions());
        values.stream().filter(PropertyAst::isExtension).forEach(p -> extensions.put(p.key(), p.value()));
        return new BlockAst(generated.getKind(), generated.getHeaderTokens(), values, generated.getChildren(), extensions, null);
    }

    /** Resolve exact business identity without mutating storage or migrating canonical references. */
    @Transactional(readOnly = true)
    public String planRequirementIdentity(String projectKey, String requirementKey, String dsl,
                                          String username, WorkspaceContext context) {
        return resolveRequirementIdentity(projectKey, requirementKey, parseOrEmpty(dsl).getBlocks(), portfolioBlocks(username, context));
    }

    private static String resolveRequirementIdentity(String projectKey, String requirementKey,
                                                      List<BlockAst> existing, List<BlockAst> contributed) {
        List<BlockAst> matching = existing.stream().filter(b -> "requirement".equals(b.getKind())
                && projectKey.equals(b.property("x-project-key")) && requirementKey.equals(b.property("x-requirement-key"))).toList();
        if (matching.size() > 1) throw identityMismatch();
        String id = matching.isEmpty() ? canonicalRequirementId(projectKey, requirementKey) : matching.getFirst().getHeaderTokens().getFirst();
        for (BlockAst block : java.util.stream.Stream.concat(existing.stream(), contributed.stream()).toList()) {
            if (!"requirement".equals(block.getKind())) continue;
            boolean same = projectKey.equals(block.property("x-project-key")) && requirementKey.equals(block.property("x-requirement-key"));
            if (!same && (id.equals(block.getHeaderTokens().getFirst())
                    || canonicalRequirementId(projectKey, requirementKey).equals(block.getHeaderTokens().getFirst()))) throw identityMismatch();
        }
        return id;
    }
    private static PortfolioException identityMismatch() {
        return new PortfolioException(PortfolioException.Kind.CONFLICT, "REQUIREMENT_IDENTITY_MISMATCH",
                "Canonical requirement identity is ambiguous; resolve the exact project and requirement keys before importing", null);
    }

    /** Commit the complete current portfolio projection to a branch. */
    @Transactional(readOnly = true)
    public CommitResult commit(String branch,
                               String message,
                               String username,
                               WorkspaceContext context) throws IOException {
        DocumentHandle repository = repositoryFactory.resolveRepository(context);
        return commitAtHead(repository, branch, repository.getHeadCommit(branch), message, username, context);
    }

    /** Use the same captured repository and parent that the application will report to the caller. */
    @Transactional(readOnly = true)
    public CommitResult commitAtHead(DocumentHandle repository,
                                     String branch,
                                     String expectedHead,
                                     String message,
                                     String username,
                                     WorkspaceContext context) throws IOException {
        String current = expectedHead == null ? null : repository.getDslAtCommit(expectedHead);
        String projected = contributeTo(current, username, context);
        String rationale = message == null || message.isBlank()
                ? "Update Git-backed project requirement portfolio" : message.strip();
        try {
            if (normalize(current).equals(normalize(projected))) {
                return new CommitResult(repository.verifyHeadForVersion(branch, expectedHead, username, rationale),
                        false, branch);
            }
            String commit = repository.commitDslIfHeadMatches(branch, expectedHead, projected, username, rationale);
            return new CommitResult(commit, true, branch);
        } catch (BranchHeadConflictException conflict) {
            throw PortfolioException.conflict("Portfolio branch changed while preparing the commit; refresh and retry.");
        }
    }

    /** Materialize the portfolio blocks at a branch HEAD into the target workspace. */
    @Transactional
    public MaterializeResult materializeHead(String branch,
                                             String username,
                                             WorkspaceContext context) throws IOException {
        DocumentHandle repository = repositoryFactory.resolveRepository(context);
        String dsl = repository.getDslAtHead(branch);
        if (dsl == null || dsl.isBlank()) {
            return new MaterializeResult(0, 0, 0, List.of("Branch has no DSL content"));
        }
        return materialize(dsl, username, context);
    }

    /** Validate every prospective owner input and retained immutable identity before any Git ref can move. */
    @Transactional
    public void validateMaterialization(String dsl, String username, WorkspaceContext context) {
        DocumentAst document = parser.parse(dsl, "portfolio-preflight.taxdsl");
        validateNormalizedIdentities(document);
        List<String> warnings = new ArrayList<>();
        String scope = PortfolioScope.key(username, context);
        Map<String, BlockAst> projectBlocks = keyed(document, PROJECT_BLOCK, 1, warnings);
        Map<String, BlockAst> requirementBlocks = keyed(document, REQUIREMENT_BLOCK, 2, warnings);
        Map<String, List<BlockAst>> versionBlocks = groupedVersions(document, warnings);
        for (var entry : versionBlocks.entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList()) {
            String[] keys = entry.getKey().split("\\u0000", -1);
            ArchitectureProject project = projectRepository.findByScopeKeyAndProjectKeyIgnoreCase(scope, keys[0]).orElse(null);
            ProjectRequirement requirement = project == null ? null : requirementRepository
                    .findByProjectIdAndScopeKeyAndRequirementKeyIgnoreCase(project.getId(), scope, keys[1]).orElse(null);
            List<ProjectPortfolioService.ImportedVersion> versions = entry.getValue().stream()
                    .sorted(Comparator.comparingInt(this::versionNumber))
                    .map(block -> importedVersion(block, warnings)).toList();
            projectService.validateRequirementVersionImports(project == null ? null : project.getId(),
                    requirement == null ? null : requirement.getId(), versions, username, context);
        }
        for (var entry : projectBlocks.entrySet()) {
            var existing = projectRepository.findByScopeKeyAndProjectKeyIgnoreCase(scope, entry.getKey()).orElse(null);
            if (existing == null) ProjectPortfolioService.validatedProjectInput(createProjectInput(entry.getKey(), entry.getValue(), warnings));
            else ProjectPortfolioService.validatedProjectInput(updateProjectInput(entry.getValue(), existing, warnings),
                    existing.getBudgetAmount(), existing.getBudgetCurrency());
        }
        for (var entry : requirementBlocks.entrySet()) {
            String[] keys = entry.getKey().split("\\u0000", -1);
            List<BlockAst> versions = versionBlocks.getOrDefault(entry.getKey(), List.of()).stream()
                    .sorted(Comparator.comparingInt(this::versionNumber)).toList();
            // Materialization deliberately does not create orphan identities or requirements without a version.
            if (!projectBlocks.containsKey(keys[0]) || versions.isEmpty()) continue;
            var project = projectRepository.findByScopeKeyAndProjectKeyIgnoreCase(scope, keys[0]).orElse(null);
            var existing = project == null ? null : requirementRepository
                    .findByProjectIdAndScopeKeyAndRequirementKeyIgnoreCase(project.getId(), scope, keys[1]).orElse(null);
            if (existing == null) ProjectPortfolioService.validatedRequirementInput(
                    createRequirementInput(keys[1], entry.getValue(), versions.getFirst(), username, warnings),
                    importedVersion(versions.getFirst(), warnings));
            else projectService.validateRequirementImportMetadata(existing, updateRequirementInput(entry.getValue(), existing, warnings));
        }
    }

    /**
     * Upsert projects, requirement identities and immutable versions from DSL.
     * Deletions are intentionally not propagated automatically; removing business
     * records requires an explicit archival decision rather than a Git omission.
     */
    @Transactional
    public MaterializeResult materialize(String dsl,
                                         String username,
                                         WorkspaceContext context) {
        DocumentAst document = parser.parse(dsl, "portfolio-materialize.taxdsl");
        validateNormalizedIdentities(document);
        List<String> warnings = new ArrayList<>();
        Map<String, BlockAst> projectBlocks = keyed(document, PROJECT_BLOCK, 1, warnings);
        Map<String, BlockAst> requirementBlocks = keyed(document, REQUIREMENT_BLOCK, 2, warnings);
        Map<String, List<BlockAst>> versionBlocks = groupedVersions(document, warnings);

        int projects = 0;
        int requirements = 0;
        int versions = 0;
        String scopeKey = PortfolioScope.key(username, context);
        Map<String, ProjectView> materializedProjects = new LinkedHashMap<>();

        for (Map.Entry<String, BlockAst> entry : projectBlocks.entrySet()) {
            String projectKey = entry.getKey();
            BlockAst block = entry.getValue();
            ArchitectureProject existing = projectRepository
                    .findByScopeKeyAndProjectKeyIgnoreCase(scopeKey, projectKey)
                    .orElse(null);
            ProjectView view;
            if (existing == null) {
                view = projectService.createProject(createProjectInput(projectKey, block, warnings), username, context);
                projects++;
            } else {
                view = projectService.updateProject(existing.getId(), updateProjectInput(block, existing, warnings), username, context);
            }
            materializedProjects.put(projectKey, view);
        }

        List<Map.Entry<String, BlockAst>> orderedRequirements = requirementBlocks.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .toList();
        for (Map.Entry<String, BlockAst> entry : orderedRequirements) {
            String composite = entry.getKey();
            String[] keys = composite.split("\\u0000", -1);
            String projectKey = keys[0];
            String requirementKey = keys[1];
            ProjectView project = materializedProjects.get(projectKey);
            if (project == null) {
                warnings.add("Requirement " + projectKey + "/" + requirementKey
                        + " references a project block that is not available");
                continue;
            }
            BlockAst block = entry.getValue();
            List<BlockAst> versionsForRequirement = versionBlocks
                    .getOrDefault(composite, List.of()).stream()
                    .sorted(Comparator.comparingInt(this::versionNumber))
                    .toList();
            if (versionsForRequirement.isEmpty()) {
                warnings.add("Requirement " + projectKey + "/" + requirementKey
                        + " has no requirementVersion block");
                continue;
            }

            ProjectRequirement existingRequirement = requirementRepository
                    .findByProjectIdAndScopeKeyAndRequirementKeyIgnoreCase(
                            project.id(), scopeKey, requirementKey)
                    .orElse(null);
            RequirementView requirementView;
            BlockAst firstVersion = versionsForRequirement.getFirst();
            if (existingRequirement == null) {
                requirementView = projectService.createImportedRequirement(
                        project.id(),
                        createRequirementInput(requirementKey, block, firstVersion, username, warnings),
                        importedVersion(firstVersion, warnings),
                        username,
                        context);
                requirements++;
                versions++;
            } else {
                requirementView = projectService.updateRequirement(
                        project.id(), existingRequirement.getId(),
                        updateRequirementInput(block, existingRequirement, warnings),
                        username,
                        context);
            }

            for (BlockAst version : versionsForRequirement) {
                int number = versionNumber(version);
                boolean exists = versionRepository.findByRequirementIdAndScopeKeyAndVersionNumber(
                        requirementView.id(), scopeKey, number).isPresent();
                projectService.importRequirementVersion(project.id(), requirementView.id(),
                        importedVersion(version, warnings), username, context);
                if (!exists) versions++;
            }
        }
        return new MaterializeResult(projects, requirements, versions, List.copyOf(warnings));
    }

    private CreateProjectRequest createProjectInput(String key, BlockAst block, List<String> warnings) {
        return new CreateProjectRequest(key, required(block, "title", key), block.property("description"),
                enumValue(ProjectStatus.class, block.property("status"), ProjectStatus.PLANNING), block.property("targetArchitecture"),
                dateValue(block.property("targetDate"), warnings, identity(block)),
                decimalValue(block.property("budgetAmount"), warnings, identity(block)), block.property("budgetCurrency"));
    }

    private UpdateProjectRequest updateProjectInput(BlockAst block, ArchitectureProject existing, List<String> warnings) {
        return new UpdateProjectRequest(required(block, "title", existing.getTitle()), block.property("description"),
                enumValue(ProjectStatus.class, block.property("status"), existing.getStatus()), block.property("targetArchitecture"),
                dateValue(block.property("targetDate"), warnings, identity(block)),
                decimalValue(block.property("budgetAmount"), warnings, identity(block)), block.property("budgetCurrency"));
    }

    private CreateRequirementRequest createRequirementInput(String key, BlockAst block, BlockAst version,
                                                             String username, List<String> warnings) {
        return new CreateRequirementRequest(key, required(block, "title", key), required(version, "text", ""),
                enumValue(RequirementStatus.class, block.property("status"), RequirementStatus.DRAFT),
                intValue(block.property("priority"), 50, warnings, identity(block)),
                enumValue(Criticality.class, block.property("criticality"), Criticality.MEDIUM),
                enumValue(RequirementType.class, block.property("requirementType"), RequirementType.FUNCTIONAL),
                enumValue(ReviewStatus.class, block.property("reviewStatus"), ReviewStatus.PROPOSED),
                valueOrDefault(block.property("owner"), username), version.property("changeReason"), sourceReference(version, warnings));
    }

    private UpdateRequirementRequest updateRequirementInput(BlockAst block, ProjectRequirement existing, List<String> warnings) {
        return new UpdateRequirementRequest(required(block, "title", existing.getTitle()),
                enumValue(RequirementStatus.class, block.property("status"), existing.getStatus()),
                intValue(block.property("priority"), existing.getPriority(), warnings, identity(block)),
                enumValue(Criticality.class, block.property("criticality"), existing.getCriticality()),
                enumValue(RequirementType.class, block.property("requirementType"), existing.getRequirementType()),
                enumValue(ReviewStatus.class, block.property("reviewStatus"), existing.getReviewStatus()),
                valueOrDefault(block.property("owner"), existing.getOwnerUsername()));
    }

    private List<BlockAst> portfolioBlocks(String username, WorkspaceContext context) {
        return portfolioBlocks(username, context, VersionSelection.HISTORY);
    }

    private List<BlockAst> portfolioBlocks(String username, WorkspaceContext context, VersionSelection selection) {
        List<BlockAst> result = new ArrayList<>();
        String scopeKey = PortfolioScope.key(username, context);
        List<ArchitectureProject> projects = projectRepository
                .findByScopeKeyOrderByUpdatedAtDesc(scopeKey).stream()
                .sorted(Comparator.comparing(ArchitectureProject::getProjectKey))
                .toList();

        for (ArchitectureProject project : projects) {
            result.add(block(PROJECT_BLOCK, List.of(project.getProjectKey()), properties(
                    "title", project.getTitle(),
                    "description", project.getDescription(),
                    "status", name(project.getStatus()),
                    "owner", project.getOwnerUsername(),
                    "workspaceId", project.getWorkspaceId(),
                    "targetArchitecture", project.getTargetArchitecture(),
                    "targetDate", string(project.getTargetDate()),
                    "budgetAmount", string(project.getBudgetAmount()),
                    "budgetCurrency", project.getBudgetCurrency(),
                    MANAGED_PROPERTY, "true")));

            List<ProjectRequirement> requirements = requirementRepository
                    .findByProjectIdAndScopeKeyOrderByRequirementKeyAsc(
                            project.getId(), scopeKey);
            Map<Long, List<CurrentPortfolioElementMappingRow>> mappingsByRequirement =
                    mappingsByRequirement(project.getId(), scopeKey);
            for (ProjectRequirement requirement : requirements) {
                List<ProjectRequirementVersion> versions = versions(requirement, scopeKey, selection);
                ProjectRequirementVersion current = versions.stream()
                        .filter(version -> Objects.equals(version.getId(), requirement.getCurrentVersionId()))
                        .findFirst()
                        .orElse(versions.isEmpty() ? null : versions.getLast());
                result.add(block(REQUIREMENT_BLOCK,
                        List.of(project.getProjectKey(), requirement.getRequirementKey()), properties(
                                "title", requirement.getTitle(),
                                "status", name(requirement.getStatus()),
                                "priority", Integer.toString(requirement.getPriority()),
                                "criticality", name(requirement.getCriticality()),
                                "requirementType", name(requirement.getRequirementType()),
                                "reviewStatus", name(requirement.getReviewStatus()),
                                "owner", requirement.getOwnerUsername(),
                                "currentVersionId", selection == VersionSelection.HISTORY ? string(requirement.getCurrentVersionId()) : null,
                                "currentVersionNumber", selection == VersionSelection.CURRENT && current != null ? string(current.getVersionNumber()) : null,
                                "currentSnapshotId", requirement.getCurrentAnalysisSnapshotId(),
                                MANAGED_PROPERTY, "true")));

                for (ProjectRequirementVersion version : versions) {
                    result.add(block(VERSION_BLOCK,
                            List.of(project.getProjectKey(), requirement.getRequirementKey(),
                                    Integer.toString(version.getVersionNumber())), properties(
                                    "text", version.getText(),
                                    "contentHash", version.getContentHash(),
                                    "changeReason", selection == VersionSelection.HISTORY ? version.getChangeReason() : null,
                                    "createdBy", version.getCreatedBy(),
                                    "createdAt", string(version.getCreatedAt()),
                                    "sourceArtifactId", string(version.getSourceArtifactId()),
                                    "sourceVersionId", string(version.getSourceVersionId()),
                                    "sourceFragmentIds", version.getSourceFragmentIdsJson(),
                                    "sectionReference", version.getSectionReference(),
                                    "pageNumber", string(version.getPageNumber()),
                                    "originalText", selection == VersionSelection.HISTORY ? version.getOriginalText() : null,
                                    MANAGED_PROPERTY, "true")));
                }

                if (current == null) continue;
                String canonicalId = canonicalRequirementId(
                        project.getProjectKey(), requirement.getRequirementKey());
                result.add(block("requirement", List.of(canonicalId), properties(
                        "title", requirement.getTitle(),
                        "text", current.getText(),
                        MANAGED_PROPERTY, "true",
                        "x-project-key", project.getProjectKey(),
                        "x-requirement-key", requirement.getRequirementKey(),
                        "x-version", Integer.toString(current.getVersionNumber()),
                        "x-content-hash", current.getContentHash(),
                        "x-review-status", name(requirement.getReviewStatus()),
                        "x-owner", requirement.getOwnerUsername())));

                for (CurrentPortfolioElementMappingRow mapping : mappingsByRequirement
                        .getOrDefault(requirement.getId(), List.of())) {
                    // A fragment supplies review candidates, never a measured or automatically adopted mapping.
                    boolean fragment = mapping.mappingOrigin() == MappingOrigin.FRAGMENT_PROPOSAL;
                    if (fragment && mapping.reviewStatus() != ReviewStatus.CONFIRMED
                            && mapping.reviewStatus() != ReviewStatus.REJECTED) continue;
                    result.add(block("mapping",
                            List.of(canonicalId, "->", mapping.nodeCode()), properties(
                                    "score", fragment ? null : com.taxonomy.dto.AnalysisPercentages.canonical(mapping.directScore()),
                                    "source", mapping.snapshotId(),
                                    MANAGED_PROPERTY, "true",
                                    "x-relevance", fragment ? null : Double.toString(mapping.relevance()),
                                    "x-confidence", fragment ? null : Double.toString(mapping.confidence()),
                                    "x-origin", name(mapping.mappingOrigin()),
                                    "x-review-status", name(mapping.reviewStatus()),
                                    "x-action-status", name(mapping.actionStatus()),
                                    "x-evidence", mapping.actionEvidence(),
                                    "x-decision-by", mapping.decisionBy(),
                                    "x-decision-at", string(mapping.decisionAt()),
                                    "x-decision-comment", mapping.decisionComment())));
                }
            }
        }
        return result;
    }

    private enum VersionSelection { CURRENT, HISTORY }

    private List<ProjectRequirementVersion> versions(ProjectRequirement requirement, String scopeKey, VersionSelection selection) {
        if (selection == VersionSelection.CURRENT) {
            if (requirement.getCurrentVersionId() == null) return List.of();
            return List.of(versionRepository.findByIdAndRequirementIdAndScopeKey(
                    requirement.getCurrentVersionId(), requirement.getId(), scopeKey)
                    .orElseThrow(() -> PortfolioException.conflict("Current requirement version is unavailable in its tenant")));
        }
        return versionRepository.findByRequirementIdAndScopeKeyOrderByVersionNumberDesc(requirement.getId(), scopeKey).stream()
                .sorted(Comparator.comparingInt(ProjectRequirementVersion::getVersionNumber)).toList();
    }

    private Map<Long, List<CurrentPortfolioElementMappingRow>> mappingsByRequirement(
            Long projectId, String scopeKey) {
        Map<Long, List<CurrentPortfolioElementMappingRow>> result = new HashMap<>();
        for (CurrentPortfolioElementMappingRow mapping : elementMappingRepository
                .findCurrentPortfolioMappingsForProject(projectId, scopeKey)) {
            Long requirementId = mapping.requirementId();
            result.computeIfAbsent(requirementId, ignored -> new ArrayList<>()).add(mapping);
        }
        return result;
    }

    private boolean isPortfolioManaged(BlockAst block) {
        return OWNED_BLOCKS.contains(block.getKind())
                || (Set.of("requirement", "mapping").contains(block.getKind())
                && "true".equalsIgnoreCase(block.property(MANAGED_PROPERTY)));
    }

    private DocumentAst parseOrEmpty(String dsl) {
        if (dsl == null || dsl.isBlank()) {
            return new DocumentAst(
                    new MetaAst(MetaAst.LANGUAGE_ID, MetaAst.CURRENT_VERSION,
                            "default", GENERATED),
                    List.of());
        }
        return parser.parse(dsl, "architecture.taxdsl");
    }

    /** Reject source aliases before separate raw blocks can address the same owner identity. */
    protected final void validateNormalizedIdentities(DocumentAst document) {
        Set<String> identities = new HashSet<>();
        for (BlockAst block : document.getBlocks()) {
            List<String> header = block.getHeaderTokens();
            String normalized = switch (block.getKind()) {
                case PROJECT_BLOCK -> header.isEmpty() ? null
                        : ProjectPortfolioService.normalizeBusinessKey(header.getFirst(), "projectKey");
                case REQUIREMENT_BLOCK -> header.size() < 2 ? null
                        : normalizedRequirementIdentity(header.get(0), header.get(1));
                case VERSION_BLOCK -> header.size() < 3 ? null
                        : normalizedRequirementIdentity(header.get(0), header.get(1)) + '\u0000' + versionNumber(block);
                default -> null;
            };
            if (normalized != null && !identities.add(block.getKind() + '\u0000' + normalized)) {
                throw PortfolioException.conflict("Duplicate normalized " + block.getKind()
                        + " identity: " + normalized.replace('\u0000', '/'));
            }
        }
    }

    protected static String normalizedRequirementIdentity(String project, String requirement) {
        return ProjectPortfolioService.normalizeBusinessKey(project, "projectKey") + '\u0000'
                + ProjectPortfolioService.normalizeBusinessKey(requirement, "requirementKey");
    }

    private Map<String, BlockAst> keyed(DocumentAst document,
                                        String kind,
                                        int headerSize,
                                        List<String> warnings) {
        Map<String, BlockAst> result = new LinkedHashMap<>();
        for (BlockAst block : document.blocksOfKind(kind)) {
            if (block.getHeaderTokens().size() < headerSize) {
                warnings.add("Invalid " + kind + " header at " + block.getSourceLocation());
                continue;
            }
            String key = headerSize == 1
                    ? block.getHeaderTokens().getFirst()
                    : block.getHeaderTokens().get(0) + "\u0000" + block.getHeaderTokens().get(1);
            if (result.putIfAbsent(key, block) != null) {
                warnings.add("Duplicate " + kind + " block: " + key.replace('\u0000', '/'));
            }
        }
        return result;
    }

    private Map<String, List<BlockAst>> groupedVersions(DocumentAst document,
                                                         List<String> warnings) {
        Map<String, List<BlockAst>> result = new LinkedHashMap<>();
        for (BlockAst block : document.blocksOfKind(VERSION_BLOCK)) {
            if (block.getHeaderTokens().size() < 3) {
                warnings.add("Invalid requirementVersion header at " + block.getSourceLocation());
                continue;
            }
            String key = block.getHeaderTokens().get(0) + "\u0000" + block.getHeaderTokens().get(1);
            result.computeIfAbsent(key, ignored -> new ArrayList<>()).add(block);
        }
        return result;
    }

    protected final int versionNumber(BlockAst block) {
        try {
            int number = Integer.parseInt(block.getHeaderTokens().get(2));
            if (number > 0) return number;
        } catch (RuntimeException exception) {
            throw PortfolioException.validation("Invalid immutable requirement version number: " + identity(block));
        }
        throw PortfolioException.validation("Immutable requirement version number must be positive: " + identity(block));
    }

    private ProjectPortfolioService.ImportedVersion importedVersion(BlockAst block, List<String> warnings) {
        Instant createdAt = null;
        if (block.property("createdAt") != null) {
            try { createdAt = Instant.parse(block.property("createdAt")); }
            catch (java.time.DateTimeException invalid) { throw PortfolioException.validation("Invalid immutable requirement creation time"); }
        }
        return new ProjectPortfolioService.ImportedVersion(versionNumber(block), block.property("text"), block.property("contentHash"),
                block.property("changeReason"), sourceReference(block, warnings), block.property("createdBy"), createdAt);
    }

    private SourceReference sourceReference(BlockAst block, List<String> warnings) {
        return new SourceReference(
                longValue(block.property("sourceArtifactId"), warnings, identity(block)),
                longValue(block.property("sourceVersionId"), warnings, identity(block)),
                longList(block.property("sourceFragmentIds"), warnings, identity(block)),
                block.property("sectionReference"),
                integerValue(block.property("pageNumber"), warnings, identity(block)),
                block.property("originalText"));
    }

    private static BlockAst block(String kind, List<String> header, List<PropertyAst> properties) {
        return new BlockAst(kind, header, properties, List.of(), Map.of(), GENERATED);
    }

    private static List<PropertyAst> properties(String... pairs) {
        List<PropertyAst> properties = new ArrayList<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            String value = pairs[index + 1];
            if (value != null) {
                properties.add(new PropertyAst(pairs[index], value, GENERATED));
            }
        }
        return properties;
    }

    private static String canonicalRequirementId(String projectKey, String requirementKey) {
        return (projectKey + "__" + requirementKey).replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static String identity(BlockAst block) {
        return block.getKind() + " " + String.join(" ", block.getHeaderTokens());
    }

    private static String required(BlockAst block, String property, String fallback) {
        String value = block.property(property);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String valueOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }

    private static String normalize(String text) {
        return text == null ? "" : text.strip();
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value, E fallback) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return Enum.valueOf(type, value.strip().toUpperCase());
        } catch (IllegalArgumentException exception) {
            return fallback;
        }
    }

    private static LocalDate dateValue(String value,
                                       List<String> warnings,
                                       String identity) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value);
        } catch (RuntimeException exception) {
            warnings.add(identity + " has invalid date: " + value);
            return null;
        }
    }

    private static BigDecimal decimalValue(String value,
                                           List<String> warnings,
                                           String identity) {
        if (value == null || value.isBlank()) return null;
        try {
            return new BigDecimal(value);
        } catch (RuntimeException exception) {
            warnings.add(identity + " has invalid decimal: " + value);
            return null;
        }
    }

    private static int intValue(String value,
                                int fallback,
                                List<String> warnings,
                                String identity) {
        Integer parsed = integerValue(value, warnings, identity);
        return parsed != null ? parsed : fallback;
    }

    private static Integer integerValue(String value,
                                        List<String> warnings,
                                        String identity) {
        if (value == null || value.isBlank()) return null;
        try {
            return Integer.valueOf(value);
        } catch (RuntimeException exception) {
            warnings.add(identity + " has invalid integer: " + value);
            return null;
        }
    }

    private static Long longValue(String value,
                                  List<String> warnings,
                                  String identity) {
        if (value == null || value.isBlank()) return null;
        try {
            return Long.valueOf(value);
        } catch (RuntimeException exception) {
            warnings.add(identity + " has invalid long value: " + value);
            return null;
        }
    }

    private static List<Long> longList(String value,
                                       List<String> warnings,
                                       String identity) {
        if (value == null || value.isBlank()) return List.of();
        String normalized = value.replace("[", "").replace("]", "").replace("\"", "");
        List<Long> result = new ArrayList<>();
        for (String token : normalized.split(",")) {
            String trimmed = token.strip();
            if (trimmed.isEmpty()) continue;
            try {
                result.add(Long.valueOf(trimmed));
            } catch (NumberFormatException exception) {
                warnings.add(identity + " has invalid fragment ID: " + trimmed);
            }
        }
        return List.copyOf(result);
    }

    public record CommitResult(String commitId, boolean changed, String branch) {
    }

    public record MaterializeResult(
            int projectsCreated,
            int requirementsCreated,
            int versionsCreated,
            List<String> warnings) {
        public MaterializeResult {
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }
    }
}
