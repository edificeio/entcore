/*
 * Copyright © "Edifice", 2016
 *
 * This program is published by "Edifice".
 * You must indicate the name of the software and the company in any production /contribution
 * using the software and indicate on the home page of the software industry in question,
 * "powered by Edifice" with a reference to the website: https://edifice.io/.
 *
 * This program is free software, licensed under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation, version 3 of the License.
 *
 * You can redistribute this application and/or modify it since you respect the terms of the GNU Affero General Public License.
 * If you modify the source code and then use this modified source code in your creation, you must make available the source code of your modifications.
 *
 * You should have received a copy of the GNU Affero General Public License along with the software.
 * If not, please see : <http://www.gnu.org/licenses/>. Full compliance requires reading the terms of this license and following its directives.

 */

package org.entcore.conversation.service.impl;

import fr.wseduc.transformer.IContentTransformerClient;
import fr.wseduc.transformer.to.ContentTransformerFormat;
import fr.wseduc.transformer.to.ContentTransformerRequest;
import fr.wseduc.transformer.to.ContentTransformerResponse;
import fr.wseduc.webutils.Either;
import fr.wseduc.webutils.Either.Right;
import fr.wseduc.webutils.Server;
import fr.wseduc.webutils.Utils;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.eventbus.DeliveryOptions;
import io.vertx.core.eventbus.EventBus;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.entcore.common.conversation.LegacySearchVisibleRequest;
import org.entcore.common.editor.IContentTransformerEventRecorder;
import org.entcore.common.sql.Sql;
import org.entcore.common.sql.SqlResult;
import org.entcore.common.sql.SqlStatementsBuilder;
import org.entcore.common.user.UserInfos;
import org.entcore.common.user.UserUtils;
import org.entcore.common.user.dto.VisibleIdentityRequest;
import org.entcore.common.utils.Config;
import org.entcore.common.utils.StringUtils;
import org.entcore.common.validation.StringValidation;
import org.entcore.conversation.Conversation;
import org.entcore.conversation.service.ConversationService;
import org.entcore.conversation.util.FolderUtil;
import org.entcore.conversation.util.MessageUtil;
import org.entcore.conversation.util.QuotaUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

import static fr.wseduc.webutils.Utils.getOrElse;
import static fr.wseduc.webutils.Utils.isNotEmpty;
import static org.entcore.common.user.UserUtils.findVisibleIdentities;

public class SqlConversationService implements ConversationService{
	public static final int DEFAULT_SENDTIMEOUT = 15 * 60 * 1000;
	private static final Logger log = LoggerFactory.getLogger(SqlConversationService.class);
	private final EventBus eb;
	private final Sql sql;

	private final int maxFolderDepth;
	private final int recallDelayInMinutes;

	private final String messageTable;
	private final String folderTable;
	private final String attachmentTable;
	private final String userMessageTable;
	private final String userMessageAttachmentTable;
	private final String originalMessageTable;
	private final String absenceSettingsTable;
	private final String absenceRepliesTable;
	private final boolean optimizedThreadList;
	private int sendTimeout = DEFAULT_SENDTIMEOUT;

	private final int conversationBatchSize;

	private final int absenceRepliesRetentionDays;
	private final int absenceRepliesPurgeTimeout;
	private final int absenceRepliesPurgeBatchSize;
	private final int absenceRepliesPurgeMaxBatches;
	/** Deletes one batch of expired guard rows, its single parameter being the batch size. */
	private final String purgeAbsenceRepliesQuery;

	private final IContentTransformerClient contentTransformerClient;
	private final IContentTransformerEventRecorder contentTransformerEventRecorder;
	private final Set<String> CONVERSATION_TRANSFORMATION_EXTENSIONS = Collections.singleton("conversation-history");

	/**
	 * Payload fields that are read by the send flow but never persisted : both the insert and the update
	 * build their statement from the whole message, so an unknown field would become a column.
	 */
	private static final Set<String> TRANSPORT_ONLY_FIELDS = Collections.singleton("timezone");

	/** Creates or refreshes the thread of a message from the stored message itself. */
	private static final String INSERT_THREAD_FROM_MESSAGE =
			"INSERT INTO conversation.threads as t (" +
			"SELECT thread_id as id, date, subject, \"from\", \"to\", cc, cci, \"displayNames\" " +
			"FROM conversation.messages m " +
			"WHERE m.id = ?) " +
			"ON CONFLICT (id) DO UPDATE SET date = EXCLUDED.date, subject = EXCLUDED.subject, \"from\" = EXCLUDED.\"from\", " +
			"\"to\" = EXCLUDED.\"to\", cc = EXCLUDED.cc, cci = EXCLUDED.cci, \"displayNames\" = EXCLUDED.\"displayNames\" " +
			"WHERE t.id = EXCLUDED.id ";

	/** Columns stored for a message sent without sender: anything else in the payload is transport only. */
	private static final List<String> SENDERLESS_MESSAGE_COLUMNS = Arrays.asList(
			"subject", "body", "to", "cc", "cci", "fromName", "displayNames", "noReply");

	/** Default retention of the anti-spam guard rows, in days. */
	private static final int DEFAULT_ABSENCE_REPLIES_RETENTION_DAYS = 7;

	/**
	 * Retention below which the guard would break : timezones span 26 hours, so a row up to two days old can
	 * still be the one answering "a reply already went out today" for a distant expeditor.
	 */
	private static final int MIN_ABSENCE_REPLIES_RETENTION_DAYS = 2;

	/** Field holding the outcome of a bus reply. */
	private static final String STATUS_FIELD = "status";

	public SqlConversationService(Vertx vertx, String schema, IContentTransformerClient contentTransformerClient, IContentTransformerEventRecorder contentTransformerEventRecorder) {
		this.eb = Server.getEventBus(vertx);
		this.sql = Sql.getInstance();
		this.maxFolderDepth = Config.getConf().getInteger("max-folder-depth", Conversation.DEFAULT_FOLDER_DEPTH);
		this.recallDelayInMinutes = Config.getConf().getInteger("recall-delay-minutes", Conversation.DEFAULT_RECALL_DELAY);
		this.conversationBatchSize = Config.getConf().getInteger("conversation-batch-size", Conversation.DEFAULT_CONVERSATION_BATCH_SIZE);
		messageTable = schema + ".messages";
		folderTable = schema + ".folders";
		attachmentTable = schema + ".attachments";
		userMessageTable = schema + ".usermessages_v2";
		userMessageAttachmentTable = schema + ".usermessagesattachments";
		originalMessageTable = schema + ".originalmessages";
		absenceSettingsTable = schema + ".absence_settings";
		absenceRepliesTable = schema + ".absence_replies";
		final JsonObject purgeConfig = Config.getConf().getJsonObject("purge-absence-replies", new JsonObject());
		// Two days is the functional floor, not a preference : below it a row could still be the one that
		// blocks a same day second reply for an expeditor in a distant timezone.
		absenceRepliesRetentionDays = Math.max(MIN_ABSENCE_REPLIES_RETENTION_DAYS,
				purgeConfig.getInteger("retention-days", DEFAULT_ABSENCE_REPLIES_RETENTION_DAYS));
		absenceRepliesPurgeTimeout = purgeConfig.getInteger("query-timeout", 300000);
		absenceRepliesPurgeBatchSize = purgeConfig.getInteger("batch-size", 10000);
		absenceRepliesPurgeMaxBatches = purgeConfig.getInteger("max-batches", 100);
		// Deleted in batches so the table is never held under one long transaction. No index on last_sent_at
		// on purpose : that column is rewritten on every reply, and indexing it would tax the write path to
		// speed up a task that runs once a day.
		purgeAbsenceRepliesQuery =
			"DELETE FROM " + absenceRepliesTable +
			" WHERE (absent_user_id, sender_id) IN (" +
				"SELECT absent_user_id, sender_id FROM " + absenceRepliesTable +
				" WHERE last_sent_at < now() - interval '" + absenceRepliesRetentionDays + " days'" +
				" LIMIT ?)";
		optimizedThreadList = vertx.getOrCreateContext().config().getBoolean("optimized-thread-list", false);
		this.contentTransformerClient = contentTransformerClient;
		this.contentTransformerEventRecorder = contentTransformerEventRecorder;
		eb.consumer("conversation.legacy.search.visible", message -> {
			final JsonObject payload = (JsonObject) message.body();
			final LegacySearchVisibleRequest request = payload.mapTo(LegacySearchVisibleRequest.class);
			this.doFindVisibleRecipients(request.getUserId(),
				request.getLanguage(), request.getSearch())
				.onSuccess(message::reply)
				.onFailure(th -> {
					log.warn("An error occurred while finding visibles", th);
					message.fail(500, th.getMessage());
				});
		});
	}

	public SqlConversationService setSendTimeout(int sendTimeout) {
		this.sendTimeout = sendTimeout;
		return this;
	}

	@Override
	public void saveDraft(String parentMessageId, String threadId, boolean forward, JsonObject message, UserInfos user, Handler<Either<String, JsonObject>> result, HttpServerRequest request) {
		save(parentMessageId, threadId, forward, message, true, user, result, request);
	}

	public void saveDraftAsMessage(String parentMessageId, String threadId, JsonObject message, UserInfos user, Handler<Either<String, JsonObject>> result, HttpServerRequest request) {
		save(parentMessageId, threadId, false, message, false, user, result, request);
	}

	private void save(String parentMessageId, String threadId, final boolean forward, JsonObject message, final boolean asDraft, UserInfos user, Handler<Either<String, JsonObject>> result, HttpServerRequest request){
		message
			.put("id", UUID.randomUUID().toString())
			.put("from", user.getUserId())
			.put("date", System.currentTimeMillis())
			.put("state", State.DRAFT.name());

		JsonObject m = Utils.validAndGet(message, MESSAGE_FIELDS, DRAFT_REQUIRED_FIELDS);
		if (validationError(user, m, result))
			return;

		SqlStatementsBuilder builder = new SqlStatementsBuilder();

		if(parentMessageId != null)
			message.put("parent_id", parentMessageId);

		if(forward && !StringUtils.isEmpty(parentMessageId))
			message.put("is_forward", true);

		if(threadId != null){
			message.put("thread_id", threadId);
		}else{
			message.put("thread_id", message.getString("id"));
		}

		updateMessageWithTransformedContent(message, !asDraft, request).onSuccess(event -> {
			// 1 - Insert message
			JsonObject sanitized = message.copy();
			sanitized.remove("scheduleAt");
			TRANSPORT_ONLY_FIELDS.forEach(sanitized::remove);
			builder.insert(messageTable, sanitized, "id");

			// 2 - Link message to the user
			builder.insert(userMessageTable, new JsonObject()
					.put("user_id", user.getUserId())
					.put("message_id", message.getString("id"))
					.put("msg_date", System.currentTimeMillis())
					.put("is_sender", true)
					.put("msg_state", State.DRAFT.name()));

			sql.transaction(builder.build(), SqlResult.validUniqueResultHandler(0, result));
		}).onFailure(th -> {
			String contentTransformationError = "Content transformation failed for message with id : " + message.getString("id");
			log.error(contentTransformationError, th);
			result.handle(new Either.Left<>(contentTransformationError));
		});
	}

	@Override
	public void updateDraft(String messageId, JsonObject message, UserInfos user, Handler<Either<String, JsonObject>> result, HttpServerRequest request) {
		update(messageId, message, true, user, result, request);
	}

	@Override
	public void updateDraftAsMessage(String messageId, JsonObject message, UserInfos user, Handler<Either<String, JsonObject>> result, HttpServerRequest request) {
		update(messageId, message, false, user, result, request);
	}

	private void update(String messageId, JsonObject message, final boolean asDraft, UserInfos user, Handler<Either<String, JsonObject>> result, HttpServerRequest request) {
		message.put("date", System.currentTimeMillis())
				.put("from", user.getUserId())
				.put("id", messageId);
		JsonObject m = Utils.validAndGet(message, UPDATE_DRAFT_FIELDS, UPDATE_DRAFT_REQUIRED_FIELDS);
		if (validationError(user, m, result, messageId)) {
			return;
		}
		boolean isRecipient = m.getJsonArray("to", new JsonArray()).contains(user.getUserId()) ||
							m.getJsonArray("cc", new JsonArray()).contains(user.getUserId());
		updateMessageWithTransformedContent(message, !asDraft, request).onSuccess(event -> {
			StringBuilder sb = new StringBuilder();
			JsonArray values = new fr.wseduc.webutils.collections.JsonArray();

			for (String attr : message.fieldNames()) {
				if("scheduleAt".equals(attr) || TRANSPORT_ONLY_FIELDS.contains(attr)) {
					continue;
				}
				if("to".equals(attr) || "cc".equals(attr) || "displayNames".equals(attr)){
					sb.append("\"" + attr+ "\"").append(" = CAST(? AS JSONB),");
				} else {
					sb.append("\"" + attr+ "\"").append(" = ?,");
				}
				values.add(message.getValue(attr));
			}
			if(sb.length() > 0)
				sb.deleteCharAt(sb.length() - 1);

			String query =
					"UPDATE " + messageTable +
							" SET " + sb.toString() + " " +
							"WHERE id = ? AND state = ?";
			values.add(messageId).add(State.DRAFT.name());

			SqlStatementsBuilder builder = new SqlStatementsBuilder();
			builder.prepared(query, values);

			String userMessageQuery = "UPDATE " + userMessageTable + " SET msg_date = ?, " +
					" is_recipient = ? WHERE message_id = ?::UUID  AND msg_state = ? AND user_id = ?::UUID";
			JsonArray userMessageValues = new JsonArray()
							.add(System.currentTimeMillis())
							.add(isRecipient)
							.add(messageId)
							.add(State.DRAFT.name())
							.add(user.getUserId());
			builder.prepared(userMessageQuery, userMessageValues);
			sql.transaction(builder.build(), SqlResult.validUniqueResultHandler(result));
		}).onFailure(th -> {
			String contentTransformationError = "Content transformation failed for message with id : " + message.getString("id");
			log.error(contentTransformationError, th);
			result.handle(new Either.Left<>(contentTransformationError));
		});
	}

