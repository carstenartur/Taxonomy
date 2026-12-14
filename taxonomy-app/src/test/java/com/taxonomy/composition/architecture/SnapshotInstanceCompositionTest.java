package com.taxonomy.composition.architecture;

import com.taxonomy.composition.analysis.OrganizationBlockSuggestions;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;
import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.model.*;
import com.taxonomy.dsl.planning.ArchitectureBrief;
import com.taxonomy.dto.*;
import com.taxonomy.editor.ArchitectureCommandPort.*;
import com.taxonomy.editor.EditorPersistenceFixture;
import com.taxonomy.exchange.ArchiMateExchangeCodec;
import com.taxonomy.extension.api.integration.IntegrationContracts.*;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.interop.*;
import com.taxonomy.interop.persistence.IntegrationStore.*;
import com.taxonomy.portfolio.dto.PortfolioDtos.*;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.service.*;
import com.taxonomy.workspace.model.*;
import com.taxonomy.workspace.repository.UserWorkspaceRepository;
import com.taxonomy.workspace.service.*;
import org.junit.jupiter.api.*;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Synthetic source only: real codecs, publication, retained evidence, editor journal and native return. */
class SnapshotInstanceCompositionTest {
    private static final String APP_UUID = "01010101-0101-4101-a101-010101010101";
    private static final String SERVICE_UUID = "02020202-0202-4202-a202-020202020202";
    private static final String TEXT = "The continuity portal must provide resilient access for handover.";
    private static final Set<String> CODES = Set.of("UA-1", "CR-2");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final ArchitectureDslCommands commands = new ArchitectureDslCommands();
    private final ArchiMateExchangeCodec codec = new ArchiMateExchangeCodec();
    private final IntegrationDomainAdapter exchange = new IntegrationDomainAdapter(null, new IntegrationJson(JSON));
    private final Connection connection = new Connection(UUID.fromString("cd35f71a-1a8c-4dfa-a395-8577d99cd915"),
            "USER:alice", "Synthetic model", ArchiMateExchangeCodec.PROFILE, "1", AuthorityMode.BIDIRECTIONAL,
            new ExternalScope("synthetic", "instance-fixture", null), null, null, 0, null, null, "alice");
    private final RepositoryContext target = RepositoryContext.workspace("repo", "copy", "draft", "alice");
    private final RepositoryContext source = RepositoryContext.centralRead("repo", "published", "alice");
    private final WorkspaceContext sourceContext = new WorkspaceContext("alice", null, "published", "repo");
    private final PortfolioAnalysisPersistenceService snapshots = mock(PortfolioAnalysisPersistenceService.class);
    private final ProjectPortfolioService projects = mock(ProjectPortfolioService.class);
    private final UserWorkspaceRepository workspaces = mock(UserWorkspaceRepository.class);
    private final SystemRepositoryService repositories = mock(SystemRepositoryService.class);
    private final RepositoryMembershipService membership = mock(RepositoryMembershipService.class);
    private final CatalogueDefinitionResolver catalogue = new CatalogueDefinitionResolver() {
        @Override public CatalogueDefinition forModel(CanonicalArchitectureModel model) { return CatalogueDefinition.standard(); }
        @Override public CatalogueDefinition forRevision(String revision) { return CatalogueDefinition.standard(); }
        @Override public List<Node> analysisNodes(String revision) {
            return List.of(new Node("UA-1", "UA", null, "Continuity portal", null, 1, APP_UUID),
                    new Node("CR-2", "CR", null, "Identity service", null, 1, SERVICE_UUID));
        }
    };
    private EditorPersistenceFixture fixture;
    private AnalysisSnapshotAdoptionService service;
    private final AnalysisSnapshotAdoptionService.SourceRef ref = new AnalysisSnapshotAdoptionService.SourceRef(
            "repo", "__shared__", "published", 1L, 2L, 3L, "synthetic-instance-snapshot");
    private String sourceDsl, commit, portal, primary, emergency;
    private AnalysisModelBinding binding;
    private OrganizationBlockMatch match;
    private AnalysisResult analysis;

