package com.taxonomy.dsl.command;

import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;
import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.model.CatalogueReference;
import com.taxonomy.dsl.planning.ArchitectureBrief;
import org.junit.jupiter.api.Test;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;

class ArchitectureBuildingBlocksTest {
    private final ArchitectureDslCommands commands = new ArchitectureDslCommands();
    private static final String MODEL = """
            element system type System {
              title: "Archive system";
              description: "Existing deployment";
            }
            element component type Component {
              title: "Transfer handler";
              description: "Receives the package";
            }
            relation system CONTAINS component {
              status: accepted;
              provenance: "Reviewed design";
            }
            """;
    private static final String TARGET = """
            element destination type System {
              title: "Local archive";
              description: "Local operations";
            }
            element unrelated type Component {
              title: "Independent component";
            }
            """;
    private static final RelationKey EDGE = new RelationKey("system", "CONTAINS", "component");

    private Definition definition(String version) {
        return new Definition("archive-transfer", version, "Archive transfer", "Reusable receiver", List.of("system", "component"),
                List.of(EDGE), Set.of("system"));
    }

    private Published publication(String source, String version) {
        return ArchitectureBuildingBlocks.publication(commands.apply(source,
                new PublishBuildingBlock(definition(version))).dsl(), "archive-transfer", version);
    }

    private Published interfaceOnlyPublication(String source, String version) {
        var definition = new Definition("archive-transfer", version, "Archive interface", "", List.of("system"),
                List.of(), Set.of("system"));
        return ArchitectureBuildingBlocks.publication(commands.apply(source,
                new PublishBuildingBlock(definition)).dsl(), "archive-transfer", version);
    }

    private String requiredTarget(String target) {
        String source = target + "organization office {\n title: \"Office\";\n}\n";
        source = ArchitectureBrief.store(source, Map.of("objective", "Plan archive", "targetOrganizationId", "office"));
        return commands.apply(source,
                new SetBuildingBlockPolicy("office", "catalogue-repository", "archive-transfer", Policy.REQUIRE)).dsl();
    }

    private SourcePin pin(Published publication, char commit) {
        return new SourcePin("catalogue-repository", "released", String.valueOf(commit).repeat(40),
                publication.blockId(), publication.version(), publication.digest());
    }

    private AdoptBuildingBlock install(Published publication, SourcePin previous) {
        return new AdoptBuildingBlock("archive", pin(publication, previous == null ? 'a' : 'b'), publication,
                Map.of("system", "destination"), previous);
    }

    @Test void publishesAnImmutableFrozenGraphAndInstantiatesItWithAnExplicitInterface() {
        String publishedSource = commands.apply(MODEL, new PublishBuildingBlock(definition("1"))).dsl();
        assertThat(ArchitectureBuildingBlocks.publications(publishedSource)).hasSize(1);
        Published publication = ArchitectureBuildingBlocks.publication(publishedSource, "archive-transfer", "1");
        assertThat(publication.graphDsl()).contains("Transfer handler", "system CONTAINS component");
        assertThat(publication.digest()).matches("[0-9a-f]{64}");
        assertThat(ArchitectureBuildingBlocks.publication(publishedSource.replace("title: \"Transfer handler\";",
                "title: \"Changed later\";"), "archive-transfer", "1")).isEqualTo(publication);
        assertThat(commands.apply(publishedSource, new PublishBuildingBlock(definition("1"))).changes()).isEmpty();
        var after = commands.apply(TARGET, install(publication, null));
        Installation instance = ArchitectureBuildingBlocks.installations(after.dsl()).getFirst();
        assertThat(instance.source()).isEqualTo(pin(publication, 'a'));
        assertThat(instance.elementIds()).containsEntry("system", "destination");
        assertThat(instance.elementIds().get("component")).isNotEqualTo("component");
        assertThat(commands.model(after.dsl()).getElements()).hasSize(3);
        assertThat(commands.model(after.dsl()).getRelations()).singleElement().satisfies(edge -> {
            assertThat(edge.getStatus()).isEqualTo("proposed");
            assertThat(edge.getSourceId()).isEqualTo("destination");
            assertThat(edge.getTargetId()).isEqualTo(instance.elementIds().get("component"));
        });
        assertThat(commands.apply(after.dsl(), install(publication, null)).changes()).isEmpty();
        assertThat(commands.inverse(after.dsl(), TARGET, after.dsl()).dsl()).isEqualTo(TARGET);
    }