	/**
	 * Update a message content with its transformed version
	 * @param message the message whose content must be transformed and updated
	 * @param recordTransformation truthy when the transformation must be recorded
	 * @param request the request
	 * @return a future completed if the message has been updated with transformed content successfully
	 */
	private Future<Void> updateMessageWithTransformedContent(JsonObject message, final boolean recordTransformation, HttpServerRequest request) {
		Promise<Void> updatedMessagePromise = Promise.promise();
		Future<ContentTransformerResponse> contentTransformerResponseFuture ;
		if (StringUtils.isEmpty(message.getString("body"))) {
			// no content to transform
			contentTransformerResponseFuture = Future.succeededFuture();
		} else {
			contentTransformerResponseFuture = transformMessageContent(message.getString("body"), message.getString("id"), recordTransformation, request);
		}
		contentTransformerResponseFuture.onSuccess(transformerResponse -> {
			if (transformerResponse == null) {
				log.debug("No content transformed");
			} else {
				message.put("body", transformerResponse.getCleanHtml());
				message.put("content_version", transformerResponse.getContentVersion());
			}
			updatedMessagePromise.complete();
		}).onFailure(updatedMessagePromise::fail);
		return updatedMessagePromise.future();
	}

	private void getSenderAttachments(String senderId, String messageId, Handler<Either<String, JsonObject>> handler){
		String query =
			"SELECT " +
				"coalesce(json_agg(distinct att.id), '[]'::json) as attachmentIds," +
				"coalesce(sum(att.size), 0)::bigint as totalQuota " +
			"FROM " + attachmentTable + " att " +
			"JOIN " + userMessageAttachmentTable + " uma " +
				"ON (att.id = uma.attachment_id) " +
			"JOIN " + userMessageTable + " um " +
				"ON uma.user_id = um.user_id::text AND uma.message_id = um.message_id::text " +
			"WHERE um.user_id = ?::UUID AND um.message_id = ?::UUID ";

		sql.prepared(query, new fr.wseduc.webutils.collections.JsonArray().add(senderId).add(messageId), SqlResult.validUniqueResultHandler(handler, "attachmentids"));
	}

	@Override
	public void send(final String parentMessageId, final String draftId, final JsonObject message, final UserInfos user, final Handler<Either<String, JsonObject>> result) {
		final String getThreadId = "SELECT thread_id FROM conversation.messages WHERE id = ? ";
		sql.prepared(getThreadId, new JsonArray().add(draftId), SqlResult.validUniqueResultHandler(either -> {
			if (either.isRight()) {
				sendMessage(parentMessageId, draftId, either.right().getValue().getString("thread_id"), message, user, result);
			} else {
				sendMessage(parentMessageId, draftId, null, message, user, result);
			}
		}));
	}

	private void sendMessage(final String parentMessageId, final String draftId, final String threadId, final JsonObject message, final UserInfos user, final Handler<Either<String, JsonObject>> result) {
		if (validationParamsError(user, result, draftId))
			return;

		getSenderAttachments(user.getUserId(), draftId, event -> {
            if(event.isLeft()){
                result.handle(new Either.Left<>(event.left().getValue()));
                return;
            }

            JsonArray attachmentIds = event.right().getValue().getJsonArray("attachmentids");
            long totalQuota = event.right().getValue().getLong("totalquota");
            String unread = "false";
            final JsonArray ids = message.getJsonArray("allUsers", new fr.wseduc.webutils.collections.JsonArray());
            if(ids.contains(user.getUserId()))
                unread = "true";
            SqlStatementsBuilder builder = new SqlStatementsBuilder();

			//select  + update with exception if state is not different from previous STATE to avoid double send and ROLLBACK
			String updateMessage =
			"SELECT update_message_with_state_transition(?, ?), id, subject, body, thread_id FROM " + messageTable + " WHERE id = ? ";

			// is_recipient is computed from the stored message: a message sent without a draft update never went through updateDraft.
			String updateUnread = "UPDATE " + userMessageTable + " " +
			"SET unread = " + unread + ", " +
			"is_recipient = EXISTS (SELECT 1 FROM " + messageTable + " m WHERE m.id = ? AND (m.to @> ?::jsonb OR m.cc @> ?::jsonb)) " +
			" WHERE user_id = ?::UUID AND message_id = ?::UUID ";

			State targetState = State.SENT;

			if (!StringUtils.isEmpty(message.getString("scheduleAt"))) {
				targetState = State.SCHEDULE;
			}

			builder.prepared(updateMessage, new JsonArray().add(draftId).add(targetState.name()).add(draftId));
			final String userIdAsJsonArray = new JsonArray().add(user.getUserId()).encode();
			builder.prepared(updateUnread, new JsonArray().add(draftId).add(userIdAsJsonArray).add(userIdAsJsonArray)
					.add(user.getUserId()).add(draftId));

            builder.prepared(INSERT_THREAD_FROM_MESSAGE, new fr.wseduc.webutils.collections.JsonArray().add(draftId));

            final String insertUserThread =
                    "INSERT INTO conversation.userthreads as ut (user_id,thread_id,nb_unread) VALUES (?,?,?) " +
                    "ON CONFLICT (user_id,thread_id) DO UPDATE SET nb_unread = ut.nb_unread + 1 " +
                    "WHERE ut.user_id = EXCLUDED.user_id AND ut.thread_id = EXCLUDED.thread_id";
            if (threadId != null) {
                builder.prepared(insertUserThread, new fr.wseduc.webutils.collections.JsonArray().add(user.getUserId()).add(threadId).add(0));
            }

			if(targetState != State.SCHEDULE) {
				addRecipientStatements(builder, ids, attachmentIds, totalQuota, draftId, threadId, user.getUserId());
			} else {
				builder.prepared("UPDATE conversation.messages SET schedule_at = ? WHERE id = ? ", new JsonArray().add(message.getString("scheduleAt")).add(draftId));
			}

            sql.transaction(builder.build(),new DeliveryOptions().setSendTimeout(sendTimeout),
					h -> {
				if (!"ok".equalsIgnoreCase(h.body().getString(STATUS_FIELD))) {
					result.handle(new Either.Left<>("conversation.error.alreadysend"));
					return;
				}
				SqlResult.validUniqueResultHandler(0, result).handle(h);
			});
        });
	}

	@Override
	public Future<JsonObject> sendWithoutSender(JsonObject message, JsonArray recipientIds, HttpServerRequest request) {
		final String id = UUID.randomUUID().toString();
		final JsonObject stored = new JsonObject();
		SENDERLESS_MESSAGE_COLUMNS.stream().filter(message::containsKey).forEach(column -> stored.put(column, message.getValue(column)));
		stored.put("id", id)
				.put("thread_id", id)
				.put("from", "")
				.put("date", System.currentTimeMillis())
				.put("state", State.SENT.name());

		return updateMessageWithTransformedContent(stored, true, request).compose(v -> {
			final SqlStatementsBuilder builder = new SqlStatementsBuilder();
			builder.insert(messageTable, stored, "id, thread_id, subject, body");
			builder.prepared(INSERT_THREAD_FROM_MESSAGE, new JsonArray().add(id));
			addRecipientStatements(builder, recipientIds, new JsonArray(), 0, id, id, null);
			final Promise<JsonObject> promise = Promise.promise();
			sql.transaction(builder.build(), new DeliveryOptions().setSendTimeout(sendTimeout), SqlResult.validUniqueResultHandler(0, either -> {
				if (either.isLeft()) {
					log.error("Failed to send message without sender: " + either.left().getValue());
					promise.fail(either.left().getValue());
				} else {
					promise.complete(either.right().getValue());
				}
			}));
			return promise.future();
		});
	}

	/**
	 * Append the statements that deliver a message to its recipients (usermessages, userthreads and attachments links).
	 * Skipped when a message is scheduled : recipients are only populated once the schedule date is reached.
	 */
	private void addRecipientStatements(SqlStatementsBuilder builder, JsonArray ids, JsonArray attachmentIds, long totalQuota, String draftId, String threadId, String senderId) {
		Long date = System.currentTimeMillis();
		String insertUserThreadBase = "INSERT INTO conversation.userthreads as ut (user_id,thread_id,nb_unread) VALUES ";
		String insertUserMessage = "INSERT INTO " + userMessageTable + "(user_id, message_id, total_quota, is_sender, is_recipient, msg_state, msg_date) VALUES ";
		String insertUserAttachment = "INSERT INTO " + userMessageAttachmentTable + "(user_id, message_id, attachment_id) VALUES ";
		StringBuilder insertUserThreadBuilder = new StringBuilder(insertUserThreadBase);

		StringBuilder insertUserMessageBuilder = new StringBuilder(insertUserMessage);
		StringBuilder insertUserAttachmentBuilder = new StringBuilder(insertUserAttachment);

		int userThreadCount = 0;
		int userMessageValueCount = 0;
		int userMessageAttachementCount = 0;

		// Messages
		//
		// Optimisation de l'envois des messages: faire des requêtes unitaires est couteux pour postgresql notament
		// au niveau de la gestion des locks et de son index. Les groupes en insert .. values est bcp plus efficace
		for (Object toObj : ids) {
			if (toObj.equals(senderId)) continue;

			userMessageValueCount++;
			insertUserMessageBuilder.append(String.format("('%s'::UUID, '%s'::UUID, %s, false, true, 'SENT', " + date + "),", toObj, draftId, totalQuota));
			if (userMessageValueCount >= conversationBatchSize) {
				builder.prepared(insertUserMessageBuilder.deleteCharAt(insertUserMessageBuilder.length() - 1).toString(), new JsonArray());
				insertUserMessageBuilder = new StringBuilder(insertUserMessage);
				userMessageValueCount = 0;
			}
			if (threadId != null) {
				userThreadCount++;
				insertUserThreadBuilder.append(String.format("('%s', '%s', %s),", toObj, threadId, 1));

				if (userThreadCount >= conversationBatchSize) {
					String query = insertUserThreadBuilder
							.deleteCharAt(insertUserThreadBuilder.length() - 1)
							+ " ON CONFLICT (user_id,thread_id) DO UPDATE SET nb_unread = ut.nb_unread + 1 " +
							"WHERE ut.user_id = EXCLUDED.user_id AND ut.thread_id = EXCLUDED.thread_id";

					builder.prepared(query, new JsonArray());
					insertUserThreadBuilder = new StringBuilder(insertUserThreadBase);
					userThreadCount = 0;
				}
			}
		}
		if (userMessageValueCount > 0) {
			builder.prepared(insertUserMessageBuilder.deleteCharAt(insertUserMessageBuilder.length() - 1).toString(), new JsonArray());
		}
		if (userThreadCount > 0) {
			String query = insertUserThreadBuilder
					.deleteCharAt(insertUserThreadBuilder.length() - 1)
					+ " ON CONFLICT (user_id,thread_id) DO UPDATE SET nb_unread = ut.nb_unread + 1 " +
					"WHERE ut.user_id = EXCLUDED.user_id AND ut.thread_id = EXCLUDED.thread_id";

			builder.prepared(query, new JsonArray());
		}

		// Pièces jointes
		for (Object toObj : ids) {
			if (toObj.equals(senderId)) continue;

			for (Object attachmentId : attachmentIds) {
				userMessageAttachementCount++;
				insertUserAttachmentBuilder.append(String.format("('%s', '%s', '%s' ),", toObj, draftId, attachmentId));
				if (userMessageAttachementCount >= conversationBatchSize) {
					builder.prepared(insertUserAttachmentBuilder.deleteCharAt(insertUserAttachmentBuilder.length() - 1).toString(), new JsonArray());
					insertUserAttachmentBuilder = new StringBuilder(insertUserAttachment);
					userMessageAttachementCount = 0;
				}
			}
		}
		if (userMessageAttachementCount > 0) {
			builder.prepared(insertUserAttachmentBuilder.deleteCharAt(insertUserAttachmentBuilder.length() - 1).toString(), new JsonArray());
		}
	}

	/**
	 * Recalls the message and the state copied on its usermessages_v2 links, in one statement:
	 * folder listings read msg_state, not messages.state.
	 */
	@Override
	public Future<Void> recallMessage(String id, UserInfos user) {
		final Promise<Void> promise = Promise.promise();
		String query =
				"WITH recalled AS (" +
					"UPDATE " + messageTable + " SET \"state\" = ? " +
					"WHERE id = ? AND \"state\" = ? AND \"date\" >= ? AND \"from\" = ? " +
					"RETURNING id" +
				"), links AS (" +
					"UPDATE " + userMessageTable + " um SET msg_state = ? " +
					"FROM recalled WHERE um.message_id = recalled.id::UUID" +
				") SELECT id FROM recalled";

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
			.add(State.RECALL.name())
			.add(id)
			.add(State.SENT.name())
			.add(System.currentTimeMillis() - (recallDelayInMinutes * 60 * 1000))
			.add(user.getUserId())
			.add(State.RECALL.name());

		sql.prepared(query, values, SqlResult.validUniqueResultHandler(either -> {
			if (either.isRight()) {
				final JsonObject message = either.right().getValue();
				if(message!=null && message.getString("id")!=null) {
					promise.complete();
				} else {
					promise.fail("conversation.error.recall.mail");
				}
			} else {
				promise.fail(either.left().getValue());
			}
		}));
		return promise.future();
	}

	@Override
	public void list(String folder, Boolean unread, UserInfos user, int page, int pageSize, final String searchText, EnumSet<State> states, Handler<Either<String, JsonArray>> results) {
		list(folder,
			ConversationService.isSystemFolder(folder) ? null : "", // `restrain` can only applies to user's folders.
			unread, user, page, pageSize, searchText, states, results
		);
	}

	@Override
	public void list(String folder, String restrain, Boolean unread, UserInfos user, int page, final String searchText, Handler<Either<String, JsonArray>> results) {
		list(folder, restrain, unread, user, page, LIST_LIMIT, searchText, results);
	}

	protected void list(String folder, String restrain, Boolean unread, UserInfos user, int page, int pageSize, final String searchText, Handler<Either<String, JsonArray>> results) {
		list(folder, restrain, unread, user, page, pageSize, searchText, EnumSet.of(State.SENT), results);
	}

