package com.taxonomy.dsl.model;

import com.taxonomy.dsl.parser.TaxDslParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RelationRationalesTest {
    @Test
    void reasonsAreDirectionalTypedAndBoundToTheDeclaredEdge() {
        var document = new TaxDslParser().parse("""
                relation UA-1 USES CR-1 {
                  x-rationale: "  Login via the company identity provider.  ";
                }
                evidence EV1 {
                  for-relation: "UA-1 USES CR-1";
                  summary: "Supplemental evidence.";
                }
                evidence EV2 {
                  for-relation: "UA-1 SUPPORTS BP-1";
                  summary: "Employees report hours.";
                }
                evidence EV3 {
                  for-relation: "UA-1 SUPPORTS BP-1";
                  summary: "Employees report hours.";
                }
                evidence EV4 {
                  for-relation: "BP-1 SUPPORTS UA-1";
                  summary: "Reverse statement without a declared edge.";
                }
                evidence EV5 {
                  for-relation: "UA-1 SUPPORTS BP-1 trailing";
                  summary: "Invalid identity.";
                }
                relation UA-1 SUPPORTS BP-1 {
                  status: "accepted";
                }
                relation UA-1 USES CR-2 {
                  x-rationale: "First";
                }
                relation UA-1 USES CR-2 {
                  x-rationale: "Different";
                }
                """, "architecture.taxdsl");
        var reasons = RelationRationales.from(document);
        assertEquals(2, reasons.size());
        assertEquals("Login via the company identity provider.",
                reasons.get(new RelationRationales.Edge("UA-1", "USES", "CR-1")));
        assertEquals("Employees report hours.",
                reasons.get(new RelationRationales.Edge("UA-1", "SUPPORTS", "BP-1")));
    }
}
