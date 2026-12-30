package com.taxonomy.tooling;

import org.w3c.dom.Element;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static com.taxonomy.tooling.XmlSupport.*;

/** Copy the reactor pins without making independent Maven builds inherit the application. */
final class DependencyPins {
    private DependencyPins() {}

    private record Edit(Path file, String text) {}

    static int run(String[] args, Path root, PrintStream out, PrintStream error) {
        boolean write = args.length == 1 && args[0].equals("--write");
        if (args.length != 0 && !write) {
            error.println("Usage: sync-dependency-pins [--write]");
            return 2;
        }
        try {
            root = root.toRealPath();
            var edits = new ArrayList<Edit>();
            var parent = one(project(root.resolve("pom.xml")), "parent");
            if (!coordinate(parent, "org.springframework.boot", "spring-boot-starter-parent")) {
                throw new IOException("Expected the Spring Boot parent in pom.xml");
            }
            var ui = root.resolve(".github/ui-verification-pom.xml");
            plan(edits, ui, one(project(ui), "properties"), "spring-boot.version",
                    literal(parent, "version"), out);

            var tooling = project(root.resolve("taxonomy-tooling/pom.xml"));
            var seed = children(one(tooling, "profiles"), "profile").stream()
                    .filter(p -> "ci-dependency-seed".equals(childText(p, "id"))).toList();
            if (seed.size() != 1) throw new IOException("Expected one ci-dependency-seed profile");
            String client = literal(httpClient(seed.getFirst()), "version");
            for (String name : List.of("alfabet", "leanix")) {
                var file = root.resolve("plugins/taxonomy-" + name + "-plugin/pom.xml");
                plan(edits, file, httpClient(project(file)), "version", client, out);
            }
            if (!write && !edits.isEmpty()) {
                error.println("Run bash .github/scripts/taxonomy-tooling.sh sync-dependency-pins --write");
                return 1;
            }
            for (var edit : edits) Files.writeString(edit.file(), edit.text());
            return 0;
        } catch (IOException failure) {
            error.println("Cannot sync dependency pins: " + failure.getMessage());
            return 1;
        }
    }

    private static Element project(Path pom) throws IOException {
        if (!pom.toRealPath().equals(pom)) throw new IOException("Refusing symbolic link: " + pom);
        return parse(pom).getDocumentElement();
    }

    private static Element one(Element parent, String name) throws IOException {
        var nodes = children(parent, name);
        if (nodes.size() != 1) throw new IOException("Expected exactly one " + name);
        return nodes.getFirst();
    }

    private static boolean coordinate(Element dependency, String group, String artifact) {
        return group.equals(childText(dependency, "groupId"))
                && artifact.equals(childText(dependency, "artifactId"));
    }

    private static Element httpClient(Element owner) throws IOException {
        var matches = children(one(owner, "dependencies"), "dependency").stream()
                .filter(d -> coordinate(d, "org.apache.httpcomponents.client5", "httpclient5")).toList();
        if (matches.size() != 1) throw new IOException("Expected exactly one HttpClient 5 dependency");
        return matches.getFirst();
    }

    private static String literal(Element owner, String name) throws IOException {
        String value = text(one(owner, name));
        if (!value.matches("[0-9][0-9A-Za-z._+-]*")) throw new IOException("Expected a literal " + name);
        return value;
    }

    // Only replace the selected version, preserving comments, whitespace and unrelated pins.
    private static void plan(List<Edit> edits, Path file, Element owner, String name,
                             String expected, PrintStream out) throws IOException {
        String current = literal(owner, name);
        if (expected.equals(current)) return;
        String text = Files.readString(file);
        String prefix = name.equals("version") ? "<artifactId>\\s*httpclient5\\s*</artifactId>\\s*" : "";
        var match = Pattern.compile(prefix + "<" + Pattern.quote(name) + ">\\s*("
                + Pattern.quote(current) + ")\\s*</" + Pattern.quote(name) + ">").matcher(text);
        if (!match.find()) throw new IOException("Cannot locate pin in " + file);
        String updated = text.substring(0, match.start(1)) + expected + text.substring(match.end(1));
        if (match.find()) throw new IOException("Ambiguous pin in " + file);
        var checked = parse(new ByteArrayInputStream(updated.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
        var target = name.equals("version") ? httpClient(checked) : one(checked, "properties");
        if (!expected.equals(literal(target, name))) throw new IOException("Incorrect pin in " + file);
        out.println(file + ": " + current + " -> " + expected);
        edits.add(new Edit(file, updated));
    }
}
