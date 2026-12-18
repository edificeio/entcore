package org.entcore.registry.utils;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class AvantagesConfigValidatorTest {

    private static JsonObject item() {
        return new JsonObject()
                .put("title", "Manuels scolaires gratuits")
                .put("description", "Fourniture gratuite pour tous les lycéens")
                .put("url", "https://jeunes.nouvelle-aquitaine.fr/manuels")
                .put("image", "/workspace/document/0a1b2c3d-4e5f-6789-abcd-ef0123456789");
    }

    private static JsonObject config(JsonObject... items) {
        final JsonArray list = new JsonArray();
        for (JsonObject item : items) list.add(item);
        return new JsonObject().put("seeMoreUrl", "https://jeunes.nouvelle-aquitaine.fr/").put("items", list);
    }

    @Test
    public void acceptsAValidConfiguration() {
        assertNull(AvantagesConfigValidator.validatePayload(config(item(), item())));
    }

    @Test
    public void acceptsAnEmptyConfiguration() {
        assertNull(AvantagesConfigValidator.validatePayload(new JsonObject()));
        assertNull(AvantagesConfigValidator.validatePayload(new JsonObject().put("seeMoreUrl", "")));
    }

    @Test
    public void rejectsAMissingBody() {
        assertEquals("widget.avantages.config.invalid", AvantagesConfigValidator.validatePayload(null));
    }

    @Test
    public void rejectsANonHttpSeeMoreUrl() {
        assertEquals("widget.avantages.config.seemore.url.invalid",
                AvantagesConfigValidator.validatePayload(new JsonObject().put("seeMoreUrl", "javascript:alert(1)")));
    }

    @Test
    public void rejectsTooManyItems() {
        final JsonObject[] items = new JsonObject[AvantagesConfigValidator.MAX_ITEMS + 1];
        for (int i = 0; i < items.length; i++) items[i] = item();
        assertEquals("widget.avantages.config.items.too.many", AvantagesConfigValidator.validatePayload(config(items)));
    }

    @Test
    public void rejectsAnItemWithoutTitle() {
        assertEquals("widget.avantages.config.item.title.invalid",
                AvantagesConfigValidator.validatePayload(config(item().put("title", "  "))));
    }

    @Test
    public void rejectsAnItemWithATooLongDescription() {
        final String description = new String(new char[AvantagesConfigValidator.MAX_DESCRIPTION_LENGTH + 1]).replace('\0', 'a');
        assertEquals("widget.avantages.config.item.description.invalid",
                AvantagesConfigValidator.validatePayload(config(item().put("description", description))));
    }

    @Test
    public void rejectsAnItemWithANonHttpUrl() {
        assertEquals("widget.avantages.config.item.url.invalid",
                AvantagesConfigValidator.validatePayload(config(item().put("url", "ftp://example.com"))));
    }

    @Test
    public void rejectsAnImageOutsideTheWorkspace() {
        assertEquals("widget.avantages.config.item.image.invalid",
                AvantagesConfigValidator.validatePayload(config(item().put("image", "https://evil.example/pic.png"))));
    }

    @Test
    public void acceptsAnItemWithoutImage() {
        assertNull(AvantagesConfigValidator.validatePayload(config(item().put("image", ""))));
        final JsonObject withoutImage = item();
        withoutImage.remove("image");
        assertNull(AvantagesConfigValidator.validatePayload(config(withoutImage)));
    }
}
