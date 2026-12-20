package com.taxonomy.architecture.service;

import com.taxonomy.architecture.service.CapabilityMigration.Assignment;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CapabilityMigrationTest {
    @Test
    void explainsSharedServiceAndOrdersItsPrerequisites() {
        var a = new Assignment("A", "mail", "inbox", "IT", "DA-example", Set.of("login"));
        var b = new Assignment("B", "mail", "local", "", "", Set.of());
        var shared = new Assignment("B", "mail", "inbox", "IT", "DA-example", Set.of("login"));
        var login = new Assignment("A", "identity", "login", "IT", "DA-example", Set.of());
        var result = CapabilityMigration.compare(List.of(a,b,login), List.of(a,shared,login));
        assertEquals(List.of("login","inbox"),result.migrationOrder());
        assertEquals(2,result.target().get("mail").size());
        assertTrue(result.findings().toString().contains("Current review parallel"));
        assertTrue(result.findings().toString().contains("no owner"));
        assertTrue(CapabilityMigration.compare(List.of(login),List.of(login)).findings().isEmpty());
        var conflict = new Assignment("B","mail","inbox","Other","ref",Set.of());
        assertTrue(CapabilityMigration.compare(List.of(),List.of(a,conflict,login))
                .findings().toString().contains("conflicting"));
        assertThrows(IllegalArgumentException.class, () -> CapabilityMigration.compare(List.of(), List.of(a)));
        var cycle = new Assignment("A","identity","login","IT","ref",Set.of("inbox"));
        assertThrows(IllegalArgumentException.class, () -> CapabilityMigration.compare(List.of(), List.of(a,cycle)));
    }
}
