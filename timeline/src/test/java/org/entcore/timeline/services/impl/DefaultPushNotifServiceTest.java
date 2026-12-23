package org.entcore.timeline.services.impl;

import io.vertx.core.Vertx;
import io.vertx.core.json.JsonObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;

public class DefaultPushNotifServiceTest {

    private Vertx vertx;
    private DefaultPushNotifService service;

    @Before
    public void setUp() {
        vertx = Vertx.vertx();
        service = new DefaultPushNotifService(vertx, new JsonObject(), null);
        final HashMap<String, String> eventsI18n = new HashMap<>();
        eventsI18n.put("fr", "\"key\":\"value\",");
        service.setEventsI18n(eventsI18n);
        service.setLazyEventsI18n(new HashMap<>());
    }

    @After
    public void tearDown() {
        vertx.close();
    }

    @Test
    public void bodyShouldHaveItsEntitiesDecodedAndKeepItsLineBreaks() {
        assertEquals("Sujet\nL'école > l'été\n2e ligne",
                pushBody("Sujet\nL&apos;école &gt; l&#39;été\n2e ligne"));
    }

    @Test
    public void bodyShouldBeTruncatedOnceDecoded() {
        final StringBuilder start = new StringBuilder();
        for (int i = 0; i < 92; i++) {
            start.append('x');
        }
        assertEquals(start + "'yz...", pushBody(start + "&apos;yz et la suite"));
    }

    private String pushBody(String body) {
        final AtomicReference<JsonObject> message = new AtomicReference<>();
        service.processMessage(new JsonObject().put("pushNotif", new JsonObject().put("title", "Paul").put("body", body)),
                "fr", message::set);
        return message.get().getJsonObject("notification").getString("body");
    }
}
