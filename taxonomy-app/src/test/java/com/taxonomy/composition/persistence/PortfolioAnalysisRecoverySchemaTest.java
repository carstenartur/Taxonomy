package com.taxonomy.composition.persistence;

import com.taxonomy.portfolio.model.PortfolioAnalysisRecoveryReceipt;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.dialect.PostgreSQLDialect;
import org.hibernate.mapping.Column;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class PortfolioAnalysisRecoverySchemaTest {
    @Test
    void postgresDecisionUsesTheTextTypeCreatedByTheVersionedMigration() throws Exception {
        var registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", PostgreSQLDialect.class.getName())
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .build();
        try {
            // Resolve the real Hibernate mapping with PostgreSQL's dialect, without a database.
            // A plain @Lob String resolves to oid here, even though HSQL fixtures accept CLOB.
            var metadata = new MetadataSources(registry).addAnnotatedClass(PortfolioAnalysisRecoveryReceipt.class)
                    .buildMetadata();
            var table = metadata.getEntityBinding(PortfolioAnalysisRecoveryReceipt.class.getName()).getTable();
            var decision = table.getColumn(new Column("decision_json"));
            assertThat(decision).isNotNull();
            String mappedType = decision.getSqlType(metadata);
            assertThat(mappedType).isEqualToIgnoringCase("text");

            String sql;
            try (var input = new ClassPathResource(
                    "db/migration/taxonomy/postgresql/V69__portfolio_analysis_recovery.sql").getInputStream()) {
                sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }
            var definition = Pattern.compile("(?im)^\\s*decision_json\\s+(\\w+)\\s+NOT\\s+NULL").matcher(sql);
            assertThat(definition.find()).as("Versioned recovery decision column").isTrue();
            assertThat(definition.group(1)).isEqualToIgnoringCase(mappedType);
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