    @BeforeEach void prepare() throws Exception {
        fixture = new EditorPersistenceFixture("jdbc:hsqldb:mem:instance-composition-" + UUID.randomUUID());
        fixture.service.setCatalogueDefinitionResolver(catalogue);
        service = new AnalysisSnapshotAdoptionService(fixture.service, snapshots, projects, workspaces, repositories, membership);
        service.setCatalogueDefinitionResolver(catalogue);
        var copy = new UserWorkspace(); copy.setWorkspaceId("copy"); copy.setUsername("alice"); copy.setSourceRepositoryId("repo");
        copy.setCurrentBranch("draft"); copy.setProvisioningStatus(WorkspaceProvisioningStatus.READY);
        when(workspaces.findByWorkspaceId("copy")).thenReturn(Optional.of(copy));
        var repository = mock(SystemRepository.class); when(repositories.getRepository("repo")).thenReturn(repository);
        when(membership.canRead(repository, "alice")).thenReturn(true);
        when(projects.listRequirementVersions(1L, 2L, "alice", sourceContext)).thenReturn(List.of(
                new RequirementVersionView(3L, 1, TEXT, StableIdentityHash.sha256(TEXT), null, "alice", Instant.EPOCH, null)));

        byte[] incoming = new String(codec.write(syntheticModel()), java.nio.charset.StandardCharsets.UTF_8)
                .replace("Taxonomy.catalogueUuid", "taxonomy.catalogueUuid").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var imported = codec.read(incoming, "synthetic-v1", true);
        var items = ExchangeItems.flatten(imported);
        sourceDsl = commands.applyAll("", exchange.architectureCommands(connection, "", Map.of(), items, List.of())).dsl();
        portal = exchange.businessId(connection, null, items.get("ELEMENT:portal"));
        primary = exchange.businessId(connection, null, items.get("ELEMENT:primary"));
        emergency = exchange.businessId(connection, null, items.get("ELEMENT:emergency"));
        assertThat(commands.model(sourceDsl).getElements()).filteredOn(e -> "CoreService".equals(e.getType()))
                .hasSize(2).allSatisfy(e -> assertThat(e.getExtensions()).containsEntry(CatalogueReference.UUID_PROPERTY, SERVICE_UUID));
        sourceDsl = commands.applyAll(sourceDsl, List.of(
                new UpsertOrganization("ops", Map.of("title", "Operations")),
                new SetArchitectureBrief(Map.of("objective", "Continuity access", "targetOrganizationId", "ops")),
                new PublishBuildingBlock(new Definition("continuity", "1", "Continuity portal", "Resilient access for handover",
                        List.of(portal, primary, emergency), List.of(new RelationKey(portal, "USES", emergency)), Set.of(portal))),
                new SetBuildingBlockPolicy("ops", "repo", "continuity", Policy.PREFER))).dsl();
        commit = fixture.repositories.resolveRepository(source).commitDsl(source.branch(), sourceDsl, "alice", "Publish synthetic instances");
        binding = binding(commit, List.of());
        var matches = OrganizationBlockSuggestions.from(sourceDsl, binding, CatalogueDefinition.standard(), catalogue).match(TEXT, CODES, Set.of());
        assertThat(matches).hasSize(1); match = matches.getFirst();
        retain(binding, match);
        String targetDsl = commands.applyAll("", List.of(
                new CreateArchitectureElement("local-portal", "UserApplication", Map.of("title", "Existing portal")),
                new RetainCatalogueIdentity("local-portal", APP_UUID))).dsl();
        fixture.repositories.resolveRepository(target).commitDsl(target.branch(), targetDsl, "alice", "Editable target");
    }
    @AfterEach void close() { fixture.close(); }

