package org.entcore.conversation.util;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Workspace documents a tiptap body points to, through the {@code src} or {@code href} attribute of its nodes and marks
 * (image, audio, video, attachments, links), as {@code /workspace/document/<id>} or {@code /workspace/pub/document/<id>},
 * absolute or not, with or without a query string.
 */
public final class EmbeddedDocuments {

    private static final Pattern DOCUMENT_URL =
            Pattern.compile("^(?:https?://[^/]+)?/workspace/(?:pub/)?document/([0-9a-fA-F-]{36})(?:[?#].*)?$");
    private static final Set<String> URL_KEYS = new HashSet<>(Arrays.asList("src", "href"));

    private EmbeddedDocuments() {
    }

    /** Ids of the workspace documents the body points to, in their order of appearance, without duplicates. */
    public static Set<String> documentIds(JsonObject body) {
        final Set<String> ids = new LinkedHashSet<>();
        walk(body, documentId -> {
            ids.add(documentId);
            return null;
        });
        return ids;
    }

    /**
     * Copy of the body where the URL of each document of {@code urlByDocumentId} is replaced by the given URL.
     * URLs of the other documents are left as they are. The body itself is not modified.
     */
    public static JsonObject replaceUrls(JsonObject body, Map<String, String> urlByDocumentId) {
        final JsonObject copy = body.copy();
        walk(copy, urlByDocumentId::get);
        return copy;
    }

    /** Hands every document id found to {@code replacement}, and sets the URL to its result when not null. */
    @SuppressWarnings("unchecked")
    private static void walk(Object value, Function<String, String> replacement) {
        if (value instanceof Map) {
            walk(new JsonObject((Map<String, Object>) value), replacement);
        } else if (value instanceof List) {
            walk(new JsonArray((List<Object>) value), replacement);
        } else if (value instanceof JsonObject) {
            final JsonObject object = (JsonObject) value;
            for (String key : object.fieldNames()) {
                final Object field = object.getValue(key);
                if (URL_KEYS.contains(key) && field instanceof String) {
                    final Matcher matcher = DOCUMENT_URL.matcher((String) field);
                    if (matcher.matches()) {
                        final String url = replacement.apply(matcher.group(1));
                        if (url != null) {
                            object.put(key, url);
                        }
                    }
                } else {
                    walk(field, replacement);
                }
            }
        } else if (value instanceof JsonArray) {
            for (Object item : (JsonArray) value) {
                walk(item, replacement);
            }
        }
    }
}