    @Test void refusesMissingBindingsForeignPinsAndRepublishingChangedContentUnderTheSameVersion() {
        Published publication = publication(MODEL, "1");
        assertCode(() -> commands.apply(TARGET, new AdoptBuildingBlock("archive", pin(publication, 'a'), publication,
                Map.of(), null)), "BLOCK_INTERFACE_BINDINGS");
        var wrong = new SourcePin("catalogue-repository", "released", "a".repeat(40), "archive-transfer", "1", "0".repeat(64));
        assertCode(() -> commands.apply(TARGET, new AdoptBuildingBlock("archive", wrong, publication,
                Map.of("system", "destination"), null)), "BLOCK_SOURCE_MISMATCH");
        String published = commands.apply(MODEL, new PublishBuildingBlock(definition("1"))).dsl();
        String changed = commands.apply(published, new UpdateArchitectureElement("component", null, Map.of("title", "Changed"))).dsl();
        assertCode(() -> commands.apply(changed, new PublishBuildingBlock(definition("1"))), "IMMUTABLE_BLOCK_VERSION");
    }

    @Test void aDifferentSourceCommitCannotRedefineTheVersionAlreadyInstalled() {
        Published original = publication(MODEL, "1");
        String installed = commands.apply(TARGET, install(original, null)).dsl();
        // A rewritten source repository may carry another internally valid publication.
        // The consumer must still protect the version/digest it has already adopted.
        Published redefined = publication(MODEL.replace("Transfer handler", "Different handler"), "1");
        assertCode(() -> commands.apply(installed, new AdoptBuildingBlock("archive", pin(redefined, 'b'), redefined,
                Map.of("system", "destination"), pin(original, 'a'))), "IMMUTABLE_BLOCK_VERSION");
    }

    @Test void theSameSelectedGraphHasOnePublicationIdentityRegardlessOfSelectionOrder() {
        String source = MODEL + """
                element backup type Component {
                  title: "Backup receiver";
                }
                relation system CONTAINS backup {
                  status: accepted;
                }
                """;
        var backup = new RelationKey("system", "CONTAINS", "backup");
        var first = new Definition("archive-transfer", "1", "Archive transfer", "Reusable receiver",
                List.of("system", "component", "backup"), List.of(EDGE, backup), Set.of("system"));
        var reordered = new Definition("archive-transfer", "1", "Archive transfer", "Reusable receiver",
                List.of("backup", "component", "system"), List.of(backup, EDGE), Set.of("system"));
        String published = commands.apply(source, new PublishBuildingBlock(first)).dsl();
        String equivalent = commands.apply(source, new PublishBuildingBlock(reordered)).dsl();
        assertThat(ArchitectureBuildingBlocks.publications(equivalent))
                .isEqualTo(ArchitectureBuildingBlocks.publications(published));
        assertThat(commands.apply(published, new PublishBuildingBlock(reordered)).changes()).isEmpty();
    }

    @Test void updatePreservesIdentitiesAndUnrelatedChangesWhileUsingTheExactPreviousPin() {
        Published first = publication(MODEL, "1");
        String original = commands.apply(TARGET, install(first, null)).dsl();
        String unrelated = commands.apply(original, new UpdateArchitectureElement("unrelated", null, Map.of("title", "My edit"))).dsl();
        String beforeId = ArchitectureBuildingBlocks.installations(unrelated).getFirst().elementIds().get("component");
        Published second = publication(MODEL.replace("Transfer handler", "Verified transfer handler"), "2");
        var update = commands.apply(unrelated, install(second, pin(first, 'a')));
        assertThat(update.dsl()).contains("Verified transfer handler", "My edit");
        assertThat(ArchitectureBuildingBlocks.installations(update.dsl()).getFirst().elementIds().get("component")).isEqualTo(beforeId);
        assertThat(commands.inverse(update.dsl(), unrelated, update.dsl()).dsl()).isEqualTo(unrelated);
        assertCode(() -> commands.apply(original, install(second, null)), "BLOCK_PREVIOUS_VERSION");
    }