    @Test void admissionCompositionAdoptionAndNativeReturnKeepRepeatedCapabilitiesAndIndividualRejection() throws Exception {
        assertThat(match.elements()).extracting(OrganizationBlockMatch.Element::code).containsExactlyInAnyOrderElementsOf(CODES);
        assertThat(match.instancePlan().members()).extracting(OrganizationBlockMatch.Member::id).containsExactlyInAnyOrder(portal, primary, emergency);
        assertThat(match.instancePlan().members()).filteredOn(m -> SERVICE_UUID.equals(m.catalogueUuid())).hasSize(2);
        assertThat(match.relations()).isEmpty(); // A capability edge cannot pick either service instance.
        assertThat(match.instancePlan().relations()).containsExactlyInAnyOrder(
                new OrganizationBlockMatch.InstanceRelation(portal, "USES", emergency, "proposed"),
                new OrganizationBlockMatch.InstanceRelation(portal, "USES", primary, "rejected"));
        assertThat(analysis.getRequirementEvidence().organizationBlocks()).containsExactly(match);

        var request = request(null);
        var preview = service.preview(target, request);
        assertThat(fixture.journal.read(target)).isNull();
        assertThat(preview.compositionOptions()).singleElement().satisfies(option ->
                assertThat(option.interfaceTargets().get(portal)).extracting(AnalysisSnapshotAdoptionService.InterfaceTarget::id).containsExactly("local-portal"));
        assertThat(preview.summary().conflicts()).isEmpty();
        assertThat(preview.unresolvedDependencies()).singleElement().satisfies(edge -> {
            assertThat(edge.sourceCandidates()).containsExactly("local-portal");
            assertThat(edge.targetCandidates()).hasSize(2).doesNotHaveDuplicates();
        });
        var acceptedRequest = reviewed(request, preview.fingerprint());
        var accepted = service.adopt(target, acceptedRequest);
        assertThat(accepted.accepted().context().revision()).isEqualTo(1);
        assertThat(service.adopt(target, acceptedRequest).accepted().replayed()).isTrue();
        assertThat(fixture.journal.read(target).operations()).hasSize(1);
        String adopted = accepted.accepted().change().dsl();
        var installation = ArchitectureBuildingBlocks.installations(adopted).getFirst();
        assertThat(installation.interfaceBindings()).containsEntry(portal, "local-portal");
        assertThat(installation.source().commit()).isEqualTo(commit);
        String primaryId = installation.elementIds().get(primary), emergencyId = installation.elementIds().get(emergency);
        assertThat(primaryId).isNotEqualTo(emergencyId);
        assertGraph(adopted, primaryId, emergencyId);
        var adoptedView = commands.model(adopted).getViews().stream().filter(v -> v.getId().equals(preview.viewId())).findFirst().orElseThrow();
        assertThat(adoptedView.getExtensions().get("x-analysis-instance-plans")).contains(commit, binding.modelSha256());
        assertThat(storedSelections(adopted, preview.viewId())).isEqualTo(request.compositions());
        assertThat(adoptedView.getExtensions().get("x-analysis-unresolved-instance-relations")).contains(primaryId, emergencyId, "CR-2");

        var document = new WorkspaceArchitectureIntegrationPort.WorkspaceDocument(
                new WorkspaceArchitectureIntegrationPort.State("copy", accepted.accepted().context().commit(), 1), adopted);
        var current = exchange.snapshot(target, connection, List.of(), document);
        var exported = exchange.exportDocument(connection, current, document, List.of(), null);
        assertThat(exported.losses()).noneMatch(loss -> loss.code().equals("UNSUPPORTED_RELATION_TYPE"));
        byte[] nativeBytes = codec.write(exported);
        var returned = codec.read(nativeBytes, "native-return", true);
        var xml = com.taxonomy.exchange.ExchangeXml.parse(nativeBytes);
        for (var relationship : returned.relations()) {
            var nativeEdge = com.taxonomy.exchange.ExchangeXml.all(xml, ArchiMateExchangeCodec.NS, "relationship").stream()
                    .filter(edge -> relationship.id().equals(edge.getAttribute("identifier"))).findFirst().orElseThrow();
            assertThat(nativeEdge.getAttribute("source")).isEqualTo(relationship.target());
            assertThat(nativeEdge.getAttribute("target")).isEqualTo(relationship.source());
            assertThat(relationship.extensions().get("canonicalType")).isEqualTo("USES");
        }
        var selected = ExchangeItems.flatten(returned);
        var bindings = exchange.exportBindings(connection, current, document, selected);
        var identities = selected.entrySet().stream().filter(entry -> bindings.containsKey(entry.getKey())).map(entry ->
                new Identity(entry.getKey(), bindings.get(entry.getKey()).businessIdentity(), null, "native-return", "fixture",
                        entry.getValue(), entry.getValue(), UUID.randomUUID(), false)).toList();
        String reimported = commands.applyAll("", exchange.architectureCommands(connection, "", Map.of(), selected, identities)).dsl();
        assertGraph(reimported, primaryId, emergencyId);
        var evidence = Files.createDirectories(Path.of("target/instance-composition-evidence"));
        Files.writeString(evidence.resolve("composed.taxdsl"), adopted);
        Files.write(evidence.resolve("roundtrip.archimate.xml"), nativeBytes);
        Files.writeString(evidence.resolve("reimported.taxdsl"), reimported);
    }

