package org.entcore.registry.utils;

import io.vertx.core.json.JsonObject;

import java.net.URI;
import java.util.List;

/**
 * Picks the tenant whose "Mes avantages" configuration a user sees, among the
 * tenants of their structures (SaaS: one platform, several tenants). Stateless.
 */
public final class AvantagesTenantResolver {

    private AvantagesTenantResolver() {
    }

    /**
     * @param structureTenants the tenant of each structure of the user, in the
     *                         order of their structures: {@code {tenantId, entUrl}},
     *                         {@code tenantId} null for a structure without tenant
     * @param host             the host of the request, port included or not
     * @return the tenant whose ENT url matches the host, else the first tenant
     * found, else {@code null} (no tenant: the platform configuration applies)
     */
    public static String chooseTenantId(final List<JsonObject> structureTenants, final String host) {
        final String requestHost = host == null ? null : host.replaceFirst(":\\d+$", "");
        String firstTenantId = null;
        for (final JsonObject structureTenant : structureTenants) {
            final String tenantId = structureTenant.getString("tenantId");
            if (tenantId == null || tenantId.isEmpty()) {
                continue;
            }
            if (requestHost != null && requestHost.equalsIgnoreCase(hostOf(structureTenant.getString("entUrl")))) {
                return tenantId;
            }
            if (firstTenantId == null) {
                firstTenantId = tenantId;
            }
        }
        return firstTenantId;
    }

    private static String hostOf(final String url) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        try {
            return new URI(url.contains("://") ? url : "https://" + url).getHost();
        } catch (Exception e) {
            return null;
        }
    }
}
