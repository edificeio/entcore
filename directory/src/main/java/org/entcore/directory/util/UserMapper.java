package org.entcore.directory.util;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.edifice.directory.v1.UserProfileStructure;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

import java.io.IOException;
import java.util.List;

/**
 * Maps the users returned by the Neo4j queries to the types of the DirectoryService contract.
 */
public final class UserMapper {

    private static final ObjectMapper mapper = new ObjectMapper();

    private UserMapper() {
    }

    /**
     * Parse the users of a structure, as returned by Neo4j: their functions are [role, structureIds] pairs.
     *
     * @param users Example {@code [{"id": "u1", "functions": [["ADMIN_LOCAL", ["s1"]], ["SUPER_ADMIN", null]]}]}
     * @throws IOException if a user cannot be read
     */
    public static List<UserProfileStructure> toStructureUsers(JsonArray users) throws IOException {
        for (int i = 0; i < users.size(); i++) {
            final JsonObject user = users.getJsonObject(i);
            final JsonArray functions = user == null ? null : user.getJsonArray("functions");
            if (functions == null) {
                continue;
            }
            final JsonArray structureFunctions = new JsonArray();
            for (int j = 0; j < functions.size(); j++) {
                final JsonArray function = functions.getJsonArray(j);
                if (function != null && function.size() == 2) {
                    final Object structureIds = function.getValue(1);
                    structureFunctions.add(new JsonObject()
                            .put("role", function.getString(0))
                            .put("structureIds", structureIds instanceof JsonArray ? structureIds : null));
                }
            }
            user.put("functions", structureFunctions);
        }
        return mapper.readValue(users.toString(), new TypeReference<List<UserProfileStructure>>() {});
    }
}