    @Test void reopeningRetainsTheReviewedSelectionAcrossRevisionsAndStillRechecksSourceAccess() throws Exception {
        var initial = request(null);
        var first = service.preview(target, initial);
        var accepted = service.adopt(target, reviewed(initial, first.fingerprint()));
        String adopted = accepted.accepted().change().dsl();
        var selections = storedSelections(adopted, first.viewId());
        assertThat(selections).isEqualTo(initial.compositions());
        var base = request(null);
        var reopen = new AnalysisSnapshotAdoptionService.Request(base.context(), base.metadata(), ref, null, null, selections);
        var repeated = service.preview(target, reopen);
        assertThat(repeated.viewId()).isEqualTo(first.viewId());
        assertThat(repeated.existing()).isTrue();
        assertThat(repeated.summary().addedElements()).isEmpty();
        assertThat(repeated.summary().addedRelations()).isEmpty();
        assertThat(repeated.preview().change().dsl()).isEqualTo(adopted);
        assertThat(service.adopt(target, reviewed(reopen, repeated.fingerprint())).existing()).isTrue();
        assertThat(fixture.journal.read(target).operations()).hasSize(1);

        var installation = ArchitectureBuildingBlocks.installations(adopted).getFirst();
        var current = fixture.service.read(target, null);
        fixture.service.execute(target, new Command(current.context(), request(null).metadata(), new SemanticCommand(
                new UpdateArchitectureElement(installation.elementIds().get(primary), null, Map.of("title", "Locally reviewed provider")))));
        var edited = fixture.service.read(target, null);
        assertThat(storedSelections(edited.dsl(), first.viewId())).isEqualTo(selections);
        var next = new AnalysisSnapshotAdoptionService.Request(edited.context(), request(null).metadata(), ref, null, null,
                storedSelections(edited.dsl(), first.viewId()));
        var afterEdit = service.preview(target, next);
        assertThat(afterEdit.viewId()).isEqualTo(first.viewId());
        assertThat(afterEdit.existing()).isTrue();
        assertThat(afterEdit.preview().change().dsl()).isEqualTo(edited.dsl());
        assertThat(service.adopt(target, reviewed(next, afterEdit.fingerprint())).existing()).isTrue();
        assertThat(fixture.journal.read(target).operations()).hasSize(2);
        when(membership.canRead(repositories.getRepository("repo"), "alice")).thenReturn(false);
        assertCode(() -> service.preview(target, next), "NOT_FOUND");
        assertThat(fixture.journal.read(target).operations()).hasSize(2);
    }

