package org.entcore.directory.services.impl;

import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.Async;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import org.entcore.common.events.EventStoreFactory;
import org.entcore.common.neo4j.Neo4j;
import org.entcore.test.TestHelper;
import org.entcore.test.preparation.*;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.testcontainers.containers.Neo4jContainer;

import java.util.Set;
import java.util.stream.Collectors;

import static org.apache.commons.lang3.StringUtils.isEmpty;

@RunWith(VertxUnitRunner.class)
public class DefaultUserBookServiceTest {
    private static final TestHelper test = TestHelper.helper();
    @ClassRule
    public static Neo4jContainer<?> neo4jContainer = test.database().createNeo4jContainer();
    private static Neo4j neo4j;
    private static DataHelper dataHelper;
    static final UserTest parent = UserTestBuilder.anUserTest().id("user.one")
            .login("user-one")
            .firstName("User")
            .lastName("one")
            .displayName("user one")
            .birthdate("25/11/2000")
            .email("user.one@edifice.io")
            .profile(Profile.Relative)
            .userBook(new UserBookTest("user.one", new String[] {"SHOW_EMAIL", "SHOW_BIRTHDATE"}))
            .build();

    private static DefaultUserBookService defaultUserBookService;

    @BeforeClass
    public static void setUp(TestContext context) throws Exception {
        final Vertx vertx = test.vertx();
        EventStoreFactory.getFactory().setVertx(vertx);
        defaultUserBookService = new DefaultUserBookService(
                vertx,
                vertx.eventBus(),
                null,
                null,
                new JsonObject()
                        .put("default-avatar", "avatar.png")
                        .put("default-theme", "theme")
                        .put("hobbies", new JsonArray().add("cinema").add("sport")));
        test.database().initNeo4j(context, neo4jContainer);
        final String base = neo4jContainer.getHttpUrl() + "/db/data/";
        final JsonObject neo4jConfig = new JsonObject()
                .put("server-uri", base).put("poolSize", 1);
        neo4j = Neo4j.getInstance();
        neo4j.init(test.vertx(), neo4jConfig
                .put("server-uri", base)
                .put("ignore-empty-statements-error", false));
        dataHelper = DataHelper.init(context, neo4jContainer);
    }

    /**
     * <h1>Goal</h1>
     * <p>Test that if a user is already linked to a UserBook node whose field userid is set to a value which is not
     * the actual id of the target user's id then a call to {@code initUserbook} will <b><u>NOT CREATE</u></b> a new userbook
     * node. The user will still have <b><u>one and only one</u></b> UserBook node.</p>
     * @param testContext Test context
     */
    @Test
    public void testInitUserWithBadUserBook(final TestContext testContext) {
        final String userId = "userIdTestInitOfUserWithBadUserBook";
        final Async async = testContext.async(3);
        prepareData(userId, "badId").onComplete(testContext.asyncAssertSuccess(h -> {
            defaultUserBookService.initUserbook(userId, "theme", new JsonObject());
            test.vertx().setTimer(1000L, e -> assertUserHasOnlyOneUserBook(userId, testContext, async));
        }));
    }

    /**
     * <h1>Goal</h1>
     * <p>Test that if a user doesn't have any quota then a call to {@code initUserbook} will create
     * <b><u>one and only one</u></b> userbook node.</p>
     * @param testContext Test context
     */
    @Test
    public void testInitUserBookOfUserWithoutUserBook(final TestContext testContext) {
        final String userId = "userIdTestInitUserBookOfUserWithoutUserBook";
        final Async async = testContext.async(3);
        prepareData(userId, null).onComplete(testContext.asyncAssertSuccess(h -> {
            defaultUserBookService.initUserbook(userId, "theme", new JsonObject());
            test.vertx().setTimer(1000L, e -> assertUserHasOnlyOneUserBook(userId, testContext, async));
        }));
    }

    /**
     * <h1>Goal</h1>
     * <p>Test that if a user is already linked to a UserBook node whose field userid is set to the actual id of the
     * target user then a call to {@code initUserbook} will <b><u>NOT CREATE</u></b> a new userbook node. The user will still
     * have <b><u>one and only one</u></b> UserBook node.</p>
     * @param testContext Test context
     */
    @Test
    public void testInitUserBookOfUserWithGoodUserBook(final TestContext testContext) {
        final String userId = "userIdTestInitUserBookOfUserWithGoodUserBook";
        final Async async = testContext.async(2);
        prepareData(userId, userId).onComplete(testContext.asyncAssertSuccess(h -> {
            defaultUserBookService.initUserbook(userId, "theme", new JsonObject());
            test.vertx().setTimer(1000L, e -> assertUserHasOnlyOneUserBook(userId, testContext, async));
        }));
    }