	/**
	 * Lists one page of a folder with two queries run in parallel.
	 * The page query filters and sorts on usermessages_v2 alone (its partial indexes cover each system folder)
	 * and joins messages only on the selected rows. The count query gives the total, which the front reads
	 * from the `count` field of each row; COUNT(*) OVER() forced reading every matching row.
	 */
	protected void list(String folder, String restrain, Boolean unread, UserInfos user, int page, int pageSize, final String searchText, EnumSet<State> states, Handler<Either<String, JsonArray>> results)
	{
		if(page < 0)
		{
			results.handle(new Either.Right<String, JsonArray>(new JsonArray()));
			return;
		}
		if(LIST_LIMIT<pageSize || pageSize<1) pageSize = LIST_LIMIT;
		int skip = page * pageSize;

		final JsonArray whereValues = new JsonArray().add(user.getUserId());
		String where = "um.user_id = ?::UUID " + addCompleteFolderCondition(whereValues, restrain, unread, folder, user, states);
		where += addMessageConditionUnread(folder, whereValues, unread, user);

		String searchJoin = "";
		if(searchText != null){
			searchJoin = " JOIN " + messageTable + " m ON m.id = um.message_id::text ";
			where += " AND m.text_searchable @@ to_tsquery(m.language::regconfig, unaccent(?)) ";
			whereValues.add(StringUtils.join(checkAndComposeWordFromSearchText(searchText), " & "));
		}

		final String pageQuery =
				"WITH page AS (" +
				"  SELECT um.message_id::text AS message_id, um.msg_state, um.msg_date, um.unread " +
				"  FROM " + userMessageTable + " um " + searchJoin +
				"  WHERE " + where +
				"  ORDER BY um.msg_date DESC LIMIT " + pageSize + " OFFSET " + skip +
				") " +
				"SELECT m.id, m.subject, m.from, p.msg_state AS state, m.\"fromName\", m.to, m.\"toName\", m.cc, m.\"ccName\", " +
				"  m.cci, m.\"cciName\", m.\"displayNames\", p.msg_date AS date, m.\"noReply\", p.unread, " +
				"  EXISTS (SELECT 1 FROM " + messageTable + " r " +
				"          WHERE r.parent_id = m.id AND r.from = ? AND r.state IN (?,?) AND NOT r.is_forward) AS response, " +
				"  EXISTS (SELECT 1 FROM " + messageTable + " r " +
				"          WHERE r.parent_id = m.id AND r.from = ? AND r.state IN (?,?) AND r.is_forward) AS forwarded, " +
				"  EXISTS (SELECT 1 FROM " + userMessageAttachmentTable + " uma " +
				"          WHERE uma.user_id = ? AND uma.message_id = m.id) AS \"hasAttachment\" " +
				"FROM page p JOIN " + messageTable + " m ON m.id = p.message_id " +
				"ORDER BY p.msg_date DESC";
		final JsonArray pageValues = whereValues.copy()
				.add(user.getUserId()).add(State.SENT.name()).add(State.RECALL.name())
				.add(user.getUserId()).add(State.SENT.name()).add(State.RECALL.name())
				.add(user.getUserId());

		final String countQuery = "SELECT count(*) AS count FROM " + userMessageTable + " um " + searchJoin + " WHERE " + where;

		final Promise<JsonArray> pagePromise = Promise.promise();
		final Promise<JsonArray> countPromise = Promise.promise();
		sql.prepared(pageQuery, pageValues, SqlResult.validResultHandler(toPromise(pagePromise),
				"to", "toName", "cc", "ccName", "cci", "cciName", "displayNames"));
		sql.prepared(countQuery, whereValues, SqlResult.validResultHandler(toPromise(countPromise)));

		final Handler<Either<String, JsonArray>> handler = hideSensitiveDataFromRecalled(user.getUserId(), results);
		Future.all(pagePromise.future(), countPromise.future())
				.onSuccess(done -> {
					final JsonArray messages = pagePromise.future().result();
					final Long count = countPromise.future().result().getJsonObject(0).getLong("count");
					messages.forEach(m -> ((JsonObject) m).put("count", count));
					handler.handle(new Either.Right<>(messages));
				})
				.onFailure(th -> handler.handle(new Either.Left<>(th.getMessage())));
	}

	/** Adapts an Either handler, as expected by SqlResult, to a promise. */
	private static <T> Handler<Either<String, T>> toPromise(final Promise<T> promise) {
		return either -> {
			if (either.isRight()) {
				promise.complete(either.right().getValue());
			} else {
				promise.fail(either.left().getValue());
			}
		};
	}

	//TODO : add to utils (similar function in SearchEngineController)
	private List<String> checkAndComposeWordFromSearchText(final String searchText) {
		List<String> searchWords = new ArrayList<>();
		final String searchTextTreaty = searchText.replaceAll("\\s+", " ").trim();
		if (!searchTextTreaty.isEmpty()) {
			String[] words = searchTextTreaty.split(" ");
			String tmp;
			for (String w : words) {
				tmp = w.replaceAll("(?!')\\p{Punct}", "");
				if(tmp.length() > 0)
					searchWords.add(tmp);
			}
		}
		return  searchWords;
	}

	/**
	 * Method listing the messages of a folder and formatting message summary data
	 * @param folderId the id
	 * @param unread whether a message has been read or not
	 * @param userInfos the user infos
	 * @param page the number of the page to display
	 * @param pageSize the number of element to display in the page
	 * @param search a text search filter
	 * @param lang the user language
	 * @return a future of an array containing the folder's messages summary data to display
	 */
	@Override
	public Future<JsonArray> listAndFormat(String folderId, Boolean unread, UserInfos userInfos, int page, int pageSize, String search, String lang) {
		final Promise<JsonArray> promise = Promise.promise();
		final JsonObject userIndex = new JsonObject();
		final JsonObject groupIndex = new JsonObject();
		final JsonObject structureIndex = new JsonObject();
		this.list(folderId, unread, userInfos, page, pageSize, search, EnumSet.of(State.SENT, State.RECALL), either -> {
			if (either.isRight()) {
				final JsonArray messages = either.right().getValue();
				for (Object message : messages) {
					if (!(message instanceof JsonObject)) {
						continue;
					}
					// Extract distinct users and groups.
					MessageUtil.computeUsersAndGroupsDisplayNames((JsonObject) message, userInfos, lang, userIndex, groupIndex);
				}

				// Structures are resolved alongside the other details, from the same index: one batched call
				// for the whole page. That future never fails, so a directory hiccup only costs the labels.
				Future.join(
						MessageUtil.loadUsersAndGroupsDetails(eb, userInfos, userIndex, groupIndex),
						MessageUtil.loadUsersStructures(eb, userIndex, structureIndex)
				)
						.onSuccess( unused -> {
							for (Object m : messages) {
								if (!(m instanceof JsonObject)) {
									continue;
								}
								MessageUtil.formatRecipients((JsonObject) m, userIndex, groupIndex);
								MessageUtil.applySenderDisplayStructure((JsonObject) m, structureIndex, userInfos.getUserId());
							}
							promise.complete(messages);
						})
						.onFailure( throwable -> {
							promise.fail(throwable.getMessage());
						});
			} else {
				promise.fail(either.left().getValue());
			}
		});
		return promise.future();
	}

	@Override
	public void listThreads(UserInfos user, int page, Handler<Either<String, JsonArray>> results) {
		int nbThread =  10;
		int skip = page * nbThread;
		String messagesFields = "id, date, subject, \"displayNames\", \"to\", \"from\", cc, cci, \"noReply\" ";
		JsonArray values = new fr.wseduc.webutils.collections.JsonArray();
		values.add(user.getUserId());
		final String query;
		if (optimizedThreadList) {
			query =
				"SELECT t.id as id, t.date as date, t.subject as subject, t.\"displayNames\" as \"displayNames\", " +
				"t.\"to\" as \"to\", t.\"from\" as \"from\", t.cc as cc, t.cci as cci, ut.nb_unread as unread " +
				"FROM conversation.userthreads ut " +
				"LEFT JOIN conversation.threads t on ut.thread_id = t.id " +
				"WHERE  ut.user_id = ? " +
				"ORDER BY date DESC " +
				"LIMIT " + nbThread + " OFFSET " + skip;
		} else {
			query =
				" WITH threads AS ( " +
				" SELECT * from (SELECT  DISTINCT ON (m.thread_id) thread_id AS "+messagesFields+ " FROM " + userMessageTable + " um " +
				" JOIN "+messageTable+" m ON m.id = um.message_id::text " +
				" WHERE um.user_id = ?::UUID AND um.msg_state = 'SENT' AND um.trashed = false ORDER BY m.thread_id, m.date DESC) a "+
				" ORDER BY date DESC LIMIT "+ nbThread +" OFFSET "+ skip + ") " +

				"SELECT "+ messagesFields +", unread FROM threads JOIN (SELECT m.thread_id, SUM(CASE WHEN um.unread THEN 1 ELSE 0 END) AS unread " +
				"FROM threads, " + userMessageTable + " um JOIN conversation.messages m ON m.id = um.message_id::text and um.user_id= ?::UUID " +
				"WHERE  um.trashed = false AND m.thread_id=threads.id GROUP BY m.thread_id) c ON threads.id = c.thread_id " +
				"ORDER BY date DESC";
			values.add(user.getUserId());
		}
		sql.prepared(query, values, SqlResult.validResultHandler(results, "to", "toName", "cc", "cci", "ccName", "displayNames"));
	}

	@Override
	public void listThreadMessages(String threadId, int page, UserInfos user, Handler<Either<String, JsonArray>> results) {
		int skip = page * LIST_LIMIT;
		String messagesFields = 
			"m.id, m.parent_id, m.subject, m.body, " +
			"m.from, m.\"fromName\", m.to, m.\"toName\", m.cc, m.\"ccName\",  m.cci, m.\"cciName\", m.\"displayNames\", m.date, m.thread_id, m.\"noReply\" ";

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray();
		values.add(user.getUserId());
		values.add(threadId);

		String query =
				"SELECT "+messagesFields+", um.unread as unread, " +
				" CASE WHEN COUNT(distinct att) = 0 THEN '[]' ELSE json_agg(distinct att.*) END AS attachments " +
				" FROM " +userMessageTable + " as um" +
				" JOIN "+messageTable+" as m ON um.message_id = m.id::UUID " +
				" LEFT JOIN " + userMessageAttachmentTable + " uma ON uma.user_id = um.user_id::text AND uma.message_id = um.message_id::text " +
				" LEFT JOIN " + attachmentTable + " att " +
				" ON att.id = uma.attachment_id " +
				" WHERE um.user_id = ?::UUID AND m.thread_id = ? " +
				" AND um.msg_state = 'SENT' AND um.trashed = false " +
				" GROUP BY m.id, um.unread " +
				" ORDER BY m.date DESC LIMIT " + LIST_LIMIT + " OFFSET " + skip;

		sql.prepared(
			query, values,
			SqlResult.validResultHandler(
				hideSensitiveDataFromRecalled(user.getUserId(), results), 
				"to", "toName", "cc", "ccName", "cci", "cciName", "displayNames", "attachments"
			)
		);
	}

	private <T> Handler<Either<String, T>> hideSensitiveDataFromRecalled(final String userId, final Handler<Either<String, T>> handler) {
		return new Handler<Either<String, T>>() {
			@Override
			public void handle(Either<String, T> either) {
				if(either.isRight()) {
					T value = either.right().getValue();

					if(value instanceof JsonArray) {
						JsonArray messages = (JsonArray) value;
						if( !(messages == null || messages.isEmpty()) ) {
							//FIXME itérer sur tous les messages du tableau, really ?
							messages.stream()
								.map(JsonObject.class::cast)
								.forEach(message -> hideSensitiveDataFromRecalled(userId, message));
						}
					} else if(value instanceof JsonObject) {
						hideSensitiveDataFromRecalled(userId, (JsonObject) value);
					}
				}
				handler.handle(either);
			}
		};
	}

	private void hideSensitiveDataFromRecalled(final String userId, final JsonObject message) {
		// No-op if message is invalid, or has not been recalled
		if (message == null || !State.RECALL.name().equals(message.getString("state"))) return;

		// No-op if sender is the current user
		String senderId = message.getString("from");
		if(senderId == null || senderId.equals(userId)) return;

		// Hide subject and body
		message.put("subject", "");
		message.put("body", "");

		// Hide other recipients
		final JsonArray to = message.getJsonArray("to");
		if(to!=null) to.getList().removeIf(id -> !userId.equals(id));
		final JsonArray cc = message.getJsonArray("cc");
		if(cc!=null) cc.getList().removeIf(id -> !userId.equals(id));

		// Hide attachments
		message.put("attachments", new JsonArray());
	}

	@Override
	public void listThreadMessagesNavigation(String messageId, boolean previous, UserInfos user, Handler<Either<String, JsonArray>> results) {
		int maxMessageInThread = 15;
		String messagesFields = 
			"m.id, m.parent_id, m.subject, m.body, " +
			"m.from, m.\"fromName\", m.to, m.\"toName\", m.cc, m.\"ccName\", m.cci, m.\"cciName\", m.\"displayNames\", m.date, m.thread_id, m.\"noReply\" ";
		String condition, limit;
		JsonArray values = new fr.wseduc.webutils.collections.JsonArray();

		if(previous){
			condition = " m.date < element.date ";
			limit = " LIMIT "+ maxMessageInThread +" OFFSET 0";
		}else{
			condition = " m.date > element.date ";
			limit = "";
		}
		values.add(messageId);
		values.add(user.getUserId());

		String query = "WITH element AS ( " +
				" SELECT thread_id, date FROM "+messageTable+" WHERE id = ? ) " +
				" SELECT "+messagesFields+", um.unread as unread, " +
				" CASE WHEN COUNT(distinct att) = 0 THEN '[]' ELSE json_agg(distinct att.*) END AS attachments " +
				" FROM element, " +userMessageTable + " as um " +
				" JOIN "+messageTable+" as m ON um.message_id = m.id::UUID " +
				" LEFT JOIN " + userMessageAttachmentTable + " uma ON uma.user_id = um.user_id::text AND uma.message_id = um.message_id::text " +
				" LEFT JOIN " + attachmentTable + " att " +
				" ON att.id = uma.attachment_id " +
				" WHERE um.user_id = ?::UUID AND m.thread_id = element.thread_id " +
				" AND " + condition +
				" AND um.msg_state = 'SENT' AND um.trashed = false " +
				" GROUP BY m.id, um.unread " +
				" ORDER BY m.date DESC" + limit;

		sql.prepared(
			query, values, 
			SqlResult.validResultHandler(
				hideSensitiveDataFromRecalled(user.getUserId(), results), 
				"to", "toName", "cc", "ccName", "cci", "cciName", "displayNames", "attachments"
			)
		);
	}