    @Test void variantsOfTheSameSnapshotReopenTheirOwnFrozenInstancesAndInterfaceBindings() throws Exception {
        var git = fixture.repositories.resolveRepository(target);
        String baseline = commands.applyAll(git.getDslAtHead(target.branch()), List.of(
                new CreateArchitectureElement("alternate-portal", "UserApplication", Map.of("title", "Another concrete portal")),
                new RetainCatalogueIdentity("alternate-portal", APP_UUID))).dsl();
        git.commitDsl(target.branch(), baseline, "alice", "Another explicit interface target");
        var firstRequest = request(null);
        var first = service.preview(target, firstRequest);
        service.adopt(target, reviewed(firstRequest, first.fingerprint()));
        var base = request(null);
        var secondSelection = List.of(new AnalysisSnapshotAdoptionService.CompositionSelection(match.digest(), "continuity-b",
                Map.of(portal, "alternate-portal")));
        var secondRequest = new AnalysisSnapshotAdoptionService.Request(base.context(), base.metadata(), ref, null, null, secondSelection);
        var second = service.preview(target, secondRequest);
        assertThat(second.viewId()).isNotEqualTo(first.viewId());
        service.adopt(target, reviewed(secondRequest, second.fingerprint()));
        var current = fixture.service.read(target, null);
        assertThat(storedSelections(current.dsl(), first.viewId())).isEqualTo(firstRequest.compositions());
        assertThat(storedSelections(current.dsl(), second.viewId())).isEqualTo(secondSelection);
        for (String id : List.of(first.viewId(), second.viewId())) {
            var reopen = new AnalysisSnapshotAdoptionService.Request(current.context(), request(null).metadata(), ref, null, null,
                    storedSelections(current.dsl(), id));
            var preview = service.preview(target, reopen);
            assertThat(preview.viewId()).isEqualTo(id);
            assertThat(preview.existing()).isTrue();
            assertThat(preview.summary().addedElements()).isEmpty();
            assertThat(preview.summary().addedRelations()).isEmpty();
            assertThat(preview.preview().change().dsl()).isEqualTo(current.dsl());
            assertThat(service.adopt(target, reviewed(reopen, preview.fingerprint())).existing()).isTrue();
        }
        assertThat(commands.model(fixture.service.read(target, null).dsl()).getElements()).extracting(ArchitectureElement::getId)
                .hasSize(6).doesNotContain("UA-1", "CR-2");
        assertThat(fixture.journal.read(target).operations()).hasSize(2);
    }

    @Test void laterSourceHeadDoesNotChangeThePinButAMismatchedRetainedPinIsRejected() throws Exception {
        String later = fixture.repositories.resolveRepository(source).commitDsl(source.branch(), sourceDsl + "\n// Later source revision\n", "alice", "Later source");
        assertThat(service.preview(target, request(null)).summary().conflicts()).isEmpty();
        var staleBinding = binding(later, List.of());
        var plan = match.instancePlan();
        var staleMatch = new OrganizationBlockMatch(match.blockId(), match.version(), match.title(), match.digest(), match.repositoryId(),
                match.modelSha256(), match.targetOrgId(), match.ruleOrgId(), match.policy(), match.evidence(), match.elements(), match.relations(),
                new OrganizationBlockMatch.InstancePlan(plan.workspaceScopeKey(), plan.branch(), later, plan.semanticRevision(), plan.members(), plan.relations()));
        retain(staleBinding, staleMatch);
        assertCode(() -> service.preview(target, request(null)), "COMPOSITION_SOURCE_CHANGED");
        assertThat(fixture.journal.read(target)).isNull();
    }

    @Test void strictOrUnselectedSnapshotsCannotUseEvenAnOtherwiseValidRetainedPlan() throws Exception {
        var strict = binding(commit, List.of(new AnalysisModelBinding.Reference("commission", "commission", null, null,
                Map.of("rule", ArchitectureBrief.ADMBW_WHOLE_CHECKPOINT, "role", "binding", "scope", "architecture", "edition", "2026", "section", "4.2"))));
        assertThat(OrganizationBlockSuggestions.from(sourceDsl, strict, CatalogueDefinition.standard(), catalogue).match(TEXT, CODES, Set.of())).isEmpty();
        retain(strict, match);
        assertCode(() -> service.preview(target, request(null)), "COMPOSITION_NOT_ADMITTED");
        retain(binding, match);
        analysis.setModelBinding(binding.withScope(AnalysisScope.full()));
        assertCode(() -> service.preview(target, request(null)), "COMPOSITION_NOT_ADMITTED");
        assertThat(fixture.journal.read(target)).isNull();
    }

    @Test void changedInterfaceSelectionCannotReuseAPreviewAndSourceAccessIsRechecked() throws Exception {
        var request = request(null); var preview = service.preview(target, request);
        var changed = new AnalysisSnapshotAdoptionService.Request(request.context(), request.metadata(), ref, preview.fingerprint(), null,
                List.of(new AnalysisSnapshotAdoptionService.CompositionSelection(match.digest(), "other-instance", Map.of(portal, "local-portal"))));
        assertCode(() -> service.adopt(target, changed), "PREVIEW_CHANGED");
        when(membership.canRead(repositories.getRepository("repo"), "alice")).thenReturn(false);
        assertCode(() -> service.adopt(target, reviewed(request, preview.fingerprint())), "NOT_FOUND");
        assertThat(fixture.journal.read(target)).isNull();
    }

