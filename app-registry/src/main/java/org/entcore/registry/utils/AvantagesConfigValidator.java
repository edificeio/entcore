package org.entcore.registry.utils;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

import java.util.regex.Pattern;

/**
 * Validates the configuration of the homepage "Mes avantages" widget, as sent
 * by the admin console. Stateless: static methods only.
 */
public final class AvantagesConfigValidator {

    /** Maximum number of benefits in the widget. */
    public static final int MAX_ITEMS = 8;
    /** Maximum length of a benefit title. */
    public static final int MAX_TITLE_LENGTH = 100;
    /** Maximum length of a benefit description. */
    public static final int MAX_DESCRIPTION_LENGTH = 200;
    /** Maximum length of a link. */
    public static final int MAX_URL_LENGTH = 2048;
    /** Images are public workspace documents, uploaded from the admin console. */
    private static final Pattern IMAGE_PATTERN = Pattern.compile("^/workspace/document/[A-Za-z0-9-]+$");
    private static final Pattern HTTP_URL_PATTERN = Pattern.compile("^https?://\\S+$", Pattern.CASE_INSENSITIVE);

    private AvantagesConfigValidator() {
    }

    /**
     * @param body the configuration sent by the admin console
     * @return the i18n key of the first error, or {@code null} when the configuration is valid
     */
    public static String validatePayload(final JsonObject body) {
        if (body == null) {
            return "widget.avantages.config.invalid";
        }
        final Object seeMoreUrl = body.getValue("seeMoreUrl");
        if (seeMoreUrl != null && !(seeMoreUrl instanceof String && isEmptyOrHttpUrl((String) seeMoreUrl))) {
            return "widget.avantages.config.seemore.url.invalid";
        }
        final Object items = body.getValue("items");
        if (items == null) {
            return null;
        }
        if (!(items instanceof JsonArray)) {
            return "widget.avantages.config.items.invalid";
        }
        final JsonArray itemList = (JsonArray) items;
        if (itemList.size() > MAX_ITEMS) {
            return "widget.avantages.config.items.too.many";
        }
        for (final Object item : itemList) {
            final String error = validateItem(item);
            if (error != null) {
                return error;
            }
        }
        return null;
    }

    private static String validateItem(final Object value) {
        if (!(value instanceof JsonObject)) {
            return "widget.avantages.config.item.invalid";
        }
        final JsonObject item = (JsonObject) value;
        final Object title = item.getValue("title");
        if (!(title instanceof String) || ((String) title).trim().isEmpty()
                || ((String) title).length() > MAX_TITLE_LENGTH) {
            return "widget.avantages.config.item.title.invalid";
        }
        final Object description = item.getValue("description");
        if (description != null && (!(description instanceof String)
                || ((String) description).length() > MAX_DESCRIPTION_LENGTH)) {
            return "widget.avantages.config.item.description.invalid";
        }
        final Object url = item.getValue("url");
        if (!(url instanceof String) || !isHttpUrl((String) url)) {
            return "widget.avantages.config.item.url.invalid";
        }
        final Object image = item.getValue("image");
        if (image != null && !(image instanceof String && (((String) image).isEmpty()
                || IMAGE_PATTERN.matcher((String) image).matches()))) {
            return "widget.avantages.config.item.image.invalid";
        }
        return null;
    }

    private static boolean isEmptyOrHttpUrl(final String url) {
        return url.isEmpty() || isHttpUrl(url);
    }

    private static boolean isHttpUrl(final String url) {
        return url.length() <= MAX_URL_LENGTH && HTTP_URL_PATTERN.matcher(url.trim()).matches();
    }
}
