package org.entcore.registry.services.impl;

import fr.wseduc.mongodb.MongoDb;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import org.entcore.common.mongodb.MongoDbResult;
import org.entcore.common.neo4j.Neo4j;
import org.entcore.common.neo4j.Neo4jResult;
import org.entcore.common.user.UserInfos;
import org.entcore.registry.services.AvantagesWidgetService;
import org.entcore.registry.services.MongoWidgetExternalCacheService;
import org.entcore.registry.utils.AvantagesTenantResolver;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class DefaultAvantagesWidgetService implements AvantagesWidgetService {

    /** Collection holding one configuration per scope (platform or tenant). */
    public static final String CONFIG_COLLECTION = "widgetAvantagesConfig";
    /** Id of the platform configuration. */
    private static final String PLATFORM_SCOPE_ID = "platform";
    /** Prefix of the cache entries holding the tenant of a structure. */
    private static final String TENANT_CACHE_PREFIX = "AVANTAGES-TENANT-";
    private static final Logger log = LoggerFactory.getLogger(DefaultAvantagesWidgetService.class);

    private final MongoDb mongo = MongoDb.getInstance();
    private final Neo4j neo4j = Neo4j.getInstance();
    private final MongoWidgetExternalCacheService cacheService;
    private final int tenantCacheTtl;

    /**
     * @param cacheService   the widgets cache of the app registry, holding the tenant of each structure
     * @param tenantCacheTtl lifetime of a structure tenant in the cache, in seconds
     */
    public DefaultAvantagesWidgetService(MongoWidgetExternalCacheService cacheService, int tenantCacheTtl) {
        this.cacheService = cacheService;
        this.tenantCacheTtl = tenantCacheTtl;
    }

    @Override
    public Future<JsonObject> getConfigForUser(UserInfos user, String host) {
        final List<String> structureIds = user.getStructures() == null ? new ArrayList<>() : user.getStructures();
        return getStructureTenants(structureIds)
                .map(structureTenants -> AvantagesTenantResolver.chooseTenantId(structureTenants, host))
                .compose(tenantId -> tenantId == null
                        ? findConfig(null)
                        : findConfig(tenantId).compose(tenantConfig ->
                                tenantConfig != null ? Future.succeededFuture(tenantConfig) : findConfig(null)))
                .map(config -> config == null ? new JsonObject() : toPublicConfig(config));
    }

    @Override
    public Future<JsonObject> getConfig(String tenantId) {
        return findConfig(tenantId).map(config -> config == null ? new JsonObject() : toPublicConfig(config));
    }

    @Override
    public Future<JsonObject> saveConfig(String tenantId, JsonObject config, UserInfos user) {
        final JsonObject document = new JsonObject()
                .put("_id", scopeId(tenantId))
                .put("tenantId", tenantId)
                .put("seeMoreUrl", config.getString("seeMoreUrl", "").trim())
                .put("items", toStoredItems(config.getJsonArray("items", new JsonArray())))
                .put("modified", MongoDb.now())
                .put("modifiedBy", new JsonObject()
                        .put("userId", user.getUserId())
                        .put("username", user.getUsername()));
        final Promise<JsonObject> promise = Promise.promise();
        mongo.save(CONFIG_COLLECTION, document, MongoDbResult.validActionResultHandler(result -> {
            if (result.isLeft()) {
                log.error("[AppRegistry@AvantagesWidget] Error while saving the configuration: " + result.left().getValue());
                promise.fail(result.left().getValue());
            } else {
                promise.complete(toPublicConfig(document));
            }
        }));
        return promise.future();
    }

    @Override
    public Future<JsonArray> listTenants() {
        final String query = "MATCH (t:Tenant) " +
                "RETURN t.id as id, t.name as name, t.shortName as shortName, t.entUrl as entUrl " +
                "ORDER BY t.name";
        final Promise<JsonArray> promise = Promise.promise();
        neo4j.execute(query, new JsonObject(), Neo4jResult.validResultHandler(result -> {
            if (result.isLeft()) {
                promise.fail(result.left().getValue());
            } else {
                promise.complete(result.right().getValue());
            }
        }));
        return promise.future();
    }

    /**
     * Stored configuration of a scope, {@code null} when there is none.
     */
    private Future<JsonObject> findConfig(String tenantId) {
        final Promise<JsonObject> promise = Promise.promise();
        mongo.findOne(CONFIG_COLLECTION, new JsonObject().put("_id", scopeId(tenantId)),
                MongoDbResult.validResultHandler(result -> {
                    if (result.isLeft()) {
                        promise.fail(result.left().getValue());
                    } else {
                        final JsonObject config = result.right().getValue();
                        promise.complete(config == null || config.isEmpty() ? null : config);
                    }
                }));
        return promise.future();
    }

    /**
     * Tenant of each structure, in the order of the structures: {@code {tenantId, entUrl}}.
     * Read from the widgets cache, Neo4j for the structures it does not know.
     */
    private Future<List<JsonObject>> getStructureTenants(List<String> structureIds) {
        if (structureIds.isEmpty()) {
            return Future.succeededFuture(new ArrayList<>());
        }
        final Map<String, JsonObject> tenantsByStructure = new HashMap<>();
        final List<Future<Void>> cacheReads = new ArrayList<>();
        for (final String structureId : structureIds) {
            final Promise<Void> read = Promise.promise();
            cacheService.get(TENANT_CACHE_PREFIX + structureId, result -> {
                if (result.isRight() && result.right().getValue() != null) {
                    try {
                        tenantsByStructure.put(structureId,
                                new JsonObject(result.right().getValue().getString("cache", "{}")));
                    } catch (Exception e) {
                        log.warn("[AppRegistry@AvantagesWidget] Invalid cached tenant for structure " + structureId);
                    }
                }
                read.complete();
            });
            cacheReads.add(read.future());
        }
        return Future.all(cacheReads).compose(v -> {
            final JsonArray missing = new JsonArray();
            structureIds.stream().filter(id -> !tenantsByStructure.containsKey(id)).forEach(missing::add);
            return missing.isEmpty() ? Future.succeededFuture() : fetchStructureTenants(missing, tenantsByStructure);
        }).map(v -> {
            final List<JsonObject> structureTenants = new ArrayList<>();
            for (final String structureId : structureIds) {
                structureTenants.add(tenantsByStructure.getOrDefault(structureId, new JsonObject()));
            }
            return structureTenants;
        });
    }

    private Future<Void> fetchStructureTenants(JsonArray structureIds, Map<String, JsonObject> tenantsByStructure) {
        final String query = "MATCH (s:Structure) WHERE s.id IN {structureIds} " +
                "OPTIONAL MATCH (s)-[:HAS_STRUCT]->(t:Tenant) " +
                "RETURN s.id as structureId, t.id as tenantId, t.entUrl as entUrl";
        final Promise<Void> promise = Promise.promise();
        neo4j.execute(query, new JsonObject().put("structureIds", structureIds), Neo4jResult.validResultHandler(result -> {
            if (result.isLeft()) {
                // The platform configuration still applies
                log.error("[AppRegistry@AvantagesWidget] Error while reading the tenants of structures: " + result.left().getValue());
                promise.complete();
                return;
            }
            for (final Object row : result.right().getValue()) {
                final JsonObject structureTenant = (JsonObject) row;
                final String structureId = structureTenant.getString("structureId");
                if (structureId == null || tenantsByStructure.containsKey(structureId)) {
                    continue;
                }
                final JsonObject tenant = new JsonObject()
                        .put("tenantId", structureTenant.getString("tenantId", ""))
                        .put("entUrl", structureTenant.getString("entUrl", ""));
                tenantsByStructure.put(structureId, tenant);
                cacheService.put(TENANT_CACHE_PREFIX + structureId, tenant.encode(), tenantCacheTtl);
            }
            promise.complete();
        }));
        return promise.future();
    }

    private static String scopeId(String tenantId) {
        return tenantId == null || tenantId.isEmpty() ? PLATFORM_SCOPE_ID : "tenant-" + tenantId;
    }

    private static JsonArray toStoredItems(JsonArray items) {
        final JsonArray storedItems = new JsonArray();
        for (final Object value : items) {
            final JsonObject item = (JsonObject) value;
            final String id = item.getString("id");
            storedItems.add(new JsonObject()
                    .put("id", id == null || id.trim().isEmpty() ? UUID.randomUUID().toString() : id.trim())
                    .put("title", item.getString("title", "").trim())
                    .put("description", item.getString("description", "").trim())
                    .put("url", item.getString("url", "").trim())
                    .put("image", item.getString("image", "")));
        }
        return storedItems;
    }

    /** The configuration without its storage fields. */
    private static JsonObject toPublicConfig(JsonObject config) {
        return new JsonObject()
                .put("seeMoreUrl", config.getString("seeMoreUrl", ""))
                .put("items", config.getJsonArray("items", new JsonArray()));
    }
}
