package com.taxonomy.browser;

import static org.junit.jupiter.api.Assertions.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class ParityTest {
    private static String encode(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(UTF_8));
    }

    private static String project(String title, String detail) {
        return "project P-1 {\n  title: \"" + title + "\";\n  description: \"" + detail + "\";\n}\n";
    }

    @Test void jvmReference() throws Exception {
        var rows = new ArrayList<String>();
        var docs = new ArrayList<String>();
        for (String path : new String[]{
                "../taxonomy-app/src/test/resources/scenarios/antragsbearbeitung-v1.taxdsl",
                "../taxonomy-portfolio/src/test/resources/intake/architecture-reuse-source.taxdsl"}) {
            String text = Files.readString(Path.of(path), UTF_8);
            assertTrue(TaxDsl.blockCount(text) > 0);
            docs.add(text);
        }
        docs.add("");
        docs.add("# comment\r\nunknown EXT {\r\n x-title: \"Ä 🧭 # abc\";\r\n}\r\n");
        docs.add("view V {\n include: A;\n include: B;\n}\n");
        docs.add("element S type System {\n title: \"A \\\"quoted\\\" value\";\n}\n");
        docs.add("requirement R {\n text: \"missing closing brace\";\n");
        var large = new StringBuilder();
        for (int i=0;i<500;i++) large.append("requirement R-").append(i).append(" {\n text: \"Test\";\n}\n");
        docs.add(large.toString());
        String base = project("Base","Old");
        String left = project("Öffentlich","Old");
        String right = project("Base","New");
        String merged = TaxDsl.mergeDsl(base,left,right);
        assertTrue(merged.contains("Öffentlich") && merged.contains("New") && merged.contains("\"conflicts\":[]"));
        assertTrue(TaxDsl.mergeDsl(base,left,project("Other","Old")).contains("project:P-1:title"));
        for (String doc : docs) {
            var canonical = TaxDsl.canonicalize(doc);
            assertEquals(canonical, TaxDsl.canonicalize(canonical));
            rows.add("parse\t" + encode(doc) + "\t" + TaxDsl.blockCount(doc) + "\t" + encode(canonical) + "\t" + encode(TaxDsl.parseDsl(doc)));
        }
        var cases = new ArrayList<String[]>();
        cases.add(new String[]{base,left,right});
        cases.add(new String[]{base,left,project("Other","Old")});
        cases.add(new String[]{base,"",left});
        cases.add(new String[]{"",left,right});
        cases.add(new String[]{base,base+base,base});
        cases.add(new String[]{"",docs.get(3),docs.get(4)});
        String view = docs.get(4);
        cases.add(new String[]{view,view.replace("A;","C;"),view.replace("B;","D;")});
        String req = "projectRequirement P-1 R-1 {\n text: \"A\";\n}\n";
        cases.add(new String[]{req,req.replace("A","B"),req.replace("A","C")});
        String element = docs.get(5);
        cases.add(new String[]{element,element.replace("System","Component"),element.replace("value","text")});
        for (var doc : docs.subList(0,2)) cases.add(new String[]{doc,doc+left,doc+view});
        for (int i=0;i<50;i++) {
            cases.add(new String[]{base,project("L"+i,"Old"),project(i%2==0?"Base":"R"+i,"D"+i)});
        }
        for (var c : cases) {
            for (int side : new int[]{1,2}) {
                String a = c[0], b = c[side], d = c[3-side];
                rows.add("merge\t"+encode(a)+"\t"+encode(b)+"\t"+encode(d)+"\t"+encode(TaxDsl.mergeDsl(a,b,d)));
            }
        }
        Files.write(Path.of("target/parity.tsv"),rows,UTF_8);
    }
}
