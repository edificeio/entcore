package org.entcore.conversation.util;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class EmbeddedDocumentsTest {

    private static final String IMAGE = "11111111-0000-0000-0000-000000000001";
    private static final String VIDEO = "11111111-0000-0000-0000-000000000002";
    private static final String ATTACHED = "11111111-0000-0000-0000-000000000003";
    private static final String LINKED = "11111111-0000-0000-0000-000000000004";

    /** A body as the content transformer builds it : nodes, attributes, marks and the links of an attachments node. */
    private static JsonObject body() {
        return new JsonObject().put("type", "doc").put("content", new JsonArray()
                .add(node("image", new JsonObject().put("src", "/workspace/document/" + IMAGE + "?thumbnail=2600x0")))
                .add(node("video", new JsonObject().put("src", "https://ent.example.org/workspace/document/" + VIDEO)
                        .put("documentId", VIDEO)))
                .add(node("attachments", new JsonObject().put("links", new JsonArray()
                        .add(new JsonObject().put("href", "/workspace/pub/document/" + ATTACHED).put("name", "a.pdf")))))
                .add(new JsonObject().put("type", "paragraph").put("content", new JsonArray()
                        .add(new JsonObject().put("type", "text").put("text", "/workspace/document/" + LINKED)
                                .put("marks", new JsonArray().add(new JsonObject().put("type", "link")
                                        .put("attrs", new JsonObject().put("href", "/workspace/document/" + LINKED)))))
                        .add(node("image", new JsonObject().put("src", "/blog/pub/" + IMAGE)))
                        // Mentioned twice : listed once.
                        .add(node("image", new JsonObject().put("src", "/workspace/document/" + IMAGE))))));
    }

    private static JsonObject node(String type, JsonObject attrs) {
        return new JsonObject().put("type", type).put("attrs", attrs);
    }

    @Test
    public void documentIdsShouldListEveryWorkspaceDocumentOnceInOrder() {
        assertEquals(Arrays.asList(IMAGE, VIDEO, ATTACHED, LINKED), new ArrayList<>(EmbeddedDocuments.documentIds(body())));
    }

    @Test
    public void documentIdsShouldAlsoReadPlainMapsAndLists() {
        final Map<String, Object> image = new HashMap<>();
        image.put("type", "image");
        image.put("attrs", Collections.singletonMap("src", "/workspace/document/" + IMAGE));
        final Map<String, Object> body = new HashMap<>();
        body.put("type", "doc");
        body.put("content", Collections.singletonList(image));
        assertEquals(Collections.singletonList(IMAGE), new ArrayList<>(EmbeddedDocuments.documentIds(new JsonObject(body))));
    }

    private static Map<String, String> urls() {
        final Map<String, String> urls = new HashMap<>();
        urls.put(IMAGE, "/m/image");
        urls.put(ATTACHED, "/m/attached");
        return urls;
    }

    @Test
    public void replaceUrlsShouldOnlyRewriteTheGivenDocumentsInACopy() {
        final JsonObject body = body();
        final JsonObject replaced = EmbeddedDocuments.replaceUrls(body, urls());

        final JsonArray content = replaced.getJsonArray("content");
        assertEquals("/m/image", content.getJsonObject(0).getJsonObject("attrs").getString("src"));
        assertEquals("Not given : unchanged", "https://ent.example.org/workspace/document/" + VIDEO,
                content.getJsonObject(1).getJsonObject("attrs").getString("src"));
        assertEquals("/m/attached", content.getJsonObject(2).getJsonObject("attrs").getJsonArray("links")
                .getJsonObject(0).getString("href"));
        final JsonArray paragraph = content.getJsonObject(3).getJsonArray("content");
        assertEquals("Text is never rewritten", "/workspace/document/" + LINKED, paragraph.getJsonObject(0).getString("text"));
        assertEquals("/blog/pub/" + IMAGE, paragraph.getJsonObject(1).getJsonObject("attrs").getString("src"));
        assertEquals("/m/image", paragraph.getJsonObject(2).getJsonObject("attrs").getString("src"));
        assertEquals("The original body is left untouched", body(), body);
    }
}