	@Override
	public void trash(List<String> messagesId, UserInfos user, Handler<Either<String, JsonObject>> result) {
		if (validationParamsError(user, result))
			return;
		SqlStatementsBuilder builder = new SqlStatementsBuilder();
		prepareTrashMessagesStatement(builder, messagesId, user, false);
		sql.transaction(builder.build(), SqlResult.validUniqueResultHandler(0, result));
	}

	@Override
	public void trashThread(List<String> threadIds, UserInfos user, Handler<Either<String, JsonObject>> result){
		JsonArray values = new fr.wseduc.webutils.collections.JsonArray();
		StringBuilder query = new StringBuilder(
				"UPDATE " + userMessageTable + " AS um  " +
					"SET trashed = true " +
					"FROM conversation.messages as m " +
					"WHERE m.thread_id IN ");

		query.append(generateInVars(threadIds, values));
		query.append(" AND um.user_id = ?::UUID AND um.trashed = false AND um.message_id = m.id::UUID ");
		values.add(user.getUserId());

		final String deleteUserThreads =
			"DELETE FROM conversation.userthreads " +
			"WHERE thread_id IN " + Sql.listPrepared(threadIds.toArray()) + " AND user_id = ? ";
		final JsonArray values2 = new JsonArray(threadIds).add(user.getUserId());

		SqlStatementsBuilder builder = new SqlStatementsBuilder();
		builder.prepared(query.toString(), values);
		builder.prepared(deleteUserThreads, values2);
		sql.transaction(builder.build(), SqlResult.validUniqueResultHandler(0, result));

	}


	@Override
	public void restore(List<String> messagesId, UserInfos user, Handler<Either<String, JsonObject>> result) {
		if(validationParamsError(user, result)) return;

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray();

		StringBuilder query = new StringBuilder(
			"UPDATE " + userMessageTable + " " +
			"SET trashed = false " +
			"WHERE trashed = true AND user_id = ?::UUID AND message_id IN ");

		values.add(user.getUserId());

		query.append(generateInVars(messagesId, values, "UUID"));

		// DeleteOrphan removes a thread once every participant has trashed it, while its messages stay in the trashes.
		// Recreate it from its last sent message, as sending does, before linking the user back to it : otherwise
		// the userthreads row would point to a missing thread (an empty entry, or a foreign key error that rolls
		// back the whole restore).
		final String insertMissingThreads =
				"INSERT INTO conversation.threads (id, date, subject, \"from\", \"to\", cc, cci, \"displayNames\") " +
				"SELECT DISTINCT ON (m.thread_id) m.thread_id, m.date, m.subject, m.\"from\", m.\"to\", m.cc, m.cci, m.\"displayNames\" " +
				"FROM conversation.messages m " +
				"WHERE m.state = 'SENT' AND m.thread_id IN (" +
					"SELECT r.thread_id FROM conversation.messages r " +
					"JOIN " + userMessageTable + " um ON um.message_id = r.id::UUID " +
					"WHERE r.id IN " + Sql.listPrepared(messagesId.toArray()) + " AND um.user_id = ?::UUID AND r.state = 'SENT') " +
				"ORDER BY m.thread_id, m.date DESC " +
				"ON CONFLICT (id) DO NOTHING";
		// A copy : JsonArray wraps the list it is given, and the add would also land in messagesId, read again below.
		final JsonArray values3 = new JsonArray(new ArrayList<>(messagesId)).add(user.getUserId());

		final String insertUserThread =
				"INSERT INTO conversation.userthreads ( " +
				"SELECT um.user_id as user_id, m.thread_id as thread_id, SUM(CASE WHEN um.unread THEN 1 ELSE 0 END) as unread " +
				"FROM " + userMessageTable + " um " +
				"JOIN conversation.messages m on m.id = um.message_id::text " +
				"WHERE um.message_id IN " + Sql.listPrepared(messagesId.toArray(), "UUID") + " AND um.user_id = ?::UUID AND um.trashed = false AND m.state = 'SENT' " +
				"GROUP BY user_id, m.thread_id) ON CONFLICT (user_id,thread_id) DO NOTHING";
		JsonArray values2 = new JsonArray(messagesId).add(user.getUserId());

		SqlStatementsBuilder builder = new SqlStatementsBuilder();
		builder.prepared(query.toString(), values);
		builder.prepared(insertMissingThreads, values3);
		builder.prepared(insertUserThread, values2);
		sql.transaction(builder.build(), SqlResult.validUniqueResultHandler(0, result));
	}

	@Override
	public void delete(List<String> messagesId, Boolean deleteAll, UserInfos user, Handler<Either<String, JsonArray>> result) {
		SqlStatementsBuilder builder = new SqlStatementsBuilder();

		JsonArray values2 = new fr.wseduc.webutils.collections.JsonArray();
		JsonArray values3 = new fr.wseduc.webutils.collections.JsonArray();
		values2.add(user.getUserId());
		values3.add(user.getUserId());

		String getTotalQuota =
			"SELECT coalesce(sum(um.total_quota), 0)::bigint AS totalQuota FROM " + userMessageTable + " um " +
			"WHERE um.user_id = ?::UUID AND um.trashed = true";

		String deleteUserMessages =
			"DELETE FROM " + userMessageTable + " um " +
			"WHERE um.user_id = ?::UUID AND um.trashed = true";

		if (!deleteAll) {
			getTotalQuota += " AND um.message_id IN ";
			getTotalQuota += (generateInVars(messagesId, values2, "UUID"));
			deleteUserMessages += " AND um.message_id IN ";
			deleteUserMessages += (generateInVars(messagesId, values3, "UUID"));
		}

		builder.prepared(getTotalQuota, values2);
		builder.prepared(deleteUserMessages, values3);

		sql.transaction(builder.build(), SqlResult.validResultsHandler(result));
	}

	@Override
	public void get(String messageId, UserInfos user, Handler<Either<String, JsonObject>> result) {
		get(messageId, user, 0, result);
	}

	@Override
	public void get(String messageId, UserInfos user, int apiVersion, Handler<Either<String, JsonObject>> result) {
		if (validationParamsError(user, result, messageId))
			return;

		SqlStatementsBuilder builder = new SqlStatementsBuilder();

		String decrUnreadThread =
				"UPDATE conversation.userThreads " +
				"SET nb_unread = nb_unread - 1 " +
				"WHERE user_id = ? AND thread_id = (" +
					"SELECT m.thread_id " +
					"FROM " + userMessageTable + " um " +
					"JOIN conversation.messages m ON m.id = um.message_id::text " +
					"WHERE um.user_id = ?::UUID AND um.message_id = ?::UUID AND um.unread = true) " +
				"AND nb_unread > 0 ";
		final JsonArray tValues = new fr.wseduc.webutils.collections.JsonArray()
			.add(user.getUserId())
			.add(user.getUserId())
			.add(messageId);
	
		String updateQuery = "UPDATE " + userMessageTable + " " +
			"SET unread = false " +
			"WHERE user_id = ?::UUID AND message_id = ?::UUID ";
		JsonArray updValues = new fr.wseduc.webutils.collections.JsonArray()
			.add(user.getUserId())
			.add(messageId);

		String selectQuery =
			"SELECT " +
				"m.id, m.parent_id, m.subject, m.body, " +
				"m.from as \"from\", m.\"fromName\" as \"fromName\",  m.\"to\" as \"to\", m.\"toName\" as \"toName\", " +
				"m.cc, m.\"ccName\" as \"ccName\", m.cci, m.\"cciName\" as \"cciName\", " +
					"m.\"displayNames\" as \"displayNames\", m.state, m.date, m.language, m.thread_id, m.\"noReply\", " +
				(apiVersion>0 
					? "m.content_version, um.folder_id as folder_id, um.trashed as trashed, um.unread as unread, " +
					  "CASE WHEN count(distinct om.message_id) = 0 THEN false ELSE true END AS original_format_exists, " 
					: "") +
				"CASE WHEN COUNT(distinct att) = 0 THEN '[]' ELSE json_agg(distinct att.*) END AS attachments " +
			"FROM " + messageTable + " m " +
			"JOIN " + userMessageTable + " um " +
				"ON m.id::UUID = um.message_id " +
			"LEFT JOIN " + userMessageAttachmentTable + " uma ON uma.user_id = um.user_id::text AND uma.message_id = um.message_id::text " +
			"LEFT JOIN " + attachmentTable + " att " +
				"ON att.id = uma.attachment_id " +
			"LEFT JOIN " + originalMessageTable + " om " +
				"ON m.id = om.message_id " +
			"WHERE um.user_id = ?::UUID AND m.id = ?  " +
			(apiVersion>0 ? "GROUP BY m.id, um.folder_id, um.trashed, um.unread, om.message_id" : "GROUP BY m.id");
		JsonArray selValues = new fr.wseduc.webutils.collections.JsonArray()
			.add(user.getUserId())
			.add(messageId);

		builder.prepared(decrUnreadThread, tValues);
		builder.prepared(updateQuery, updValues);
		builder.prepared(selectQuery, selValues);

		sql.transaction(
			builder.build(), 
			SqlResult.validUniqueResultHandler(
				2, 
				hideSensitiveDataFromRecalled(user.getUserId(), result), 
				"attachments", "to", "toName", "cc", "ccName", "displayNames", "cci", "cciName"
			)
		);
	}

	/**
	 * Method fetching and formatting a message details
	 * @param id the id of the message to fetch and format
	 * @param userInfos the user infos
	 * @param lang the user language
	 * @param originalFormat true if the message body must be rendered with the original format, false by default
	 * @param request the request
	 * @return a {@link Future} of the message details to be rendered, after several formatting operations :
	 * <ul>
	 *     <li>transformation of message content</li>
	 *     <li>a series of operation to retrieve users and groups display names and details</li>
	 * </ul>
	 */
	@Override
	public Future<JsonObject> getAndFormat(String id, UserInfos userInfos, String lang, boolean originalFormat, HttpServerRequest request) {
		final Promise<JsonObject> promise = Promise.promise();
		this.get(id, userInfos, 1, either -> {
			if (either.isRight()) {
				final JsonObject message = either.right().getValue();
				formatMessageContent(id, originalFormat, request, message)
						.compose(event -> formatUsersAndGroups(message, userInfos, lang))
						.onSuccess(promise::complete)
						.onFailure(th -> {
							promise.fail(th.getMessage());
						});
			} else {
				promise.fail(either.left().getValue());
			}
		});
		return promise.future();
	}

	/**
	 * Replaces the sender and recipients ids of a message by their display names and details, groups included,
	 * as seen by the given reader : cci are hidden to a reader who is not the sender, and the establishment
	 * of the sender is chosen relative to the reader.
	 * @param message a message as read from the database, with its from, to, cc, cci, *Name and displayNames fields
	 * @param userInfos the reader
	 * @param lang the language of the group names
	 * @return a {@link Future} of the same message, formatted
	 */
	@Override
	public Future<JsonObject> formatUsersAndGroups(JsonObject message, UserInfos userInfos, String lang) {
		final JsonObject userIndex = new JsonObject();
		final JsonObject groupIndex = new JsonObject();
		final JsonObject structureIndex = new JsonObject();
		// Extract distinct users and groups.
		MessageUtil.computeUsersAndGroupsDisplayNames(message, userInfos, lang, userIndex, groupIndex);

		// Same two calls as listAndFormat, on purpose: the establishment displayed for a
		// message must not depend on the surface it is read from.
		return Future.join(
				MessageUtil.loadUsersAndGroupsDetails(eb, userInfos, userIndex, groupIndex),
				MessageUtil.loadUsersStructures(eb, userIndex, structureIndex)
		).map(unused -> {
			MessageUtil.formatRecipients(message, userIndex, groupIndex);
			MessageUtil.applySenderDisplayStructure(message, structureIndex, userInfos.getUserId());
			return message;
		});
	}

	/**
	 * Method formatting the message content according to the requested content version
	 * @param messageId the message id
	 * @param originalFormat true if original format of the message content must be returned
	 * @param request the request
	 * @param message the message details to return
	 * @return a void future completed if all message content transformations succeeded
	 */
	private Future<Void> formatMessageContent(String messageId, boolean originalFormat, HttpServerRequest request, JsonObject message) {
		Promise<Void> updatedMessagePromise= Promise.promise();
		// No-op if message has been recalled
		if (State.RECALL.name().equals(message.getString("state"))) {
			updatedMessagePromise.complete();
		}
		// replace message body with original content if requested
		else if (originalFormat) {
			Future<String> originalContentFuture = this.getOriginalMessageContent(messageId);
			originalContentFuture
			.onSuccess(originalContent -> {
				message.put("body", originalContent);
				updatedMessagePromise.complete();
			})
			.onFailure(throwable -> {
				log.error("Failed to retrieve original message content", throwable);
				updatedMessagePromise.fail(throwable);
			});
		}
		// transform and persist message content if needed
		else if (message.getInteger("content_version") == 0) {
			if (StringUtils.isEmpty(message.getString("body"))) {
				// no content to transform
				updateMessageContent(messageId, "", 1)
				.onSuccess(res -> {
					message.put("content_version", 1);
					updatedMessagePromise.complete();
				})
				.onFailure(throwable -> {
					log.error("Failed to update message with content version", throwable);
					updatedMessagePromise.fail(throwable);
				});
			} else {
				final boolean isDraft = State.DRAFT.name().equals(message.getString("state"));
				transformMessageContent(message.getString("body"), messageId, !isDraft, request)
				.onSuccess(transformerResponse -> {
					if(transformerResponse!=null) {
						updateMessageContent(messageId, transformerResponse.getCleanHtml(), transformerResponse.getContentVersion())
						.onSuccess(res -> {
							message.put("body", transformerResponse.getCleanHtml());
							message.put("content_version", transformerResponse.getContentVersion());
							updatedMessagePromise.complete();
						})
						.onFailure(throwable -> {
							log.error("Failed to update message with transformed content", throwable);
							updatedMessagePromise.fail(throwable);
						});
					} else {
						// Transformer is not configured => no-op
						updatedMessagePromise.complete();
					}
				})
				.onFailure(throwable -> {
					log.error("Failed to transform message content", throwable);
					updatedMessagePromise.fail(throwable);
				});
			}
		// message content has already been transformed
		} else {
			updatedMessagePromise.complete();
		}
		return updatedMessagePromise.future();
	}

