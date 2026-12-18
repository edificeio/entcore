package org.entcore.registry.services;

import io.vertx.core.Future;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.entcore.common.user.UserInfos;

/**
 * Configuration of the homepage "Mes avantages" widget: one for the whole
 * platform, and optionally one per tenant (SaaS).
 */
public interface AvantagesWidgetService {

    /**
     * Configuration shown to a user: the one of their tenant, else the one of
     * the platform, else an empty object.
     *
     * @param user the user
     * @param host the host of the request, to pick a tenant when the user has several
     */
    Future<JsonObject> getConfigForUser(UserInfos user, String host);

    /**
     * @param tenantId the tenant, {@code null} for the platform configuration
     * @return the stored configuration, an empty object when there is none
     */
    Future<JsonObject> getConfig(String tenantId);

    /**
     * Stores the configuration of a scope; the payload must be validated first.
     *
     * @param tenantId the tenant, {@code null} for the platform configuration
     * @param config   the validated configuration
     * @param user     the admin who saves it
     * @return the stored configuration
     */
    Future<JsonObject> saveConfig(String tenantId, JsonObject config, UserInfos user);

    /**
     * @return the tenants of the platform ({@code id}, {@code name}, {@code shortName}, {@code entUrl})
     */
    Future<JsonArray> listTenants();
}
