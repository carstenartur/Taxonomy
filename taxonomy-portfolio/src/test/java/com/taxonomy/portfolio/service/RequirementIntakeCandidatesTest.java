package com.taxonomy.portfolio.service;

import com.taxonomy.portfolio.dto.RequirementIntakeDtos.*;
import com.taxonomy.portfolio.model.ArchitectureProject;
import com.taxonomy.portfolio.repository.*;
import com.taxonomy.workspace.model.RepositoryLifecycleState;
import com.taxonomy.workspace.model.SystemRepository;
import com.taxonomy.workspace.model.UserWorkspace;
import com.taxonomy.workspace.repository.*;
import com.taxonomy.workspace.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RequirementIntakeCandidatesTest {
    private static final String HEAD = "a".repeat(40);
    private static final String NEXT_HEAD = "b".repeat(40);
    private static final String CANONICAL_REQUIREMENT = """
            requirement CONTROL {
              title: "Control";
              text: "Stop the pump";
              x-version: "3";
              x-content-hash: "untrusted-imported-hash";
            }
            """;
    private final ArchitectureProjectRepository projects=mock(ArchitectureProjectRepository.class);
    private final ProjectRequirementRepository requirements=mock(ProjectRequirementRepository.class);
    private final ProjectPortfolioService portfolio=mock(ProjectPortfolioService.class);
    private final SystemRepositoryRepository repositories=mock(SystemRepositoryRepository.class);
    private final RepositoryMembershipService membership=mock(RepositoryMembershipService.class);
    private final UserWorkspaceRepository workspaces=mock(UserWorkspaceRepository.class);
    private final WorkspacePortfolioDocumentPort documents=mock(WorkspacePortfolioDocumentPort.class);
    @SuppressWarnings("unchecked") private final ObjectProvider<RequirementIntakePolicy> policies=mock(ObjectProvider.class);
    private final RequirementIntakeCandidates candidates=new RequirementIntakeCandidates(
            projects,requirements,portfolio,new WorkspaceSourceDiscoveryService(repositories,membership,workspaces),documents,policies);

    @Test void canonicalCatalogueSizedDocumentRetainsItsRequirementEvidence() throws Exception {
        readable("#"+"x".repeat(1_500_000)+"\n"+CANONICAL_REQUIREMENT);
        var result=candidates.discover(frozen(),"alice");
        assertThat(result.coverage().truncated()).isFalse();
        assertThat(result.candidates()).anySatisfy(candidate->{
            assertThat(candidate.kind()).isEqualTo("ARCHITECTURE_REQUIREMENT");
            assertThat(candidate.text()).isEqualTo("Stop the pump");
            assertThat(candidate.projectId()).isNull();
        });
    }

    @Test void oversizedCanonicalDocumentIsPartialRatherThanEvidenceOfNoMatch() throws Exception {
        readable("#"+"x".repeat(4_100_000)+"\n"+CANONICAL_REQUIREMENT);
        var result=candidates.discover(frozen(),"alice");
        assertThat(result.coverage().truncated()).isTrue();
        assertThat(result.candidates()).noneMatch(candidate->candidate.kind().equals("ARCHITECTURE_REQUIREMENT"));
        assertThat(result.searchScope().repositories()).containsExactly(
                new SearchedRepository("repo", "draft", "Control architecture", HEAD, false));
    }

    @Test void revokedRepositoryReadNeverOpensItsDocument() {
        when(repositories.findByRepositoryId("repo")).thenReturn(Optional.empty());
        assertThatThrownBy(()->candidates.discover(frozen(),"alice")).isInstanceOf(PortfolioException.class);
        verifyNoInteractions(documents);
    }

    @Test void canonicalCandidateResponsePreservesCommitVersionAndActualTextHash() throws Exception {
        readable(CANONICAL_REQUIREMENT);
        var candidate=candidates.discover(frozen(),"alice").candidates().stream()
                .filter(value->value.kind().equals("ARCHITECTURE_REQUIREMENT")).findFirst().orElseThrow();
        var json=new ObjectMapper().valueToTree(candidate.assessed(Classification.CHANGE,"Different control",List.of("Stop the pump")));
        assertThat(json.path("sourceCommit").asText()).isEqualTo(HEAD);
        assertThat(json.path("sourceVersion").asText()).isEqualTo("3");
        assertThat(json.path("sourceObjectId").asText()).isEqualTo("CONTROL");
        assertThat(candidate.contentHash()).isEqualTo(RequirementIntakeService.inputHash("Stop the pump"));
        assertThat(candidate.requirementVersionId()).isNull();
    }

    @Test void architectureDiscoveryPreservesDirectedIdentityAndOmitsAmbiguousOrUnapprovedObjects() throws Exception {
        readable("""
                element pump type CoreService {
                  title: "Pump";
                  description: "Provides water pressure";
                }
                element station type CoreService {
                  title: "Station";
                }
                element duplicate type CoreService {
                  title: "First definition";
                }
                element duplicate type CoreService {
                  title: "Second definition";
                }
                relation pump DEPENDS_ON station {
                  status: accepted;
                  provenance: "Pump pressure depends on the station";
                }
                relation station DEPENDS_ON pump {
                  status: proposed;
                }
                relation pump DEPENDS_ON duplicate {
                  status: accepted;
                }
                """);
        var result = candidates.discover(frozen(), "alice");
        assertThat(result.coverage().truncated()).isTrue();
        assertThat(result.candidates()).filteredOn(candidate -> "ARCHITECTURE_ELEMENT".equals(candidate.kind()))
                .extracting(Candidate::sourceObjectId).containsExactly("pump", "station");
        assertThat(result.candidates()).filteredOn(candidate -> "ARCHITECTURE_RELATION".equals(candidate.kind()))
                .singleElement().satisfies(candidate -> {
                    assertThat(candidate.id()).isEqualTo("architecture-relation:repo:pump DEPENDS_ON station");
                    assertThat(candidate.sourceObjectId()).isEqualTo("pump DEPENDS_ON station");
                    assertThat(candidate.text()).contains("Pump pressure depends on the station");
                    assertThat(candidate.sourceCommit()).isEqualTo(HEAD);
                    assertThat(candidate.actions()).containsExactly("VIEW");
                });
    }

    @Test void scopeAndCandidateEvidenceDistinguishSameNamedServicesAndReversedRelations() throws Exception {
        readable("""
                organization harbor {
                  title: "Harbor operations";
                }
                organization inland {
                  title: "Inland operations";
                }
                element harbor-dispatch type CoreService {
                  title: "Dispatch service";
                  x-responsible-organization-id: "harbor";
                }
                element inland-dispatch type CoreService {
                  title: "Dispatch service";
                  x-responsible-organization-id: "inland";
                }
                relation harbor-dispatch DEPENDS_ON inland-dispatch {
                  status: accepted;
                  provenance: "Harbor dispatch receives inland schedules.";
                }
                relation inland-dispatch DEPENDS_ON harbor-dispatch {
                  status: accepted;
                  provenance: "Inland dispatch receives harbor status.";
                }
                """);
        var response = reviewCentral(() -> { });
        assertThat(response.searchScope()).isEqualTo(new SearchScope(null, List.of(
                new SearchedRepository("repo", "draft", "Control architecture", HEAD, true))));
        var harbor = new OrganizationRef("harbor", "Harbor operations");
        var inland = new OrganizationRef("inland", "Inland operations");
        assertThat(response.candidates()).filteredOn(candidate -> "ARCHITECTURE_ELEMENT".equals(candidate.kind()))
                .satisfiesExactly(first -> {
                    assertThat(first.title()).isEqualTo("Dispatch service");
                    assertThat(first.sourceObjectId()).isEqualTo("harbor-dispatch");
                    assertThat(first.organization()).isEqualTo(harbor);
                    assertThat(first.contentHash()).isEqualTo(RequirementIntakeService.inputHash("Dispatch service"));
                }, second -> {
                    assertThat(second.title()).isEqualTo("Dispatch service");
                    assertThat(second.sourceObjectId()).isEqualTo("inland-dispatch");
                    assertThat(second.organization()).isEqualTo(inland);
                });
        var source = new RelationEndpoint("harbor-dispatch", "Dispatch service", harbor);
        var target = new RelationEndpoint("inland-dispatch", "Dispatch service", inland);
        assertThat(response.candidates()).filteredOn(candidate -> "ARCHITECTURE_RELATION".equals(candidate.kind()))
                .satisfiesExactly(first -> {
                    assertThat(first.sourceObjectId()).isEqualTo("harbor-dispatch DEPENDS_ON inland-dispatch");
                    assertThat(first.relation()).isEqualTo(new DirectedRelation(source, "DEPENDS_ON", target,
                            "Harbor dispatch receives inland schedules."));
                    var assessed = first.assessed(Classification.ADDITION, "Uses the same schedules", List.of());
                    assertThat(assessed.relation()).isEqualTo(first.relation());
                    assertThat(assessed.sourceCommit()).isEqualTo(HEAD);
                }, second -> {
                    assertThat(second.sourceObjectId()).isEqualTo("inland-dispatch DEPENDS_ON harbor-dispatch");
                    assertThat(second.relation()).isEqualTo(new DirectedRelation(target, "DEPENDS_ON", source,
                            "Inland dispatch receives harbor status."));
                });
    }

    @Test void globalSearchReceiptExcludesUnreadableRepositoryNamesAndNeverReadsTheirModels() throws Exception {
        var document = readable(CANONICAL_REQUIREMENT);
        var visible = repositories.findByRepositoryId("repo").orElseThrow();
        visible.setDisplayName("Visible architecture");
        var hidden = new SystemRepository();
        hidden.setRepositoryId("hidden");
        hidden.setDisplayName("Restricted architecture");
        when(repositories.findByLifecycleStateOrderByDisplayNameAsc(eq(RepositoryLifecycleState.ACTIVE), any()))
                .thenReturn(new SliceImpl<>(List.of(visible, hidden)));
        when(projects.findByScopeKeyOrderByUpdatedAtDesc(anyString(), any())).thenReturn(new SliceImpl<>(List.of()));
        when(requirements.findIntakeRows(anyString(), isNull(), any())).thenReturn(new SliceImpl<>(List.of()));
        var context = new WorkspaceContext("alice", null, "draft", "repo");
        var matcher = mock(RequirementIntakeMatcher.class);
        when(matcher.review(anyString(), anyList(), any(), any())).thenAnswer(call ->
                new RequirementIntakeMatcher.Result(Status.UNAVAILABLE, "PROVIDER_NOT_CONFIGURED", null, call.getArgument(1)));
        var response = new RequirementIntakeService(candidates, matcher)
                .review(new Request(null, null, "Incoming text", null), "alice", context);

        assertThat(response.searchScope()).isEqualTo(new SearchScope(null, List.of(
                new SearchedRepository("repo", "draft", "Visible architecture", HEAD, true))));
        assertThat(response.candidates()).extracting(Candidate::repositoryId).containsOnly("repo");
        verify(documents, never()).resolveRepository(new WorkspaceContext("alice", null, "draft", "hidden"));
        verify(document).getDslAtCommit(HEAD);
    }

    @Test void globalScopeRetainsEligibleProjectsEvenWhenRequirementsFillEveryCandidateSlot() throws Exception {
        readable(null);
        var context = new WorkspaceContext("alice", null, "draft", "repo");
        var first = project(1L, "ONE", "Project one");
        var empty = project(2L, "TWO", "Project two");
        var restricted = project(3L, "PRIVATE", "Restricted project");
        var policy = mock(RequirementIntakePolicy.class);
        when(policy.allowsProviderReview(anyLong(), eq("alice"), eq(context))).thenAnswer(call -> !Long.valueOf(3).equals(call.getArgument(0)));
        when(policies.orderedStream()).thenAnswer(call -> Stream.of(policy));
        when(projects.findByScopeKeyOrderByUpdatedAtDesc(anyString(), any())).thenReturn(new SliceImpl<>(List.of(first, empty, restricted)));
        when(repositories.findByLifecycleStateOrderByDisplayNameAsc(any(), any())).thenReturn(new SliceImpl<>(List.of()));
        var rows = java.util.stream.LongStream.rangeClosed(1, 32).mapToObj(id -> {
            var row = mock(ProjectRequirementReadRow.class);
            when(row.id()).thenReturn(id); when(row.projectId()).thenReturn(1L);
            when(row.versionId()).thenReturn(id); when(row.text()).thenReturn("Requirement " + id);
            return row;
        }).toList();
        when(requirements.findIntakeRows(anyString(), isNull(), any())).thenReturn(new SliceImpl<>(rows));

        var captured = candidates.discover(candidates.freeze(null, "alice", context), "alice");
        assertThat(captured.candidates()).hasSize(32).extracting(Candidate::kind).containsOnly("REQUIREMENT");
        assertThat(captured.coverage().truncated()).isTrue();
        assertThat(captured.searchScope().projects()).containsExactly(
                new SearchedProject(1L, "ONE", "Project one"), new SearchedProject(2L, "TWO", "Project two"));

        when(projects.findByScopeKeyAndIdIn(anyString(), eq(List.of(1L, 2L)))).thenReturn(captured.searchScope().projects());
        when(policy.allowsProviderReview(2L, "alice", context)).thenReturn(false);
        assertThatThrownBy(() -> candidates.recheck(captured, "alice", context))
                .isInstanceOfSatisfying(PortfolioException.class, error -> assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.CONFLICT));
    }

    @Test void fullPagePreservesLateDuplicateAndMatchingArchitectureWithinAuthorizedScope() throws Exception {
        String input = "Notfallpostfach entsperren";
        String hash = RequirementIntakeService.inputHash(input);
        var context = new WorkspaceContext("alice", null, "draft", "repo");
        String scope = PortfolioScope.key("alice", context);
        var page = PageRequest.of(0, 32);
        String distractors = java.util.stream.IntStream.range(0, 35)
                .mapToObj(index -> """
                        element other-%d type CoreService {
                          title: "Booking";
                        }
                        relation other-%d DEPENDS_ON identity {
                          status: accepted;
                        }
                        """.formatted(index, index)).collect(java.util.stream.Collectors.joining());
        readable(distractors + """
                element identity type CoreService {
                  title: "Identity";
                }
                element mailbox type CoreService {
                  title: "Notfallpostfach";
                }
                relation mailbox DEPENDS_ON identity {
                  status: accepted;
                }
                """);
        var repo = repositories.findByRepositoryId("repo").orElseThrow();
        repo.setDisplayName("Visible architecture");
        when(repositories.findByLifecycleStateOrderByDisplayNameAsc(any(), any())).thenReturn(new SliceImpl<>(List.of(repo)));
        var visible = project(1L, "OPEN", "Visible");
        var restricted = project(2L, "DENIED", "Private");
        when(projects.findByScopeKeyOrderByUpdatedAtDesc(scope, page)).thenReturn(new SliceImpl<>(List.of(visible, restricted)));
        when(projects.findByScopeKeyAndIdIn(scope, List.of(1L))).thenReturn(List.of(new SearchedProject(1L, "OPEN", "Visible")));
        when(policies.orderedStream()).thenAnswer(call -> Stream.of((RequirementIntakePolicy) (id, actor, ctx) -> id == 1L));
        var rows = java.util.stream.LongStream.rangeClosed(1, 34).mapToObj(id -> {
            String text = id < 33 ? "Other " + id : input;
            var row = mock(ProjectRequirementReadRow.class);
            when(row.id()).thenReturn(id); when(row.projectId()).thenReturn(id == 34 ? 2L : 1L);
            when(row.versionId()).thenReturn(id); when(row.text()).thenReturn(text);
            when(row.contentHash()).thenReturn(RequirementIntakeService.inputHash(text));
            return row;
        }).toList();
        when(requirements.findIntakeRows(scope, null, page)).thenReturn(new SliceImpl<>(rows.subList(0, 32), page, true));
        // Simulate an out-of-scope result as well. The candidate boundary must reject it.
        when(requirements.findPriorityIntakeRows(scope, List.of(1L), hash, "notfallpostfach", page))
                .thenReturn(rows.subList(32, 34));
        when(requirements.findReadRowByIdAndProjectIdAndScopeKey(anyLong(), eq(1L), eq(scope)))
                .thenAnswer(call -> Optional.of(rows.get(call.<Long>getArgument(0).intValue() - 1)));
        var matcher = mock(RequirementIntakeMatcher.class);
        when(matcher.review(eq(input), anyList(), any(), any())).thenAnswer(call -> {
            List<Candidate> evidence = call.getArgument(1);
            assertThat(evidence).hasSize(32).extracting(Candidate::id)
                    .contains("requirement:33").doesNotContain("requirement:34", "project:2");
            call.<Runnable>getArgument(3).run();
            return new RequirementIntakeMatcher.Result(Status.COMPLETE, null, "fixture", evidence);
        });
        var response = new RequirementIntakeService(candidates, matcher)
                .review(new Request(null, null, input, null), "alice", context);
        assertThat(response.status()).isEqualTo(Status.PARTIAL);
        assertThat(response.candidates().getFirst().classification()).isEqualTo(Classification.DUPLICATE);
        assertThat(response.candidates()).extracting(Candidate::sourceObjectId)
                .contains("mailbox", "mailbox DEPENDS_ON identity");
        verify(requirements).findPriorityIntakeRows(scope, List.of(1L), hash, "notfallpostfach", page);
        verify(requirements, never()).findReadRowByIdAndProjectIdAndScopeKey(anyLong(), eq(2L), anyString());
    }

    @Test void selectedProjectSearchReceiptDoesNotDiscoverCentralRepositories() {
        var setup = privateWorkspace();
        var response = setup.service().review(new Request(7L, null, "Incoming text", null), "alice", setup.context());
        assertThat(response.searchScope()).isEqualTo(new SearchScope(7L, List.of()));
        assertThat(response.candidates()).extracting(Candidate::requirementVersionId).containsExactly(12L);
        verify(repositories, never()).findByLifecycleStateOrderByDisplayNameAsc(any(), any());
        verifyNoInteractions(documents);
    }

    @Test void architectureEvidenceDoesNotDisplaceExistingCandidatesOrCrowdOutAllRelations() throws Exception {
        String elements = java.util.stream.IntStream.range(0, 35)
                .mapToObj(index -> "element service-" + index + " type CoreService {\n  title: \"Service\";\n}\n")
                .collect(java.util.stream.Collectors.joining());
        readable(CANONICAL_REQUIREMENT + elements + """
                relation service-0 DEPENDS_ON service-34 {
                  status: accepted;
                }
                """);
        var result = candidates.discover(frozen(), "alice");
        assertThat(result.coverage()).isEqualTo(new Coverage(38, 32, true));
        assertThat(result.candidates().subList(0, 3)).extracting(Candidate::kind)
                .containsExactly("ARCHITECTURE_REQUIREMENT", "ARCHITECTURE", "ARCHITECTURE_ELEMENT");
        assertThat(result.candidates()).anyMatch(candidate -> "service-0 DEPENDS_ON service-34".equals(candidate.sourceObjectId()));
    }

    @Test void centralAdvanceDuringProviderCannotReturnCompleteAdviceForCurrentHead() throws Exception {
        var document=readable(CANONICAL_REQUIREMENT);
        assertThatThrownBy(()->reviewCentral(()->when(document.getHeadCommit("draft")).thenReturn(NEXT_HEAD)))
                .isInstanceOfSatisfying(PortfolioException.class,error->{
                    assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.CONFLICT);
                    assertThat(error.getCode()).isEqualTo("INTAKE_SOURCE_CHANGED");
                });
        verify(document,never()).getDslAtHead(anyString());
        verify(document,never()).getDslAtCommit(NEXT_HEAD);
    }

    @Test void unchangedCanonicalSourceCanReturnCompleteAdviceWithImmutableEvidence() throws Exception {
        readable(CANONICAL_REQUIREMENT);
        var response=reviewCentral(()->{});
        assertThat(response.status()).isEqualTo(Status.COMPLETE);
        assertThat(response.candidates()).filteredOn(candidate->candidate.kind().equals("ARCHITECTURE_REQUIREMENT"))
                .singleElement().satisfies(candidate->{
                    assertThat(candidate.sourceCommit()).isEqualTo(HEAD);
                    assertThat(candidate.sourceVersion()).isEqualTo("3");
                    assertThat(candidate.contentHash()).isEqualTo(RequirementIntakeService.inputHash("Stop the pump"));
                });
    }

    @Test void initiallyEmptyCentralBranchIsAlsoRecheckedAfterProviderWork() throws Exception {
        var document=readable(null);
        when(document.getHeadCommit("draft")).thenReturn(null);
        assertThatThrownBy(()->reviewCentral(()->when(document.getHeadCommit("draft")).thenReturn(NEXT_HEAD)))
                .isInstanceOfSatisfying(PortfolioException.class,error->assertThat(error.getCode()).isEqualTo("INTAKE_SOURCE_CHANGED"));
    }

    @Test void unavailableCentralHeadAfterProviderIsNotACompleteNoMatch() throws Exception {
        var document=readable(CANONICAL_REQUIREMENT);
        assertThatThrownBy(()->reviewCentral(()->when(document.getHeadCommit("draft")).thenThrow(new java.io.IOException("Offline"))))
                .isInstanceOfSatisfying(PortfolioException.class,error->{
                    assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.UNAVAILABLE);
                    assertThat(error.getCode()).isEqualTo("INTAKE_SOURCE_UNAVAILABLE");
                });
    }

    @Test void sourceAuthorityIsRecheckedAfterItsHeadRead() throws Exception {
        var document=readable(CANONICAL_REQUIREMENT);
        assertThatThrownBy(()->reviewCentral(()->when(document.getHeadCommit("draft")).thenAnswer(call->{
            when(membership.canRead(any(),eq("alice"))).thenReturn(false);
            return HEAD;
        }))).isInstanceOfSatisfying(PortfolioException.class,error->assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND));
    }

    @Test void privateWorkspaceWithRevokedSourceMembershipNeverSendsCachedTextToProvider() {
        var setup=privateWorkspace();
        when(membership.canRead(setup.repository(),"alice")).thenReturn(false);
        assertThatThrownBy(()->setup.service().review(new Request(7L,null,"Incoming text",null),"alice",setup.context()))
                .isInstanceOfSatisfying(PortfolioException.class,error->assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND));
        verifyNoInteractions(setup.matcher(),requirements,portfolio);
    }

    @Test void privateWorkspaceWithArchivedSourceNeverSendsCachedTextToProvider() {
        var setup=privateWorkspace();
        setup.repository().setLifecycleState(RepositoryLifecycleState.ARCHIVED);
        assertThatThrownBy(()->setup.service().review(new Request(7L,null,"Incoming text",null),"alice",setup.context()))
                .isInstanceOfSatisfying(PortfolioException.class,error->assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND));
        verifyNoInteractions(setup.matcher(),requirements,portfolio);
    }

    @Test void selectedProjectProviderPermissionRevokedAfterCaptureStopsSubmission() {
        var setup = privateWorkspace();
        var policy = mock(RequirementIntakePolicy.class);
        when(policy.allowsProviderReview(7L, "alice", setup.context())).thenReturn(true, false);
        when(policies.orderedStream()).thenAnswer(call -> Stream.of(policy));
        assertThatThrownBy(() -> setup.service().review(new Request(7L, null, "Incoming text", null), "alice", setup.context()))
                .isInstanceOfSatisfying(PortfolioException.class, error -> assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.CONFLICT));
        verifyNoInteractions(setup.matcher());
    }

    @Test void sourceRevocationAfterCaptureStillStopsBeforeProviderSubmission() {
        var setup=privateWorkspace();
        var guarded=spy(candidates);
        doAnswer(call->{
            var captured=call.callRealMethod();
            when(membership.canRead(setup.repository(),"alice")).thenReturn(false);
            return captured;
        }).when(guarded).discover(any(),eq("alice"));
        var service=new RequirementIntakeService(guarded,setup.matcher());
        assertThatThrownBy(()->service.review(new Request(7L,null,"Incoming text",null),"alice",setup.context()))
                .isInstanceOfSatisfying(PortfolioException.class,error->assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND));
        verifyNoInteractions(setup.matcher());
    }

    @Test void sourceMembershipRevokedDuringProviderWorkPreventsDisclosure() {
        var setup=privateWorkspace();
        when(setup.matcher().review(anyString(),anyList(),any(),any())).thenAnswer(call->{
            List<Candidate> evidence=call.getArgument(1);
            assertThat(evidence).singleElement().satisfies(candidate->assertThat(candidate.text()).isEqualTo("Stored text"));
            when(membership.canRead(setup.repository(),"alice")).thenReturn(false);
            return new RequirementIntakeMatcher.Result(Status.COMPLETE,null,"fixture",call.getArgument(1));
        });
        assertThatThrownBy(()->setup.service().review(new Request(7L,null,"Incoming text",null),"alice",setup.context()))
                .isInstanceOfSatisfying(PortfolioException.class,error->assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND));
        verify(setup.matcher()).review(anyString(),anyList(),any(),any());
    }

    @Test void sourceArchivedDuringProviderWorkPreventsDisclosure() {
        var setup=privateWorkspace();
        when(setup.matcher().review(anyString(),anyList(),any(),any())).thenAnswer(call->{
            setup.repository().setLifecycleState(RepositoryLifecycleState.ARCHIVED);
            return new RequirementIntakeMatcher.Result(Status.COMPLETE,null,"fixture",call.getArgument(1));
        });
        assertThatThrownBy(()->setup.service().review(new Request(7L,null,"Incoming text",null),"alice",setup.context()))
                .isInstanceOfSatisfying(PortfolioException.class,error->assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND));
        verify(setup.matcher()).review(anyString(),anyList(),any(),any());
    }

    private static ArchitectureProject project(long id, String key, String title) {
        var project = mock(ArchitectureProject.class);
        when(project.getId()).thenReturn(id);
        when(project.getProjectKey()).thenReturn(key);
        when(project.getTitle()).thenReturn(title);
        return project;
    }

    private WorkspacePortfolioDocumentPort.DocumentHandle readable(String dsl) throws Exception {
        var repository=new SystemRepository();repository.setRepositoryId("repo");
        when(repositories.findByRepositoryId("repo")).thenReturn(Optional.of(repository));
        when(membership.canRead(repository,"alice")).thenReturn(true);
        var document=mock(WorkspacePortfolioDocumentPort.DocumentHandle.class);
        when(documents.resolveRepository(any())).thenReturn(document);
        when(document.getHeadCommit("draft")).thenReturn(HEAD);
        when(document.getDslAtCommit(HEAD)).thenReturn(dsl);
        return document;
    }

    @FunctionalInterface private interface ProviderAction { void run() throws Exception; }
    private Response reviewCentral(ProviderAction providerAction) {
        var context=new WorkspaceContext("alice",null,"draft","repo");
        var guarded=spy(candidates);
        doReturn(frozen()).when(guarded).freeze(null,"alice",context);
        var matcher=mock(RequirementIntakeMatcher.class);
        when(matcher.review(anyString(),anyList(),any(),any())).thenAnswer(call->{
            providerAction.run();
            return new RequirementIntakeMatcher.Result(Status.COMPLETE,null,"fixture",call.getArgument(1));
        });
        return new RequirementIntakeService(guarded,matcher).review(new Request(null,null,"Incoming text",null),"alice",context);
    }

    private record PrivateSetup(SystemRepository repository,WorkspaceContext context,
                                RequirementIntakeMatcher matcher,RequirementIntakeService service) { }
    private PrivateSetup privateWorkspace() {
        var repository=new SystemRepository();repository.setRepositoryId("repo");
        when(repositories.findByRepositoryId("repo")).thenReturn(Optional.of(repository));
        when(membership.canRead(repository,"alice")).thenReturn(true);
        var context=new WorkspaceContext("alice","work","draft","repo");
        var workspace=new UserWorkspace();workspace.setWorkspaceId("work");workspace.setUsername("alice");
        workspace.setSourceRepositoryId("repo");workspace.setCurrentBranch("draft");
        when(workspaces.findByWorkspaceId("work")).thenReturn(Optional.of(workspace));
        var project=mock(ArchitectureProject.class);when(project.getId()).thenReturn(7L);when(project.getProjectKey()).thenReturn("PUMP");
        when(portfolio.requireProject(7L,"alice",context)).thenReturn(project);
        when(policies.orderedStream()).thenAnswer(call->Stream.empty());
        var row=mock(ProjectRequirementReadRow.class);
        when(row.id()).thenReturn(2L);when(row.projectId()).thenReturn(7L);when(row.versionId()).thenReturn(12L);
        when(row.requirementKey()).thenReturn("STOP");when(row.title()).thenReturn("Stop pump");when(row.text()).thenReturn("Stored text");
        when(row.contentHash()).thenReturn(RequirementIntakeService.inputHash("Stored text"));
        when(requirements.findIntakeRows(anyString(),eq(7L),any())).thenReturn(new SliceImpl<>(List.of(row)));
        when(requirements.findReadRowByIdAndProjectIdAndScopeKey(eq(2L),eq(7L),anyString())).thenReturn(Optional.of(row));
        var matcher=mock(RequirementIntakeMatcher.class);
        when(matcher.review(anyString(),anyList(),any(),any())).thenAnswer(call->
                new RequirementIntakeMatcher.Result(Status.COMPLETE,null,"fixture",call.getArgument(1)));
        return new PrivateSetup(repository,context,matcher,new RequirementIntakeService(candidates,matcher));
    }
    private RequirementIntakeCandidates.Frozen frozen() {
        return new RequirementIntakeCandidates.Frozen(new Scope("repo",null,"__shared__","draft"),null,List.of(),
                List.of(new RequirementIntakeCandidates.Repository("repo","draft","Control architecture","Pump controls")),
                new Coverage(0,0,false),true);
    }
}
