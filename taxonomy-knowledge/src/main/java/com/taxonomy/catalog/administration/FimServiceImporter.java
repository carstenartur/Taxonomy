package com.taxonomy.catalog.administration;

import com.taxonomy.dto.AdministrativeSourceMatch.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.util.*;

import static com.taxonomy.dto.AdministrativeSourceMatch.Level.*;
import static com.taxonomy.dto.AdministrativeSourceMatch.Role.*;

/** Offline adapter for FIM Portal v1 LeistungSteckbriefOut and its paginated result. */
final class FimServiceImporter {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    static final int MAX_RECORDS = 200;
    private FimServiceImporter() {}

    static List<Source> parse(ObjectMapper mapper, byte[] bytes, String sha256) {
        if (bytes.length == 0 || bytes.length > MAX_BYTES) throw invalid("Invalid FIM file size");
        JsonNode root;
        try {
            root = mapper.reader().with(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(tools.jackson.databind.DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(bytes);
        } catch (JacksonException e) {
            throw invalid("Invalid FIM JSON");
        }
        if (root == null || !root.isObject()) throw invalid("A FIM service or search result is required");
        var items = root.get("items");
        if (items == null) return List.of(record(root, sha256));
        if (!items.isArray() || items.isEmpty() || items.size() > MAX_RECORDS)
            throw invalid("A FIM result page must contain 1 to 200 records");
        var entries = new TreeMap<String, Source>();
        for (var item : items) {
            var source = record(item, sha256);
            if (entries.put(source.scheme() + "/" + source.externalId(), source) != null) throw invalid("Duplicate FIM service key");
        }
        return List.copyOf(entries.values());
    }

    private static Source record(JsonNode row, String sha256) {
        if (row.has("leistungsschluessel")) return service(row,sha256);
        if (row.has("detaillierungsstufe")) return process(row,sha256);
        if (row.has("feldart")) return field(row,sha256);
        throw invalid("Expected a FIM service, process or building-kit data field");
    }

    private static Source process(JsonNode row, String sha) {
        String id = code(row,"id","[0-9]{14}");
        String version = code(row,"version","[0-9]{1,6}(?:\\.[0-9]{1,6}){1,2}");
        String detail = code(row,"detaillierungsstufe","10[1-5]");
        String area = code(row,"verwaltungspolitische_kodierung","[0-9]{1,12}");
        String authority = row.hasNonNull("fachlich_freigebende_stelle") ? text(row,"fachlich_freigebende_stelle",512) : "FIM Portal";
        var attributes = new TreeMap<String,String>();
        attributes.put("id",id); attributes.put("detaillierungsstufe",detail); attributes.put("verwaltungspolitische_kodierung",area);
        if (row.hasNonNull("leistungssteckbrief"))
            attributes.put("leistungsschluessel",code(row.get("leistungssteckbrief"),"leistungsschluessel","[0-9]{14}"));
        int status = status(row);
        var roles = "13".equals(area) && authority.endsWith("M-V") ? List.of(new Responsibility(STATE,PUBLICATION)) : List.<Responsibility>of();
        return new Source("FIM-PROZESS",id + "/" + detail + "/" + area,text(row,"name",512),Kind.PROCESS,authority,
                roles.isEmpty() ? "DE" : "DE-MV",roles,"https://fimportal.de/api/v0/processes/" + id + "/" + version + "/" + detail + "/" + area,
                version,Integer.toString(status),released(row,status),List.of(),sha,attributes,List.of());
    }

    private static Source field(JsonNode row,String sha) {
        String namespace = text(row,"namespace",64);
        if (!namespace.equals("baukasten")) throw invalid("Only fields in the FIM building-kit namespace are supported");
        String id = code(row,"fim_id","F[0-9]{8,16}");
        String version = code(row,"fim_version","[0-9]{1,6}(?:\\.[0-9]{1,6}){1,2}");
        String fieldKind = code(row,"feldart","input|select|label|hidden|locked");
        String dataType = code(row,"datentyp","text|text_latin|date|time|datetime|bool|num|num_int|num_currency|file|obj");
        String authority = row.hasNonNull("status_gesetzt_durch") ? text(row,"status_gesetzt_durch",512) : "FIM Portal";
        int status = status(row);
        var roles = authority.equals("Bundesredaktion") ? List.of(new Responsibility(FEDERAL,PUBLICATION)) : List.<Responsibility>of();
        return new Source("FIM-DATENFELD",id,text(row,"name",512),Kind.DATA_FIELD,authority,"DE",roles,
                "https://fimportal.de/api/v1/fields/baukasten/" + id + "/" + version,version,Integer.toString(status),
                released(row,status),List.of(),sha,Map.of("namespace",namespace,"feldart",fieldKind,"datentyp",dataType),List.of());
    }

    private static boolean released(JsonNode row,int status) {
        return status >= 4 && status <= 6 && (!row.has("is_latest") || row.path("is_latest").asBoolean(false));
    }

    private static String code(JsonNode row,String key,String pattern) {
        String value = text(row,key,64);
        if (!value.matches(pattern)) throw invalid("Invalid FIM identifier or type in " + key);
        return value;
    }

    private static int status(JsonNode row) {
        var statusField = row.get("freigabe_status");
        int status = 0;
        if (statusField != null && !statusField.isNull()) {
            if (!statusField.isIntegralNumber() || !statusField.canConvertToInt()) throw invalid("Invalid FIM release status");
            status = statusField.intValue();
            if (status < 1 || status > 8) throw invalid("Unknown FIM release status");
        }
        return status;
    }

    private static Source service(JsonNode row, String sha256) {
        String key = text(row, "leistungsschluessel", 14);
        if (!key.matches("[0-9]{14}")) throw invalid("Invalid FIM Leistungsschluessel");
        String title = text(row, "title", 512);
        String editor = text(row, "redaktion_id", 64);
        String version = row.hasNonNull("geaendert_datum_zeit") ? text(row, "geaendert_datum_zeit", 64)
                : row.hasNonNull("erstellt_datum_zeit") ? text(row, "erstellt_datum_zeit", 64) : null;
        if (version != null) {
            try { java.time.OffsetDateTime.parse(version); }
            catch (java.time.format.DateTimeParseException invalidDate) { throw invalid("Invalid FIM timestamp"); }
        }
        int status = status(row);
        var types = row.get("typisierung");
        if (types == null || !types.isArray() || types.size() > 24) throw invalid("Invalid FIM typisierung");
        var responsibilities = new LinkedHashSet<Responsibility>();
        for (var type : types) {
            if (!type.isString()) throw invalid("Invalid FIM typisierung");
            String code = type.asString();
            switch (code) {
                case "1" -> { add(responsibilities, FEDERAL, REGULATION); add(responsibilities, FEDERAL, EXECUTION); }
                case "2a","3a","2/3a" -> { add(responsibilities, FEDERAL, REGULATION); add(responsibilities, STATE, EXECUTION); }
                case "2b","3b","2/3b" -> { add(responsibilities, FEDERAL, REGULATION); add(responsibilities, STATE, IMPLEMENTING_RULES); add(responsibilities, MUNICIPAL, EXECUTION); }
                case "2","3","2/3" -> { add(responsibilities, FEDERAL, REGULATION); possibleExecution(responsibilities); }
                case "4a" -> { add(responsibilities, STATE, REGULATION); add(responsibilities, STATE, EXECUTION); }
                case "4b" -> { add(responsibilities, STATE, REGULATION); add(responsibilities, MUNICIPAL, EXECUTION); }
                case "4" -> { add(responsibilities, STATE, REGULATION); possibleExecution(responsibilities); }
                case "5" -> { add(responsibilities, MUNICIPAL, REGULATION); add(responsibilities, MUNICIPAL, EXECUTION); }
                case "6","7","8","9","10","11","12" -> { /* No division of competencies asserted by these types. */ }
                default -> throw invalid("Unrecognised FIM typisierung");
            }
        }
        var successors = new LinkedHashSet<String>();
        var replacements = row.get("replacements");
        if (replacements != null) {
            if (!replacements.isArray() || replacements.size() > 64) throw invalid("Invalid FIM replacements");
            for (var pair : replacements) {
                if (!pair.isArray() || pair.size() != 2 || !pair.get(0).isString()
                        || !pair.get(0).asString().matches("[0-9]{14}")) throw invalid("Invalid FIM successor");
                successors.add(pair.get(0).asString());
            }
        }
        return new Source("FIM-LEIKA", key, title, Kind.SERVICE, "FIM Portal / " + editor, "DE",
                List.copyOf(responsibilities), "https://fimportal.de/api/v1/leistung-steckbriefe/" + key, version,
                status == 0 ? "UNKNOWN" : Integer.toString(status), status >= 4 && status <= 6 && successors.isEmpty(),
                List.copyOf(successors), sha256, Map.of("typisierung", String.join(",", java.util.stream.StreamSupport.stream(types.spliterator(), false).map(JsonNode::asString).toList())), List.of());
    }

    private static void possibleExecution(Set<Responsibility> roles) {
        add(roles, STATE, POSSIBLE_EXECUTION);
        add(roles, MUNICIPAL, POSSIBLE_EXECUTION);
    }
    private static void add(Set<Responsibility> roles, Level level, Role role) {
        roles.add(new Responsibility(level, role));
    }
    private static String text(JsonNode node, String key, int max) {
        var value = node.get(key);
        if (value == null || !value.isString() || value.asString().isBlank() || value.asString().length() > max)
            throw invalid("Missing or invalid FIM field " + key);
        return value.asString().strip();
    }
    private static IllegalArgumentException invalid(String reason) { return new IllegalArgumentException(reason); }
}
