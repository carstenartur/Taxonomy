package com.taxonomy.composition.persistence;

import com.taxonomy.dto.AnalysisMode;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.portfolio.service.PortfolioJsonCodec;
import com.taxonomy.security.service.LegacyOwnershipDatabaseContract;
import com.taxonomy.workspace.service.WorkspaceFetchDatabaseContractTest;
import com.taxonomy.workspace.storage.JgitStorageSchemaMigrationConfig;

import io.github.carstenartur.jgit.storage.hibernate.schema.CoreSchemaMigrations;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Verifies fresh installation and adoption of the application migration stream. */
@Testcontainers
@Tag("db-postgres")
@Tag("docker-required")
@Tag("ci-app-shard-runtime")
class TaxonomySchemaPostgresMigrationIT {

    @Container
    @SuppressWarnings("rawtypes")
    static PostgreSQLContainer database = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("taxonomy")
            .withUsername("taxonomy")
            .withPassword("taxonomy");

    @Test
    void projectDataProviderUpgradePreservesRepositoriesAndRetainsNewSelection() throws Exception {
        var source = isolatedDataSource("project_data_provider_upgrade");
        migrateJgit(source);
        installApplicationAtVersion(source, "66");
        assertThat(columnExists(source, "system_repository", "project_data_provider")).isFalse();
        execute(source, """
                insert into system_repository(repository_id, display_name, topology_mode, default_branch, primary_repo, created_at)
                values ('existing', 'Municipal registry', 'INTERNAL_SHARED', 'main', false, current_timestamp)
                """);
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(source);
        var original = jdbc.queryForMap("select * from system_repository where repository_id='existing'");

        var configuration = Flyway.configure().dataSource(source).load().getConfiguration();
        TaxonomySchemaMigrationConfig.migrateApplicationSchema(configuration);
        assertThat(jdbc.queryForMap("select * from system_repository where repository_id='existing'"))
                .containsAllEntriesOf(original).containsEntry("project_data_provider", null);
        execute(source, """
                insert into system_repository(repository_id, topology_mode, default_branch, primary_repo, created_at, project_data_provider)
                values ('regional-service', 'INTERNAL_SHARED', 'draft', false, current_timestamp, 'authority/directory')
                """);
        var migratedVersions = successfulVersions(source);
        assertThat(migratedVersions).containsOnlyOnce("67");

        TaxonomySchemaMigrationConfig.migrateApplicationSchema(configuration);
        assertThat(successfulVersions(source)).isEqualTo(migratedVersions);
        assertThat(singleString(source, "select project_data_provider from system_repository where repository_id='regional-service'"))
                .isEqualTo("authority/directory");
        assertThat(jdbc.queryForMap("select * from system_repository where repository_id='existing'"))
                .containsAllEntriesOf(original).containsEntry("project_data_provider", null);
    }

    @Test
    void personalWorkspaceOwnerMigrationPreservesLegacyRowsAfterPortableStartup() throws Exception {
        var source = isolatedDataSource("personal_workspace_owner");
        migrateJgit(source);
        installApplicationAtVersion(source, "62.4");
        execute(source, """
                insert into user_workspace(workspace_id,username,created_at,current_branch,archived,is_default,shared,provisioning_status,topology_mode)
                values ('legacy','same-name',current_timestamp,'draft',false,false,false,'READY','INTERNAL_SHARED')
                """);
        new com.taxonomy.shared.config.SchemaContractMigration(source).migrate();
        TaxonomySchemaMigrationConfig.migrateApplicationSchema(Flyway.configure().dataSource(source).load().getConfiguration());
        assertThat(successfulVersions(source)).endsWith("62.4", "62.5", "63", "64", "65", "66", "67", "68", "69", "70", "71", "72");
        assertThat(singleLong(source, "select count(*) from user_workspace where username='same-name' and owner_principal_id is null")).isEqualTo(1);
    }

    @Test
    void centralFetchGenerationKeepsLegacyReceiptAuthorityOnUpgrade() throws Exception {
        var source = isolatedDataSource("central_fetch_generation");
        migrateJgit(source);
        installApplicationAtVersion(source, "63");
        WorkspaceFetchDatabaseContractTest.verifyLegacyCentralReceiptUpgrade(source, () ->
                TaxonomySchemaMigrationConfig.migrateApplicationSchema(Flyway.configure().dataSource(source).load().getConfiguration()));
        assertThat(successfulVersions(source)).endsWith("63", "64", "65", "66", "67", "68", "69", "70", "71", "72");
    }

    @Test
    void preservesBothProjectionOwnersDuringUpgrade() throws Exception {
        DataSource dataSource = isolatedDataSource("projection_scope");
        migrateJgit(dataSource);
        installApplicationAtVersion(dataSource, "62.1");
        RelationProjectionScopeMigrationChecks.verify(dataSource, () -> TaxonomySchemaMigrationConfig.migrateApplicationSchema(
                Flyway.configure().dataSource(dataSource).load().getConfiguration()));
        assertThat(singleString(dataSource, """
                select data_type || ':' || datetime_precision from information_schema.columns
                where table_schema = current_schema() and table_name = 'repository_membership'
                    and column_name = 'revoked_at'
                """)).isEqualTo("timestamp with time zone:6");
    }

    @Test
    void membershipPrincipalsPreserveExistingGrantsOnUpgrade() throws Exception {
        var database = isolatedDataSource("membership_principals");
        migrateJgit(database);
        installApplicationAtVersion(database, "62.4");
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(database);
        jdbc.update("insert into system_repository(repository_id,slug,display_name,visibility,lifecycle_state,owner_type,owner_id,"
                + "topology_mode,default_branch,primary_repo,created_at,version) values('old','old','Old','PRIVATE','ACTIVE','USER',"
                + "'former-grantor','INTERNAL_SHARED','main',false,current_timestamp,0)");
        jdbc.update("insert into repository_membership(repository_id,username,repository_role,created_at,created_by,revoked_at,version)"
                + " values('old','former-holder','READER',current_timestamp,'former-grantor',current_timestamp,7)");
        var before = jdbc.queryForMap("select * from repository_membership");
        TaxonomySchemaMigrationConfig.migrateApplicationSchema(Flyway.configure().dataSource(database).load().getConfiguration());
        assertThat(jdbc.queryForMap("select * from repository_membership")).containsAllEntriesOf(before)
                .containsEntry("holder_principal_id", null).containsEntry("grantor_principal_id", null);
    }

    @Test
    void verifiedLegacyOwnershipOnAnIsolatedSchema() throws Exception {
        LegacyOwnershipDatabaseContract.verify(isolatedDataSource("legacy_ownership"), "boolean");
    }

