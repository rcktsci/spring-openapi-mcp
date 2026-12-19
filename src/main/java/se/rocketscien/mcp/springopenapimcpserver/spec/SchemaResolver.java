package se.rocketscien.mcp.springopenapimcpserver.spec;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

/**
 * Inlines local {@code $ref}s ({@code #/...}) of an OpenAPI document, with a depth limit and a
 * visited set so recursive schemas terminate. External references are left untouched.
 */
@Component
public class SchemaResolver {

    private static final int MAX_DEPTH = 25;

    public Object resolve(Object node, Map<String, Object> root) {
        return resolve(node, root, Set.of(), 0);
    }

    private Object resolve(Object node, Map<String, Object> root, Set<String> seen, int depth) {
        if (depth > MAX_DEPTH) {
            return Map.of("type", "object", "description", "depth limit reached");
        }
        if (node instanceof List<?> list) {
            List<Object> resolved = new ArrayList<>(list.size());
            for (Object item : list) {
                resolved.add(resolve(item, root, seen, depth));
            }
            return resolved;
        }
        if (!(node instanceof Map<?, ?> raw)) {
            return node;
        }

        Map<String, Object> map = asMap(raw);

        if (map.get("$ref") instanceof String reference) {
            if (seen.contains(reference)) {
                return Map.of("type", "object", "description", "recursive reference: " + reference);
            }
            Object target = pointer(root, reference);
            if (target == null) {
                return map;
            }
            Set<String> nextSeen = new HashSet<>(seen);
            nextSeen.add(reference);
            return resolve(target, root, nextSeen, depth + 1);
        }

        Map<String, Object> resolved = new LinkedHashMap<>();
        for (var entry : map.entrySet()) {
            resolved.put(entry.getKey(), resolve(entry.getValue(), root, seen, depth));
        }
        return resolved;
    }

    /** Merges {@code allOf} parts into one object schema; other keys of the outer schema win. */
    public Map<String, Object> flatten(Map<String, Object> schema) {
        if (!(schema.get("allOf") instanceof List<?> parts)) {
            return schema;
        }

        Map<String, Object> properties = new LinkedHashMap<>();
        List<Object> required = new ArrayList<>();

        for (Object part : parts) {
            Map<String, Object> flat = flatten(asMap(part));
            properties.putAll(asMap(flat.get("properties")));
            if (flat.get("required") instanceof List<?> partRequired) {
                required.addAll(partRequired);
            }
        }

        Map<String, Object> merged = new LinkedHashMap<>(schema);
        merged.remove("allOf");
        merged.putIfAbsent("type", "object");
        merged.put("properties", properties);
        if (!required.isEmpty()) {
            merged.put("required", required);
        }
        return merged;
    }

    private static Object pointer(Map<String, Object> root, String reference) {
        if (!reference.startsWith("#/")) {
            return null;
        }
        Object current = root;
        for (String rawPart : reference.substring(2).split("/")) {
            String part = rawPart.replace("~1", "/").replace("~0", "~");
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = map.get(part);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    @SuppressWarnings("unchecked")
    static List<Object> asList(Object value) {
        return value instanceof List<?> list ? (List<Object>) list : List.of();
    }

    static List<String> asStringList(Object value) {
        return asList(value).stream()
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .toList();
    }
}
