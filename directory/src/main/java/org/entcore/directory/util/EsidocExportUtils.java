package org.entcore.directory.util;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.entcore.common.utils.StringUtils;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Prepares the users of the e-sidoc export (template text/exportEsidoc.id.txt) according to the e-sidoc spec V3-3.
 */
public final class EsidocExportUtils {

    /** e-sidoc status (STATUT_M_M) of each exported profile: the other profiles, parents included, are never exported. */
    private static final Map<String, String> ESIDOC_STATUS_BY_PROFILE = new HashMap<>();
    /** Optional user fields whose tag is omitted when empty, since an empty tag erases the value in BCDI. */
    private static final List<String> ESIDOC_OPTIONAL_FIELDS = Arrays.asList("birthDate", "address", "zipCode", "city");
    private static final String ESIDOC_PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
    private static final int ESIDOC_PASSWORD_LENGTH = 12;
    private static final SecureRandom RANDOM = new SecureRandom();

    static {
        ESIDOC_STATUS_BY_PROFILE.put("Student", "Elève");
        ESIDOC_STATUS_BY_PROFILE.put("Teacher", "Enseignant");
        ESIDOC_STATUS_BY_PROFILE.put("Personnel", "Autre");
    }

    private EsidocExportUtils() {
    }

    /**
     * @param users users returned by UserService.listAdmin
     * @return the users e-sidoc accepts, with the computed fields used by the template:
     * esidocStatus, esidocPassword and, for students only, esidocClass
     */
    public static JsonArray toBorrowers(JsonArray users) {
        final JsonArray borrowers = new JsonArray();
        for (Object o : users) {
            if (!(o instanceof JsonObject)) {
                continue;
            }
            final JsonObject user = (JsonObject) o;
            final String status = ESIDOC_STATUS_BY_PROFILE.get(user.getString("type"));
            if (status == null) {
                continue;
            }
            for (String field : ESIDOC_OPTIONAL_FIELDS) {
                if (StringUtils.isEmpty(user.getString(field))) {
                    user.remove(field);
                }
            }
            user.put("esidocStatus", status);
            user.put("esidocPassword", randomPassword());
            if ("Student".equals(user.getString("type"))) {
                final String className = firstClassName(user.getJsonArray("allClasses"));
                if (className != null) {
                    user.put("esidocClass", className);
                }
            }
            borrowers.add(user);
        }
        return borrowers;
    }

    private static String firstClassName(JsonArray classes) {
        if (classes != null) {
            for (Object c : classes) {
                if (c instanceof JsonObject && !StringUtils.isEmpty(((JsonObject) c).getString("name"))) {
                    return ((JsonObject) c).getString("name");
                }
            }
        }
        return null;
    }

    private static String randomPassword() {
        final StringBuilder password = new StringBuilder(ESIDOC_PASSWORD_LENGTH);
        for (int i = 0; i < ESIDOC_PASSWORD_LENGTH; i++) {
            password.append(ESIDOC_PASSWORD_ALPHABET.charAt(RANDOM.nextInt(ESIDOC_PASSWORD_ALPHABET.length())));
        }
        return password.toString();
    }
}