    @Test void aConcreteInterfaceWithAnotherCatalogueUuidCannotBeBound() throws Exception {
        var git = fixture.repositories.resolveRepository(target);
        String different = commands.applyAll(git.getDslAtHead(target.branch()), List.of(
                new CreateArchitectureElement("other-portal", "UserApplication", Map.of("title", "Different source identity")),
                new RetainCatalogueIdentity("other-portal", SERVICE_UUID))).dsl();
        git.commitDsl(target.branch(), different, "alice", "Different concrete interface");
        var base = request(null);
        var wrong = new AnalysisSnapshotAdoptionService.Request(base.context(), base.metadata(), ref, null, null,
                List.of(new AnalysisSnapshotAdoptionService.CompositionSelection(match.digest(), "continuity-a", Map.of(portal, "other-portal"))));
        assertCode(() -> service.preview(target, wrong), "BLOCK_INTERFACE_IDENTITY");
        assertThat(fixture.journal.read(target)).isNull();
        assertCode(() -> commands.apply(different, new RetainCatalogueIdentity("local-portal", SERVICE_UUID)), "CATALOGUE_IDENTITY_CONFLICT");
    }

    @Test void historicalSemanticRevisionKeepsItsRejectionAfterTheSourceIsEdited() throws Exception {
        var privateSource = RepositoryContext.workspace("repo", "source-copy", "published", "alice");
        var copy = new UserWorkspace(); copy.setWorkspaceId("source-copy"); copy.setUsername("alice"); copy.setSourceRepositoryId("repo");
        copy.setCurrentBranch("published"); copy.setProvisioningStatus(WorkspaceProvisioningStatus.READY);
        when(workspaces.findByWorkspaceId("source-copy")).thenReturn(Optional.of(copy));
        fixture.repositories.resolveRepository(privateSource).commitDsl("published", sourceDsl, "alice", "Frozen private publication");
        var initial = fixture.service.read(privateSource, null);
        fixture.service.execute(privateSource, new Command(initial.context(), request(null).metadata(), new SemanticCommand(
                new CreateArchitectureElement("unrelated", "System", Map.of("title", "Retained local context")))));
        var frozen = fixture.service.read(privateSource, null);
        var privateBinding = new AnalysisModelBinding(AnalysisModelBinding.State.MODEL_UNCOMMITTED, "repo", "source-copy", "published",
                frozen.context().commit(), frozen.context().revision(), "WORKSPACE_REVISION", StableIdentityHash.sha256(frozen.dsl()),
                binding.catalogueRevision(), binding.catalogueDefinitionVersion(), binding.rootCodes(), binding.scope(), binding.briefVersion(),
                binding.briefFields(), binding.references(), binding.excludedRelationTypes(), null);
        var privateMatch = OrganizationBlockSuggestions.from(frozen.dsl(), privateBinding, CatalogueDefinition.standard(), catalogue)
                .match(TEXT, CODES, Set.of()).getFirst();
        var privateContext = new WorkspaceContext("alice", "source-copy", "published", "repo");
        var privateRef = new AnalysisSnapshotAdoptionService.SourceRef("repo", "source-copy", "published", 1L, 2L, 3L, ref.snapshotId());
        retain(privateRef, privateContext, privateBinding, privateMatch);
        fixture.service.execute(privateSource, new Command(frozen.context(), request(null).metadata(), new SemanticCommand(
                new UpdateArchitectureRelation(new RelationKey(portal, "USES", primary), "accepted"))));
        var base = request(null);
        var request = new AnalysisSnapshotAdoptionService.Request(base.context(), base.metadata(), privateRef, null, null, base.compositions());
        var preview = service.preview(target, request);
        assertThat(preview.compositionOptions().getFirst().block().instancePlan().semanticRevision()).isEqualTo(1L);
        var accepted = service.adopt(target, new AnalysisSnapshotAdoptionService.Request(request.context(), request.metadata(), privateRef,
                preview.fingerprint(), null, request.compositions()));
        var installed = ArchitectureBuildingBlocks.installations(accepted.accepted().change().dsl()).getFirst();
        assertGraph(accepted.accepted().change().dsl(), installed.elementIds().get(primary), installed.elementIds().get(emergency));
        assertThat(accepted.accepted().change().dsl()).contains("semanticRevision", privateBinding.modelSha256());
    }