    @Test void updateReportsEditedMembersInsteadOfOverwritingTheirAuthoredContent() {
        Published first = publication(MODEL, "1");
        String installed = commands.apply(TARGET, install(first, null)).dsl();
        String id = ArchitectureBuildingBlocks.installations(installed).getFirst().elementIds().get("component");
        String edited = commands.apply(installed, new UpdateArchitectureElement(id, null, Map.of("description", "Local decision"))).dsl();
        Published second = publication(MODEL.replace("Transfer handler", "New handler"), "2");
        assertThatThrownBy(() -> commands.apply(edited, install(second, pin(first, 'a'))))
                .isInstanceOfSatisfying(ArchitectureDslCommands.CommandProblem.class, problem -> {
                    assertThat(problem.code()).isEqualTo("BLOCK_LOCAL_CONFLICT");
                    assertThat(problem.dependencies()).contains("element:" + id);
                });
    }

    @Test void anUpdatePreservesExchangeMetadataOnTheExistingInstanceView() {
        Published first = publication(MODEL, "1");
        String original = commands.apply(TARGET, install(first, null)).dsl();
        String viewId = ArchitectureBuildingBlocks.instanceViewId("archive");
        String exchanged = commands.apply(original, new SetExchangeProperties("view", viewId,
                Map.of("x-exchange-tool-id", "shared-archive-view"))).dsl();
        Published second = publication(MODEL.replace("Transfer handler", "Verified transfer handler"), "2");
        String updated = commands.apply(exchanged, install(second, pin(first, 'a'))).dsl();
        assertThat(ArchitectureSemanticPatch.index(updated).get("view:" + viewId).property("x-exchange-tool-id"))
                .isEqualTo("shared-archive-view");
        assertThat(ArchitectureBuildingBlocks.installations(updated).getFirst().source()).isEqualTo(pin(second, 'b'));
    }

    @Test void obsoleteMembersCanBeRemovedOnlyWhenNoExternalObjectDependsOnThem() {
        Published first = publication(MODEL, "1");
        String installed = commands.apply(TARGET, install(first, null)).dsl();
        String id = ArchitectureBuildingBlocks.installations(installed).getFirst().elementIds().get("component");
        var reduced = new Definition("archive-transfer", "2", "Archive transfer", "Interface only", List.of("system"), List.of(), Set.of("system"));
        Published second = ArchitectureBuildingBlocks.publication(commands.apply(MODEL, new PublishBuildingBlock(reduced)).dsl(), "archive-transfer", "2");
        var deleted = commands.apply(installed, install(second, pin(first, 'a'))).dsl();
        assertThat(commands.model(deleted).getElements()).extracting(e -> e.getId()).doesNotContain(id);
        String dependent = commands.apply(installed, new UpsertArchitectureView("manual-view", "My view", "", List.of(id), Map.of())).dsl();
        assertCode(() -> commands.apply(dependent, install(second, pin(first, 'a'))), "DEPENDENCIES_EXIST");
        assertCode(() -> commands.apply(installed, new DeleteArchitectureElement(id)), "DEPENDENCIES_EXIST");
        var relation = new RelationKey("destination", "CONTAINS", id);
        assertCode(() -> commands.apply(installed, new DeleteArchitectureRelation(relation)), "DEPENDENCIES_EXIST");
    }

    @Test void validatesDestinationProfileAndNeverReversesAnIllegalRelation() {
        Published general = publication(MODEL, "1");
        String strict = ArchitectureBrief.store(TARGET, Map.of("objective", "Prepare delivery"));
        strict = ArchitectureBrief.putReference(strict, "profile", Map.of("identifier", "FFFmLV", "edition", "2.0",
                "section", "3.2.6.1", "role", "binding", "scope", "architecture", "rule", AdmbwFffmlvProfile.ID));
        String destination = strict;
        assertCode(() -> commands.apply(destination, install(general, null)), "ARCHITECTURE_BRIEF_RULE");
        String valid = """
                element service type CoreService {
                  title: "Service";
                }
                element capability type Capability {
                  title: "Capability";
                }
                relation service FULFILLS capability {
                  status: accepted;
                }
                """;
        var def = new Definition("admbw-service", "1", "Service", "", List.of("service", "capability"),
                List.of(new RelationKey("service", "FULFILLS", "capability")), Set.of());
        Published allowed = ArchitectureBuildingBlocks.publication(commands.apply(valid, new PublishBuildingBlock(def)).dsl(), "admbw-service", "1");
        var result = commands.apply(destination, new AdoptBuildingBlock("service", pin(allowed, 'a'), allowed, Map.of(), null));
        assertThat(commands.model(result.dsl()).getRelations()).singleElement().satisfies(edge -> {
            assertThat(edge.getRelationType()).isEqualTo("FULFILLS");
            assertThat(edge.getStatus()).isEqualTo("proposed");
        });
    }

