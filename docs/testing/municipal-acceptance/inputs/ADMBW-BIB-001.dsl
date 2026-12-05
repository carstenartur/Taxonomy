element capability type Capability {
  title: "Bibliotheksauskunft";
  description: "Freigegebene Besuchsinformationen bereitstellen.";
  x-admbw-catalogue-guid: "{30000000-0000-0000-0000-000000000001}";
  x-admbw-catalogue-reference: "Synthetischer Testkatalog, Referenz 1";
}
element service type CoreService {
  title: "Auskunftsdienst";
  description: "Zeigt Öffnungszeiten der Stadtbibliothek an.";
  x-admbw-type: "ServiceSpecification";
}
relation service FULFILLS capability {
  status: "accepted";
}
element constraint type Component {
  title: "Freigabe erforderlich";
  description: "Die Auskunft enthält die zur Veröffentlichung freigegebenen Öffnungszeiten.";
  x-admbw-type: "OperationalConstraint";
}
element subject type Component {
  title: "Bibliotheksauskunft erteilen";
  description: "Die Auskunftsstelle erfüllt die Freigabebedingung.";
  x-admbw-type: "OperationalRole";
  x-admbw-catalogue-guid: "{30000000-0000-0000-0000-000000000002}";
  x-admbw-catalogue-reference: "Synthetischer Testkatalog, Referenz 2";
}
element realizer type Component {
  title: "Auskunftsarbeitsplatz";
  description: "Arbeitsplatz des Auskunftsdienstes.";
  x-admbw-type: "CapabilityConfiguration";
}
requirement BIB-1 {
  title: "Öffnungszeiten anzeigen";
  text: "Der Auskunftsdienst muss die freigegebenen Öffnungszeiten der Stadtbibliothek anzeigen.";
  x-content-hash: "38674cb56fb519fd4771d531fa2e2d964a08d3353013ebeb1f0913e68143ff7c";
  x-planning.pruefung.origin: "MANUAL";
  x-planning.pruefung.profile: "admbw-r7";
  x-planning.pruefung.value.boundHash: "38674cb56fb519fd4771d531fa2e2d964a08d3353013ebeb1f0913e68143ff7c";
  x-planning.pruefung.value.boundVersion: 1;
  x-planning.pruefung.value.constraintSubject: "subject";
  x-planning.pruefung.value.derivedFrom: "constraint";
  x-planning.pruefung.value.realizer: "realizer";
  x-planning.pruefung.value.requirementType: "FunctionalRequirement";
  x-planning.pruefung.version: 1;
  x-version: 1;
}
source architecture-brief {
  type: architecture-brief;
  title: "Architecture brief";
  x-brief.field.objective: "Auskunft zu Öffnungszeiten für Gäste der Stadtbibliothek";
  x-brief.ref.delivery.role: "binding";
  x-brief.ref.delivery.rule: "admbw-2026.05-fffmlv-2.0-c1-s1-r7-whole-checkpoint";
  x-brief.ref.delivery.scope: "architecture";
  x-brief.ref.delivery.source: "plan-source-3de3d3c7-cb7c-3bb4-baba-1595f8f170e2";
  x-brief.ref.delivery.sourceFragment: "plan-fragment-0c88cf9f-3966-3c24-a713-e045a0cc8d06";
  x-brief.ref.delivery.sourceVersion: "plan-version-bfeba494-e300-347d-bdb2-327ba9a1d968";
  x-brief.version: 1;
}
source plan-source-3de3d3c7-cb7c-3bb4-baba-1595f8f170e2 {
  type: reference;
  title: "ADMBw / FFFmLV";
  canonicalIdentifier: "ADMBw / FFFmLV";
  x-planning-owned: "true";
}
sourceVersion plan-version-bfeba494-e300-347d-bdb2-327ba9a1d968 {
  source: "plan-source-3de3d3c7-cb7c-3bb4-baba-1595f8f170e2";
  versionLabel: "2026.05 / 2.0";
  x-planning-owned: "true";
}
sourceFragment plan-fragment-0c88cf9f-3966-3c24-a713-e045a0cc8d06 {
  sourceVersion: "plan-version-bfeba494-e300-347d-bdb2-327ba9a1d968";
  sectionPath: "3.2.6.1, 3.2.8.3";
  x-planning-owned: "true";
}