    @Test
    void freshInstallationCreatesLegacyAndPortfolioSchema() throws Exception {
        DataSource dataSource = isolatedDataSource("fresh_schema");
        migrateJgit(dataSource);

        TaxonomySchemaMigrationConfig.migrateApplicationSchema(
                Flyway.configure().dataSource(dataSource).load().getConfiguration());

        assertThat(tableExists(dataSource, "taxonomy_node")).isTrue();
        assertThat(tableExists(dataSource, "arch_project")).isTrue();
        assertThat(tableExists(dataSource, "req_analysis_snapshot")).isTrue();
        assertThat(columnExists(dataSource, "req_analysis_item", "candidate_cohort_json")).isTrue();
        assertThat(tableExists(dataSource, "history_index_operation")).isTrue();
        assertThat(tableExists(dataSource, "history_index_decision")).isTrue();
        assertThat(tableExists(dataSource, "history_index_purge_target")).isTrue();
        assertThat(tableExists(dataSource, "solution_taxonomy")).isTrue();
        assertThat(tableExists(dataSource, "product_taxonomy")).isTrue();
        assertThat(tableExists(dataSource, "project_conflict")).isTrue();
        assertThat(tableExists(dataSource, "repository_membership")).isTrue();
        assertThat(tableExists(dataSource, "analysis_working_draft")).isTrue();
        assertThat(columnExists(dataSource, "project_requirement", "scope_key")).isTrue();
        assertThat(columnExists(dataSource, "project_req_version", "scope_key")).isTrue();
        assertThat(columnExists(dataSource, "system_repository", "storage_repository_name"))
                .isTrue();
        assertThat(columnExists(dataSource, "system_repository", "slug")).isTrue();
        assertThat(columnExists(dataSource, "system_repository", "provisioning_error"))
                .isTrue();
        assertThat(columnExists(dataSource, "user_workspace", "source_branch")).isTrue();
        assertThat(columnExists(dataSource, "user_workspace", "relationship_type")).isTrue();
        assertThat(columnExists(dataSource, "taxonomy_relation", "repository_id")).isTrue();
        assertThat(columnExists(dataSource, "relation_proposal", "repository_id")).isTrue();
        assertThat(columnExists(dataSource, "relation_hypothesis", "repository_id")).isTrue();
        assertThat(columnExists(dataSource, "relation_hypothesis", "workspace_scope_key"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_hypothesis", "analysis_session_scope_key"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "architecture_commit_index", "repository_id"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "architecture_commit_index", "workspace_id"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "architecture_commit_index", "workspace_scope_key"))
                .isTrue();
        assertThat(tableExists(dataSource, "relation_decision_projection")).isTrue();
        assertThat(columnExists(
                dataSource, "relation_decision_projection", "repository_id"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_decision_projection", "workspace_scope_key"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_decision_projection", "branch"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_decision_projection", "relation_present"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_decision_projection", "authoritative_commit_id"))
                .isTrue();
        assertThat(tableExists(
                dataSource, "relation_decision_projection_checkpoint"))
                .isTrue();
        assertThat(columnExists(
                dataSource,
                "relation_decision_projection_checkpoint",
                "repository_id"))
                .isTrue();
        assertThat(columnExists(
                dataSource,
                "relation_decision_projection_checkpoint",
                "workspace_scope_key"))
                .isTrue();
        assertThat(columnExists(
                dataSource,
                "relation_decision_projection_checkpoint",
                "branch"))
                .isTrue();
        assertThat(columnExists(
                dataSource,
                "relation_decision_projection_checkpoint",
                "authoritative_commit_id"))
                .isTrue();
        assertThat(columnExists(
                dataSource,
                "relation_decision_projection_checkpoint",
                "relation_count"))
                .isTrue();
        assertThat(tableExists(dataSource, "relation_projection_recovery")).isTrue();
        assertThat(columnExists(
                dataSource, "relation_projection_recovery", "repository_id"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_projection_recovery", "workspace_scope_key"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_projection_recovery", "branch"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_projection_recovery", "authoritative_commit_id"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_projection_recovery", "status"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_projection_recovery", "attempt_count"))
                .isTrue();
        assertThat(tableExists(dataSource, "editor_workspace")).isTrue();
        assertThat(tableExists(dataSource, "editor_operation")).isTrue();
        assertThat(tableExists(dataSource, "editor_checkpoint")).isTrue();
        assertThat(tableExists(dataSource, "product_demo_run")).isTrue();
        assertThat(columnExists(dataSource, "editor_operation", "before_dsl")).isTrue();
        assertThat(columnExists(dataSource, "editor_operation", "target_operation_id")).isTrue();
        assertIntegrationSchema(dataSource);
        assertInventorySchema(dataSource);
        assertReformulationSchema(dataSource);
        assertAnalysisRecoverySchema(dataSource);
        assertAnalysisDispatchSchema(dataSource);
        assertClusterAnalysisSchema(dataSource);
        assertProviderBindingSchema(dataSource);
        assertAnalysisReasonLengthSchema(dataSource);
        assertThat(tableExists(dataSource, "scoped_requirement_coverage")).isTrue();
        assertThat(tableExists(dataSource, TaxonomySchemaMigrationConfig.HISTORY_TABLE)).isTrue();
        assertSelectedFetchSchema(dataSource);
        assertPublicationSchema(dataSource);
        assertBranchAdoptionSchema(dataSource);
        assertRepositoryRefPolicySchema(dataSource);
        assertThat(columnExists(dataSource, "relation_proposal", "prepared_hypothesis_json")).isTrue();
        assertThat(successfulVersions(dataSource))
                .containsExactly(
                        "0", "1", "2", "3", "4", "5",
                        "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30", "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47", "48", "49", "50", "51", "52", "53", "54", "55", "57", "62", "62.1", "62.2", "62.3", "62.4", "62.5", "63", "64", "65", "66", "67", "68", "69", "70", "71", "72");
    }

    @Test
    void publicationJournalUpgradesAnInstallationWithRetainedForkAuthority() throws Exception {
        DataSource dataSource = isolatedDataSource("publication_after_fork");
        migrateJgit(dataSource);
        installApplicationAtVersion(dataSource, "62");
        List<String> before = successfulVersions(dataSource);
        assertThat(before).endsWith("55", "57", "62");
        execute(dataSource, """
                insert into system_repository (repository_id, slug, storage_repository_name, owner_id, created_by,
                    default_branch, version, primary_repo, topology_mode, lifecycle_state, created_at, updated_at,
                    visibility, owner_type, display_name, fork_initiator_key)
                values ('journal-upgrade', 'journal-upgrade', 'central-journal-upgrade', 'owner', 'owner',
                    'draft', 3, false, 'INTERNAL_SHARED', 'FAILED', current_timestamp, current_timestamp,
                    'PRIVATE', 'USER', 'Retained fork', 'original-actor')
                """);
        assertThat(tableExists(dataSource, "scoped_requirement_coverage")).isTrue();
        assertThat(tableExists(dataSource, "workspace_publication_operation")).isFalse();

        var configuration = Flyway.configure().dataSource(dataSource).load().getConfiguration();
        TaxonomySchemaMigrationConfig.migrateApplicationSchema(configuration);
        List<String> upgraded = successfulVersions(dataSource);
        assertThat(upgraded.subList(0, before.size())).isEqualTo(before);
        assertThat(upgraded.subList(before.size(), upgraded.size())).contains("62.1");
        assertThat(singleString(dataSource, "select fork_initiator_key from system_repository where repository_id = 'journal-upgrade' and version = 3"))
                .isEqualTo("original-actor");
        assertPublicationSchema(dataSource);
        assertBranchAdoptionSchema(dataSource);
        assertRepositoryRefPolicySchema(dataSource);
        TaxonomySchemaMigrationConfig.migrateApplicationSchema(configuration);
        assertThat(successfulVersions(dataSource)).isEqualTo(upgraded);
    }

    @Test
    void adoptsPreMigrationSchemaAndPreservesExistingData() throws Exception {
        DataSource dataSource = isolatedDataSource("upgrade_schema");
        migrateJgit(dataSource);
        installApplicationBaseline(dataSource);
        execute(dataSource, """
                insert into app_user
                    (username, password_hash, enabled, must_change_password)
                values ('existing-user', 'hash', true, false)
                """);
        execute(dataSource, "drop table " + TaxonomySchemaMigrationConfig.HISTORY_TABLE);

        TaxonomySchemaMigrationConfig.migrateApplicationSchema(
                Flyway.configure().dataSource(dataSource).load().getConfiguration());

        assertThat(singleLong(dataSource,
                "select count(*) from app_user where username = 'existing-user'"))
                .isEqualTo(1L);
        assertThat(tableExists(dataSource, "project_requirement")).isTrue();
        assertThat(columnExists(dataSource, "project_requirement", "scope_key")).isTrue();
        assertThat(columnExists(dataSource, "project_req_version", "scope_key")).isTrue();
        assertThat(tableExists(dataSource, "repository_membership")).isTrue();
        assertThat(tableExists(dataSource, "analysis_working_draft")).isTrue();
        assertThat(columnExists(dataSource, "relation_hypothesis", "analysis_snapshot_id"))
                .isTrue();
        assertThat(columnExists(dataSource, "system_repository", "storage_repository_name"))
                .isTrue();
        assertThat(columnExists(dataSource, "system_repository", "provisioning_error"))
                .isTrue();
        assertThat(columnExists(dataSource, "user_workspace", "source_repository_id"))
                .isTrue();
        assertThat(columnExists(dataSource, "user_workspace", "source_branch"))
                .isTrue();
        assertThat(columnExists(dataSource, "taxonomy_relation", "repository_id")).isTrue();
        assertThat(columnExists(dataSource, "relation_proposal", "repository_id")).isTrue();
        assertThat(columnExists(dataSource, "relation_hypothesis", "repository_id")).isTrue();
        assertThat(columnExists(
                dataSource, "architecture_commit_index", "repository_id"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "architecture_commit_index", "workspace_scope_key"))
                .isTrue();
        assertThat(tableExists(dataSource, "relation_decision_projection")).isTrue();
        assertThat(columnExists(
                dataSource, "relation_decision_projection", "branch"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_decision_projection", "authoritative_commit_id"))
                .isTrue();
        assertThat(tableExists(
                dataSource, "relation_decision_projection_checkpoint"))
                .isTrue();
        assertThat(columnExists(
                dataSource,
                "relation_decision_projection_checkpoint",
                "branch"))
                .isTrue();
        assertThat(columnExists(
                dataSource,
                "relation_decision_projection_checkpoint",
                "authoritative_commit_id"))
                .isTrue();
        assertThat(tableExists(dataSource, "relation_projection_recovery")).isTrue();
        assertThat(columnExists(
                dataSource, "relation_projection_recovery", "authoritative_commit_id"))
                .isTrue();
        assertThat(columnExists(
                dataSource, "relation_projection_recovery", "status"))
                .isTrue();
        assertSelectedFetchSchema(dataSource);
        assertPublicationSchema(dataSource);
        assertBranchAdoptionSchema(dataSource);
        assertRepositoryRefPolicySchema(dataSource);
        assertThat(columnExists(dataSource, "relation_proposal", "prepared_hypothesis_json")).isTrue();
        assertThat(successfulVersions(dataSource))
                .containsExactly(
                        "1", "2", "3", "4", "5",
                        "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30", "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47", "48", "49", "50", "51", "52", "53", "54", "55", "57", "62", "62.1", "62.2", "62.3", "62.4", "62.5", "63", "64", "65", "66", "67", "68", "69", "70", "71", "72");
        assertIntegrationSchema(dataSource);
        assertInventorySchema(dataSource);
        assertReformulationSchema(dataSource);
        assertAnalysisRecoverySchema(dataSource);
        assertAnalysisDispatchSchema(dataSource);
        assertClusterAnalysisSchema(dataSource);
        assertProviderBindingSchema(dataSource);
        assertAnalysisReasonLengthSchema(dataSource);
        assertThat(tableExists(dataSource, "scoped_requirement_coverage")).isTrue();
    }

    @Test
    void workspaceLeaseUpgradePreservesCapturedCommitsAndGivesOnlyRunningAllocationsAGracePeriod() throws Exception {
        var dataSource = isolatedDataSource("workspace_provisioning_lease");
        migrateJgit(dataSource);
        installApplicationAtVersion(dataSource, "49");
        execute(dataSource, """
                insert into user_workspace (workspace_id, username, created_at, current_branch, archived, is_default,
                    shared, provisioning_status, topology_mode, base_commit)
                values ('running', 'owner', current_timestamp, 'draft', false, false, false,
                        'PROVISIONING', 'INTERNAL_SHARED', 'old-source'),
                       ('ready', 'owner', current_timestamp, 'draft', false, false, false,
                        'READY', 'INTERNAL_SHARED', 'ready-source')
                """);

        installApplicationAtVersion(dataSource, "50");

        assertThat(singleString(dataSource, """
                select base_commit from user_workspace where workspace_id='running' and provisioning_attempt=0
                and provisioning_lease_owner is null and provisioning_lease_until > current_timestamp
                and provisioning_lease_until <= current_timestamp + interval '15 minutes'
                """)).isEqualTo("old-source");
        assertThat(singleString(dataSource, """
                select base_commit from user_workspace where workspace_id='ready'
                and provisioning_attempt=0 and provisioning_lease_until is null
                """)).isEqualTo("ready-source");
    }

    @Test
    void analysisReasonLengthMigrationPreservesLegacyJobsAndConstrainsRecordedModes() throws Exception {
        DataSource dataSource = isolatedDataSource("analysis_reason_length_migration");
        migrateJgit(dataSource);
        installApplicationAtVersion(dataSource, "38");
        assertThat(columnExists(dataSource, "req_analysis_job", "analysis_reason_length")).isFalse();
        insertLegacyAnalysisJob(dataSource);
        String legacyJob = singleString(dataSource, """
                select to_jsonb(job)::text from req_analysis_job job
                where id = 'job-before-reason-length'
                """);

        TaxonomySchemaMigrationConfig.migrateApplicationSchema(
                Flyway.configure().dataSource(dataSource).load().getConfiguration());

        assertAnalysisReasonLengthSchema(dataSource);
        assertThat(singleString(dataSource, "select analysis_language from req_analysis_job where id = 'job-before-reason-length'")).isNull();
        for (String language : List.of("GERMAN", "ENGLISH")) {
            execute(dataSource, "update req_analysis_job set analysis_language = '" + language + "' where id = 'job-before-reason-length'");
            assertThat(singleString(dataSource, "select analysis_language from req_analysis_job where id = 'job-before-reason-length'")).isEqualTo(language);
        }
        execute(dataSource, "update req_analysis_job set analysis_language = null where id = 'job-before-reason-length'");
        for (String invalid : List.of("de", "fr", "UNKNOWN", ""))
            assertThatThrownBy(() -> execute(dataSource, "update req_analysis_job set analysis_language = '" + invalid + "' where id = 'job-before-reason-length'"))
                    .isInstanceOfSatisfying(SQLException.class, exception -> assertThat(exception.getSQLState()).isEqualTo("23514"))
                    .hasMessageContaining("ck_req_analysis_language");
        assertThat(singleString(dataSource, """
                select admitted_model_json from req_analysis_job where id = 'job-before-reason-length'
                """)).isNull();
        assertThat(singleString(dataSource, """
                select (to_jsonb(job) - 'analysis_reason_length' - 'analysis_language' - 'admitted_model_json')::text
                from req_analysis_job job
                where id = 'job-before-reason-length'
                """)).isEqualTo(legacyJob);
        assertThat(singleString(dataSource, """
                select analysis_reason_length from req_analysis_job
                where id = 'job-before-reason-length'
                """)).isNull();

        for (String mode : List.of("SHORT", "STANDARD", "DETAILED")) {
            execute(dataSource, """
                    update req_analysis_job set analysis_reason_length = '%s'
                    where id = 'job-before-reason-length'
                    """.formatted(mode));
            assertThat(singleString(dataSource, """
                    select analysis_reason_length from req_analysis_job
                    where id = 'job-before-reason-length'
                    """)).isEqualTo(mode);
        }
        execute(dataSource, """
                update req_analysis_job set analysis_reason_length = null
                where id = 'job-before-reason-length'
                """);
        for (String invalidMode : List.of("UNKNOWN", "", "standard", " STANDARD ")) {
            assertThatThrownBy(() -> execute(dataSource, """
                    update req_analysis_job set analysis_reason_length = '%s'
                    where id = 'job-before-reason-length'
                    """.formatted(invalidMode)))
                    .isInstanceOfSatisfying(SQLException.class,
                            exception -> assertThat(exception.getSQLState()).isEqualTo("23514"))
                    .hasMessageContaining("ck_req_analysis_reason_length");
        }
        assertThat(singleString(dataSource, """
                select analysis_reason_length from req_analysis_job
                where id = 'job-before-reason-length'
                """)).isNull();
    }

    @Test
    void modelAdmissionMigrationPreservesLegacyJobsAndStoresNewBindings() throws Exception {
        DataSource dataSource = isolatedDataSource("analysis_model_admission");
        migrateJgit(dataSource);
        installApplicationAtVersion(dataSource, "47");
        assertThat(columnExists(dataSource, "req_analysis_job", "admitted_model_json")).isFalse();
        insertLegacyAnalysisJob(dataSource);
        String legacyJob = singleString(dataSource, """
                select to_jsonb(job)::text from req_analysis_job job where id = 'job-before-reason-length'
                """);

        installApplicationAtVersion(dataSource, "48");

        assertThat(columnExists(dataSource, "req_analysis_job", "admitted_model_json")).isTrue();
        assertThat(singleString(dataSource, """
                select admitted_model_json from req_analysis_job where id = 'job-before-reason-length'
                """)).isNull();
        assertThat(singleString(dataSource, """
                select (to_jsonb(job) - 'admitted_model_json')::text from req_analysis_job job
                where id = 'job-before-reason-length'
                """)).isEqualTo(legacyJob);

        var roots = Set.of("MC");
        var binding = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "primary-repository",
                "CENTRAL", "main", "a".repeat(40), 12L, "PROJECT_DSL", "b".repeat(64), "catalogue-A",
                "1", roots, new AnalysisScope(roots, AnalysisMode.TAXONOMIES_ONLY), "brief-1",
                Map.of("objective", "Museum"), List.of(), Set.of(), null, "catalogue-A");
        var codec = new PortfolioJsonCodec(JsonMapper.builder().build());
        String json = codec.write(binding);
        try (Connection connection = dataSource.getConnection();
             var insert = connection.prepareStatement("""
                     insert into req_analysis_job (
                         id, scope_key, project_id, status, idempotency_key, provider, max_architecture_nodes,
                         requested_by, created_at, total_items, successful_items, partial_items, failed_items,
                         row_version, admitted_model_json)
                     select 'job-with-admitted-model', scope_key, project_id, 'PENDING', 'admitted-model-job',
                            provider, max_architecture_nodes, requested_by, current_timestamp, 1, 0, 0, 0, 0, ?
                     from req_analysis_job where id = 'job-before-reason-length'
                     """)) {
            insert.setString(1, json);
            assertThat(insert.executeUpdate()).isOne();
        }
        String stored = singleString(dataSource, """
                select admitted_model_json from req_analysis_job where id = 'job-with-admitted-model'
                """);
        assertThat(stored).isEqualTo(json);
        assertThat(codec.read(stored, AnalysisModelBinding.class)).isEqualTo(binding);
    }

    @Test
    void fractionalScoreMigrationPreservesLegacyValuesAndWidensScoreColumns() throws Exception {
        DataSource dataSource = isolatedDataSource("fractional_score_migration");
        migrateJgit(dataSource);
        installApplicationAtVersion(dataSource, "37");
        execute(dataSource, """
                insert into requirement_coverage (requirement_id, node_code, score)
                values ('fractional-requirement', 'BP-TEST', 85)
                """);

        TaxonomySchemaMigrationConfig.migrateApplicationSchema(
                Flyway.configure().dataSource(dataSource).load().getConfiguration());

        assertThat(singleDouble(dataSource,
                "select score from requirement_coverage where requirement_id = 'fractional-requirement'"))
                .isEqualTo(85.0);
        execute(dataSource, """
                insert into requirement_coverage (requirement_id, node_code, score)
                values ('fractional-requirement-2', 'BP-TEST', 0.125)
                """);
        assertThat(singleDouble(dataSource,
                "select score from requirement_coverage where requirement_id = 'fractional-requirement-2'"))
                .isEqualTo(0.125);
        assertThat(columnType(dataSource, "req_element_mapping", "direct_score"))
                .isEqualTo("float8");
        assertThat(columnType(dataSource, "requirement_coverage", "score"))
                .isEqualTo("float8");
        assertThat(columnType(dataSource, "req_solution_link", "coverage_percent"))
                .isEqualTo("float8");
    }

    private static void assertAnalysisReasonLengthSchema(DataSource dataSource) throws SQLException {
        try (var connection = dataSource.getConnection();
             var metadata = connection.getMetaData().getColumns(
                     connection.getCatalog(), connection.getSchema(),
                     "req_analysis_job", "analysis_reason_length")) {
            assertThat(metadata.next()).as("recorded analysis reason length").isTrue();
            assertThat(metadata.getInt("DATA_TYPE")).isEqualTo(java.sql.Types.VARCHAR);
            assertThat(metadata.getInt("COLUMN_SIZE")).isEqualTo(16);
            assertThat(metadata.getInt("NULLABLE")).isEqualTo(java.sql.DatabaseMetaData.columnNullable);
            assertThat(metadata.getString("COLUMN_DEF")).isNull();
        }
    }

    private static void assertProviderBindingSchema(DataSource dataSource) throws SQLException {
        var expected = java.util.Map.of(
                "provider_plugin_id", 128, "provider_plugin_version", 128,
                "provider_plugin_sha256", 64, "provider_config_revision", 64);
        try (var connection = dataSource.getConnection()) {
            for (var column : expected.entrySet()) {
                try (var metadata = connection.getMetaData().getColumns(null, connection.getSchema(),
                        "req_analysis_job", column.getKey())) {
                    assertThat(metadata.next()).as("durable binding " + column.getKey()).isTrue();
                    assertThat(metadata.getInt("COLUMN_SIZE")).isEqualTo(column.getValue());
                    assertThat(metadata.getInt("NULLABLE")).isEqualTo(java.sql.DatabaseMetaData.columnNullable);
                }
            }

            for (String table : List.of("req_analysis_job", "req_analysis_snapshot",
                    "reformulation_usage_attempt", "analysis_question_checkpoint")) {
                try (var metadata = connection.getMetaData().getColumns(null, connection.getSchema(), table, "provider")) {
                    assertThat(metadata.next()).as(table + " provider identity").isTrue();
                    assertThat(metadata.getInt("COLUMN_SIZE")).isEqualTo(128);
                }
            }
        }
    }

    private static void assertAnalysisRecoverySchema(DataSource dataSource) throws SQLException {
        for (String table : List.of("analysis_continuation", "analysis_question_checkpoint")) {
            assertThat(tableExists(dataSource, table)).as(table).isTrue();
        }
        for (String column : List.of("id", "username", "workspace_id", "branch_name", "repository_id",
                "input_hash", "request_json", "result_json", "state", "claim_token", "claim_until",
                "updated_at", "payload_characters", "relation_calls_spent", "relation_source_cohort_size", "current_node", "row_version")) {
            assertThat(columnExists(dataSource, "analysis_continuation", column))
                    .as("analysis continuation " + column).isTrue();
        }
        for (String column : List.of("id", "run_id", "question_key", "input_hash", "provider",
                "node_codes", "detail_json", "prompt_text", "state", "attempts", "started_at", "error_text")) {
            assertThat(columnExists(dataSource, "analysis_question_checkpoint", column))
                    .as("analysis question " + column).isTrue();
        }
        assertThat(foreignKeyBindings(dataSource, "analysis_question_checkpoint", "fk_analysis_question_run"))
                .containsExactly("run_id->analysis_continuation.id");
        assertRecoveryIndex(dataSource, "analysis_continuation", "idx_analysis_cont_scope", true,
                "workspace_id", "username");
        assertRecoveryIndex(dataSource, "analysis_question_checkpoint", "idx_analysis_question_run", true,
                "run_id", "state");
        assertRecoveryIndex(dataSource, "analysis_question_checkpoint", "uq_analysis_question", false,
                "run_id", "question_key");
    }

    private static void assertClusterAnalysisSchema(DataSource dataSource) throws SQLException {
        var columns = java.util.Map.of(
                "analysis_cluster_run", List.of("id", "username", "scope_key", "project_id", "requirement_id", "context_json", "command_json", "view_json", "result_json",
                        "relation_plan_json", "state", "total_roots", "completed_roots", "event_revision", "created_at", "updated_at", "row_version"),
                "analysis_cluster_work", List.of("id", "operation_id", "task_id", "task_type", "root_code", "ordinal_number",
                        "message_json", "input_json", "result_json", "progress_json", "failure_reason", "state", "settled", "delivery_attempts", "started_at", "finished_at"),
                "analysis_cluster_input", List.of("id", "operation_id", "root_code", "input_json"),
                "analysis_cluster_event", List.of("id", "operation_id", "event_revision", "event_json"),
                "analysis_cluster_call", List.of("id", "operation_id", "task_id", "call_number", "execution_id", "logical_ordinal",
                        "delivery_attempt", "provider", "node", "state", "started_at", "duration_millis", "event_revision",
                        "prompt_text", "response_text", "error_text", "prompt_length", "response_length"),
                "analysis_cluster_attempt", List.of("id", "operation_id", "call_id", "invocation_id", "provider", "source",
                        "retry_index", "started_at", "observation_json"));
        for (var table : columns.entrySet())
            for (String column : table.getValue())
                assertThat(columnExists(dataSource, table.getKey(), column)).as(table.getKey() + " " + column).isTrue();
        assertRecoveryIndex(dataSource, "analysis_cluster_run", "idx_analysis_cluster_owner", true, "username", "created_at");
        assertRecoveryIndex(dataSource, "analysis_cluster_run", "idx_analysis_cluster_scope", true, "username", "scope_key", "created_at");
        assertRecoveryIndex(dataSource, "analysis_cluster_work", "idx_analysis_cluster_work_run", true, "operation_id", "ordinal_number");
        assertRecoveryIndex(dataSource, "analysis_cluster_input", "idx_analysis_cluster_input_run", true, "operation_id");
        assertRecoveryIndex(dataSource, "analysis_cluster_event", "idx_analysis_cluster_event_run", true, "operation_id", "event_revision");
        assertRecoveryIndex(dataSource, "analysis_cluster_event", "uq_analysis_cluster_event_revision", false, "operation_id", "event_revision");
        assertRecoveryIndex(dataSource, "analysis_cluster_call", "idx_analysis_cluster_call_run", true, "operation_id", "call_number");
        assertRecoveryIndex(dataSource, "analysis_cluster_call", "uq_analysis_cluster_call_number", false, "operation_id", "call_number");
        assertRecoveryIndex(dataSource, "analysis_cluster_attempt", "idx_analysis_cluster_attempt_call", true, "operation_id", "call_id", "started_at");
    }

    private static void assertAnalysisDispatchSchema(DataSource dataSource) throws SQLException {
        for (String column : List.of("id", "task_id", "operation_id", "task_type", "routing_root", "message_json",
                "status", "dispatch_attempts", "created_at", "updated_at", "dispatched_at", "failure_kind",
                "row_version")) {
            assertThat(columnExists(dataSource, "analysis_dispatch_intent", column))
                    .as("analysis dispatch intent " + column).isTrue();
        }
        for (String column : List.of("id", "task_id", "operation_id", "message_type", "outcome",
                "completion_json", "recorded_at")) {
            assertThat(columnExists(dataSource, "analysis_task_completion", column))
                    .as("analysis task completion " + column).isTrue();
        }
        assertRecoveryIndex(dataSource, "analysis_dispatch_intent", "idx_analysis_dispatch_status", true,
                "status", "created_at");
        assertRecoveryIndex(dataSource, "analysis_dispatch_intent", "idx_analysis_dispatch_operation", true,
                "operation_id");
        assertRecoveryIndex(dataSource, "analysis_task_completion", "idx_analysis_completion_operation", true,
                "operation_id");
    }

    private static void assertRepositoryRefPolicySchema(DataSource dataSource) throws SQLException {
        assertThat(tableExists(dataSource, "repository_ref_rule")).isTrue();
        for (String column : List.of("id", "storage_name", "repository_id", "workspace_id", "branch_name",
                "revision", "prevent_updates", "prevent_force", "prevent_delete")) {
            assertThat(columnExists(dataSource, "repository_ref_rule", column)).as("repository_ref_rule." + column).isTrue();
        }
    }

    private static void assertBranchAdoptionSchema(DataSource dataSource) throws SQLException {
        var tables = Map.of(
                "branch_adoption_rule", List.of("id", "repository_id", "workspace_id", "target_branch", "source_branch",
                        "actor_scope", "principal_id", "login_kind", "binding_key", "enabled", "revision", "next_check",
                        "status", "detail", "source_cursor", "source_commit", "source_tip", "target_before", "target_after",
                        "prepared_commit"),
                "branch_adoption_event", List.of("id", "rule_id", "revision", "recorded_at", "actor_id", "source_branch",
                        "source_commit", "target_before", "target_after", "status", "detail"));
        for (var table : tables.entrySet()) {
            assertThat(tableExists(dataSource, table.getKey())).as(table.getKey()).isTrue();
            for (var column : table.getValue())
                assertThat(columnExists(dataSource, table.getKey(), column)).as(table.getKey() + "." + column).isTrue();
        }
        assertThat(foreignKeyBindings(dataSource, "branch_adoption_event", "branch_adoption_event_rule_id_fkey"))
                .containsExactly("rule_id->branch_adoption_rule.id");
    }

    private static void assertPublicationSchema(DataSource dataSource) throws SQLException {
        assertThat(columnExists(dataSource, "workspace_publication_operation", "prepared_source")).isTrue();
        assertThat(columnExists(dataSource, "workspace_publication_operation", "workspace_owner_scope")).isTrue();
        assertThat(columnExists(dataSource, "workspace_publication_decision", "original_actor")).isTrue();
        assertThat(columnExists(dataSource, "workspace_publication_decision", "executor_id")).isTrue();
        assertRecoveryIndex(dataSource, "workspace_publication_operation", "ix_ws_publish_due", true,
                "phase", "next_attempt_at");
        assertRecoveryIndex(dataSource, "workspace_publication_operation", "ix_ws_publish_archive", true,
                "archived_at", "completed_at");
        assertRecoveryIndex(dataSource, "workspace_publication_operation", "ix_ws_publish_cleanup", true,
                "cleanup_due_at", "operation_id");
        assertRecoveryIndex(dataSource, "workspace_publication_decision", "ix_ws_publish_decision", true,
                "operation_id", "id");
    }

    private static void assertSelectedFetchSchema(DataSource dataSource) throws SQLException {
        assertThat(columnExists(dataSource, "central_fetch_operation", "publication_generation")).isTrue();
        for (String table : List.of("workspace_fetch_operation", "central_fetch_operation")) {
            for (String column : List.of("selected_tag", "requested_tag_object", "result_tag_object")) {
                assertThat(columnExists(dataSource, table, column)).as("%s.%s", table, column).isTrue();
            }
        }
        assertRecoveryIndex(dataSource, "central_fetch_operation", "ix_cf_fetch_recovery", true,
                "phase", "next_attempt_at");
        assertRecoveryIndex(dataSource, "central_fetch_operation", "ix_cf_fetch_retention", true,
                "archived_at", "completed_at");
    }

    private static void assertRecoveryIndex(DataSource dataSource, String table, String name,
            boolean nonUnique, String... expectedColumns) throws SQLException {
        var columns = new java.util.TreeMap<Integer, String>();
        try (Connection connection = dataSource.getConnection();
             ResultSet rows = connection.getMetaData().getIndexInfo(
                     connection.getCatalog(), connection.getSchema(), table, false, false)) {
            while (rows.next()) {
                if (name.equals(rows.getString("INDEX_NAME"))) {
                    assertThat(rows.getBoolean("NON_UNIQUE")).as(name + " uniqueness").isEqualTo(nonUnique);
                    columns.put(rows.getInt("ORDINAL_POSITION"), rows.getString("COLUMN_NAME"));
                }
            }
        }
        assertThat(List.copyOf(columns.values())).as(name + " ordered columns").containsExactly(expectedColumns);
    }

    private static void assertReformulationSchema(DataSource dataSource) throws SQLException {
        com.taxonomy.portfolio.reformulation.ReformulationCheckpointIndexContract.verify(dataSource);
        com.taxonomy.portfolio.reformulation.ReformulationAdoptionSchemaContract.verify(dataSource);
        assertThat(tableExists(dataSource, "reformulation_portable_evidence")).isTrue();
        for (String column : List.of("id", "scope_key", "project_key", "requirement_key",
                "target_version_number", "schema_version", "evidence_hash", "target_text_hash",
                "evidence_payload", "created_at")) {
            assertThat(columnExists(dataSource, "reformulation_portable_evidence", column))
                    .as("portable reformulation evidence " + column).isTrue();
        }
        for (String table : List.of("reformulation_usage_session", "reformulation_usage_attempt")) assertThat(tableExists(dataSource, table)).isTrue();
        for (String column : List.of("run_id", "proposal_id", "scope_key", "created_at", "schema_version", "from_first_attempt"))
            assertThat(columnExists(dataSource, "reformulation_usage_session", column)).as("usage session " + column).isTrue();
        for (String column : List.of("id", "run_id", "owner_id", "lease_epoch", "invocation_id", "provider", "source_kind", "retry_index",
                "started_at", "completed_at", "status_code", "outcome", "duration_millis", "input_tokens", "output_tokens", "total_tokens", "cached_input_tokens", "reasoning_tokens", "invalid_usage", "row_version"))
            assertThat(columnExists(dataSource, "reformulation_usage_attempt", column)).as("usage attempt " + column).isTrue();
        assertThat(foreignKeyBindings(dataSource, "reformulation_usage_session", "fk_reform_usage_run")).containsExactly("run_id->reformulation_run.id");
        assertThat(foreignKeyBindings(dataSource, "reformulation_usage_attempt", "fk_reform_usage_attempt_session")).containsExactly("run_id->reformulation_usage_session.run_id");
        assertThat(tableExists(dataSource, "reformulation_recovery_lease")).isTrue();
        for (String column : List.of("run_id", "dispatch_payload", "owner_id", "lease_epoch", "lease_until", "active", "row_version")) {
            assertThat(columnExists(dataSource, "reformulation_recovery_lease", column)).as("recovery " + column).isTrue();
        }
        assertThat(foreignKeyBindings(dataSource, "reformulation_recovery_lease", "fk_reform_recovery_run"))
                .containsExactly("run_id->reformulation_run.id");
        assertThat(tableExists(dataSource, "reformulation_proposal")).isTrue();
        assertThat(tableExists(dataSource, "reformulation_revision")).isTrue();
        assertThat(tableExists(dataSource, "reformulation_run")).isTrue();
        for (String column : List.of("proposal_id", "scope_key", "run_payload", "row_version", "cancelled_by", "cancelled_at")) {
            assertThat(columnExists(dataSource, "reformulation_run", column)).as("run " + column).isTrue();
        }
        assertThat(foreignKeyBindings(dataSource, "reformulation_run", "fk_reform_run_proposal"))
                .containsExactly("proposal_id->reformulation_proposal.id", "scope_key->reformulation_proposal.scope_key");
        assertThat(tableExists(dataSource, "reformulation_node_checkpoint")).isTrue();
        for (String column : List.of("id", "proposal_id", "scope_key", "run_id", "task_kind",
                "input_fingerprint", "result_payload", "created_at")) {
            assertThat(columnExists(dataSource, "reformulation_node_checkpoint", column)).as("checkpoint " + column).isTrue();
        }
        assertThat(foreignKeyBindings(dataSource, "reformulation_node_checkpoint", "fk_reform_checkpoint_proposal"))
                .containsExactly("proposal_id->reformulation_proposal.id", "scope_key->reformulation_proposal.scope_key");
        assertThat(foreignKeyBindings(dataSource, "reformulation_node_checkpoint", "fk_reform_checkpoint_run"))
                .containsExactly("run_id->reformulation_run.id");
        for (String column : List.of("scope_key", "project_id", "requirement_id", "source_version_id",
                "snapshot_id", "baseline_payload", "current_revision", "row_version")) {
            assertThat(columnExists(dataSource, "reformulation_proposal", column)).as("proposal " + column).isTrue();
        }
        for (String column : List.of("proposal_id", "scope_key", "revision_number", "revision_payload")) {
            assertThat(columnExists(dataSource, "reformulation_revision", column)).as("revision " + column).isTrue();
        }
        assertThat(foreignKeyBindings(dataSource, "reformulation_proposal", "fk_reform_source"))
                .containsExactly("source_version_id->project_req_version.id",
                        "requirement_id->project_req_version.requirement_id", "scope_key->project_req_version.scope_key");
        assertThat(foreignKeyBindings(dataSource, "reformulation_proposal", "fk_reform_snapshot"))
                .containsExactly("snapshot_id->req_analysis_snapshot.id",
                        "source_version_id->req_analysis_snapshot.requirement_version_id",
                        "requirement_id->req_analysis_snapshot.requirement_id", "project_id->req_analysis_snapshot.project_id",
                        "scope_key->req_analysis_snapshot.scope_key");
        assertThat(foreignKeyBindings(dataSource, "reformulation_revision", "fk_reform_revision_proposal"))
                .containsExactly("proposal_id->reformulation_proposal.id", "scope_key->reformulation_proposal.scope_key");
    }

    private static List<String> foreignKeyBindings(DataSource dataSource, String table, String constraint) throws SQLException {
        var bindings = new java.util.TreeMap<Integer, String>();
        try (Connection connection = dataSource.getConnection();
             ResultSet keys = connection.getMetaData().getImportedKeys(
                     connection.getCatalog(), connection.getSchema(), table)) {
            while (keys.next()) {
                if (constraint.equals(keys.getString("FK_NAME"))) {
                    bindings.put(keys.getInt("KEY_SEQ"), keys.getString("FKCOLUMN_NAME") + "->"
                            + keys.getString("PKTABLE_NAME") + "." + keys.getString("PKCOLUMN_NAME"));
                }
            }
        }
        return List.copyOf(bindings.values());
    }

    private static void assertInventorySchema(DataSource dataSource) throws SQLException {
        var columns = java.util.Map.of(
                "inventory_comparison", List.of("project_id", "snapshot_id", "actor", "fingerprint", "comparison_json",
                        "row_version", "scope_guard_key"),
                "inventory_assertion", List.of("candidate_id", "assertion_json"),
                "inventory_observation", List.of("profile_id", "profile_revision", "actor", "organization_id", "status",
                        "failure_code", "created_at", "observation_json"),
                "inventory_review", List.of("comparison_id", "review_fingerprint", "review_json"),
                "inventory_mapping", List.of("candidate_id", "mapping_json"));
        for (var table : columns.entrySet()) {
            assertThat(tableExists(dataSource, table.getKey())).as(table.getKey()).isTrue();
            for (String column : List.of("id", "repository_id", "scope_key", "branch_name")) {
                assertThat(columnExists(dataSource, table.getKey(), column))
                        .as(table.getKey() + " exact identity " + column).isTrue();
            }
            for (String column : table.getValue()) {
                assertThat(columnExists(dataSource, table.getKey(), column))
                        .as(table.getKey() + " retained evidence " + column).isTrue();
            }
        }
        for (String table : List.of("project_solution", "solution_product")) {
            for (String column : List.of("inventory_comparison_id", "inventory_fingerprint", "inventory_hard_exclusions")) {
                assertThat(columnExists(dataSource, table, column))
                        .as(table + " retained inventory " + column).isTrue();
            }
        }
    }

    private static void assertIntegrationSchema(DataSource dataSource) throws SQLException {
        for (String table : List.of("interop_connection", "interop_operation", "interop_identity", "interop_checkpoint", "interop_event", "interop_publication", "interop_publish_item", "interop_publish_attempt", "interop_file")) {
            assertThat(tableExists(dataSource, table)).as(table).isTrue();
            assertThat(columnExists(dataSource, table, "scope_id")).as(table + " exact scope").isTrue();
        }
        assertThat(columnExists(dataSource, "interop_operation", "result_file_json")).isTrue();
        assertThat(columnExists(dataSource, "interop_operation", "review_fingerprint")).isTrue();
        for (String column : List.of("file_export_json", "base_file_id", "result_file_id"))
            assertThat(columnExists(dataSource, "interop_operation", column)).as(column).isTrue();
        for (String column : List.of("connection_id", "operation_id", "actor", "kind", "profile", "profile_version", "binding_json",
                "sha256", "byte_count", "media_type", "filename", "model_identifier", "review_fingerprint", "losses_json", "content"))
            assertThat(columnExists(dataSource, "interop_file", column)).as("retained binary " + column).isTrue();
        assertThat(columnType(dataSource, "interop_file", "content")).isEqualTo("bytea");
        assertThat(columnExists(dataSource, "interop_identity", "row_version")).isTrue();
        assertThat(columnExists(dataSource, "interop_checkpoint", "context_json")).isTrue();
        assertThat(columnExists(dataSource, "interop_connection", "common_checkpoint_id")).isTrue();
        assertThat(columnExists(dataSource, "interop_checkpoint", "kind")).isTrue();
        assertThat(columnExists(dataSource, "interop_checkpoint", "baseline_json")).isTrue();
        assertThat(columnExists(dataSource, "interop_checkpoint", "publication_completion_json")).isTrue();
        assertThat(columnExists(dataSource, "interop_publish_item", "request_fingerprint")).isTrue();
        assertThat(columnExists(dataSource, "interop_publish_attempt", "lease_epoch")).isTrue();
    }

    @Test
    void bindsExistingWorkspacesToTheOnlyPrimaryRepository() throws Exception {
        DataSource dataSource = isolatedDataSource("workspace_repository_binding");
        migrateJgit(dataSource);
        installApplicationAtVersion(dataSource, "3");
        execute(dataSource, """
                insert into system_repository (
                    repository_id,
                    display_name,
                    topology_mode,
                    default_branch,
                    primary_repo,
                    created_at,
                    storage_repository_name,
                    slug,
                    visibility,
                    lifecycle_state,
                    owner_type,
                    owner_id,
                    created_by,
                    updated_at)
                values (
                    'primary-repository',
                    'Primary',
                    'INTERNAL_SHARED',
                    'draft',
                    true,
                    current_timestamp,
                    'taxonomy-dsl',
                    'shared-architecture',
                    'ORGANIZATION',
                    'ACTIVE',
                    'SYSTEM',
                    'system',
                    'system',
                    current_timestamp)
                """);
        execute(dataSource, """
                insert into user_workspace (
                    workspace_id,
                    username,
                    display_name,
                    current_branch,
                    base_branch,
                    shared,
                    created_at,
                    provisioning_status,
                    topology_mode,
                    archived,
                    is_default,
                    source_branch,
                    relationship_type)
                values (
                    'legacy-workspace',
                    'alice',
                    'Legacy workspace',
                    'alice/workspace',
                    'draft',
                    false,
                    current_timestamp,
                    'READY',
                    'INTERNAL_SHARED',
                    false,
                    true,
                    'draft',
                    'WORKING_COPY')
                """);

        TaxonomySchemaMigrationConfig.migrateApplicationSchema(
                Flyway.configure().dataSource(dataSource).load().getConfiguration());

        assertThat(singleString(dataSource, """
                select source_repository_id
                from user_workspace
                where workspace_id = 'legacy-workspace'
                """))
                .isEqualTo("primary-repository");
        assertThatThrownBy(() -> execute(dataSource, """
                update user_workspace
                set source_repository_id = 'missing-repository'
                where workspace_id = 'legacy-workspace'
                """))
                .isInstanceOf(SQLException.class);
    }

    @Test
    void refusesToBindExistingWorkspacesWithoutExactlyOnePrimaryRepository() throws Exception {
        DataSource dataSource = isolatedDataSource("workspace_repository_binding_failure");
        migrateJgit(dataSource);
        installApplicationAtVersion(dataSource, "3");
        execute(dataSource, """
                insert into user_workspace (
                    workspace_id,
                    username,
                    display_name,
                    current_branch,
                    shared,
                    created_at,
                    provisioning_status,
                    topology_mode,
                    archived,
                    is_default)
                values (
                    'unbound-workspace',
                    'alice',
                    'Unbound workspace',
                    'draft',
                    false,
                    current_timestamp,
                    'READY',
                    'INTERNAL_SHARED',
                    false,
                    true)
                """);

        assertThatThrownBy(() -> TaxonomySchemaMigrationConfig.migrateApplicationSchema(
                Flyway.configure().dataSource(dataSource).load().getConfiguration()))
                .hasStackTraceContaining("expected exactly one primary repository");
    }

    @Test
    void refusesToBaselineAPartialLegacySchema() throws Exception {
        DataSource dataSource = isolatedDataSource("partial_schema");
        migrateJgit(dataSource);
        execute(dataSource, """
                create table app_user (
                    id bigint generated by default as identity primary key,
                    username varchar(255) not null unique,
                    password_hash varchar(255) not null,
                    enabled boolean not null,
                    must_change_password boolean not null,
                    display_name varchar(255),
                    email varchar(255)
                )
                """);

        assertThatThrownBy(() -> TaxonomySchemaMigrationConfig.migrateApplicationSchema(
                Flyway.configure().dataSource(dataSource).load().getConfiguration()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unsafe partial Taxonomy application schema")
                .hasMessageContaining("taxonomy_node");
        assertThat(tableExists(dataSource, TaxonomySchemaMigrationConfig.HISTORY_TABLE))
                .isFalse();
    }

    private static void insertLegacyAnalysisJob(DataSource dataSource) throws SQLException {
        execute(dataSource, """
                insert into system_repository (
                    repository_id, display_name, topology_mode, default_branch,
                    primary_repo, created_at, storage_repository_name, slug,
                    visibility, lifecycle_state, owner_type, owner_id,
                    created_by, updated_at)
                values (
                    'primary-repository', 'Primary', 'INTERNAL_SHARED', 'main',
                    true, current_timestamp, 'taxonomy-dsl', 'shared-architecture',
                    'ORGANIZATION', 'ACTIVE', 'SYSTEM', 'system', 'system', current_timestamp)
                """);
        execute(dataSource, """
                insert into arch_project (
                    id, scope_key, owner_username, project_key, title, status,
                    created_at, updated_at, row_version,
                    repository_id, workspace_scope, branch_name)
                values (
                    3901, 'v2|r18:primary-repository|s7:CENTRAL|b4:main', 'architect',
                    'LEGACY-REASON-PROJECT', 'Legacy reason project', 'ACTIVE',
                    current_timestamp, current_timestamp, 0,
                    'primary-repository', 'CENTRAL', 'main')
                """);
        execute(dataSource, """
                insert into req_analysis_job (
                    id, scope_key, project_id, status, idempotency_key, provider,
                    max_architecture_nodes, requested_by, created_at, total_items,
                    successful_items, partial_items, failed_items, row_version)
                values (
                    'job-before-reason-length', 'v2|r18:primary-repository|s7:CENTRAL|b4:main',
                    3901, 'PENDING', 'legacy-reason-job', 'MOCK', 25, 'architect',
                    current_timestamp, 2, 0, 0, 0, 7)
                """);
    }

    private static void migrateJgit(DataSource dataSource) {
        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations(CoreSchemaMigrations.POSTGRESQL_LOCATION)
                .table(CoreSchemaMigrations.SCHEMA_HISTORY_TABLE)
                .load();
        new JgitStorageSchemaMigrationConfig()
                .jgitStorageFlywayMigrationStrategy(false)
                .migrate(flyway);
    }

    private static void installApplicationBaseline(DataSource dataSource) {
        installApplicationAtVersion(dataSource, "1");
    }

    private static void installApplicationAtVersion(DataSource dataSource, String version) {
        Flyway.configure()
                .dataSource(dataSource)
                .locations(TaxonomySchemaMigrationConfig.POSTGRES_LOCATION)
                .table(TaxonomySchemaMigrationConfig.HISTORY_TABLE)
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .baselineDescription("before Taxonomy application schema")
                .target(version)
                .load()
                .migrate();
    }

    private static DataSource isolatedDataSource(String schema) throws SQLException {
        DataSource admin = baseDataSource();
        execute(admin, "drop schema if exists " + schema + " cascade");
        execute(admin, "create schema " + schema);
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setUrl(withCurrentSchema(database.getJdbcUrl(), schema));
        dataSource.setUsername(database.getUsername());
        dataSource.setPassword(database.getPassword());
        return dataSource;
    }

    private static String withCurrentSchema(String jdbcUrl, String schema) {
        return jdbcUrl + (jdbcUrl.contains("?") ? "&" : "?")
                + "currentSchema=" + schema;
    }

    private static DataSource baseDataSource() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setUrl(database.getJdbcUrl());
        dataSource.setUsername(database.getUsername());
        dataSource.setPassword(database.getPassword());
        return dataSource;
    }

    private static boolean tableExists(DataSource dataSource, String table) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             ResultSet resultSet = connection.getMetaData().getTables(
                     connection.getCatalog(), connection.getSchema(), table, new String[] {"TABLE"})) {
            return resultSet.next();
        }
    }

    private static boolean columnExists(
            DataSource dataSource, String table, String column) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             ResultSet resultSet = connection.getMetaData().getColumns(
                     connection.getCatalog(), connection.getSchema(), table, column)) {
            return resultSet.next();
        }
    }

    private static List<String> successfulVersions(DataSource dataSource) throws SQLException {
        List<String> versions = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "select version from " + TaxonomySchemaMigrationConfig.HISTORY_TABLE
                             + " where success = true and version is not null"
                             + " order by installed_rank")) {
            while (resultSet.next()) {
                versions.add(resultSet.getString(1));
            }
        }
        return versions;
    }

    private static long singleLong(DataSource dataSource, String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }

    private static String singleString(DataSource dataSource, String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getString(1);
        }
    }

    private static double singleDouble(DataSource dataSource, String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getDouble(1);
        }
    }

    private static String columnType(DataSource dataSource, String table, String column)
            throws SQLException {
        try (Connection connection = dataSource.getConnection();
             ResultSet resultSet = connection.getMetaData().getColumns(
                     connection.getCatalog(), connection.getSchema(), table, column)) {
            assertThat(resultSet.next()).as(table + "." + column).isTrue();
            return resultSet.getString("TYPE_NAME");
        }
    }

    private static void execute(DataSource dataSource, String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