    @Test void interfaceBindingsMustPreserveThePublishedTypeAndCatalogueIdentity() {
        Published publication = publication(MODEL, "1");
        assertCode(() -> commands.apply(TARGET, new AdoptBuildingBlock("archive", pin(publication, 'a'), publication,
                Map.of("system", "unrelated"), null)), "BLOCK_INTERFACE_TYPE");
        String uuid = "7b68b6f9-0173-4fdb-b7a4-9a1588aa215a";
        String source = MODEL.replace("title: \"Archive system\";", "title: \"Archive system\";\n " + CatalogueReference.UUID_PROPERTY + ": \"" + uuid + "\";");
        Published pinned = publication(source, "1");
        assertCode(() -> commands.apply(TARGET, install(pinned, null)), "BLOCK_INTERFACE_IDENTITY");
    }

    @Test void rejectedSourceRelationshipsCannotBePromotedIntoReusableProposals() {
        assertCode(() -> publication(MODEL.replace("status: accepted", "status: rejected"), "1"), "BLOCK_REJECTED_RELATION");
    }

    @Test void aRequiredBlockWithLocallyChangedMembersIsPendingReview() {
        String source = TARGET + "organization office {\n title: \"Office\";\n}\n";
        source = ArchitectureBrief.store(source, Map.of("objective", "Plan archive", "targetOrganizationId", "office"));
        source = commands.apply(source, new SetBuildingBlockPolicy("office", "catalogue-repository", "archive-transfer", Policy.REQUIRE)).dsl();
        String installed = commands.apply(source, install(publication(MODEL, "1"), null)).dsl();
        String id = ArchitectureBuildingBlocks.installations(installed).getFirst().elementIds().get("component");
        String changed = commands.apply(installed, new UpdateArchitectureElement(id, null, Map.of("description", "Local variant requires review"))).dsl();
        assertThat(ArchitectureBuildingBlocks.obligations(changed)).singleElement().satisfies(required -> {
            assertThat(required.fulfilled()).isFalse();
            assertThat(required.instanceIds()).containsExactly("archive");
        });
    }

    @Test void aRequiredInterfaceOnlyBlockBecomesUnfulfilledWhenTheBoundTypeChanges() {
        Published first = interfaceOnlyPublication(MODEL, "1");
        String installed = commands.apply(requiredTarget(TARGET), install(first, null)).dsl();
        assertThat(ArchitectureBuildingBlocks.obligations(installed)).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isTrue());

