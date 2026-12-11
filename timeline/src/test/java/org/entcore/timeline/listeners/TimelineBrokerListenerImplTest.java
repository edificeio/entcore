package org.entcore.timeline.listeners;

import io.vertx.core.Vertx;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.Async;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import org.entcore.timeline.events.TimelineEventStore;

/**
 * Sends the JSON of the previous broker clients on the event bus addresses, as the NATS bridge forwards it,
 * to check the defaults the generated DTOs no longer apply.
 */
@RunWith(VertxUnitRunner.class)
public class TimelineBrokerListenerImplTest {

    private static final String REGISTER = "timeline.notification.register";
    private static final String SEND = "timeline.notification.send";
    private static final String MODERATION_DELETE = "timeline.notification.moderation.delete";

    private Vertx vertx;
    private TimelineBrokerListenerImpl listener;
    /** What the store answers to deleteByModerationUri. */
    private JsonObject storeReply;

    @Before
    public void setUp(TestContext context) {
        vertx = Vertx.vertx();
        listener = new TimelineBrokerListenerImpl(vertx, store());
        listener.start().onComplete(context.asyncAssertSuccess());
    }

    @After
    public void tearDown(TestContext context) {
        listener.stop().onComplete(ar -> vertx.close().onComplete(context.asyncAssertSuccess()));
    }

    /** Only deleteByModerationUri is used here: it answers {@link #storeReply}. */
    private TimelineEventStore store() {
        return (TimelineEventStore) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{TimelineEventStore.class},
                (proxy, method, args) -> {
                    if (!"deleteByModerationUri".equals(method.getName())) {
                        throw new UnsupportedOperationException(method.getName());
                    }
                    ((io.vertx.core.Handler<JsonObject>) args[1]).handle(storeReply);
                    return null;
                });
    }

    private static byte[] bytes(JsonObject json) {
        return json.encode().getBytes(StandardCharsets.UTF_8);
    }

    private static JsonObject minimalRegistration() {
        return new JsonObject().put("type", "blog").put("eventType", "share").put("template", "tpl");
    }

    @Test
    public void testRegister_OptionalFieldsAbsent_AppliesPreviousDefaults(TestContext context) {
        final Async async = context.async();
        vertx.eventBus().request(REGISTER, bytes(minimalRegistration()))
                .onComplete(context.asyncAssertSuccess(reply -> {
                    final String stored = vertx.sharedData().<String, String>getLocalMap("notificationsMap").get("blog.share");
                    context.assertNotNull(stored, "the notification is registered");
                    final JsonObject notification = new JsonObject(stored);
                    context.assertEquals("/", notification.getString("app-address"));
                    context.assertEquals("WEEKLY", notification.getString("defaultFrequency"));
                    context.assertEquals("NONE", notification.getString("restriction"));
                    async.complete();
                }));
    }

    @Test
    public void testRegister_MissingTemplate_Fails(TestContext context) {
        vertx.eventBus().request(REGISTER, bytes(minimalRegistration().put("template", null)))
                .onComplete(context.asyncAssertFailure());
    }

    @Test
    public void testSend_PublishDateAbsent_SendsNoDate(TestContext context) {
        final Async async = context.async();
        vertx.eventBus().<JsonObject>consumer("wse.timeline", message -> {
            context.assertFalse(message.body().containsKey("date"), "no publish date was given");
            context.assertEquals(new JsonArray().add("u2"), message.body().getJsonArray("recipientsIds"));
            message.reply(new JsonObject().put("status", "ok"));
            async.complete();
        });
        final JsonObject send = new JsonObject()
                .put("notificationName", "blog.share")
                .put("senderId", "u1")
                .put("recipientIds", new JsonArray().add("u1").add("u2"));
        vertx.eventBus().request(REGISTER, bytes(minimalRegistration()))
                .compose(registered -> vertx.eventBus().request(SEND, bytes(send)))
                .onFailure(context::fail);
    }

    @Test
    public void testModerationDelete_StoreOk_AnswersTheDeletedCount(TestContext context) {
        storeReply = new JsonObject().put("status", "ok").put("number", 2).put("deleted", new JsonArray());
        vertx.eventBus().<String>request(MODERATION_DELETE, bytes(new JsonObject().put("moderationUri", "/moderation/reports/42")))
                .onComplete(context.asyncAssertSuccess(reply -> context.assertEquals(2,
                        new JsonObject(reply.body()).getJsonObject("response").getInteger("deleteCount"))));
    }

    @Test
    public void testModerationDelete_StoreError_Fails(TestContext context) {
        storeReply = new JsonObject().put("status", "error").put("message", "Invalid arguments.");
        vertx.eventBus().request(MODERATION_DELETE, bytes(new JsonObject().put("moderationUri", " ")))
                .onComplete(context.asyncAssertFailure());
    }
}
