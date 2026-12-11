package org.entcore.timeline.events;

import fr.wseduc.mongodb.MongoDb;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import org.entcore.test.TestHelper;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.testcontainers.containers.MongoDBContainer;

import java.util.UUID;

/**
 * Notifications are added through the store, as in production: moderationUri must survive the field filtering
 * to be deleted afterwards.
 */
@RunWith(VertxUnitRunner.class)
public class DeleteByModerationUriTest {

    private static final TestHelper test = TestHelper.helper();
    private static final String MOBILE_COLLECTION = "timelineMobile";

    @ClassRule
    public static MongoDBContainer mongoContainer = test.database().createMongoContainer();

    @BeforeClass
    public static void setUp(TestContext context) throws Exception {
        test.database().initMongo(context, mongoContainer);
    }

    private static JsonObject event(String moderationUri) {
        return new JsonObject().put("type", "MESSAGERIE").put("params", new JsonObject())
                .put("recipients", new JsonArray().add(new JsonObject().put("userId", "u1").put("unread", 1)))
                .put("moderationUri", moderationUri);
    }

    private static Future<JsonObject> add(TimelineEventStore store, JsonObject event) {
        final Promise<JsonObject> promise = Promise.promise();
        store.add(event, promise::complete);
        return promise.future();
    }

    private static Future<JsonObject> deleteByModerationUri(TimelineEventStore store, String moderationUri) {
        final Promise<JsonObject> promise = Promise.promise();
        store.deleteByModerationUri(moderationUri, promise::complete);
        return promise.future();
    }

    private static Future<Long> count(String collection, JsonObject matcher) {
        final Promise<Long> promise = Promise.promise();
        MongoDb.getInstance().count(collection, matcher, res -> promise.complete(res.body().getLong("count")));
        return promise.future();
    }

    @Test
    public void testDelete_ByModerationUri_DeletesOnlyTheNotificationsOfTheReport(TestContext context) {
        final DefaultTimelineEventStore store = new DefaultTimelineEventStore();
        final String uri = "/moderation/reports/" + UUID.randomUUID();
        final String otherUri = "/moderation/reports/" + UUID.randomUUID();
        add(store, event(uri))
                .compose(v -> add(store, event(uri)))
                .compose(v -> add(store, event(otherUri)))
                .compose(v -> deleteByModerationUri(store, uri))
                .compose(res -> {
                    context.assertEquals("ok", res.getString("status"));
                    context.assertEquals(2, res.getInteger("number"));
                    context.assertEquals(2, res.getJsonArray("deleted").size(), "returned for the cache");
                    return count(DefaultTimelineEventStore.TIMELINE_COLLECTION, new JsonObject().put("moderationUri", uri))
                            .compose(left -> {
                                context.assertEquals(0L, left);
                                return count(DefaultTimelineEventStore.TIMELINE_COLLECTION,
                                        new JsonObject().put("moderationUri", otherUri));
                            });
                })
                .onComplete(context.asyncAssertSuccess(kept -> context.assertEquals(1L, kept, "another report stays")));
    }

    @Test
    public void testDelete_UnknownModerationUri_DeletesNothing(TestContext context) {
        deleteByModerationUri(new DefaultTimelineEventStore(), "/moderation/reports/" + UUID.randomUUID())
                .onComplete(context.asyncAssertSuccess(res -> {
                    context.assertEquals("ok", res.getString("status"));
                    context.assertEquals(0, res.getInteger("number"));
                }));
    }

    @Test
    public void testDelete_BlankModerationUri_IsAnError(TestContext context) {
        deleteByModerationUri(new DefaultTimelineEventStore(), " ")
                .onComplete(context.asyncAssertSuccess(res -> context.assertEquals("error", res.getString("status"))));
    }

    @Test
    public void testMobileStore_DeletesFromBothCollections(TestContext context) {
        final MobileTimelineEventStore store = new MobileTimelineEventStore(new DefaultTimelineEventStore());
        final String uri = "/moderation/reports/" + UUID.randomUUID();
        final JsonObject matcher = new JsonObject().put("moderationUri", uri);
        // A preview makes the mobile store save the notification in its own collection too
        add(store, event(uri).put("preview", new JsonObject().put("text", "preview")))
                .compose(v -> count(MOBILE_COLLECTION, matcher))
                .compose(mobile -> {
                    context.assertEquals(1L, mobile, "saved in the mobile collection");
                    return deleteByModerationUri(store, uri);
                })
                .compose(res -> {
                    context.assertEquals(1, res.getInteger("number"));
                    return count(MOBILE_COLLECTION, matcher);
                })
                .compose(mobile -> {
                    context.assertEquals(0L, mobile);
                    return count(DefaultTimelineEventStore.TIMELINE_COLLECTION, matcher);
                })
                .onComplete(context.asyncAssertSuccess(main -> context.assertEquals(0L, main)));
    }
}
