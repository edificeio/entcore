/*
 * Copyright © "Open Digital Education", 2026
 *
 * This program is published by "Open Digital Education".
 * You must indicate the name of the software and the company in any production /contribution
 * using the software and indicate on the home page of the software industry in question,
 * "powered by Open Digital Education" with a reference to the website: https://opendigitaleducation.com/.
 *
 * This program is free software, licensed under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation, version 3 of the License.
 *
 * You can redistribute this application and/or modify it since you respect the terms of the GNU Affero General Public License.
 * If you modify the source code and then use this modified source code in your creation, you must make available the source code of your modifications.
 *
 * You should have received a copy of the GNU Affero General Public License along with the software.
 * If not, please see : <http://www.gnu.org/licenses/>. Full compliance requires reading the terms of this license and following its directives.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 */
package org.entcore.conversation;

import org.entcore.common.sql.Sql;
import org.entcore.test.TestHelper;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.testcontainers.containers.PostgreSQLContainer;

import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;

/** The full text of a message is only computed again when a column it is made of is written (IMPULS-6054). */
@RunWith(VertxUnitRunner.class)
public class TextSearchTriggerTest {

    private static final TestHelper test = TestHelper.helper();
    static final String SCHEMA = "conversation";

    @ClassRule
    public static PostgreSQLContainer<?> pgContainer = test.database().createPostgreSQLContainer();

    /** Message and user ids are UUIDs since usermessages_v2. */
    private static final String USER = "00000000-0000-0000-0005-000000000001";
    private static final String MESSAGE = "00000000-0000-0000-0006-000000000001";

    @BeforeClass
    public static void setUp(TestContext context) throws Exception {
        // 027-fix-app-rights.sql grants default privileges for this role, which the test container does not have.
        pgContainer.execInContainer("psql", "-U", pgContainer.getUsername(), "-d", pgContainer.getDatabaseName(),
                "-c", "CREATE ROLE \"web-education\"");
        test.database().initPostgreSQL(context, pgContainer, SCHEMA);
    }

    @Before
    public void insertMessage(TestContext context) {
        raw("TRUNCATE conversation.messages, conversation.usermessages_v2 CASCADE")
            .compose(v -> raw("INSERT INTO conversation.messages (id, subject, body, \"from\", \"to\", \"displayNames\", state, date) "
                + "VALUES ('" + MESSAGE + "', 'cantine', '<p>horaires</p>', 'u', '[]', '[\"Curie\"]', 'SENT', 1)"))
            .compose(v -> raw("INSERT INTO conversation.usermessages_v2 (user_id, message_id) VALUES ('" + USER + "', '" + MESSAGE + "')"))
            .onComplete(context.asyncAssertSuccess());
    }

    private Future<JsonArray> raw(String query) {
        final Promise<JsonArray> promise = Promise.promise();
        Sql.getInstance().raw(query, result -> {
            if ("ok".equals(result.body().getString("status"))) {
                promise.complete(result.body().getJsonArray("results", new JsonArray()));
            } else {
                promise.fail(result.body().getString("message", "sql error"));
            }
        });
        return promise.future();
    }

    private Future<Boolean> isTrue(String condition) {
        return raw("SELECT " + condition + " FROM conversation.messages").map(rows -> rows.getJsonArray(0).getBoolean(0));
    }

    /** Puts a marker in place of the full text, runs the query, then tells if the marker was replaced. */
    private Future<Boolean> isComputedAgainBy(String query) {
        return raw("UPDATE conversation.messages SET text_searchable = 'marker'::tsvector")
            .compose(v -> raw(query))
            .compose(v -> isTrue("text_searchable <> 'marker'::tsvector"));
    }

    private Future<Void> check(TestContext context, boolean expected, String... assignments) {
        Future<Void> checks = Future.succeededFuture();
        for (String assignment : assignments) {
            checks = checks
                .compose(v -> isComputedAgainBy("UPDATE conversation.messages SET " + assignment))
                .map(computedAgain -> {
                    context.assertEquals(expected, computedAgain, "Full text computed again by : " + assignment);
                    return null;
                });
        }
        return checks;
    }

    @Test
    public void otherColumnsShouldNotComputeTheFullTextAgain(TestContext context) {
        check(context, false, "date = 2", "state = 'RECALL'", "parent_id = NULL", "orphan = TRUE")
            .onComplete(context.asyncAssertSuccess());
    }

    @Test
    public void searchedColumnsShouldComputeTheFullTextAgain(TestContext context) {
        check(context, true, "subject = 'sortie'", "body = 'musée'", "\"displayNames\" = '[\"Curie\"]'", "language = 'fr'")
            .onComplete(context.asyncAssertSuccess());
    }

    @Test
    public void flaggingAnOrphanMessageShouldNotComputeTheFullTextAgain(TestContext context) {
        isComputedAgainBy("DELETE FROM conversation.usermessages_v2")
            .compose(computedAgain -> {
                context.assertFalse(computedAgain);
                return isTrue("orphan");
            })
            .onComplete(context.asyncAssertSuccess(context::assertTrue));
    }

    @Test
    public void messageShouldBeFoundByItsCurrentContent(TestContext context) {
        final String found = "text_searchable @@ plainto_tsquery('fr', '%s')";
        isTrue(String.format(found, "cantine horaires curie"))
            .compose(inserted -> {
                context.assertTrue(inserted, "The full text must be computed on insert");
                return raw("UPDATE conversation.messages SET subject = 'sortie', state = 'DRAFT'");
            })
            .compose(v -> isTrue(String.format(found, "sortie") + " AND NOT " + String.format(found, "cantine")))
            .onComplete(context.asyncAssertSuccess(context::assertTrue));
    }
}
