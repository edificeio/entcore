package org.entcore.conversation.util;

import org.entcore.common.sql.Sql;
import org.entcore.common.sql.SqlStatementsBuilder;

import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.eventbus.DeliveryOptions;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

/**
 * SQL helpers with no dependency on any service of the module.
 */
public final class SqlUtil {

	/** Time left to the bus on top of the statement itself, to get a connection and to commit. */
	private static final long BUS_MARGIN_MS = 60000L;

	private SqlUtil() {
	}

	/**
	 * Runs a statement that PostgreSQL cancels and rolls back by itself after the given timeout. A send timeout alone
	 * only stops waiting for the reply : the statement goes on in the database, and its result is lost.
	 * @param timeoutMs how long the statement may run, in milliseconds
	 * @return a {@link Future} of the result of the statement, as replied by the persistor (rows, fields, results)
	 */
	public static Future<JsonObject> preparedWithTimeout(final Sql sql, final String query, final JsonArray values, final long timeoutMs) {
		final SqlStatementsBuilder builder = new SqlStatementsBuilder()
				.raw("SET LOCAL statement_timeout = " + timeoutMs)
				.prepared(query, values);
		final Promise<JsonObject> promise = Promise.promise();
		sql.transaction(builder.build(), new DeliveryOptions().setSendTimeout(timeoutMs + BUS_MARGIN_MS), result -> {
			if ("ok".equals(result.body().getString("status"))) {
				promise.complete(result.body().getJsonArray("results").getJsonObject(1));
			} else {
				promise.fail(result.body().getString("message", "Unknown error"));
			}
		});
		return promise.future();
	}
}