        String changed = commands.apply(installed, new UpdateArchitectureElement("destination", "Capability", Map.of())).dsl();
        commands.validateReconciledSource(changed);
        assertThat(ArchitectureBuildingBlocks.obligations(changed)).singleElement().satisfies(required -> {
            assertThat(required.fulfilled()).isFalse();
            assertThat(required.instanceIds()).containsExactly("archive");
        });
    }

    @Test void aRequiredInterfaceOnlyBlockBecomesUnfulfilledWhenTheBoundCatalogueIdentityChanges() {
        String uuid = "7b68b6f9-0173-4fdb-b7a4-9a1588aa215a";
        String identity = CatalogueReference.UUID_PROPERTY + ": \"" + uuid + "\";";
        String source = MODEL.replace("title: \"Archive system\";", "title: \"Archive system\";\n " + identity);
        String target = TARGET.replace("title: \"Local archive\";", "title: \"Local archive\";\n " + identity);
        String installed = commands.apply(requiredTarget(target), install(interfaceOnlyPublication(source, "1"), null)).dsl();
        assertThat(ArchitectureBuildingBlocks.obligations(installed)).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isTrue());

        String changed = installed.replace(identity, CatalogueReference.UUID_PROPERTY + ": \"24b72c7c-d7f5-4e27-96db-549a7b3b0f3f\";");
        commands.validateReconciledSource(changed);
        assertThat(ArchitectureBuildingBlocks.obligations(changed)).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isFalse());
        Published first = interfaceOnlyPublication(source, "1");
        assertCode(() -> commands.apply(changed, install(first, null)), "BLOCK_LOCAL_CONFLICT");
    }

    @Test void catalogueInterfaceContractsRetainCaseInsensitiveUuidMatching() {
        String uuid = "7b68b6f9-0173-4fdb-b7a4-9a1588aa215a";
        String source = MODEL.replace("title: \"Archive system\";",
                "title: \"Archive system\";\n " + CatalogueReference.UUID_PROPERTY + ": \"" + uuid + "\";");
        String target = TARGET.replace("title: \"Local archive\";",
                "title: \"Local archive\";\n " + CatalogueReference.UUID_PROPERTY + ": \"7B68B6F9-0173-4FDB-B7A4-9A1588AA215A\";");
        Published first = interfaceOnlyPublication(source, "1");
        String installed = commands.apply(requiredTarget(target), install(first, null)).dsl();
        assertThat(ArchitectureBuildingBlocks.obligations(installed)).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isTrue());
        assertThat(commands.apply(installed, install(first, null)).changes()).isEmpty();
    }

    @Test void ambiguousCatalogueIdentitiesCannotSatisfyAnInstalledInterfaceContract() {
        String identity = CatalogueReference.UUID_PROPERTY + ": \"7b68b6f9-0173-4fdb-b7a4-9a1588aa215a\";";
        String source = MODEL.replace("title: \"Archive system\";", "title: \"Archive system\";\n " + identity);
        String target = TARGET.replace("title: \"Local archive\";", "title: \"Local archive\";\n " + identity);
        Published first = interfaceOnlyPublication(source, "1");
        String installed = commands.apply(requiredTarget(target), install(first, null)).dsl();
        String ambiguous = installed.replace(identity,
                identity + "\n  " + CatalogueReference.UUID_PROPERTY + ": \"24b72c7c-d7f5-4e27-96db-549a7b3b0f3f\";");
        commands.validateReconciledSource(ambiguous);
        assertThat(commands.model(ambiguous).getElements()).filteredOn(element -> "destination".equals(element.getId()))
                .singleElement().satisfies(element -> assertThat(element.getExtensions().get(CatalogueReference.UUID_PROPERTY))
                        .isEqualTo("24b72c7c-d7f5-4e27-96db-549a7b3b0f3f"));
        assertThat(ArchitectureBuildingBlocks.obligations(ambiguous)).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isFalse());
        assertCode(() -> commands.apply(ambiguous, install(first, null)), "BLOCK_LOCAL_CONFLICT");
    }

    @Test void interfacesWithoutAPublishedCatalogueIdentityDoNotPinTheTargetsIdentity() {
        String identity = CatalogueReference.UUID_PROPERTY + ": \"7b68b6f9-0173-4fdb-b7a4-9a1588aa215a\";";
        String target = TARGET.replace("title: \"Local archive\";", "title: \"Local archive\";\n " + identity);
        Published first = interfaceOnlyPublication(MODEL, "1");
        String installed = commands.apply(requiredTarget(target), install(first, null)).dsl();
        String changed = installed.replace(identity, CatalogueReference.UUID_PROPERTY + ": \"24b72c7c-d7f5-4e27-96db-549a7b3b0f3f\";");
        commands.validateReconciledSource(changed);
        assertThat(ArchitectureBuildingBlocks.obligations(changed)).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isTrue());
        assertThat(commands.apply(changed, install(first, null)).changes()).isEmpty();
    }

    @Test void repeatingAnInstallationCannotAcceptAnIncompatibleInterfaceBinding() {
        Published first = interfaceOnlyPublication(MODEL, "1");
        String installed = commands.apply(TARGET, install(first, null)).dsl();
        String changed = commands.apply(installed, new UpdateArchitectureElement("destination", "Capability", Map.of())).dsl();
        assertCode(() -> commands.apply(changed, install(first, null)), "BLOCK_LOCAL_CONFLICT");
    }

    @Test void anUpdateCannotConcealDriftByAdoptingANewlyCompatibleInterfaceType() {
        Published first = interfaceOnlyPublication(MODEL, "1");
        String installed = commands.apply(TARGET, install(first, null)).dsl();
        String changed = commands.apply(installed, new UpdateArchitectureElement("destination", "Capability", Map.of())).dsl();
        Published second = interfaceOnlyPublication("element system type Capability {\n title: \"Capability\";\n}\n", "2");
        assertThatThrownBy(() -> commands.apply(changed, install(second, pin(first, 'a'))))
                .isInstanceOfSatisfying(ArchitectureDslCommands.CommandProblem.class, problem -> {
                    assertThat(problem.code()).isEqualTo("BLOCK_LOCAL_CONFLICT");
                    assertThat(problem.dependencies()).containsExactly("element:destination");
                });
    }

    @Test void interfaceTitlesRemainLocallyOwnedAcrossRequirementChecksAndUpdates() {
        Published first = interfaceOnlyPublication(MODEL, "1");
        String installed = commands.apply(requiredTarget(TARGET), install(first, null)).dsl();
        String edited = commands.apply(installed, new UpdateArchitectureElement("destination", null,
                Map.of("title", "Locally chosen title", "description", "Local interface decision"))).dsl();
        assertThat(ArchitectureBuildingBlocks.obligations(edited)).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isTrue());
        assertThat(commands.apply(edited, install(first, null)).changes()).isEmpty();

        Published second = interfaceOnlyPublication(MODEL, "2");
        String updated = commands.apply(edited, install(second, pin(first, 'a'))).dsl();
        assertThat(ArchitectureSemanticPatch.index(updated).get("element:destination"))
                .satisfies(element -> {
                    assertThat(element.property("title")).isEqualTo("Locally chosen title");
                    assertThat(element.property("description")).isEqualTo("Local interface decision");
                    assertThat(element.property("x-block-instance")).isNull();
                });
        assertThat(ArchitectureBuildingBlocks.obligations(updated)).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isTrue());
    }

    @Test void legacyInterfaceInstallationsRemainReadableButRequireReviewBeforeFulfillmentOrUpdates() {
        Published first = interfaceOnlyPublication(MODEL, "1");
        String installed = commands.apply(requiredTarget(TARGET), install(first, null)).dsl();
        String legacy = withInterfaceContracts(installed, null);
        commands.validateReconciledSource(legacy);
        assertThat(ArchitectureBuildingBlocks.installations(legacy))
                .isEqualTo(ArchitectureBuildingBlocks.installations(installed));
        assertThat(ArchitectureBuildingBlocks.obligations(legacy)).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isFalse());
        Published second = interfaceOnlyPublication(MODEL, "2");
        for (var command : List.of(install(first, null), install(second, pin(first, 'a')))) {
            assertThatThrownBy(() -> commands.apply(legacy, command))
                    .isInstanceOfSatisfying(ArchitectureDslCommands.CommandProblem.class, problem -> {
                        assertThat(problem.code()).isEqualTo("BLOCK_LOCAL_CONFLICT");
                        assertThat(problem.getMessage()).contains("contracts were not recorded");
                        assertThat(problem.dependencies()).containsExactly("element:destination");
                    });
        }
    }

    @Test void importedInterfaceContractsMustCoverEveryBindingAndContainValidContractData() {
        Published first = interfaceOnlyPublication(MODEL, "1");
        String installed = commands.apply(TARGET, install(first, null)).dsl();
        for (String invalid : List.of("", "another=System", "system=System\nanother=System", "system=System *")) {
            String malformed = withInterfaceContracts(installed, invalid);
            assertCode(() -> commands.validateReconciledSource(malformed), "INVALID_BUILDING_BLOCK");
            assertCode(() -> ArchitectureBuildingBlocks.installations(malformed), "INVALID_BUILDING_BLOCK");
        }
    }

    @Test void legacyInstallationsWithoutInterfacesRemainEligibleForFulfillment() {
        var definition = new Definition("archive-transfer", "1", "Archive system", "", List.of("system"), List.of(), Set.of());
        Published publication = ArchitectureBuildingBlocks.publication(commands.apply(MODEL,
                new PublishBuildingBlock(definition)).dsl(), "archive-transfer", "1");
        var command = new AdoptBuildingBlock("archive", pin(publication, 'a'), publication, Map.of(), null);
        String installed = commands.apply(requiredTarget(TARGET), command).dsl();
        String legacy = withInterfaceContracts(installed, null);
        commands.validateReconciledSource(legacy);
        assertThat(ArchitectureBuildingBlocks.obligations(legacy)).singleElement()
                .satisfies(required -> assertThat(required.fulfilled()).isTrue());
        assertThat(commands.apply(legacy, command).changes()).isEmpty();
    }

    private String withInterfaceContracts(String source, String value) {
        var existing = ArchitectureSemanticPatch.index(source).get("view:block-instance-archive");
        var fields = ArchitectureBuildingBlocks.properties(existing);
        if (value == null) fields.remove("x-block-interface-contracts");
        else fields.put("x-block-interface-contracts", value);
        return ArchitectureSemanticPatch.replace(source, existing, ArchitectureBuildingBlocks.view(
                "block-instance-archive", existing.propertyValues("include"), fields));
    }

    @Test void excludingAnAlreadyInstalledBlockExposesTheConflictWithoutDeletingItsArchitecture() {
        String source = TARGET + "organization office {\n title: \"Office\";\n}\n";
        source = ArchitectureBrief.store(source, Map.of("objective", "Plan archive", "targetOrganizationId", "office"));
        var rule = new SetBuildingBlockPolicy("office", "catalogue-repository", "archive-transfer", Policy.EXCLUDE);
        String empty = commands.apply(source, rule).dsl();
        assertThat(ArchitectureBuildingBlocks.obligations(empty)).singleElement().satisfies(exclusion -> {
            assertThat(exclusion.policy().mode()).isEqualTo(Policy.EXCLUDE);
            assertThat(exclusion.fulfilled()).isTrue();
            assertThat(exclusion.instanceIds()).isEmpty();
        });
        Published first = publication(MODEL, "1");
        String installed = commands.apply(source, install(first, null)).dsl();
        String excluded = commands.apply(installed, rule).dsl();
        assertThat(ArchitectureBuildingBlocks.obligations(excluded)).singleElement().satisfies(exclusion -> {
            assertThat(exclusion.policy().mode()).isEqualTo(Policy.EXCLUDE);
            assertThat(exclusion.fulfilled()).isFalse();
            assertThat(exclusion.instanceIds()).containsExactly("archive");
        });
        assertThat(ArchitectureBuildingBlocks.installations(excluded)).isEqualTo(ArchitectureBuildingBlocks.installations(installed));
        assertThat(commands.model(excluded).getElements()).hasSameSizeAs(commands.model(installed).getElements());
        Published second = publication(MODEL, "2");
        assertCode(() -> commands.apply(excluded, install(second, pin(first, 'a'))), "BUILDING_BLOCK_EXCLUDED");
    }

    @Test void importedManifestsCannotIgnoreUnparsedPayloadOrChangeTheirDigest() {
        Published original = publication(MODEL, "1");
        assertCode(() -> new Published(original.blockId(), original.version(), original.title(), original.description(),
                original.graphDsl().replace("Receives the package", "Changed task"), original.interfaceElementIds(), original.digest()), "BLOCK_DIGEST_MISMATCH");
        String malformed = original.graphDsl() + "ignored unparsed content\n";
        String digest = ArchitectureBuildingBlocks.fingerprint(List.of(original.blockId(), original.version(), original.title(),
                original.description(), malformed, "system"));
        assertCode(() -> new Published(original.blockId(), original.version(), original.title(), original.description(),
                malformed, original.interfaceElementIds(), digest), "INVALID_BUILDING_BLOCK");
    }

    @Test void reusingAnExistingInterfaceEdgePreservesItsDecisionAndDetectsLaterChanges() {
        var firstDefinition = new Definition("archive-transfer", "1", "Archive transfer", "", List.of("system", "component"),
                List.of(EDGE), Set.of("system", "component"));
        Published first = ArchitectureBuildingBlocks.publication(commands.apply(MODEL, new PublishBuildingBlock(firstDefinition)).dsl(), "archive-transfer", "1");
        var bindings = Map.of("system", "system", "component", "component");
        var installation = new AdoptBuildingBlock("shared", pin(first, 'a'), first, bindings, null);
        String installed = commands.apply(MODEL, installation).dsl();
        assertThat(commands.model(installed).getRelations().getFirst().getStatus()).isEqualTo("accepted");
        var nextDefinition = new Definition("archive-transfer", "2", "Archive transfer", "Reviewed edition", List.of("system", "component"),
                List.of(EDGE), Set.of("system", "component"));
        Published next = ArchitectureBuildingBlocks.publication(commands.apply(MODEL, new PublishBuildingBlock(nextDefinition)).dsl(), "archive-transfer", "2");
        String changed = commands.apply(installed, new UpdateArchitectureRelation(EDGE, "rejected")).dsl();
        assertThatThrownBy(() -> commands.apply(changed, new AdoptBuildingBlock("shared", pin(next, 'b'), next, bindings, pin(first, 'a'))))
                .isInstanceOfSatisfying(ArchitectureDslCommands.CommandProblem.class,
                        problem -> assertThat(problem.dependencies()).contains("relation:" + EDGE.id()));
        String rejected = commands.apply(MODEL, new UpdateArchitectureRelation(EDGE, "rejected")).dsl();
        assertCode(() -> commands.apply(rejected, installation), "BLOCK_REJECTED_TARGET_RELATION");
    }

    @Test void organizationRulesResolveNearestAncestorsAndExposeUnsatisfiedRequiredBlocks() {
        String source = TARGET + """
                organization city {
                  title: "City";
                }
                organization office {
                  title: "Office";
                  parentId: "city";
                }
                organization sibling {
                  title: "Sibling";
                  parentId: "city";
                }
                """;
        source = ArchitectureBrief.store(source, Map.of("objective", "Plan archive", "targetOrganizationId", "office"));
        source = commands.apply(source, new SetBuildingBlockPolicy("city", "catalogue-repository", "archive-transfer", Policy.REQUIRE)).dsl();
        source = commands.apply(source, new SetBuildingBlockPolicy("sibling", "catalogue-repository", "archive-transfer", Policy.EXCLUDE)).dsl();
        assertThat(ArchitectureBuildingBlocks.policies(source)).containsExactly(new PolicyDecision("office", "city", "catalogue-repository", "archive-transfer", Policy.REQUIRE));
        assertThat(ArchitectureBuildingBlocks.obligations(source)).singleElement().satisfies(required -> assertThat(required.fulfilled()).isFalse());
        Published publication = publication(MODEL, "1");
        String installed = commands.apply(source, install(publication, null)).dsl();
        assertThat(ArchitectureBuildingBlocks.obligations(installed)).singleElement().satisfies(required -> {
            assertThat(required.fulfilled()).isTrue();
            assertThat(required.instanceIds()).containsExactly("archive");
        });
        String excluded = commands.apply(source, new SetBuildingBlockPolicy("office", "catalogue-repository", "archive-transfer", Policy.EXCLUDE)).dsl();
        assertCode(() -> commands.apply(excluded, install(publication, null)), "BUILDING_BLOCK_EXCLUDED");
        String inherited = commands.apply(excluded, new SetBuildingBlockPolicy("office", "catalogue-repository", "archive-transfer", null)).dsl();
        assertThat(ArchitectureBuildingBlocks.policies(inherited)).isEqualTo(ArchitectureBuildingBlocks.policies(source));
        String preferred = commands.apply(source, new SetBuildingBlockPolicy("office", "catalogue-repository", "archive-transfer", Policy.PREFER)).dsl();
        assertThat(ArchitectureBuildingBlocks.obligations(preferred)).isEmpty();
        assertThat(ArchitectureBuildingBlocks.policies(preferred).getFirst().mode()).isEqualTo(Policy.PREFER);
    }

    @Test void anExplicitlyEmptyParentEndsPolicyAncestryForTheRootAndItsDescendants() {
        String source = TARGET + """
                organization city {
                  title: "City";
                  parentId: "";
                }
                organization office {
                  title: "Office";
                  parentId: "city";
                }
                """;
        source = commands.apply(source,
                new SetBuildingBlockPolicy("city", "catalogue-repository", "archive-transfer", Policy.REQUIRE)).dsl();
        assertThat(commands.model(source).getOrganizations()).filteredOn(unit -> "city".equals(unit.id()))
                .singleElement().satisfies(unit -> assertThat(unit.parentId()).isNull());
        for (String target : List.of("city", "office")) {
            String scoped = ArchitectureBrief.store(source, Map.of("objective", "Plan archive", "targetOrganizationId", target));
            commands.validateReconciledSource(scoped);
            assertThat(ArchitectureBuildingBlocks.policies(scoped)).containsExactly(
                    new PolicyDecision(target, "city", "catalogue-repository", "archive-transfer", Policy.REQUIRE));
            assertThat(ArchitectureBuildingBlocks.obligations(scoped)).singleElement()
                    .satisfies(required -> assertThat(required.fulfilled()).isFalse());
        }
    }

    @Test void nonemptyInvalidParentReferencesAreNotTreatedAsRootOrganizations() {
        for (String parent : List.of(" ", "missing")) {
            String source = ArchitectureBrief.store("organization city {\n title: \"City\";\n parentId: \"" + parent + "\";\n}\n",
                    Map.of("objective", "Plan archive", "targetOrganizationId", "city"));
            assertCode(() -> commands.validateReconciledSource(source), "UNKNOWN_ORGANIZATION");
            assertCode(() -> ArchitectureBuildingBlocks.policies(source), "INVALID_BUILDING_BLOCK_POLICY");
        }
    }

    private static void assertCode(ThrowingCallable operation, String code) {
        assertThatThrownBy(operation).isInstanceOfSatisfying(ArchitectureDslCommands.CommandProblem.class,
                problem -> assertThat(problem.code()).isEqualTo(code));
    }
}