	/**
	 * Retrieve the original content of a message (i.e. before being transformed) in the dedicated table : conversation.originalmessages
	 * @param messageId the id of the message whose original content must be retrieved
	 * @return a {@link Future} of the original content
	 */
	@Override
	public Future<String> getOriginalMessageContent(String messageId) {
		Promise<String> originalMessagePromise = Promise.promise();
		String query = "" +
				"SELECT CASE WHEN m.state='"+State.RECALL.name()+"' THEN '' ELSE m.body END as body " +
				"FROM " + originalMessageTable + " om " + 
				"INNER JOIN " + messageTable + " m ON m.id = om.message_id " +
				"WHERE om.message_id = ?";
		JsonArray values = new JsonArray().add(messageId);

		sql.prepared(query, values, SqlResult.validUniqueResultHandler(sqlResult -> {
			if (sqlResult.isLeft()) {
				originalMessagePromise.fail("Failed fetching message original content : " + sqlResult.left().getValue());
			} else {
				JsonObject result = sqlResult.right().getValue();
				if (result.getString("body") == null) {
					originalMessagePromise.fail("No original content found for message with id : " + messageId);
				} else {
					originalMessagePromise.complete(result.getString("body"));
				}
			}
		}));
		return originalMessagePromise.future();
	}

	/**
	 * Transform the content of a message
	 * @param originalMessageContent the content of the message to be transformed
	 * @param messageId the id of the message to transform
	 * @param recordTransformation whether the transformation must be recorded or not
	 * @param request the request
	 * @return a {@link Future} of the {@link ContentTransformerResponse} (containing the transformed content, the content version...)
	 */
	@Override
	public Future<ContentTransformerResponse> transformMessageContent(String originalMessageContent, String messageId, boolean recordTransformation, HttpServerRequest request) {
		Promise<ContentTransformerResponse> transformedMessagePromise = Promise.promise();
		contentTransformerClient.transform(new ContentTransformerRequest(
				new HashSet<>(Arrays.asList(ContentTransformerFormat.HTML, ContentTransformerFormat.JSON)),
				0,
				originalMessageContent,
				null,
				CONVERSATION_TRANSFORMATION_EXTENSIONS)
				).onSuccess(transformerResponse -> {
					if( recordTransformation ) {
						contentTransformerEventRecorder.recordTransformation(messageId, "message", transformerResponse, request);
					}
					transformedMessagePromise.complete(transformerResponse);
				})
				.onFailure(throwable -> {
					log.error("Failed transforming message content", throwable);
					transformedMessagePromise.fail(throwable);
				});
		return transformedMessagePromise.future();
	}

	/**
	 * Update a message content (its body and content version)
	 * @param messageId the id of the message to udpate
	 * @param body the new message body
	 * @param contentVersion the new message content version
	 * @return a {@link Future} whether the query has been performed
	 */
	@Override
	public Future<Void> updateMessageContent(String messageId, String body, int contentVersion) {
		Promise<Void> updatedPromise = Promise.promise();
		String updateQuery = "UPDATE " + messageTable + " SET body = ? , content_version = ? WHERE id = ? ";
		JsonArray values = new JsonArray()
				.add(body)
				.add(contentVersion)
				.add(messageId);
		sql.prepared(updateQuery, values, SqlResult.validUniqueResultHandler(sqlResult -> {
			if (sqlResult.isLeft()) {
				updatedPromise.fail("Failed updating message body : " + sqlResult.left().getValue());
			} else {
				updatedPromise.complete();
			}
		}));
		return updatedPromise.future();
	}

	@Override
	public void count(String folder, String restrain, Boolean unread, UserInfos user, Handler<Either<String, JsonObject>> result) {
		if (validationParamsError(user, result, folder))
			return;

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray();

		values.add(user.getUserId());
		String messageConditionUnread = addMessageConditionUnread(folder, values, unread, user);

		String query = "SELECT count(*) as count FROM " + userMessageTable + " um "+
			"WHERE um.user_id = ?::UUID " + messageConditionUnread;

		query += addCompleteFolderCondition(values, restrain, unread, folder, user, EnumSet.of(State.SENT));

		if(restrain != null && unread){
			query += " AND is_recipient ";
		}

		sql.prepared(query, values, SqlResult.validUniqueResultHandler(result));
	}



	@Override
	public void findVisibleRecipients(final UserInfos user,
			final String acceptLanguage, final String search, final Handler<Either<String, JsonObject>> result) {
		if (validationParamsError(user, result)) {
			return;
		}
		doFindVisibleRecipients(user.getUserId(), acceptLanguage, search)
			.onSuccess(data -> result.handle(new Either.Right<>(data)))
			.onFailure(th -> result.handle(new Either.Left<>(th.getMessage())));
	}

	private Future<JsonObject> doFindVisibleRecipients(final String userId,
																						  final String acceptLanguage, final String search) {
		final Promise<JsonObject> promise = Promise.promise();
		String sanitizedSearch = null;
		if (isNotEmpty(search)) {
			sanitizedSearch = StringValidation.sanitize(search);
		}
		callFindVisibles(userId, sanitizedSearch, acceptLanguage).onComplete(promise);
		return promise.future();
	}

	private Future<JsonObject> callFindVisibles(final String userId, String search, String acceptLanguage) {
		final Promise<JsonObject> promise = Promise.promise();
		VisibleIdentityRequest request = new VisibleIdentityRequest()
												.setItSelf(true)
												.setUserId(userId)
												.setIncludeHiddenCommunity(false)
												.setPublicDetails(true)
												.setSearch(search);
		findVisibleIdentities(eb, request).onSuccess(visibles -> {
		  	JsonObject visible = new JsonObject();
			JsonArray users = new fr.wseduc.webutils.collections.JsonArray();
		  	JsonArray groups = new fr.wseduc.webutils.collections.JsonArray();
		  	visible.put("groups", groups).put("users", users);

			  log.info("callFindVisibles Count = " + visibles.size());

			  for (Object o: visibles) {
				if (!(o instanceof JsonObject)) continue;
				JsonObject j = (JsonObject) o;
				// NOTE: the management rule below is "if a visible JsonObject has a non-null *name* field, then it is a Group".
				// TODO It should be defined more clearly. See #39835

				if (j.getString("name") != null) {
				  if( j.getString("groupProfile") == null ) {
					// This is a Manual group, without a clearly defined "profile" (neither Student nor Teacher nor...) => Set it as "Manual"
					j.put("groupProfile", "Manual");
				  }
				  j.remove("displayName");
				  UserUtils.groupDisplayName(j, acceptLanguage);
				  j.put("profile", j.remove("groupProfile"));	// JCBE: set the *profile* field for this Group.
				  groups.add(j);
				} else {
				  j.remove("name");
				  j.remove("groupProfile");	// JCBE: remove this unused and empty data for a User.
				  users.add(j);
				}
			  }
			  promise.complete(visible);
			}).onFailure(promise::fail);
		return promise.future();
	}

	@Override
	public void toggleUnread(List<String> messagesIds, boolean unread, UserInfos user, Handler<Either<String, JsonObject>> result) {
		if (validationParamsError(user, result))
			return;
		final String getThreadIds = "SELECT thread_id FROM conversation.messages WHERE id IN " + Sql.listPrepared(messagesIds.toArray());
		sql.prepared(getThreadIds, new JsonArray(messagesIds), SqlResult.validResultHandler(either -> {
			if (either.isRight()) {
				SqlStatementsBuilder builder = new SqlStatementsBuilder();
				JsonArray values = new fr.wseduc.webutils.collections.JsonArray();
				String query = "UPDATE " + userMessageTable + " " +
						"SET unread = ? " +
						"WHERE user_id = ?::UUID AND message_id IN "  + Sql.listPrepared(messagesIds.toArray(), "UUID");

				values.add(unread);
				values.add(user.getUserId());
				for(String id : messagesIds){
					values.add(id);
				}

				builder.prepared(query, values);

				final List<String> threadIds = new ArrayList<>();
				for (Object row: either.right().getValue()) {
					if (!(row instanceof JsonObject)) continue;
					threadIds.add(((JsonObject) row).getString("thread_id"));
				}
				recalculateNbUnreadInThreads(threadIds, user, builder);

				sql.transaction(builder.build(), SqlResult.validUniqueResultHandler(0, result));
			} else {
				result.handle(new Either.Left<>(either.left().getValue()));
			}
		}));
	}

	@Override
	public void toggleUnreadThread(List<String> threadIds, boolean unread, UserInfos user, Handler<Either<String, JsonObject>> result) {
		SqlStatementsBuilder builder = new SqlStatementsBuilder();
		JsonArray values = new fr.wseduc.webutils.collections.JsonArray();
		StringBuilder query = new StringBuilder(
				"UPDATE " + userMessageTable + " AS um  " +
						"SET  unread = ? " +
						"FROM conversation.messages as m " +
						"WHERE m.thread_id IN ");
		values.add(unread);
		query.append(generateInVars(threadIds, values));
		query.append(" AND um.user_id = ?::UUID AND um.message_id = m.id::UUID ");
		values.add(user.getUserId());

		builder.prepared(query.toString(), values);
		recalculateNbUnreadInThreads(threadIds, user, builder);
		sql.transaction(builder.build(), SqlResult.validUniqueResultHandler(0, result));
	}

	private void recalculateNbUnreadInThreads(List<String> threadIds, UserInfos user, SqlStatementsBuilder builder) {
		final String query =
				"UPDATE conversation.userthreads as ut " +
				"SET nb_unread = g.unread " +
				"FROM (" +
					"SELECT um.user_id::TEXT as user_id, m.thread_id as thread_id, SUM(CASE WHEN um.unread THEN 1 ELSE 0 END) as unread " +
					"FROM " + userMessageTable + " um " +
					"JOIN conversation.messages m on um.message_id = m.id::UUID " +
					"WHERE m.thread_id IN " + Sql.listPrepared(threadIds.toArray()) + " AND um.user_id = ?::UUID AND m.state = 'SENT' " +
					"GROUP BY user_id, m.thread_id " +
				") as g " +
				"WHERE ut.user_id = g.user_id AND ut.thread_id = g.thread_id ";

		builder.prepared(query, new JsonArray(threadIds).add(user.getUserId()));
	}
	private boolean isDuplicateError(String msg){
		return msg.contains("violates unique constraint") || msg.contains("rompt la contrainte unique");
	}


	@Override
	public void createFolder(final String folderName, final String parentFolderId, final UserInfos user,
			final Handler<Either<String, JsonObject>> resultOriginal) {
		if (validationParamsError(user, resultOriginal, folderName))
			return;
		final String id = UUID.randomUUID().toString();
		final Handler<Either<String, JsonObject>> result = res->{
			if(res.isLeft()){
				if(isDuplicateError(res.left().getValue())){
					resultOriginal.handle(new Either.Left<String,JsonObject>("conversation.error.duplicate.folder"));
				}else{
					resultOriginal.handle(res.left());
				}
			}else{
				Right<String,JsonObject> right = res.right();
				right.getValue().put("id", id);
				resultOriginal.handle(right);
			}
		};
		final SqlStatementsBuilder builder = new SqlStatementsBuilder();
		final JsonObject messageObj = new JsonObject()
			.put("id", id)
			.put("name", folderName)
			.put("user_id", user.getUserId());

		if (parentFolderId != null) {
			JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
				.add(user.getUserId())
				.add(parentFolderId);
			String depthQuery = "SELECT depth FROM " + folderTable + " WHERE user_id = ? AND id = ?";
			sql.prepared(depthQuery, values, SqlResult.validUniqueResultHandler(new Handler<Either<String,JsonObject>>() {
				public void handle(Either<String, JsonObject> event) {
					if(event.isLeft()){
						resultOriginal.handle(event);
						return;
					}
					int parentDepth = event.right().getValue().getInteger("depth");
					if(parentDepth >= maxFolderDepth){
						resultOriginal.handle(new Either.Left<String, JsonObject>("error.max.folder.depth"));
						return;
					}

					messageObj
						.put("parent_id", parentFolderId)
						.put("depth", parentDepth + 1);

					builder.insert(folderTable, messageObj);

					sql.transaction(builder.build(), SqlResult.validUniqueResultHandler(result));
				}
			}));
		} else {
			sql.insert(folderTable, messageObj, SqlResult.validUniqueResultHandler(result));
		}

	}

	@Override
	public void updateFolder(String folderId, JsonObject data, UserInfos user, Handler<Either<String, JsonObject>> resultOriginal) {
		if (validationParamsError(user, resultOriginal, data.getString("name")))
			return;
		final Handler<Either<String, JsonObject>> result = res->{
			if(res.isLeft()){
				if(isDuplicateError(res.left().getValue())){
					resultOriginal.handle(new Either.Left<String,JsonObject>("conversation.error.duplicate.folder"));
				}else{
					resultOriginal.handle(res.left());
				}
			}else{
				resultOriginal.handle(res.right());
			}
		};
		String query = "UPDATE " + folderTable + " AS f " +
			"SET name = ?, skip_uniq=FALSE " +
			"WHERE f.id = ? AND f.user_id = ?";

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
			.add(data.getString("name"))
			.add(folderId)
			.add(user.getUserId());

		sql.prepared(query, values, SqlResult.validUniqueResultHandler(result));
	}