    /**
     * <h1>Goal</h1>
     * <p>Test that we can retrieve a user and see all their field if filter is disabled
     * @param testContext Test context
     */
    @Test
    public void testGetPersonInfos_withoutFilter(final TestContext testContext) {
        final Async async = testContext.async(2);
        prepareData().onComplete(testContext.asyncAssertSuccess(h -> {
            defaultUserBookService.getPersonInfos(parent.getId(), false, h2 -> {
                testContext.assertTrue(h2.isRight(), "Failed to search a user " + h);
                final JsonArray users = h2.right().getValue().getJsonArray("result");
                testContext.assertEquals(users.size(), 1, "We should find only one user");
                final JsonObject user = (JsonObject) users.getList().get(0);
                testContext.assertEquals(user.getString("displayName"), parent.getDisplayName() , "Field must be equals");
                testContext.assertEquals(user.getString("email"), parent.getEmail() , "Field must be equals");
                testContext.assertEquals(user.getString("birthdate"), parent.getBirthdate() , "Field must be equals");
                testContext.assertTrue(isEmpty(user.getString("login")), "Login must be hidden on public access even without visibility filter");
                async.complete();
            });

        }));
    }

    /**
     * <h1>Goal</h1>
     * <p>Test that we can retrieve a user and not see fields other than display name id or profile if filter is enabled
     * @param testContext Test context
     */
    @Test
    public void testGetPersonInfos_withFilter(final TestContext testContext) {
        final Async async = testContext.async(2);
        prepareData().onComplete(testContext.asyncAssertSuccess(h -> {
            defaultUserBookService.getPersonInfos(parent.getId(), true, h2 -> {
                testContext.assertTrue(h2.isRight(), "Failed to search a user " + h);
                final JsonArray users = h2.right().getValue().getJsonArray("result");
                testContext.assertEquals(users.size(), 1, "We should find only one user");
                final JsonObject user = (JsonObject) users.getList().get(0);
                testContext.assertNotNull(user.getString("displayName") , "Field must be not null");
                testContext.assertNull(user.getString("email"), "Field must be null");
                testContext.assertNull(user.getString("birthdate") , "Field must be null");
                testContext.assertTrue(isEmpty(user.getString("login")), "Login must be hidden with public filter");
                async.complete();
            });

        }));
    }


    private void assertUserHasOnlyOneUserBook(final String userId, final TestContext testContext, final Async async) {
        neo4j.execute(
                "MATCH (u:User{id:{userId}})-[r:USERBOOK]->(ub:UserBook) return ub.userid as ub_user_id, ub as ub ",
                new JsonObject().put("userId", userId),
                result -> {
                    if ("ok".equals(result.body().getString("status"))) {
                        final JsonArray ubs = result.body().getJsonArray("result");
                        testContext.assertEquals(1, ubs.size(), "There should be only one created userbook");
                        testContext.assertEquals(userId, ubs.getJsonObject(0).getString("ub_user_id"), "The created userbook's doesn't have the right user id");
                        async.complete();
                    } else {
                        testContext.fail("Could not fetch userbooks");
                    }
                });
    }

    /**
     * Creates a user and eventually a userbook linked to it.
     * @param userId Id of the user to create
     * @param ubUserId Value of the field {@code userid} to set for the UserBook node. If it is
     * {@code null} then no UserBook node is created
     * @return When this method ends
     */
    private Future<Void> prepareData(final String userId, final String ubUserId) {
        final Promise<Void> promise = Promise.promise();
        final String query;
        final JsonObject params = new JsonObject().put("userId", userId);
        if(isEmpty(ubUserId)) {
            query = "create (u1:User{id: {userId}})";
        } else {
            query = "create (:UserBook{userid:{ubUserId}})<-[:USERBOOK]-(u1:User{id: {userId}})";
            params.put("ubUserId", ubUserId);
        }
        neo4j.execute(query, params, e -> {
            if ("ok".equals(e.body().getString("status"))) {
                promise.complete();
            } else {
                promise.fail(e.body().encodePrettily());
            }
        });
        return promise.future();
    }