    private void assertGraph(String dsl, String primaryId, String emergencyId) {
        var model = commands.model(dsl);
        assertThat(model.getElements()).extracting(ArchitectureElement::getId).containsExactlyInAnyOrder("local-portal", primaryId, emergencyId);
        assertThat(model.getElements()).filteredOn(e -> "CoreService".equals(e.getType())).hasSize(2)
                .allSatisfy(e -> assertThat(e.getExtensions()).containsEntry(CatalogueReference.UUID_PROPERTY, SERVICE_UUID));
        assertThat(model.getRelations()).hasSize(2);
        assertThat(model.getRelations()).filteredOn(r -> primaryId.equals(r.getTargetId())).singleElement().satisfies(r -> {
            assertThat(r.getSourceId()).isEqualTo("local-portal"); assertThat(r.getRelationType()).isEqualTo("USES"); assertThat(r.getStatus()).isEqualTo("rejected");
        });
        assertThat(model.getRelations()).filteredOn(r -> emergencyId.equals(r.getTargetId())).singleElement().satisfies(r -> {
            assertThat(r.getSourceId()).isEqualTo("local-portal"); assertThat(r.getRelationType()).isEqualTo("USES"); assertThat(r.getStatus()).isEqualTo("proposed");
        });
    }

    private AnalysisModelBinding binding(String pin, List<AnalysisModelBinding.Reference> references) {
        var brief = ArchitectureBrief.read(commands.model(sourceDsl));
        return new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "repo", "__shared__", "published", pin, null,
                "GIT_CHECKPOINT", StableIdentityHash.sha256(sourceDsl), "synthetic-catalogue", CatalogueDefinition.standard().version(),
                Set.of("UA", "CR"), new AnalysisScope(Set.of("UA", "CR"), AnalysisMode.FULL, true), brief.version(), brief.fields(),
                references, Set.of(), null);
    }

    private void retain(AnalysisModelBinding modelBinding, OrganizationBlockMatch block) throws Exception {
        retain(ref, sourceContext, modelBinding, block);
    }
    private void retain(AnalysisSnapshotAdoptionService.SourceRef sourceRef, WorkspaceContext context,
                        AnalysisModelBinding modelBinding, OrganizationBlockMatch block) throws Exception {
        analysis = new AnalysisResult(); analysis.setModelBinding(modelBinding);
        var graph = new RequirementArchitectureView();
        graph.setIncludedElements(CODES.stream().sorted().map(code -> {
            var element = new RequirementElementView(); element.setNodeCode(code); element.setTaxonomySheet(code.substring(0, 2));
            element.setTitle(code); return element;
        }).toList());
        var relation = new RequirementRelationshipView(); relation.setSourceCode("UA-1"); relation.setTargetCode("CR-2"); relation.setRelationType("USES");
        graph.setIncludedRelationships(List.of(relation)); analysis.setArchitectureView(graph);
        var retrieval = new CandidateRetrievalPlan(CandidateRetrievalPlan.ADJACENT_TARGET_POLICY, StableIdentityHash.sha256(TEXT), 1,
                List.of(), List.of(new CandidateRetrievalPlan.Query(block.evidence(), "CATALOGUE_LEXICAL", List.of())))
                .withOrganizationBlocks(List.of(block));
        var cohort = new CandidateCohort("synthetic-catalogue", "CATALOGUE_LEXICAL", List.copyOf(CODES), Set.of(), null, Set.of(), retrieval);
        analysis.freezeRequirementEvidence(TEXT, JSON.readValue(JSON.writeValueAsBytes(cohort), CandidateCohort.class));
        var detail = new SnapshotDetail(new SnapshotSummary(sourceRef.snapshotId(), 1L, 2L, "REQ-2", 3L, 1, "synthetic", AnalysisStatus.SUCCESS,
                "fixture", "no-model-call", "synthetic-catalogue", "synthetic", context.workspaceId(), context.currentBranch(), modelBinding.commit(), Instant.EPOCH, 2, 1, null),
                analysis, null, null, null, List.of(), List.of());
        when(projects.listRequirementVersions(1L, 2L, "alice", context)).thenReturn(List.of(
                new RequirementVersionView(3L, 1, TEXT, StableIdentityHash.sha256(TEXT), null, "alice", Instant.EPOCH, null)));
        when(snapshots.getSnapshot(1L, sourceRef.snapshotId(), "alice", context)).thenReturn(detail);
    }

    private AnalysisSnapshotAdoptionService.Request request(String fingerprint) throws Exception {
        return new AnalysisSnapshotAdoptionService.Request(fixture.service.read(target, null).context(),
                new Metadata(UUID.randomUUID().toString(), UUID.randomUUID().toString(), UUID.randomUUID().toString(), "Review synthetic instance composition"),
                ref, fingerprint, null, List.of(new AnalysisSnapshotAdoptionService.CompositionSelection(match.digest(), "continuity-a", Map.of(portal, "local-portal"))));
    }
    private AnalysisSnapshotAdoptionService.Request reviewed(AnalysisSnapshotAdoptionService.Request request, String fingerprint) {
        return new AnalysisSnapshotAdoptionService.Request(request.context(), request.metadata(), ref, fingerprint, null, request.compositions());
    }
    private List<AnalysisSnapshotAdoptionService.CompositionSelection> storedSelections(String dsl, String viewId) {
        var view = commands.model(dsl).getViews().stream().filter(candidate -> candidate.getId().equals(viewId)).findFirst().orElseThrow();
        var plans = JSON.readTree(view.getExtensions().get("x-analysis-instance-plans"));
        var selections = new ArrayList<AnalysisSnapshotAdoptionService.CompositionSelection>();
        for (var plan : plans) {
            assertThat(plan.get("interfaceBindings")).isNotNull();
            var bindings = new TreeMap<String, String>();
            plan.get("interfaceBindings").properties().forEach(entry -> bindings.put(entry.getKey(), entry.getValue().asString()));
            selections.add(new AnalysisSnapshotAdoptionService.CompositionSelection(plan.get("digest").asString(),
                    plan.get("instanceId").asString(), bindings));
        }
        return List.copyOf(selections);
    }
    private static void assertCode(ThrowingCallable operation, String code) {
        assertThatThrownBy(operation).isInstanceOfSatisfying(ArchitectureDslCommands.CommandProblem.class,
                failure -> assertThat(failure.code()).isEqualTo(code));
    }

    private static ExchangeDocument syntheticModel() {
        return new ExchangeDocument(ArchiMateExchangeCodec.PROFILE, "1", "synthetic-v1", true, "",
                List.of(artifact("portal", "UserApplication", "Continuity portal", APP_UUID),
                        artifact("primary", "CoreService", "Primary identity provider", SERVICE_UUID),
                        artifact("emergency", "CoreService", "Emergency identity provider", SERVICE_UUID)),
                List.of(new Relation("allowed", "Serving", "portal", "emergency", Map.of(), Map.of("canonicalType", "USES", "taxonomy:status", "proposed",
                                com.taxonomy.exchange.ArchiMateEndpointOrder.RELATION_PROFILE, com.taxonomy.exchange.ArchiMateEndpointOrder.PROFILE_V4)),
                        new Relation("denied", "Serving", "portal", "primary", Map.of(), Map.of("canonicalType", "USES", "taxonomy:status", "rejected",
                                com.taxonomy.exchange.ArchiMateEndpointOrder.RELATION_PROFILE, com.taxonomy.exchange.ArchiMateEndpointOrder.PROFILE_V4))),
                List.of(), Map.of("title", "Synthetic continuity model"), List.of());
    }
    private static Artifact artifact(String id, String type, String title, String uuid) {
        return new Artifact(id, ArtifactKind.ELEMENT, type.equals("CoreService") ? "ApplicationService" : "ApplicationComponent", title, "", Map.of(),
                Map.of("canonicalType", type, "taxonomy:catalogueUuid", uuid));
    }
}
