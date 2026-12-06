package com.taxonomy.dsl.command;

import com.taxonomy.dsl.command.ArchitectureCommand.DeleteArchitectureElement;
import com.taxonomy.dsl.command.ArchitectureCommand.DeleteOrganization;
import com.taxonomy.dsl.command.ArchitectureCommand.SetArchitectureBrief;
import com.taxonomy.dsl.command.ArchitectureCommand.SetFragmentPreference;
import com.taxonomy.dsl.mapper.ModelToAstMapper;
import com.taxonomy.dsl.model.OrganizationFragmentPreferences;
import com.taxonomy.dsl.planning.ArchitectureBrief;
import com.taxonomy.dsl.serializer.TaxDslSerializer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrganizationFragmentPreferencesTest {
    private final ArchitectureDslCommands commands = new ArchitectureDslCommands();
    private static final String MODEL = """
            organization authority {
              title: "Authority";
            }
            organization procurement {
              title: "Procurement";
              parentId: "authority";
            }
            organization hospital {
              title: "Hospital";
            }
            element common type System {
              title: "Central service";
            }
            element local type System {
              title: "Purchasing system";
            }
            element clinical type System {
              title: "Clinical system";
            }
            """;
    private static final String FAMILY = "PROCUREMENT_AWARD";
    private String target(String source, String id) {
        return commands.apply(source, new SetArchitectureBrief(Map.of("objective", "Plan operations",
                ArchitectureBrief.TARGET_ORGANIZATION, id))).dsl();
    }
    private String prefer(String source, String unit, String family, String element) {
        return commands.apply(source, new SetFragmentPreference(unit, family, element)).dsl();
    }

    @Test void nearestRulePerFamilyWinsAcrossSerializationAndUndo() {
        var parent = prefer(MODEL, "authority", FAMILY, "common");
        var withOtherFamily = prefer(parent, "authority", "BACKGROUND_JOB", "common");
        var sibling = prefer(withOtherFamily, "hospital", FAMILY, "clinical");
        assertThat(OrganizationFragmentPreferences.resolve(commands.model(sibling))).isEmpty();
        var selected = target(sibling, "procurement");
        var child = prefer(selected, "procurement", FAMILY, "local");
        var canonical = new TaxDslSerializer().serialize(new ModelToAstMapper().toDocument(commands.model(child), "test"));
        var actual = OrganizationFragmentPreferences.resolve(commands.model(canonical));
        assertThat(actual.keySet()).containsExactly("BACKGROUND_JOB", FAMILY);
        assertThat(actual.get(FAMILY)).isEqualTo(new OrganizationFragmentPreferences.Preference(
                "procurement", "Procurement", "procurement", "Procurement", "local", "Purchasing system", "System"));
        assertThat(actual.get("BACKGROUND_JOB").ruleOrgId()).isEqualTo("authority");
        var removed = prefer(child, "procurement", FAMILY, "");
        assertThat(OrganizationFragmentPreferences.resolve(commands.model(removed)).get(FAMILY)).isEqualTo(
                new OrganizationFragmentPreferences.Preference("procurement", "Procurement", "authority",
                        "Authority", "common", "Central service", "System"));
        assertThat(prefer(removed, "procurement", FAMILY, "")).isEqualTo(removed);
        assertThat(commands.inverse(removed, child, removed).dsl()).isEqualTo(child);
        assertThat(OrganizationFragmentPreferences.resolve(commands.model(target(removed, "hospital"))))
                .containsOnlyKeys(FAMILY).extractingByKey(FAMILY)
                .isEqualTo(new OrganizationFragmentPreferences.Preference("hospital", "Hospital", "hospital", "Hospital",
                        "clinical", "Clinical system", "System"));
    }

    @Test void authoringRequiresExactLocalIdentitiesAndProtectsReferencesOnDeletion() {
        assertThatThrownBy(() -> target(MODEL, "outside")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> prefer(MODEL, "outside", FAMILY, "common")).isInstanceOf(ArchitectureDslCommands.CommandProblem.class);
        assertThatThrownBy(() -> prefer(MODEL, "authority", "UNKNOWN", "common")).isInstanceOf(ArchitectureDslCommands.CommandProblem.class);
        assertThatThrownBy(() -> prefer(MODEL, "authority", FAMILY, "missing")).isInstanceOf(ArchitectureDslCommands.CommandProblem.class);
        String selected = target(prefer(MODEL, "authority", FAMILY, "common"), "hospital");
        assertThatThrownBy(() -> commands.apply(selected, new DeleteArchitectureElement("common")))
                .isInstanceOfSatisfying(ArchitectureDslCommands.CommandProblem.class,
                        error -> assertThat(error.dependencies()).contains("organization:authority"));
        assertThatThrownBy(() -> commands.apply(selected, new DeleteOrganization("hospital")))
                .isInstanceOfSatisfying(ArchitectureDslCommands.CommandProblem.class,
                        error -> assertThat(error.dependencies()).contains("source:architecture-brief"));
        var general = commands.apply(selected, new SetArchitectureBrief(Map.of("objective", "Plan operations"))).dsl();
        assertThat(OrganizationFragmentPreferences.resolve(commands.model(general))).isEmpty();
        commands.apply(general, new DeleteOrganization("hospital"));
    }

    @Test void invalidImportedRulesCannotSelectAVariant() {
        String valid = target(prefer(MODEL, "authority", FAMILY, "common"), "procurement");
        String rule = "x-preferred-fragment." + FAMILY + ": \"common\";";
        assertThat(valid).contains(rule);
        for (String malformed : new String[] {
                valid.replace(rule, rule + "\n " + rule.replace("common", "clinical")),
                valid.replace(rule, rule.replace("common", "missing")),
                valid.replace(rule, rule.replace(FAMILY, "TYPO")),
                valid.replace(rule, rule + "\n parentId: \"procurement\";"),
                valid.replace("element common type", "element missing type")
        }) {
            assertThat(OrganizationFragmentPreferences.resolve(commands.model(malformed))).isEmpty();
            assertThatThrownBy(() -> commands.validateReconciledSource(malformed)).isInstanceOf(ArchitectureDslCommands.CommandProblem.class);
        }
        String unknownTarget = valid.replace("x-brief.field.targetOrganizationId: \"procurement\";",
                "x-brief.field.targetOrganizationId: \"absent\";");
        assertThat(unknownTarget).isNotEqualTo(valid);
        assertThat(OrganizationFragmentPreferences.resolve(commands.model(unknownTarget))).isEmpty();
        assertThatThrownBy(() -> commands.validateReconciledSource(unknownTarget)).isInstanceOf(ArchitectureDslCommands.CommandProblem.class);
    }
}
