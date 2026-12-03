package com.taxonomy.tooling;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import org.junit.jupiter.api.function.Executable;
import static org.junit.jupiter.api.Assertions.*;
class StandaloneUiAuthorityVersionTest {
 @Test void canonicalCiSelectsRealDocumentAndRenderingEvidenceWhileSliceKeepsItsExistingOwner() throws Exception {
  var build=XmlSupport.parse(JavascriptJUnitBridge.root().resolve("taxonomy-build/pom.xml")).getDocumentElement();
  var profiles=XmlSupport.children(XmlSupport.child(build,"profiles"),"profile");
  var ci=profiles.stream().filter(p -> XmlSupport.childText(p,"id").equals("ci")).findFirst().orElseThrow();
  assertEquals("true",XmlSupport.childText(XmlSupport.child(ci,"properties"),"documentTemplateE2E"));
  assertEquals("true",XmlSupport.childText(XmlSupport.child(ci,"properties"),"documentTemplateRenderPreview"));
  var slice=profiles.stream().filter(p -> XmlSupport.childText(p,"id").equals("ci-app-test-shards-core")).findFirst().orElseThrow();
  assertEquals("false",XmlSupport.childText(XmlSupport.child(slice,"properties"),"documentTemplateE2E"));
 }
 @Test void standaloneOwnersDoNotDependOnApplicationReleaseVersion() throws Exception {
  var root=JavascriptJUnitBridge.root();
  var ui=XmlSupport.parse(root.resolve(".github/ui-verification-pom.xml")).getDocumentElement();
  assertNull(XmlSupport.child(ui,"parent"),"Application release/version bump must not break independently invoked UI/image/product owners");
  var reactor=XmlSupport.parse(root.resolve("pom.xml")).getDocumentElement();
  assertEquals(XmlSupport.childText(XmlSupport.child(reactor,"parent"),"version"),XmlSupport.childText(XmlSupport.child(ui,"properties"),"spring-boot.version"));
  assertEquals(XmlSupport.childText(XmlSupport.child(reactor,"properties"),"java.version"),XmlSupport.childText(XmlSupport.child(ui,"properties"),"maven.compiler.release"));
  assertEquals("1",XmlSupport.childText(ui,"version"));
 }
 @Test void standalonePluginPinsFollowTheManagedBuildToolVersionsInEveryProfile() throws Exception {
  var ui=XmlSupport.parse(JavascriptJUnitBridge.root().resolve(".github/ui-verification-pom.xml")).getDocumentElement();
  var properties=XmlSupport.child(ui,"properties");
  var managedPlugins=Map.of(
    "org.apache.maven.plugins:maven-compiler-plugin","compiler",
    "org.apache.maven.plugins:maven-resources-plugin","resources",
    "org.apache.maven.plugins:maven-jar-plugin","jar",
    "org.apache.maven.plugins:maven-surefire-plugin","surefire",
    "org.apache.maven.plugins:maven-failsafe-plugin","failsafe",
    "com.github.eirslett:frontend-maven-plugin","frontend");
  var covered=new HashSet<String>();
  var checks=new ArrayList<Executable>();
  for(var plugin:XmlSupport.descendants(ui,"plugin")) {
   String version=XmlSupport.childText(plugin,"version");
   if(version.isBlank()) continue;
   String group=XmlSupport.childText(plugin,"groupId");
   String coordinate=(group.isBlank()?"org.apache.maven.plugins":group)+":"+XmlSupport.childText(plugin,"artifactId");
   assertTrue(managedPlugins.containsKey(coordinate),"Expose the effective reactor version for every standalone plugin: "+coordinate);
   String resolved=version.startsWith("${")&&version.endsWith("}")
     ?XmlSupport.childText(properties,version.substring(2,version.length()-1)):version;
   String managed=managedPluginVersion(managedPlugins.get(coordinate));
   checks.add(() -> assertEquals(managed,resolved,
     "The independent UI authority must use the plugin already managed and seeded by the reactor: "+coordinate));
   covered.add(coordinate);
  }
  assertEquals(managedPlugins.keySet(),covered,"Cover every standalone plugin, including profile-specific declarations");
  assertAll("All standalone Maven plugin pins must match the reactor",checks);
 }
 private static String managedPluginVersion(String plugin) {
  String version=System.getProperty("taxonomy.fixture.maven."+plugin+".version");
  assertNotNull(version,"Maven must expose its effective "+plugin+" plugin version");
  assertTrue(version.matches("[0-9][0-9A-Za-z.-]*"),"The effective "+plugin+" plugin version must be resolved");
  return version;
 }
}