    /**
     * <h1>Goal</h1>
     * <p>Ensures that the birthday candidates are the students of the classes of the user born in the requested
     * month, each with the classes of the user he/she is in.</p>
     */
    @Test
    public void testListBirthdayCandidates(final TestContext testContext) {
        final UserTest teacher = UserTestBuilder.anUserTest().id("bd.teacher").login("bd-teacher")
                .displayName("Bd Teacher").profile(Profile.Teacher).build();
        final UserTest bornInMarch = UserTestBuilder.anUserTest().id("bd.march").login("bd-march")
                .displayName("Bd March").birthdate("2015-03-12").profile(Profile.Student).build();
        final UserTest bornInApril = UserTestBuilder.anUserTest().id("bd.april").login("bd-april")
                .displayName("Bd April").birthdate("2015-04-02").profile(Profile.Student).build();
        final UserTest otherClass = UserTestBuilder.anUserTest().id("bd.other").login("bd-other")
                .displayName("Bd Other").birthdate("2015-03-20").profile(Profile.Student).build();
        dataHelper.start()
                .withStructure(new StructureTest("bd-structure", "birthday structure"))
                    .withClass(new ClassTest("bd-class-1", "birthday class 1"), "bd-structure")
                    .withClass(new ClassTest("bd-class-2", "birthday class 2"), "bd-structure")
                    .withClass(new ClassTest("bd-other-class", "birthday other class"), "bd-structure")
                .withUser(teacher)
                    .teacherInClass(teacher.getId(), "bd-class-1")
                    .teacherInClass(teacher.getId(), "bd-class-2")
                .withUser(bornInMarch)
                    .studentInClass(bornInMarch.getId(), "bd-class-1")
                .withUser(bornInApril)
                    .studentInClass(bornInApril.getId(), "bd-class-1")
                .withUser(otherClass)
                    .studentInClass(otherClass.getId(), "bd-other-class")
                .execute()
                .compose(v -> defaultUserBookService.listBirthdayCandidates(teacher.getId(), 3))
                .onComplete(testContext.asyncAssertSuccess(candidates -> {
                    testContext.assertEquals(1, candidates.size(),
                            "Only the student of the classes of the user born in March, got " + candidates.encode());
                    final JsonObject candidate = candidates.getJsonObject(0);
                    testContext.assertEquals(bornInMarch.getId(), candidate.getString("id"));
                    testContext.assertEquals("Bd March", candidate.getString("username"));
                    testContext.assertEquals("2015-03-12", candidate.getString("birthDate"));
                    testContext.assertEquals(new JsonArray().add(new JsonArray().add("bd-class-1").add("birthday class 1")),
                            candidate.getJsonArray("classes"));
                }));
    }

    /**
     * <p>Ensures that a student gets the birthdays of his/her classmates, and his/her own. They all belong to the same
     * profile group of the class, unlike a teacher and his/her students.</p>
     */
    @Test
    public void testListBirthdayCandidatesOfStudent(final TestContext testContext) {
        final UserTest student = UserTestBuilder.anUserTest().id("bds.student").login("bds-student")
                .displayName("Bds Student").birthdate("2015-03-05").profile(Profile.Student).build();
        final UserTest classmate = UserTestBuilder.anUserTest().id("bds.classmate").login("bds-classmate")
                .displayName("Bds Classmate").birthdate("2015-03-12").profile(Profile.Student).build();
        dataHelper.start()
                .withStructure(new StructureTest("bds-structure", "birthday student structure"))
                    .withClass(new ClassTest("bds-class", "birthday student class"), "bds-structure")
                .withUser(student)
                    .studentInClass(student.getId(), "bds-class")
                .withUser(classmate)
                    .studentInClass(classmate.getId(), "bds-class")
                .execute()
                .compose(v -> defaultUserBookService.listBirthdayCandidates(student.getId(), 3))
                .onComplete(testContext.asyncAssertSuccess(candidates -> {
                    final Set<String> ids = candidates.stream()
                            .map(o -> ((JsonObject) o).getString("id"))
                            .collect(Collectors.toSet());
                    testContext.assertEquals(2, candidates.size(), "Each student once, got " + candidates.encode());
                    testContext.assertTrue(ids.contains(classmate.getId()), "The classmate is missing : " + ids);
                    testContext.assertTrue(ids.contains(student.getId()), "The student is missing : " + ids);
                }));
    }

    public static Future<Void> prepareData() {
        dataHelper
                .start()
                .withStructure(new StructureTest("my-structure-01", "my structure 01"))
                .withUser(parent);
        return dataHelper.execute();
    }

}