	/**
	 * @param user
	 * @param depth requested levels of results (when parentId is non-present)
	 * @param parentId When present, depth is limited to 1
	 * @param result
	 */
	@Override
	public void getFolderTree(final UserInfos user, int depth, final Optional<String> parentId, final Handler<Either<String, JsonArray>> result) {
		if(validationError(user, result, (0<depth && depth<=MAX_FOLDERS_LEVEL) ? "ok":(String)null))
			return;

		final StringBuilder query = new StringBuilder()
		.append("WITH sub AS (")
		.append(" SELECT COUNT(um.message_id) as nb_messages, COALESCE(SUM(CASE WHEN um.unread = TRUE THEN 1 ELSE 0 END), 0) as nb_unread, um.folder_id")
		.append(" FROM ").append(userMessageTable).append(" um ")
		.append(" WHERE um.folder_id IS NOT NULL AND um.trashed = FALSE AND um.user_id = ?::UUID AND um.msg_state='SENT' ")
		.append(" GROUP BY um.folder_id")
		.append(") ")
		.append(" SELECT f.id, f.parent_id, f.name, f.depth")
		.append("   ,COALESCE(sub.nb_messages,0) as \"nbMessages\"")
		.append("   ,COALESCE(sub.nb_unread,0) as \"nbUnread\"")
		.append(" FROM ").append(folderTable).append(" AS f")
		.append(" LEFT JOIN sub ON (f.id=sub.folder_id)")
		.append(" WHERE f.user_id = ? AND f.trashed = FALSE")
		;
		final JsonArray values = new JsonArray()
		.add(user.getUserId())
		.add(user.getUserId());

		// Apply parentId / depth filters
		if(parentId.isPresent()) {
			// Limit depth to subfolders of this parent folder.
			query.append(" AND f.parent_id = ?");
			values.add(parentId.get());
			depth = 1;
		} else {
			query.append(" AND ? <= f.depth AND f.depth <= ?");
			values.add(1).add(depth);
		}

		final int finalDepth = depth;

		// When depth is 1, the resulting list contains the tree leaves.
		sql.prepared(query.toString(), values, SqlResult.validResultHandler(finalDepth<2 ? result : either->{
			// More process is only needed when depth is greater than 1.
			if( either.isLeft() ) {
				result.handle(either);
				return;
			}
			final JsonArray tree = FolderUtil.listToTree(getOrElse(either.right().getValue(), new JsonArray()), finalDepth);
			result.handle(new Either.Right<>(tree));
		}));
	}

	/**
	 * Retrieve a folder.
	 * @param folderId
	 * @return folder data
	 */
	private Future<JsonObject> getFolder(final String folderId) {
		Promise<JsonObject> promise = Promise.promise();
		sql.prepared(
			"SELECT f.* FROM " + folderTable + " AS f WHERE f.id = ?",
			new JsonArray().add(folderId),
			SqlResult.validUniqueResultHandler(either -> {
				if( either.isLeft() ) {
					promise.fail(either.left().getValue());
				} else {
					promise.complete(either.right().getValue());
				}
			})
		);
		return promise.future();
	}

	@Override
	public void listFolders(String parentId, UserInfos user, Handler<Either<String, JsonArray>> result) {
		if(validationError(user, result))
			return;

		String query =
			"SELECT f.* FROM " + folderTable + " AS f " +
			"WHERE f.user_id = ? AND f.trashed = false ";

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
			.add(user.getUserId());

		if(parentId == null){
			query += "AND f.parent_id IS NULL";
		} else {
			query += "AND f.parent_id = ?";
			values.add(parentId);
		}

		sql.prepared(query, values, SqlResult.validResultHandler(result));
	}

	@Override
	public void listUserFolders(Optional<String>  parentId, UserInfos user, Boolean unread, Handler<Either<String, JsonArray>> result) {
		if(validationError(user, result))
		return;
		final JsonArray subValues = new JsonArray();
		final StringBuilder subQuery = new StringBuilder();
		subQuery.append("SELECT count(*) as count,um.folder_id  FROM ").append(userMessageTable).append(" um ");
		subQuery.append(" WHERE um.user_id = ?::UUID  AND um.msg_state='SENT' ");
		subQuery.append(" AND um.is_recipient ");
		subValues.add(user.getUserId());
		if(unread != null && unread){
			subQuery.append(" AND um.unread = ").append(unread ? " TRUE " : " FALSE ");
		}
		subQuery.append(" GROUP BY um.folder_id ");
		//values SENT
		final JsonArray values = subValues.copy();
		final StringBuilder query = new StringBuilder();
		query.append("SELECT f.*, COALESCE(sub.count,0) as \"nbUnread\" FROM ").append(folderTable).append(" AS f ");
		query.append("LEFT JOIN (").append(subQuery).append(") AS sub ON (f.id=sub.folder_id) ");
		query.append("WHERE f.user_id = ? AND f.trashed IS FALSE ");
		values.add(user.getUserId());
		if(parentId.isPresent()){
			query.append(" AND f.parent_id = ? ");
			values.add(parentId.get());
		}else{
			query.append(" AND f.parent_id IS NULL ");
		}
		sql.prepared(query.toString(), values, SqlResult.validResultHandler(result));
	}

	@Override
	public void listTrashedFolders(UserInfos user, Handler<Either<String, JsonArray>> result) {
		if(validationError(user, result))
			return;

		String query =
			"SELECT f.* FROM " + folderTable + " AS f " +
			"WHERE f.user_id = ? AND f.trashed = true ";

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
			.add(user.getUserId());

		sql.prepared(query, values, SqlResult.validResultHandler(result));
	}

	@Override
	public void moveToFolder(List<String> messageIds, String folderId, UserInfos user, Handler<Either<String, JsonObject>> result) {
		if(validationParamsError(user, result, folderId))
			return;

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray();

		String query =
			"UPDATE " + userMessageTable + " AS um " +
			"SET folder_id = ? " +
			"WHERE um.user_id = ?::UUID AND um.message_id IN ";

		values
			.add(folderId)
			.add(user.getUserId());

		query += generateInVars(messageIds, values, "UUID");

		sql.prepared(query, values, SqlResult.validUniqueResultHandler(result));
	}

	@Override
	public void backToSystemFolder(List<String> messageIds, UserInfos user, Handler<Either<String, JsonObject>> result) {
		if(validationParamsError(user, result))
			return;

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray();

		String query =
			"UPDATE " + userMessageTable + " AS um " +
			"SET folder_id = NULL " +
			"WHERE um.user_id = ?::UUID AND um.message_id IN ";

		values.add(user.getUserId());

		query += generateInVars(messageIds, values, "UUID");
		sql.prepared(query, values, SqlResult.validUniqueResultHandler(result));
	}

	@Override
	public void trashFolder(String folderId, UserInfos user, Handler<Either<String, JsonObject>> result) {
		String query =
			"UPDATE " + folderTable + " AS f " +
			"SET trashed = ? " +
			"WHERE f.id = ? AND f.user_id = ? AND f.trashed = ?";

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
			.add(true)
			.add(folderId)
			.add(user.getUserId())
			.add(false);

		sql.prepared(query, values, SqlResult.validUniqueResultHandler(result));
	}

	@Override
	public void restoreFolder(String folderId, UserInfos user, Handler<Either<String, JsonObject>> result) {
		String query =
			"UPDATE " + folderTable + " AS f " +
			"SET trashed = ? " +
			"WHERE f.id = ? AND f.user_id = ? AND f.trashed = ?";

			JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
				.add(false)
				.add(folderId)
				.add(user.getUserId())
				.add(true);

			sql.prepared(query, values, SqlResult.validUniqueResultHandler(result));
	}

	@Override
	public void deleteFolder(String folderId, Boolean deleteAll, UserInfos user, Handler<Either<String, JsonArray>> result) {
		if (!deleteAll) {
			if(validationError(user, result, folderId))
				return;
		}

		SqlStatementsBuilder builder = new SqlStatementsBuilder();

		/* Get all parent folders with recursion */

		String nonRecursiveTerm =
			"SELECT DISTINCT f.* FROM " + folderTable + " AS f " +
			"WHERE ";
		JsonArray recursiveValues = new fr.wseduc.webutils.collections.JsonArray();
		if (!deleteAll) {
			nonRecursiveTerm += "f.id = ? AND ";
			recursiveValues.add(folderId);
		}
		nonRecursiveTerm += "f.user_id = ? AND f.trashed = true ";
		recursiveValues.add(user.getUserId());

		String recursiveTerm =
			"SELECT f.* FROM " + folderTable + " AS f JOIN " +
			"parents ON f.parent_id = parents.id " +
			"WHERE f.user_id = ?";
		recursiveValues.add(user.getUserId());

		/* Get quota to free */

		String quotaRecursion =
			"WITH RECURSIVE parents AS ( "+
					nonRecursiveTerm +
					"UNION " +
					recursiveTerm +
			") " +
			"SELECT COALESCE(sum(um.total_quota), 0)::bigint AS totalQuota FROM parents JOIN " +
			userMessageTable + " um ON um.folder_id = parents.id AND um.user_id = parents.user_id::UUID ";

		builder.prepared(quotaRecursion, recursiveValues);

		/* Physically delete the folder, which will start a cascading delete process for parent folders, messages and attachments. */

		String deleteFolder =
			"DELETE FROM " + folderTable + " f " +
			"WHERE ";
		JsonArray values = new fr.wseduc.webutils.collections.JsonArray();
		if (!deleteAll) {
			deleteFolder += "f.id = ? AND ";
			values.add(folderId);
		}
		deleteFolder += "f.user_id = ? AND f.trashed = true";
		values.add(user.getUserId());


		builder.prepared(deleteFolder, values);

		/* Perform the transaction */

		sql.transaction(builder.build(), SqlResult.validResultsHandler(result));

	}

	@Override
	public Future<JsonObject> deleteFoldersAndTrashMessages(List<String> folderIds, UserInfos user) {
		if (user == null) {
			return Future.failedFuture("conversation.invalid.user");
		}
		if (folderIds == null || folderIds.isEmpty()) {
			return Future.failedFuture("conversation.invalid.parameter");
		}

		final Promise<JsonObject> promise = Promise.promise();
		final SqlStatementsBuilder builder = new SqlStatementsBuilder();

		final JsonArray values = new JsonArray();
		final String inVars = generateInVars(folderIds, values);
		values.add(user.getUserId()); // userFolders non-recursive: f.user_id = ?
		values.add(user.getUserId()); // userFolders recursive:     f.user_id = ?
		values.add(user.getUserId()); // UPDATE usermessages:       um.user_id = ?
		values.add(user.getUserId()); // DELETE userthreads:        ut.user_id = ?
		values.add(user.getUserId()); // NOT EXISTS subquery:       um2.user_id = ?

		final String combinedQuery =
			"WITH RECURSIVE " +
			"userFolders AS (" +
				"SELECT f.id FROM " + folderTable + " f " +
				"WHERE f.id IN " + inVars + " AND f.user_id = ? " +
				"UNION " +
				"SELECT f.id FROM " + folderTable + " f " +
				"JOIN userFolders uf ON f.parent_id = uf.id " +
				"WHERE f.user_id = ? " +
			"), " +
			"trashed AS (" +
				"UPDATE " + userMessageTable + " um " +
				"SET trashed = true, folder_id = NULL " +
				"WHERE um.user_id = ?::UUID " +
				"AND (um.trashed = false OR um.folder_id IS NOT NULL) " +
				"AND um.folder_id IN (SELECT id FROM userFolders) " +
				"RETURNING um.message_id" +
			"), " +
			"affected_threads AS (" +
				"SELECT DISTINCT m.thread_id " +
				"FROM trashed t " +
				"INNER JOIN " + messageTable + " m ON m.id = t.message_id::text " +
				"WHERE m.thread_id IS NOT NULL" +
			"), " +
			"deleted_threads AS (" +
				"DELETE FROM conversation.userthreads ut " +
				"WHERE ut.user_id = ? " +
				"AND ut.thread_id IN (SELECT thread_id FROM affected_threads) " +
				"AND NOT EXISTS (" +
					"SELECT 1 FROM " + userMessageTable + " um2 " +
					"INNER JOIN " + messageTable + " m2 ON m2.id = um2.message_id::text " +
					"WHERE um2.user_id = ?::UUID " +
					"AND um2.trashed = false " +
					"AND m2.thread_id = ut.thread_id " +
					"AND NOT EXISTS (SELECT 1 FROM trashed t3 WHERE t3.message_id = um2.message_id)" +
				")" +
			") " +
			"SELECT count(*) FROM trashed";

		builder.prepared(combinedQuery, values);

		final JsonArray deleteFolderValues = new JsonArray();
		deleteFolderValues.add(user.getUserId());
		String deleteFolder = "DELETE FROM "+ folderTable +" f WHERE f.user_id = ? AND f.id IN " + generateInVars(folderIds, deleteFolderValues);
		builder.prepared(deleteFolder, deleteFolderValues);

		sql.transaction(builder.build(), SqlResult.validUniqueResultHandler(0, either -> {
			if(either.isLeft()) {
				promise.fail(either.left().getValue());
			} else {
				promise.complete(new JsonObject());
			}
		}));

		return promise.future();
	}


	/**
	 * Prepares SQL statements to mark messages as trashed for a specific user.
	 * The user is also unlinked from the threads left without any visible message. Only the threads of the trashed
	 * messages are checked: reading the whole mailbox can take over a minute for the largest ones.
	 *
	 * @param builder The SqlStatementsBuilder to which the prepared statements will be added.
	 * @param messageIds A collection of message IDs to be marked as trashed.
	 * @param user The user information containing the user ID.
	 * @param removeFromFolder A boolean indicating whether to remove the messages from their folder.
	 */
	private void prepareTrashMessagesStatement(SqlStatementsBuilder builder, Collection<String> messageIds, UserInfos user, boolean removeFromFolder) {
		JsonArray values = new fr.wseduc.webutils.collections.JsonArray();

		StringBuilder query = new StringBuilder()
			.append("UPDATE ").append(userMessageTable).append(" SET trashed = true ");
		if(removeFromFolder) {
			query.append(", folder_id = NULL WHERE (trashed = false or folder_id IS NOT NULL) ");
		} else {
			query.append("WHERE trashed = false ");
		}
		query.append("AND user_id = ?::UUID ");
		values.add(user.getUserId());
		query.append("AND message_id IN ").append(generateInVars(messageIds, values, "UUID"));

		final JsonArray values2 = new fr.wseduc.webutils.collections.JsonArray().add(user.getUserId());
		final String deleteUserThreads =
			"DELETE FROM conversation.userthreads ut " +
			"WHERE ut.user_id = ? " +
			"AND ut.thread_id IN (SELECT m.thread_id FROM " + messageTable + " m WHERE m.id IN " + generateInVars(messageIds, values2) + ") " +
			"AND NOT EXISTS (" +
				"SELECT 1 FROM " + messageTable + " m2 " +
				"JOIN " + userMessageTable + " um ON um.message_id = m2.id::UUID " +
				"WHERE m2.thread_id = ut.thread_id AND um.user_id = ?::UUID AND um.trashed = false" +
			")";
		values2.add(user.getUserId());

		builder.prepared(query.toString(), values);
		builder.prepared(deleteUserThreads, values2);
	}

