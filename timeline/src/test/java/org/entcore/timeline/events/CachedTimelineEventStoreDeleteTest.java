package org.entcore.timeline.events;

import fr.wseduc.mongodb.MongoDb;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.Async;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import org.entcore.common.cache.CacheService;
import org.entcore.test.TestHelper;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.testcontainers.containers.MongoDBContainer;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Deleting the notifications of a resource also removes them from the cache of each recipient,
 * and leaves the other notifications in it.
 */
@RunWith(VertxUnitRunner.class)
public class CachedTimelineEventStoreDeleteTest {

    private static final TestHelper test = TestHelper.helper();

    @ClassRule
    public static MongoDBContainer mongoContainer = test.database().createMongoContainer();

    /** Cache lists by key, as Redis keeps them. */
    private final Map<String, List<String>> lists = new HashMap<>();
    private Async removals;
    private CachedTimelineEventStore store;

    @BeforeClass
    public static void setUpClass(TestContext context) throws Exception {
        test.database().initMongo(context, mongoContainer);
    }

    @Before
    public void setUp() {
        lists.clear();
        store = new CachedTimelineEventStore(new DefaultTimelineEventStore(), fakeCache(), 10, null, null);
    }

    /** Only the list operations used by the deletion; removeFromList counts down {@link #removals}. */
    private CacheService fakeCache() {
        return (CacheService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{CacheService.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getList":
                            ((Handler) args[1]).handle(Future.succeededFuture(
                                    new ArrayList<>(lists.getOrDefault((String) args[0], new ArrayList<>()))));
                            return null;
                        case "removeFromList":
                            final boolean removed = lists.getOrDefault((String) args[0], new ArrayList<>()).remove((String) args[1]);
                            ((Handler) args[2]).handle(Future.succeededFuture(removed ? 1L : 0L));
                            removals.countDown();
                            return null;
                        default:
                            throw new UnsupportedOperationException(method.getName());
                    }
                });
    }

    /** Saves a notification in Mongo and puts it in the cache of each recipient. */
    private Future<String> notification(String field, String value, String... recipients) {
        final String id = UUID.randomUUID().toString();
        final JsonArray recipientsJson = new JsonArray();
        for (String recipient : recipients) {
            recipientsJson.add(new JsonObject().put("userId", recipient).put("unread", 1));
        }
        final JsonObject doc = new JsonObject().put("_id", id).put(field, value).put("recipients", recipientsJson);
        final Promise<String> promise = Promise.promise();
        MongoDb.getInstance().save(DefaultTimelineEventStore.TIMELINE_COLLECTION, doc, res -> {
            for (String recipient : recipients) {
                lists.computeIfAbsent("timeline:" + recipient, k -> new ArrayList<>())
                        .add(new JsonObject().put("_id", id).encode());
            }
            promise.complete(id);
        });
        return promise.future();
    }

    private boolean cached(String recipient, String id) {
        return lists.getOrDefault("timeline:" + recipient, new ArrayList<>()).stream()
                .anyMatch(json -> id.equals(new JsonObject(json).getString("_id")));
    }

    @Test
    public void testDelete_ByResource_RemovesItsNotificationsFromEveryRecipientCache(TestContext context) {
        final String resource = UUID.randomUUID().toString();
        // a: two notifications of the resource; b: one
        removals = context.async(3);
        final Async done = context.async();
        notification("resource", resource, "a", "b")
                .compose(first -> notification("resource", resource, "a")
                        .compose(second -> notification("resource", "other", "a")
                                .onSuccess(kept -> store.delete(resource, res -> {
                                    context.assertEquals("ok", res.getString("status"));
                                    removals.handler(ar -> {
                                        context.assertFalse(cached("a", first));
                                        context.assertFalse(cached("a", second));
                                        context.assertFalse(cached("b", first));
                                        context.assertTrue(cached("a", kept), "another resource stays cached");
                                        done.complete();
                                    });
                                }))))
                .onFailure(context::fail);
    }

    @Test
    public void testDeleteByModerationUri_RemovesItsNotificationsFromTheCache(TestContext context) {
        final String uri = "/moderation/reports/" + UUID.randomUUID();
        removals = context.async(2);
        final Async done = context.async();
        notification("moderationUri", uri, "d", "e")
                .compose(id -> notification("moderationUri", "other", "d")
                        .onSuccess(kept -> store.deleteByModerationUri(uri, res -> {
                            context.assertEquals(1, res.getInteger("number"));
                            removals.handler(ar -> {
                                context.assertFalse(cached("d", id));
                                context.assertFalse(cached("e", id));
                                context.assertTrue(cached("d", kept), "another report stays cached");
                                done.complete();
                            });
                        })))
                .onFailure(context::fail);
    }

    @Test
    public void testDeleteSubResource_RemovesItsNotificationsFromTheCache(TestContext context) {
        final String subResource = UUID.randomUUID().toString();
        removals = context.async(1);
        final Async done = context.async();
        notification(DefaultTimelineEventStore.SUB_RESOURCE_FIELD, subResource, "c")
                .onSuccess(id -> store.deleteSubResource(subResource, res -> {
                    context.assertEquals("ok", res.getString("status"));
                    removals.handler(ar -> {
                        context.assertFalse(cached("c", id));
                        done.complete();
                    });
                }))
                .onFailure(context::fail);
    }
}
