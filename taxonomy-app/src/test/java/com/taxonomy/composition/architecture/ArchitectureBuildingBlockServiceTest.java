package com.taxonomy.composition.architecture;

import com.taxonomy.dsl.command.ArchitectureBuildingBlocks;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;
import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.command.ArchitectureDslCommands.CommandProblem;
import com.taxonomy.editor.ArchitectureCommandPort.*;
import com.taxonomy.editor.EditorPersistenceFixture;
import com.taxonomy.workspace.model.*;
import com.taxonomy.workspace.repository.UserWorkspaceRepository;
import com.taxonomy.workspace.service.*;
import org.junit.jupiter.api.*;

import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real editor journal and Git; only membership/catalogue persistence is isolated. */
class ArchitectureBuildingBlockServiceTest {
    private static final String ORIGINAL = """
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
    private final RepositoryContext target = RepositoryContext.workspace("consumer", "copy", "draft", "alice");
    private final RepositoryContext source = RepositoryContext.centralRead("publisher", "draft", "alice");
    private final UserWorkspaceRepository workspaces = mock(UserWorkspaceRepository.class);
    private final SystemRepositoryService repositories = mock(SystemRepositoryService.class);
    private final RepositoryMembershipService membership = mock(RepositoryMembershipService.class);
    private EditorPersistenceFixture fixture;
    private ArchitectureBuildingBlockService service;
    private SystemRepository publisher;
    private SourcePin pin;

    @BeforeEach void setup() throws Exception {
        fixture = new EditorPersistenceFixture("jdbc:hsqldb:mem:blocks-api-" + UUID.randomUUID());
        service = new ArchitectureBuildingBlockService(fixture.service, workspaces, repositories, membership);
        var copy = new UserWorkspace();
        copy.setWorkspaceId("copy"); copy.setUsername("alice"); copy.setSourceRepositoryId("consumer");
        copy.setCurrentBranch("draft"); copy.setProvisioningStatus(WorkspaceProvisioningStatus.READY);
        when(workspaces.findByWorkspaceId("copy")).thenReturn(Optional.of(copy));
        publisher = repository("publisher", "Published blocks");
        var consumer = repository("consumer", "Consumer architecture");
        when(repositories.getRepository("publisher")).thenReturn(publisher);
        when(repositories.getRepository("consumer")).thenReturn(consumer);
        when(repositories.listActiveRepositories()).thenReturn(List.of(publisher, consumer));
        when(membership.canRead(publisher, "alice")).thenReturn(true);
        when(membership.canRead(consumer, "alice")).thenReturn(true);
        var publishedDsl = new ArchitectureDslCommands().apply(ORIGINAL,
                new PublishBuildingBlock(definition("1"))).dsl();
        var publication = ArchitectureBuildingBlocks.publication(publishedDsl, "case-service", "1");
        var commit = fixture.repositories.resolveRepository(source).commitDsl("draft", publishedDsl, "alice", "Publish block 1");
        pin = new SourcePin("publisher", "draft", commit, "case-service", "1", publication.digest());
        fixture.repositories.resolveRepository(target).commitDsl("draft",
                "element local type CoreService {\n  title: \"Local implementation\";\n}\n", "alice", "Initial consumer");
    }

    @AfterEach void close() { fixture.close(); }

    @Test void exactPublishedVersionCanBePreviewedInstalledAndReplayedAcrossRepositories() throws Exception {
        var request = installation(pin, null);
        var preview = service.previewInstallation(target, request);
        assertThat(preview.conflicts()).isEmpty();
        assertThat(fixture.journal.read(target)).isNull();
        assertThat(preview.preview().change().dsl()).contains("Reviewed capability", "Local implementation");
        var acceptedRequest = reviewed(request, preview.fingerprint());
        var result = service.install(target, acceptedRequest);
        assertThat(result.accepted().context().revision()).isEqualTo(1);
        var installed = service.inventory(target, null, null).installations();
        assertThat(installed).singleElement().satisfies(item -> {
            assertThat(item.source()).isEqualTo(pin);
            assertThat(item.interfaceBindings()).containsExactlyEntriesOf(Map.of("service", "local"));
            assertThat(item.elementIds().get("service")).isEqualTo("local");
        });
        var model = new ArchitectureDslCommands().model(result.accepted().change().dsl());
        assertThat(model.getRelations()).hasSize(1);
        assertThat(result.accepted().change().dsl()).contains("status: proposed");
        assertThat(service.install(target, acceptedRequest).accepted().replayed()).isTrue();
        assertThat(fixture.journal.read(target).operations()).hasSize(1);
    }

    @Test void catalogueUsesTheSelectedCommitAndFiltersInaccessibleRepositories() throws Exception {
        fixture.repositories.resolveRepository(source).commitDsl("draft", "// Later unrelated source\n", "alice", "Later version");
        var catalogue = service.catalogue(target, "publisher", "draft", pin.commit());
        assertThat(catalogue.commit()).isEqualTo(pin.commit());
        assertThat(catalogue.blocks()).singleElement().satisfies(block -> {
            assertThat(block.blockId()).isEqualTo("case-service");
            assertThat(block.elements()).extracting(ArchitectureBuildingBlockService.Element::id)
                    .containsExactlyInAnyOrder("cap", "service");
        });
        when(membership.canRead(publisher, "alice")).thenReturn(false);
        assertThat(service.sources(target)).extracting(ArchitectureBuildingBlockService.SourceRepository::repositoryId)
                .containsExactly("consumer");
        assertCode(() -> service.catalogue(target, "publisher", "draft", pin.commit()), "NOT_FOUND");
    }

    @Test void sourceRevocationBetweenPreviewAndAcceptanceCannotCopyItsGraph() throws Exception {
        var request = installation(pin, null);
        var preview = service.previewInstallation(target, request);
        when(membership.canRead(publisher, "alice")).thenReturn(false);
        assertCode(() -> service.install(target, reviewed(request, preview.fingerprint())), "NOT_FOUND");
        assertThat(fixture.journal.read(target)).isNull();
    }

    @Test void sourceDigestAndChangedBindingsCannotReuseAnotherPreview() throws Exception {
        var request = installation(pin, null);
        var preview = service.previewInstallation(target, request);
        var wrong = new SourcePin(pin.repositoryId(), pin.branch(), pin.commit(), pin.blockId(), pin.version(), "0".repeat(64));
        assertCode(() -> service.previewInstallation(target, installation(wrong, null)), "SOURCE_CHANGED");
        var changed = new ArchitectureBuildingBlockService.InstallationRequest(request.context(), request.metadata(), pin,
                "second", request.interfaceBindings(), preview.fingerprint());
        assertCode(() -> service.install(target, changed), "PREVIEW_CHANGED");
        assertThat(fixture.journal.read(target)).isNull();
    }

    @Test void sourceBranchMustContainTheSelectedCommit() throws Exception {
        var git = fixture.repositories.resolveRepository(source);
        git.commitDsl("unrelated", "// Different branch\n", "alice", "Unrelated publication");
        assertThatThrownBy(() -> service.catalogue(target, "publisher", "unrelated", pin.commit()))
                .isInstanceOf(CommandProblem.class);
    }

    @Test void targetOwnershipAndExactContextAreCheckedBeforePreview() throws Exception {
        var request = installation(pin, null);
        var other = RepositoryContext.workspace("consumer", "copy", "draft", "bob");
        assertCode(() -> service.previewInstallation(other, request), "CONTEXT_CHANGED");
        var wrongScope = RepositoryContext.workspace("consumer", "other-copy", "draft", "alice");
        var forged = new ArchitectureBuildingBlockService.InstallationRequest(Context.of(wrongScope, request.context().commit(), 0),
                request.metadata(), pin, request.instanceId(), request.interfaceBindings(), null);
        assertCode(() -> service.previewInstallation(wrongScope, forged), "NOT_FOUND");
        assertThat(fixture.journal.read(target)).isNull();
    }

    @Test void aDefinitionSavedInPrivateWorkspaceDoesNotPublishToTheCentralCatalogue() throws Exception {
        var document = fixture.service.read(target, null);
        var definition = new Definition("local-only", "1", "Local building block", "Pending publication",
                List.of("local"), List.of(), Set.of());
        var request = new ArchitectureBuildingBlockService.PublicationRequest(document.context(), metadata(), definition, null);
        var preview = service.previewPublication(target, request);
        var accepted = service.publish(target, new ArchitectureBuildingBlockService.PublicationRequest(request.context(),
                request.metadata(), definition, preview.fingerprint()));
        assertThat(accepted.accepted().context().revision()).isEqualTo(1);
        assertThat(ArchitectureBuildingBlocks.publications(fixture.service.read(target, null).dsl()))
                .extracting(Published::blockId).containsExactly("local-only");
        assertThat(service.catalogue(target, "publisher", "draft", pin.commit()).blocks())
                .extracting(ArchitectureBuildingBlockService.Block::blockId).containsExactly("case-service");
    }

    @Test void staleTargetRevisionCannotApplyAReviewedGraph() throws Exception {
        var request = installation(pin, null);
        var preview = service.previewInstallation(target, request);
        fixture.service.execute(target, new Command(request.context(), metadata(), new SemanticCommand(
                new CreateArchitectureElement("other", "System", Map.of("title", "Concurrent work")))));
        assertThatThrownBy(() -> service.install(target, reviewed(request, preview.fingerprint())))
                .isInstanceOf(com.taxonomy.editor.persistence.EditorJournal.RevisionConflict.class);
        assertThat(service.inventory(target, null, null).installations()).isEmpty();
    }

    @Test void organizationPreferenceOrdersTheAuthorizedCatalogueAndCanBeRemovedAfterRevocation() throws Exception {
        targetOrganization();
        var commands = new ArchitectureDslCommands();
        String sourceDsl = fixture.service.readSource(source, pin.commit(), null).dsl();
        var alternate = new Definition("aaa-other", "1", "Other graph", "", List.of("cap", "service"),
                definition("1").relations(), Set.of("service"));
        String newSource = commands.apply(sourceDsl, new PublishBuildingBlock(alternate)).dsl();
        fixture.repositories.resolveRepository(source).commitDsl("draft", newSource, "alice", "Second publication");
        applyPolicy(Policy.PREFER);
        var catalogue = service.catalogue(target, "publisher", "draft", null);
        assertThat(catalogue.blocks()).extracting(ArchitectureBuildingBlockService.Block::blockId)
                .containsExactly("case-service", "aaa-other");
        assertThat(catalogue.blocks().getFirst().mode()).isEqualTo(Policy.PREFER);
        assertThat(service.inventory(target, null, null).policies()).singleElement()
                .satisfies(policy -> assertThat(policy.mode()).isEqualTo(Policy.PREFER));
        when(membership.canRead(publisher, "alice")).thenReturn(false);
        applyPolicy(null);
        assertThat(service.inventory(target, null, null).policies()).isEmpty();
    }

    @Test void exclusionsRemainVisibleInPreviewAndCannotBeBypassedBySendingItsFingerprint() throws Exception {
        targetOrganization();
        applyPolicy(Policy.EXCLUDE);
        var request = installation(pin, null);
        var preview = service.previewInstallation(target, request);
        assertThat(preview.conflicts()).singleElement().asString().contains("excludes");
        assertThat(preview.preview()).isNull();
        assertCode(() -> service.install(target, reviewed(request, preview.fingerprint())), "BUILDING_BLOCK_EXCLUDED");
        assertThat(service.inventory(target, null, null).installations()).isEmpty();
    }

    @Test void requiredInstanceStateIsReadAtTheSelectedHistoricalSemanticRevision() throws Exception {
        targetOrganization();
        applyPolicy(Policy.REQUIRE);
        long policyRevision = fixture.service.read(target, null).context().revision();
        assertThat(service.inventory(target, null, policyRevision).obligations()).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isFalse());
        var request = installation(pin, null);
        var preview = service.previewInstallation(target, request);
        service.install(target, reviewed(request, preview.fingerprint()));
        assertThat(service.inventory(target, null, null).obligations()).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isTrue());
        assertThat(service.inventory(target, null, policyRevision).installations()).isEmpty();
        assertThat(service.inventory(target, null, policyRevision).obligations()).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isFalse());
    }

    @Test void centralTargetsAreReadableButNeverAcceptPublicationAndArchivedSourcesAreHidden() throws Exception {
        var central = RepositoryContext.centralRead("consumer", "draft", "alice");
        assertThat(service.sources(central)).hasSize(2);
        var readOnly = new ArchitectureBuildingBlockService.PublicationRequest(Context.of(central, null), metadata(),
                new Definition("one", "1", "One", "", List.of("local"), List.of(), Set.of()), null);
        assertCode(() -> service.previewPublication(central, readOnly), "READ_ONLY");
        publisher.setLifecycleState(RepositoryLifecycleState.ARCHIVED);
        assertThat(service.sources(target)).extracting(ArchitectureBuildingBlockService.SourceRepository::repositoryId)
                .containsExactly("consumer");
        assertCode(() -> service.catalogue(target, "publisher", "draft", pin.commit()), "NOT_FOUND");
    }

    @Test void catalogueExposesTheFrozenInterfaceCatalogueIdentityForCompatibleChoices() throws Exception {
        String uuid = "7b68b6f9-0173-4fdb-b7a4-9a1588aa215a";
        String annotated = ORIGINAL.replace("title: \"Existing public service\";",
                "title: \"Existing public service\";\n  x-catalogue-uuid: \"" + uuid + "\";");
        String dsl = new ArchitectureDslCommands().apply(annotated, new PublishBuildingBlock(definition("2"))).dsl();
        String commit = fixture.repositories.resolveRepository(source).commitDsl("draft", dsl, "alice", "Catalogue-backed interface");
        var catalogue = service.catalogue(target, "publisher", "draft", commit);
        assertThat(catalogue.blocks().getFirst().elements()).filteredOn(element -> element.id().equals("service"))
                .singleElement().satisfies(element -> assertThat(element.catalogueUuid()).isEqualTo(uuid));
    }

    private void targetOrganization() throws Exception {
        String dsl = fixture.service.readSource(target, null, null).dsl() + """
                organization office {
                  title: "Office";
                }
                """;
        dsl = com.taxonomy.dsl.planning.ArchitectureBrief.store(dsl, Map.of("objective", "Review graph reuse", "targetOrganizationId", "office"));
        fixture.repositories.resolveRepository(target).commitDsl("draft", dsl, "alice", "Select target organization");
    }

    private void applyPolicy(Policy mode) throws Exception {
        var request = new ArchitectureBuildingBlockService.PolicyRequest(fixture.service.read(target, null).context(), metadata(),
                "office", "publisher", "case-service", mode, null);
        var preview = service.previewPolicy(target, request);
        var accepted = service.setPolicy(target, new ArchitectureBuildingBlockService.PolicyRequest(request.context(), request.metadata(),
                request.organizationId(), request.sourceRepositoryId(), request.blockId(), request.mode(), preview.fingerprint()));
        assertThat(accepted.accepted().replayed()).isFalse();
    }

    private ArchitectureBuildingBlockService.InstallationRequest installation(SourcePin sourcePin, String fingerprint) throws Exception {
        return new ArchitectureBuildingBlockService.InstallationRequest(fixture.service.read(target, null).context(), metadata(),
                sourcePin, "procurement", Map.of("service", "local"), fingerprint);
    }
    private static ArchitectureBuildingBlockService.InstallationRequest reviewed(
            ArchitectureBuildingBlockService.InstallationRequest request, String fingerprint) {
        return new ArchitectureBuildingBlockService.InstallationRequest(request.context(), request.metadata(), request.source(),
                request.instanceId(), request.interfaceBindings(), fingerprint);
    }
    private static Definition definition(String version) {
        return new Definition("case-service", version, "Case service", "Reviewed reusable structure",
                List.of("cap", "service"), List.of(new RelationKey("service", "FULFILLS", "cap")), Set.of("service"));
    }
    private static Metadata metadata() {
        return new Metadata(UUID.randomUUID().toString(), UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "Reuse the reviewed publication with explicit local binding");
    }
    private static SystemRepository repository(String id, String name) {
        var repository = new SystemRepository();
        repository.setRepositoryId(id); repository.setDisplayName(name); repository.setDefaultBranch("draft");
        repository.setLifecycleState(RepositoryLifecycleState.ACTIVE);
        return repository;
    }
    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable operation, String code) {
        assertThatThrownBy(operation).isInstanceOfSatisfying(CommandProblem.class, problem -> assertThat(problem.code()).isEqualTo(code));
    }
}