	@Override
	public void addAttachment(String messageId, UserInfos user, JsonObject uploaded, Handler<Either<String, JsonObject>> result) {
		if(validationParamsError(user, result, messageId))
			return;

		long attachmentSize = uploaded.getJsonObject("metadata", new JsonObject()).getLong("size", 0l);

		SqlStatementsBuilder builder = new SqlStatementsBuilder();

		JsonObject attParams = new JsonObject()
			.put("id", uploaded.getString("_id"))
			.put("name", uploaded.getJsonObject("metadata").getString("name"))
			.put("filename", uploaded.getJsonObject("metadata").getString("filename"))
			.put("contentType", uploaded.getJsonObject("metadata").getString("content-type"))
			.put("contentTransferEncoding", uploaded.getJsonObject("metadata").getString("content-transfer-encoding"))
			.put("charset", uploaded.getJsonObject("metadata").getString("charset"))
			.put("size", attachmentSize);

		builder.insert(attachmentTable, attParams, "id");

		JsonObject umaParams = new JsonObject()
			.put("user_id", user.getUserId())
			.put("message_id", messageId)
			.put("attachment_id", uploaded.getString("_id"));

		builder.insert(userMessageAttachmentTable, umaParams);

		String query =
			"UPDATE " + userMessageTable + " AS um " +
			"SET total_quota = total_quota + ? " +
			"WHERE um.user_id = ?::UUID AND um.message_id = ?::UUID ";
		JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
			.add(attachmentSize)
			.add(user.getUserId())
			.add(messageId);

		builder.prepared(query, values);

		buildUpdateDate(builder, messageId);

		sql.transaction(builder.build(), SqlResult.validUniqueResultHandler(0, result));
	}

	private void buildUpdateDate(SqlStatementsBuilder builder, String messageId) {
		builder.prepared(
			"UPDATE "+ messageTable +" AS m SET \"date\" = ? WHERE m.id = ? AND m.state = ?",
			new fr.wseduc.webutils.collections.JsonArray()
				.add(System.currentTimeMillis())
				.add(messageId)
				.add(State.DRAFT.name())
		);
		builder.prepared(
				"UPDATE "+ userMessageTable +" AS m SET \"msg_date\" = ? WHERE m.message_id = ?::UUID AND m.msg_state = ?",
				new fr.wseduc.webutils.collections.JsonArray()
						.add(System.currentTimeMillis())
						.add(messageId)
						.add(State.DRAFT.name())
		);
	}

	@Override
	public void getAttachment(String messageId, String attachmentId, UserInfos user, Handler<Either<String, JsonObject>> result) {
		if(validationParamsError(user, result, messageId, attachmentId))
			return;

		String query =
			"SELECT att.* FROM " + attachmentTable + " att JOIN " +
			userMessageAttachmentTable + " uma ON uma.attachment_id = att.id " +
			"WHERE att.id = ? AND uma.user_id = ? AND uma.message_id = ?";

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
			.add(attachmentId)
			.add(user.getUserId())
			.add(messageId);

		sql.prepared(query, values, SqlResult.validUniqueResultHandler(result));
	}

	@Override
	public void getAllAttachments(String messageId, UserInfos user, Handler<Either<String, JsonArray>> result) {
		if (user == null) {
			result.handle(new Either.Left<String, JsonArray>("conversation.invalid.user"));
			return;
		}
		if (messageId == null) {
			result.handle(new Either.Left<String, JsonArray>("conversation.invalid.parameter"));
			return;
		}

		String query =
			"SELECT att.* FROM " + attachmentTable + " att JOIN " +
			userMessageAttachmentTable + " uma ON uma.attachment_id = att.id " +
			"WHERE uma.user_id = ? AND uma.message_id = ?";

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
			.add(user.getUserId())
			.add(messageId);

		sql.prepared(query, values, SqlResult.validResultHandler(result));
	}

	@Override
	public void removeAttachment(String messageId, String attachmentId, UserInfos user, final Handler<Either<String, JsonObject>> result) {
		if(validationParamsError(user, result, messageId, attachmentId))
			return;

		SqlStatementsBuilder builder = new SqlStatementsBuilder();

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
			.add(messageId)
			.add(user.getUserId())
			.add(attachmentId);

		String query1 =
			"SELECT att.* FROM " + attachmentTable + " att WHERE att.id = ?";
		builder.prepared(query1, new fr.wseduc.webutils.collections.JsonArray().add(attachmentId));

		String query3 =
			"WITH attachment AS (" +
				query1 +
			") " +
			"UPDATE " + userMessageTable + " AS um " +
			"SET total_quota = um.total_quota - (SELECT SUM(DISTINCT attachment.size) FROM attachment) " +
			"WHERE um.message_id = ?::UUID AND um.user_id = ?::UUID ";
		JsonArray values3 = new fr.wseduc.webutils.collections.JsonArray()
				.add(attachmentId)
				.add(messageId)
				.add(user.getUserId());
		builder.prepared(query3, values3);

		String query4 =
			"DELETE FROM " + userMessageAttachmentTable + " WHERE " +
			"message_id = ? AND user_id = ? AND attachment_id = ?";
		builder.prepared(query4, values);

		// query5
		buildUpdateDate(builder, messageId);		

		sql.transaction(builder.build(), SqlResult.validResultsHandler(new Handler<Either<String,JsonArray>>() {
			public void handle(Either<String, JsonArray> event) {
				if(event.isLeft()){
					result.handle(new Either.Left<String, JsonObject>(event.left().getValue()));
				} else {
					JsonArray results = event.right().getValue();
					JsonObject attachment = results.getJsonArray(0).getJsonObject(0);

					JsonObject resultJson = new JsonObject()
						.put("fileId", attachment.getString("id"))
						.put("fileSize", attachment.getLong("size"));

					result.handle(new Either.Right<String, JsonObject>(resultJson));
				}
			}
		}));
	}

	@Override
	public void forwardAttachments(String forwardId, String messageId, UserInfos user, Handler<Either<String, JsonObject>> result) {
		if (validationParamsError(user, result, messageId))
			return;

		// A message must never become its own parent.
		if (messageId.equals(forwardId)) {
			result.handle(new Either.Left<>("conversation.error.forward.itself"));
			return;
		}

		String query =
			"WITH messageAttachments AS (" +
				"SELECT * FROM " + userMessageAttachmentTable + " " +
				"WHERE user_id = ? AND message_id = ?" +
			") " +
			"INSERT INTO " + userMessageAttachmentTable + " " +
			"SELECT user_id, ? AS message_id, attachment_id FROM messageAttachments";

		JsonArray values = new fr.wseduc.webutils.collections.JsonArray()
				.add(user.getUserId())
				.add(forwardId)
				.add(messageId);

		// Fallback for the clients that do not flag the forward when creating the draft.
		// parent_id is set here too: the listing finds the forwards of a message through it,
		// whether or not the client gave In-Reply-To when creating the draft. An existing parent is kept.
		// A draft already flagged is skipped: any update of the row recomputes its full text search vector.
		String flagQuery =
			"UPDATE " + messageTable + " SET is_forward = true, parent_id = COALESCE(parent_id, ?) " +
			"WHERE id = ? AND \"from\" = ? AND state = ? AND (NOT is_forward OR parent_id IS NULL)";

		JsonArray flagValues = new fr.wseduc.webutils.collections.JsonArray()
				.add(forwardId)
				.add(messageId)
				.add(user.getUserId())
				.add(State.DRAFT.name());

		SqlStatementsBuilder builder = new SqlStatementsBuilder();
		builder.prepared(query, values);
		builder.prepared(flagQuery, flagValues);
		sql.transaction(builder.build(), SqlResult.validUniqueResultHandler(0, result));
	}

	/////////////////////////
	/* Message d'absence */

	/**
	 * Projection shared by the read and the upsert, so that both expose exactly what is stored.
	 * Timestamps are rendered as ISO 8601 UTC because the API contract mandates that form, which is
	 * not what the driver returns for a TIMESTAMPTZ column by default.
	 */
	private static final String ABSENCE_PROJECTION =
			"enabled, " +
			"to_char(start_at AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.MS\"Z\"') AS \"startAt\", " +
			"to_char(end_at AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.MS\"Z\"') AS \"endAt\", " +
			"body_json AS \"bodyJson\", " +
			"body_html AS \"bodyHtml\", " +
			"to_char(updated_at AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.MS\"Z\"') AS \"updatedAt\"";

	@Override
	public Future<JsonObject> getAbsence(UserInfos user) {
		final Promise<JsonObject> promise = Promise.promise();
		final String query = "SELECT " + ABSENCE_PROJECTION + " FROM " + absenceSettingsTable + " WHERE user_id = ?";
		sql.prepared(query, new JsonArray().add(user.getUserId()),
				SqlResult.validUniqueResultHandler(either -> {
					if (either.isRight()) {
						// No row yields an empty object, which is what the contract expects instead of a 404.
						promise.complete(either.right().getValue());
					} else {
						promise.fail(either.left().getValue());
					}
				}, "bodyJson"));
		return promise.future();
	}

	@Override
	public Future<JsonObject> upsertAbsence(JsonObject absence, UserInfos user) {
		return transformAbsenceContent(absence.getJsonObject("bodyJson")).compose(transformed -> {
			if (transformed == null || transformed.getCleanJson() == null) {
				// Storing content that has not been normalized would break the contract, so fail loudly
				// rather than persist what the caller sent.
				return Future.failedFuture("conversation.absence.transformation.failed");
			}
			final Promise<JsonObject> promise = Promise.promise();
			final String query =
					"INSERT INTO " + absenceSettingsTable +
					" (user_id, start_at, end_at, enabled, body_json, body_html, updated_at)" +
					" VALUES (?, CAST(? AS TIMESTAMPTZ), CAST(? AS TIMESTAMPTZ), ?, CAST(? AS JSONB), ?, now())" +
					" ON CONFLICT (user_id) DO UPDATE SET" +
					" start_at = EXCLUDED.start_at, end_at = EXCLUDED.end_at, enabled = EXCLUDED.enabled," +
					" body_json = EXCLUDED.body_json, body_html = EXCLUDED.body_html, updated_at = now()" +
					" RETURNING " + ABSENCE_PROJECTION;
			final JsonArray values = new JsonArray()
					.add(user.getUserId())
					.add(absence.getString("startAt"))
					.add(absence.getString("endAt"))
					.add(absence.getBoolean("enabled", Boolean.FALSE))
					.add(transformed.getCleanJson().encode())
					.add(getOrElse(transformed.getHtmlContent(), ""));
			sql.prepared(query, values, SqlResult.validUniqueResultHandler(either -> {
				if (either.isRight()) {
					promise.complete(either.right().getValue());
				} else {
					promise.fail(either.left().getValue());
				}
			}, "bodyJson"));
			return promise.future();
		});
	}

	@Override
	public Future<JsonArray> findActiveAbsences(List<String> userIds) {
		if (userIds == null || userIds.isEmpty()) {
			return Future.succeededFuture(new JsonArray());
		}
		// Batched rather than one big ANY($1) : a send can carry up to 200 000 recipients, and the
		// batches run one after the other so a mass send never floods the database in one go.
		return findActiveAbsencesBatch(userIds, 0, new JsonArray());
	}

	private Future<JsonArray> findActiveAbsencesBatch(final List<String> userIds, final int offset, final JsonArray found) {
		if (offset >= userIds.size()) {
			return Future.succeededFuture(found);
		}
		final List<String> batch = userIds.subList(offset, Math.min(offset + conversationBatchSize, userIds.size()));
		final Promise<JsonArray> promise = Promise.promise();
		final JsonArray values = new JsonArray();
		// The bounds are UTC instants, so the activity test is a plain instant comparison here.
		final String query =
				"SELECT user_id AS \"userId\", body_html AS \"bodyHtml\", body_json AS \"bodyJson\"" +
				" FROM " + absenceSettingsTable +
				" WHERE user_id IN " + generateInVars(batch, values) +
				" AND enabled AND now() BETWEEN start_at AND end_at";
		sql.prepared(query, values,
				SqlResult.validResultHandler(either -> {
					if (either.isRight()) {
						promise.complete(either.right().getValue());
					} else {
						promise.fail(either.left().getValue());
					}
				}, "bodyJson"));
		return promise.future()
				.compose(batchResult -> {
					batchResult.forEach(found::add);
					return findActiveAbsencesBatch(userIds, offset + conversationBatchSize, found);
				});
	}

	@Override
	public Future<JsonArray> listMessageRecipients(String messageId, String excludeUserId) {
		final Promise<JsonArray> promise = Promise.promise();
		final String query =
				"SELECT user_id AS \"userId\" FROM " + userMessageTable +
				" WHERE message_id = ?::UUID AND user_id <> ?::UUID ";
		sql.prepared(query, new JsonArray().add(messageId).add(excludeUserId),
				SqlResult.validResultHandler(either -> {
					if (either.isRight()) {
						promise.complete(either.right().getValue());
					} else {
						promise.fail(either.left().getValue());
					}
				}));
		return promise.future();
	}

	@Override
	public Future<JsonArray> claimAbsenceReplySlots(List<String> absentUserIds, String senderId, String timezone) {
		if (absentUserIds == null || absentUserIds.isEmpty()) {
			return Future.succeededFuture(new JsonArray());
		}
		return claimAbsenceReplySlotsBatch(absentUserIds, senderId, timezone, 0, new JsonArray());
	}

	private Future<JsonArray> claimAbsenceReplySlotsBatch(final List<String> absentUserIds, final String senderId,
			final String timezone, final int offset, final JsonArray claimed) {
		if (offset >= absentUserIds.size()) {
			return Future.succeededFuture(claimed);
		}
		final List<String> batch = absentUserIds.subList(offset, Math.min(offset + conversationBatchSize, absentUserIds.size()));
		final Promise<JsonArray> promise = Promise.promise();
		final JsonArray values = new JsonArray();
		final StringBuilder rows = new StringBuilder();
		for (String absentUserId : batch) {
			rows.append("(?,?,now()),");
			values.add(absentUserId).add(senderId);
		}
		rows.deleteCharAt(rows.length() - 1);
		// A pair absent from the table is inserted, hence claimed. A pair already there is only updated when
		// its last reply falls on an earlier day, so the row comes back exactly once per day and per pair.
		final String query =
				"INSERT INTO " + absenceRepliesTable + " AS ar (absent_user_id, sender_id, last_sent_at)" +
				" VALUES " + rows +
				" ON CONFLICT (absent_user_id, sender_id) DO UPDATE SET last_sent_at = now()" +
				" WHERE date_trunc('day', ar.last_sent_at AT TIME ZONE ?)" +
				" < date_trunc('day', now() AT TIME ZONE ?)" +
				" RETURNING absent_user_id AS \"absentUserId\"";
		values.add(timezone).add(timezone);
		sql.prepared(query, values, SqlResult.validResultHandler(either -> {
			if (either.isRight()) {
				promise.complete(either.right().getValue());
			} else {
				promise.fail(either.left().getValue());
			}
		}));
		return promise.future()
				.compose(batchResult -> {
					batchResult.forEach(claimed::add);
					return claimAbsenceReplySlotsBatch(absentUserIds, senderId, timezone,
							offset + conversationBatchSize, claimed);
				});
	}

