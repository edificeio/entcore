package org.entcore.registry.utils;

import io.vertx.core.json.JsonObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class AvantagesTenantResolverTest {

    private static JsonObject tenant(String id, String entUrl) {
        return new JsonObject().put("tenantId", id).put("entUrl", entUrl);
    }

    @Test
    public void returnsNullWithoutTenant() {
        assertNull(AvantagesTenantResolver.chooseTenantId(Collections.emptyList(), "ent.example.fr"));
        assertNull(AvantagesTenantResolver.chooseTenantId(
                Collections.singletonList(tenant("", "")), "ent.example.fr"));
    }

    @Test
    public void prefersTheTenantOfTheRequestHost() {
        assertEquals("b", AvantagesTenantResolver.chooseTenantId(Arrays.asList(
                tenant("a", "https://ent-a.example.fr"),
                tenant("b", "https://ent-b.example.fr/")), "ent-b.example.fr:443"));
    }

    @Test
    public void fallsBackOnTheFirstTenant() {
        assertEquals("a", AvantagesTenantResolver.chooseTenantId(Arrays.asList(
                new JsonObject(),
                tenant("a", "https://ent-a.example.fr"),
                tenant("b", "https://ent-b.example.fr")), "other.example.fr"));
    }

    @Test
    public void acceptsAnEntUrlWithoutScheme() {
        assertEquals("b", AvantagesTenantResolver.chooseTenantId(Arrays.asList(
                tenant("a", "ent-a.example.fr"),
                tenant("b", "ent-b.example.fr")), "ent-b.example.fr"));
    }
}