	/**
	 * Normalizes the rich text of an absence message.
	 * Unlike {@link #transformMessageContent}, the input is tiptap JSON, which the transformer takes
	 * through its dedicated jsonContent parameter rather than the HTML one.
	 * <p>
	 * Which getters carry the result depends on the input format : the transformer returns the sanitized
	 * <em>input</em> format as clean* and the converted <em>other</em> format as *Content. Feeding it JSON
	 * therefore yields getCleanJson() and getHtmlContent(), and leaves getCleanHtml() empty — which is why
	 * this caller does not read getCleanHtml() the way the message flow does.
	 * @param bodyJson the tiptap JSON supplied by the caller
	 * @return a {@link Future} of the transformer response, holding both normalized outputs
	 */
	private Future<ContentTransformerResponse> transformAbsenceContent(JsonObject bodyJson) {
		final Promise<ContentTransformerResponse> promise = Promise.promise();
		contentTransformerClient.transform(new ContentTransformerRequest(
				new HashSet<>(Arrays.asList(ContentTransformerFormat.HTML, ContentTransformerFormat.JSON)),
				0,
				null,
				bodyJson,
				CONVERSATION_TRANSFORMATION_EXTENSIONS))
				.onSuccess(promise::complete)
				.onFailure(throwable -> {
					log.error("Failed transforming absence message content", throwable);
					promise.fail(throwable);
				});
		return promise.future();
	}

	///////////
	/* Purge */

	@Override
	public Future<Void> purgeMessages() {
		final JsonObject purgeConfig = Config.getConf().getJsonObject("purge-messages", new JsonObject());
	
		final int months = Math.max(36, purgeConfig.getInteger("grace-period", 0));
		final int timeout = purgeConfig.getInteger("query-timeout", 300000);
		final int batchSize = purgeConfig.getInteger("batch-size", 5000);
		final int maxBatches = purgeConfig.getInteger("max-batches", 100);
		final String protectedSubject = purgeConfig.getString("protected-subject", "Message de persdir");

		// Purge par lots des liens usermessages de messages âgés de plus de `months` mois
		// et rangés dans aucun dossier (folder_id IS NULL). Chaque lot est une transaction
		// autonome afin de relâcher les verrous entre les lots (cf. SUPPORT-4770).
		// Chaque lot renvoie, par utilisateur, le quota des lignes supprimées, à lui rendre.
		final String query =
			"WITH deleted AS (" +
				"DELETE FROM " + userMessageTable + " um " +
				"WHERE (um.user_id, um.message_id) IN (" +
					"SELECT um2.user_id, um2.message_id FROM " + userMessageTable + " um2 " +
					"WHERE um2.folder_id IS NULL " +
					"AND um2.msg_date < (EXTRACT(EPOCH FROM NOW())::bigint - (" + months + " * 31 * 86400)) * 1000 " +
					"LIMIT ?) " +
				"RETURNING um.user_id, um.total_quota" +
			") " +
			"SELECT user_id, coalesce(sum(total_quota), 0)::bigint AS total_quota, count(*) AS deleted " +
			"FROM deleted GROUP BY user_id;";

		log.info("Starting old messages purge (retention=" + months + " months, batch-size=" + batchSize + ", max-batches=" + maxBatches + ")");
		// Repousse la date des messages de supervision protégés avant la purge : ils ne franchissent ainsi jamais le seuil d'ancienneté et échappent à la purge. 
		// En cas d'échec du refresh, la purge n'est pas lancée (fail-safe).
		return refreshProtectedMessages(protectedSubject, timeout)
			.compose(v -> purgeMessagesBatch(query, batchSize, timeout, maxBatches, 0, 0));
	}

	/**
	 * Repousse à maintenant la date des messages de supervision dont l'objet correspond, afin de les soustraire à la purge des anciens messages.
	 */
	private Future<Void> refreshProtectedMessages(final String protectedSubject, final int timeout) {
		final String update = "UPDATE " + messageTable + " SET date = (EXTRACT(EPOCH FROM NOW())::bigint) * 1000 WHERE subject = ?;";
		// The purge filters on usermessages_v2.msg_date: the links must be refreshed too, or the protection is lost.
		final String updateLinks = "UPDATE " + userMessageTable + " um SET msg_date = (EXTRACT(EPOCH FROM NOW())::bigint) * 1000 " +
				"FROM " + messageTable + " m WHERE m.subject = ? AND um.message_id = m.id::UUID";
		final SqlStatementsBuilder builder = new SqlStatementsBuilder()
				.prepared(update, new JsonArray().add(protectedSubject))
				.prepared(updateLinks, new JsonArray().add(protectedSubject));
		final DeliveryOptions deliveryOptions = new DeliveryOptions();
		deliveryOptions.setSendTimeout(timeout);
		final Promise<Void> promise = Promise.promise();
		sql.transaction(builder.build(), deliveryOptions, result -> {
			if ("ok".equals(result.body().getString(STATUS_FIELD))) {
				final JsonArray results = result.body().getJsonArray("results", new JsonArray());
				final int rows = results.isEmpty() ? 0 : results.getJsonObject(0).getInteger("rows", 0);
				log.info("Refreshed date of " + rows + " protected supervision message(s)");
				promise.complete();
			} else {
				final String error = result.body().getString("message", "Unknown error");
				log.error("Failed refreshing protected supervision messages: " + error);
				promise.fail(error);
			}
		});
		return promise.future();
	}

	private Future<Void> purgeMessagesBatch(final String query, final int batchSize, final int timeout, final int maxBatches, final int batchNumber, final int totalDeleted) {
		if (batchNumber >= maxBatches) {
			log.info("Old messages purge stopped after reaching max batches (" + maxBatches + "), total deleted: " + totalDeleted + " usermessages");
			return Future.succeededFuture();
		}

		DeliveryOptions deliveryOptions = new DeliveryOptions();
		deliveryOptions.setSendTimeout(timeout);

		Promise<Void> promise = Promise.promise();
		sql.prepared(query, new JsonArray().add(batchSize), deliveryOptions, result -> {
			if ("ok".equals(result.body().getString(STATUS_FIELD))) {
				final JsonArray perUser = result.body().getJsonArray("results", new JsonArray());
				int deleted = 0;
				for (Object row : perUser) {
					deleted += ((JsonArray) row).getLong(2).intValue();
				}
				if (deleted == 0) {
					log.info("Old messages purge completed, total deleted: " + totalDeleted + " usermessages");
					promise.complete();
				} else {
					log.info("Old messages purge batch " + batchNumber + " deleted " + deleted + " usermessages");
					final int deletedInBatch = deleted;
					releasePurgedQuota(perUser)
						.compose(v -> purgeMessagesBatch(query, batchSize, timeout, maxBatches, batchNumber + 1, totalDeleted + deletedInBatch))
						.onComplete(promise);
				}
			} else {
				String error = result.body().getString("message", "Unknown error");
				log.error("An error occurred purging old messages (batch " + batchNumber + "): " + error);
				promise.fail(error);
			}
		});

		return promise.future();
	}

	/**
	 * Gives back to each user the storage of the messages the purge removed from their box, as deleting them from the
	 * application does : the storage counter is only ever updated by differences, so what is not given back here stays
	 * counted forever. The rows are already deleted, so a failure is logged and does not stop the purge.
	 * @param perUser rows of [user_id, total_quota, deleted] returned by one batch
	 */
	private Future<Void> releasePurgedQuota(final JsonArray perUser) {
		final Map<String, Long> sizes = new HashMap<>();
		for (Object o : perUser) {
			final JsonArray row = (JsonArray) o;
			if (row.getLong(1) > 0) {
				sizes.put(row.getString(0), -row.getLong(1));
			}
		}
		final int threshold = Config.getConf().getInteger("alertStorage", QuotaUtil.DEFAULT_STORAGE_ALERT_THRESHOLD);
		return QuotaUtil.updateUsersQuota(eb, sizes, threshold).mapEmpty();
	}

	@Override
	public Future<Void> purgeAbsenceReplies() {
		log.info("Starting absence replies purge (retention=" + absenceRepliesRetentionDays + " days, batch-size="
				+ absenceRepliesPurgeBatchSize + ", max-batches=" + absenceRepliesPurgeMaxBatches + ")");
		return purgeAbsenceRepliesBatch(0, 0);
	}

	private Future<Void> purgeAbsenceRepliesBatch(final int batchNumber, final int totalDeleted) {
		if (batchNumber >= absenceRepliesPurgeMaxBatches) {
			log.info("Absence replies purge stopped after reaching max batches (" + absenceRepliesPurgeMaxBatches
					+ "), total deleted: " + totalDeleted + " rows");
			return Future.succeededFuture();
		}
		final DeliveryOptions deliveryOptions = new DeliveryOptions();
		deliveryOptions.setSendTimeout(absenceRepliesPurgeTimeout);

		final Promise<Void> promise = Promise.promise();
		sql.prepared(purgeAbsenceRepliesQuery, new JsonArray().add(absenceRepliesPurgeBatchSize), deliveryOptions, result -> {
			if ("ok".equals(result.body().getString(STATUS_FIELD))) {
				final int deleted = result.body().getInteger("rows", 0);
				if (deleted == 0) {
					log.info("Absence replies purge completed, total deleted: " + totalDeleted + " rows");
					promise.complete();
				} else {
					purgeAbsenceRepliesBatch(batchNumber + 1, totalDeleted + deleted)
							.onComplete(promise);
				}
			} else {
				final String error = result.body().getString("message", "Unknown error");
				log.error("An error occurred purging absence replies (batch " + batchNumber + "): " + error);
				promise.fail(error);
			}
		});
		return promise.future();
	}

	///////////
	/* Utils */

	private String generateInVars(Collection<String> list, JsonArray values, String casting){
		StringBuilder builder = new StringBuilder("(");

		for(String item : list){
			builder.append("?::").append(casting).append(",");
			values.add(item);
		}
		if(!list.isEmpty()) {
			builder.deleteCharAt(builder.length() - 1);
		}
		builder.append(")");

		return builder.toString();
	}

	private String generateInVars(Collection<String> list, JsonArray values){
		StringBuilder builder = new StringBuilder("(");

		for(String item : list){
			builder.append("?,");
			values.add(item);
		}
		if(!list.isEmpty()) {
			builder.deleteCharAt(builder.length() - 1);
		}
		builder.append(")");

		return builder.toString();
	}

	private String addFolderCondition(String folder, JsonArray values, String userId, EnumSet<State> states){
		String additionalWhere = "";
		switch(folder.toUpperCase()){
			case "INBOX":
				additionalWhere = "AND um.is_recipient AND um.msg_state IN ("
					+ states.stream().map(state->"?").collect(Collectors.joining(","))
					+") AND um.trashed = false AND um.folder_id IS NULL";
				states.stream().forEach(state-> values.add(state.name()));
				break;
			case "OUTBOX":
				additionalWhere = "AND um.is_sender AND um.msg_state IN ("
					+ states.stream().map(state->"?").collect(Collectors.joining(","))
					+") AND um.trashed = false AND um.folder_id IS NULL";
				states.stream().forEach(state-> values.add(state.name()));
				break;
			case "DRAFT":
				additionalWhere = "AND um.is_sender AND um.msg_state = ? AND um.trashed = false";
				additionalWhere += " AND um.folder_id IS NULL";
				values.add(State.DRAFT.name());
				break;
			case "TRASH":
				additionalWhere = "AND um.trashed = true";
				break;
		}
		return additionalWhere;
	}

	private String addCompleteFolderCondition(JsonArray values, String restrain, Boolean unread, String folder, UserInfos user, EnumSet<State> states) {
		String additionalWhere = "";
		if(unread != null && unread){
			additionalWhere += "AND um.unread = ? ";
			values.add(unread);
		}
		if(restrain != null){
			additionalWhere += "AND um.folder_id = ? AND um.trashed = false";
			values.add(folder);
		} else {
			additionalWhere += addFolderCondition(folder, values, user.getUserId(), states);
		}

		return additionalWhere;
	}

	private String addMessageConditionUnread(String folder, JsonArray values, Boolean unread, UserInfos user) {
		String messageConditionUnread = "";

		if (unread != null && unread) {
			String upFolder = folder.toUpperCase();

			// Only for user folders and trash
			if (!upFolder.equals("INBOX") && !upFolder.equals("OUTBOX") && !upFolder.equals("DRAFT")) {
				messageConditionUnread = " AND um.msg_state = ?";
				values.add(State.SENT.name());
			}
		}

		return messageConditionUnread;
	}

	private boolean validationError(UserInfos user, Handler<Either<String, JsonArray>> results, String ... params) {
		if (user == null) {
			results.handle(new Either.Left<String, JsonArray>("conversation.invalid.user"));
			return true;
		}
		if (params.length > 0) {
			for (String s : params) {
				if (s == null) {
					results.handle(new Either.Left<String, JsonArray>("conversation.invalid.parameter"));
					return true;
				}
			}
		}
		return false;
	}

	private boolean validationParamsError(UserInfos user,
			Handler<Either<String, JsonObject>> result, String ... params) {
		if (user == null) {
			result.handle(new Either.Left<String, JsonObject>("conversation.invalid.user"));
			return true;
		}
		if (params.length > 0) {
			for (String s : params) {
				if (s == null) {
					result.handle(new Either.Left<String, JsonObject>("conversation.invalid.parameter"));
					return true;
				}
			}
		}
		return false;
	}

	private boolean validationError(UserInfos user, JsonObject c,
			Handler<Either<String, JsonObject>> result, String ... params) {
		if (c == null) {
			result.handle(new Either.Left<String, JsonObject>("conversation.invalid.fields"));
			return true;
		}
		return validationParamsError(user, result, params);
	}

}
