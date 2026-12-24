/*
 * Copyright © "Edifice", 2017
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

import org.entcore.common.sql.Sql;
import org.entcore.common.storage.Storage;
import org.entcore.conversation.util.SqlUtil;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import java.io.FileNotFoundException;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.List;

public class DeleteOrphan implements Handler<Long> {

	private static final Logger log = LoggerFactory.getLogger(DeleteOrphan.class);

	private static final String STATUS_OK = "ok";
	private static final String STATUS_FIELD = "status";
	private static final String MESSAGE_FIELD = "message";
	private static final String UNKNOWN_ERROR = "Unknown error";

	private static final String SELECT_ORPHAN_ATTACHMENT =
		"SELECT a.id AS orphanid FROM conversation.attachments a " +
		"WHERE a.orphan = TRUE " +
		"AND NOT EXISTS (SELECT 1 FROM conversation.usermessagesattachments uma WHERE uma.attachment_id = a.id) " +
		"LIMIT ?;";

	/**
	 * Replies go before their parent : deleting the parent first makes the foreign key (ON DELETE SET NULL) rewrite
	 * each orphan reply, full text and indexes included, although it is about to be deleted too.
	 * OFFSET 0 forces the replies to be searched by parent_id : right after a purge the statistics still count no
	 * orphan, and PostgreSQL would read every orphan message for each candidate.
	 */
	static final String DELETE_ORPHAN_MESSAGE =
		"WITH deleted AS (" +
			"DELETE FROM conversation.messages WHERE id IN " +
			"(SELECT id FROM conversation.messages m " +
			"WHERE m.orphan = TRUE " +
			"AND NOT EXISTS (SELECT 1 FROM conversation.usermessages_v2 um WHERE um.message_id = m.id::UUID) " +
			"AND NOT EXISTS (SELECT 1 FROM (SELECT r.orphan FROM conversation.messages r WHERE r.parent_id = m.id OFFSET 0) replies WHERE replies.orphan) " +
			"LIMIT ?) " +
			"RETURNING id" +
		"), originals AS (" +
			"DELETE FROM conversation.originalmessages om USING deleted d WHERE om.message_id = d.id" +
		") " +
		"SELECT id FROM deleted;";

	private static final String DELETE_ORPHAN_THREAD =
		"WITH to_delete AS " +
		"(SELECT t.id FROM conversation.threads t " +
		"WHERE t.orphan = TRUE " +
		"AND NOT EXISTS (SELECT 1 FROM conversation.userthreads ut WHERE ut.thread_id = t.id) " +
		"ORDER BY t.date LIMIT ?) " +
		"DELETE FROM conversation.threads th USING to_delete WHERE th.id = to_delete.id;";

	private static final String UNFLAG_RELINKED_THREADS =
		"UPDATE conversation.threads t SET orphan = FALSE " +
		"WHERE t.orphan = TRUE " +
		"AND EXISTS (SELECT 1 FROM conversation.userthreads ut WHERE ut.thread_id = t.id);";

	private static final String DELETE_ORPHAN_ATTACHMENT_BATCH =
		"DELETE FROM conversation.attachments WHERE id = ANY(?::text[]);";

	private static final String COUNT_REMAINING_ORPHANS =
		"SELECT " +
		"(SELECT COUNT(*) FROM (SELECT 1 FROM conversation.messages WHERE orphan = TRUE LIMIT 100000) m), " +
		"(SELECT COUNT(*) FROM (SELECT 1 FROM conversation.threads WHERE orphan = TRUE LIMIT 100000) t), " +
		"(SELECT COUNT(*) FROM (SELECT 1 FROM conversation.attachments WHERE orphan = TRUE LIMIT 100000) a);";

	private final long sqlTimeout;
	private final int batchSize;
	private final int maxBatches;

	private final Storage storage;

	public DeleteOrphan(Storage storage) {
		this.storage = storage;

		JsonObject orphanConfig = Vertx.currentContext().config().getJsonObject("orphans-killer", new JsonObject());
		sqlTimeout = orphanConfig.getLong("sql-timeout", 600000L);
		batchSize = orphanConfig.getInteger("batch-size", 100);
		maxBatches = orphanConfig.getInteger("max-batches", 10);
	}

	@Override
	public void handle(Long event) {
		log.info("Starting orphan cleanup process with batch processing");
		deleteOrphanEntitiesInBatches()
			.onSuccess(v -> log.info("Orphan cleanup process completed successfully"))
			.onFailure(err -> log.error("Orphan cleanup process failed: " + err.getMessage(), err));
	}

	/** Package-private so that tests can wait for the end of a run. */
	Future<Void> deleteOrphanEntitiesInBatches() {
		return deleteOrphanMessages()
			.compose(v -> deleteOrphanThreads())
			.compose(v -> deleteOrphanAttachments())
			.compose(v -> logRemainingOrphans());
	}

	private Future<Void> deleteOrphanMessages() {
		log.info("Starting orphan messages cleanup");
		return deleteInBatchesSequential(DELETE_ORPHAN_MESSAGE, "messages", 0, 0);
	}

	private Future<Void> deleteOrphanThreads() {
		log.info("Starting orphan threads cleanup");
		return unflagRelinkedThreads()
			.compose(v -> deleteInBatchesSequential(DELETE_ORPHAN_THREAD, "threads", 0, 0));
	}

	private Future<Void> unflagRelinkedThreads() {
		return SqlUtil.preparedWithTimeout(Sql.getInstance(), UNFLAG_RELINKED_THREADS, new JsonArray(), sqlTimeout)
			.<Void>map(result -> {
				int unflagged = result.getInteger("rows", 0);
				if (unflagged > 0) {
					log.info("Unflagged " + unflagged + " orphan threads linked again to a user");
				}
				return null;
			})
			.recover(err -> {
				// Not blocking : the deletion re-checks the links anyway
				log.error("Failed to unflag orphan threads linked again to a user: " + err.getMessage());
				return Future.succeededFuture();
			});
	}

	/** A failed batch ends the deletion of this type of entity until the next run : a new batch would run the same search. */
	private Future<Void> deleteInBatchesSequential(String query, String entityType, int batchNumber, int totalDeleted) {
		if (batchNumber >= maxBatches) {
			if (totalDeleted > 0) {
				log.info("Successfully deleted " + totalDeleted + " orphan " + entityType);
			}
			return Future.succeededFuture();
		}

		return SqlUtil.preparedWithTimeout(Sql.getInstance(), query, new JsonArray().add(batchSize), sqlTimeout)
			.compose(result -> {
				int deletedCount = result.getInteger("rows", 0);
				// Stop if no more orphans found
				if (deletedCount == 0) {
					return Future.<Void>succeededFuture();
				}
				log.info("Batch " + batchNumber + " deleted " + deletedCount + " orphan " + entityType);
				return deleteInBatchesSequential(query, entityType, batchNumber + 1, totalDeleted + deletedCount);
			})
			.recover(err -> {
				log.error("Batch " + batchNumber + " failed for orphan " + entityType + ", stopping until the next run: " + err.getMessage());
				return Future.succeededFuture();
			});
	}

	private Future<Void> deleteOrphanAttachments() {
		log.info("Starting orphan attachments cleanup");
		return processOrphanAttachmentsSequential(0, 0);
	}

	private Future<Void> processOrphanAttachmentsSequential(int batchNumber, int totalProcessed) {
		if (batchNumber >= maxBatches) {
			if (totalProcessed > 0) {
				log.info("Successfully processed " + totalProcessed + " orphan attachments");
			}
			return Future.succeededFuture();
		}

		return SqlUtil.preparedWithTimeout(Sql.getInstance(), SELECT_ORPHAN_ATTACHMENT, new JsonArray().add(batchSize), sqlTimeout)
			.compose(result -> {
				JsonArray attachments = result.getJsonArray("results", new JsonArray());
				if (attachments.size() == 0) {
					log.info("No more orphan attachments found");
					return Future.<Void>succeededFuture();
				}

				log.info("Processing " + attachments.size() + " orphan attachments in batch " + batchNumber);
				return processAttachmentBatch(attachments)
					.compose(v -> processOrphanAttachmentsSequential(batchNumber + 1, totalProcessed + attachments.size()));
			})
			.recover(err -> {
				log.error("Batch " + batchNumber + " failed for orphan attachments, stopping until the next run: " + err.getMessage());
				return Future.succeededFuture();
			});
	}

	private Future<Void> processAttachmentBatch(JsonArray attachments) {
		List<String> attachmentIds = new ArrayList<>();
		List<Future<StorageResult>> storageDeletions = new ArrayList<>();

		for (Object attObj : attachments) {
			String attachmentId = null;

			// Vert.x SQL retourne des JsonArray (row format) par defaut, pas des JsonObject
			if (attObj instanceof JsonArray) {
				JsonArray row = (JsonArray) attObj;
				if (row.size() > 0) {
					attachmentId = row.getString(0);
				}
			} else if (attObj instanceof JsonObject) {
				JsonObject attachment = (JsonObject) attObj;
				attachmentId = attachment.getString("orphanid");
			} else {
				log.warn("Unexpected object type : " + (attObj != null ? attObj.getClass().getName() : "null"));
				continue;
			}

			if (attachmentId != null) {
				attachmentIds.add(attachmentId);

				// Schedule storage deletion with result tracking
				final String fileId = attachmentId; // final pour la lambda
				Promise<StorageResult> storagePromise = Promise.promise();
				Future<StorageResult> storageDeletion = storagePromise.future();
				storage.removeFile(fileId, event -> {
					if (STATUS_OK.equals(event.getString(STATUS_FIELD))) {
						storagePromise.complete(new StorageResult(fileId, true, false));
						return;
					}
					// A file already missing from the storage counts as deleted : keeping its row for a retry would
					// have it selected again every night, and failing again, forever.
					storage.fileStats(fileId, stats -> {
						final boolean missing = stats.failed() && isFileNotFound(stats.cause());
						if (!missing) {
							log.error("Error deleting attachment file " + fileId + ": " + event.getString(MESSAGE_FIELD, UNKNOWN_ERROR));
						}
						storagePromise.complete(new StorageResult(fileId, missing, missing));
					});
				});
				storageDeletions.add(storageDeletion);
			}
		}

		if (attachmentIds.isEmpty()) {
			return Future.succeededFuture();
		}

		// Process results and delete from database ONLY successful storage deletions
		return collectAllStorageResults(storageDeletions).compose(results -> {
			List<String> successfulIds = new ArrayList<>();
			int failureCount = 0;
			int missingCount = 0;

			for (StorageResult result : results) {
				if (result.success) {
					successfulIds.add(result.attachmentId);
					if (result.missing) {
						missingCount++;
					}
				} else {
					failureCount++;
				}
			}

			if (successfulIds.size() > 0) {
				log.info("Successfully deleted " + successfulIds.size() + " attachment files from storage");
			}
			if (missingCount > 0) {
				log.warn(missingCount + " attachment files were already missing from storage - deleting them from database");
			}
			if (failureCount > 0) {
				log.warn(failureCount + " attachment files failed to delete from storage - keeping them in database for retry");
			}

			// Delete from database ONLY attachments that were successfully deleted from storage
			if (successfulIds.isEmpty()) {
				log.info("No successful storage deletions, skipping database cleanup for this batch");
				return Future.succeededFuture();
			}
			return deleteAttachmentRowsBatch(successfulIds);
		});
	}

	private Future<Void> deleteAttachmentRowsBatch(List<String> attachmentIds) {
		if (attachmentIds.isEmpty()) {
			return Future.succeededFuture();
		}

		// Format PostgreSQL array : {id1,id2,id3}
		String pgArray = "{" + String.join(",", attachmentIds) + "}";

		return SqlUtil.preparedWithTimeout(Sql.getInstance(), DELETE_ORPHAN_ATTACHMENT_BATCH, new JsonArray().add(pgArray), sqlTimeout)
			.map(result -> {
				log.info("Deleted " + result.getInteger("rows", 0) + " orphan attachment records");
				return null;
			});
	}

	/**
	 * Waits for all the storage deletions at once. Chaining them one after the other recursed once per deletion
	 * already completed, and overflowed the stack on large batches (StackOverflowError with 5000 per batch).
	 */
	private Future<List<StorageResult>> collectAllStorageResults(List<Future<StorageResult>> futures) {
		return Future.join(futures).transform(ignored -> {
			final List<StorageResult> results = new ArrayList<>();
			for (Future<StorageResult> future : futures) {
				if (future.succeeded()) {
					results.add(future.result());
				} else {
					// Future failed - treat as deletion failure (won't be deleted from DB)
					log.error("Storage deletion future failed: " + future.cause().getMessage());
				}
			}
			return Future.succeededFuture(results);
		});
	}

	/**
	 * Whether a storage error means the file does not exist : NoSuchFileException from the file system, or
	 * FileNotFoundException when no bucket holds the file. Any other error keeps the row, for a retry.
	 */
	private static boolean isFileNotFound(Throwable error) {
		for (Throwable t = error; t != null; t = t.getCause()) {
			if (t instanceof NoSuchFileException || t instanceof FileNotFoundException) {
				return true;
			}
		}
		return false;
	}

	private Future<Void> logRemainingOrphans() {
		return countRemainingOrphans()
			.<Void>map(counts -> {
				long total = counts.getLong(0) + counts.getLong(1) + counts.getLong(2);
				if (total > 0) {
					log.info("Orphan cleanup completed. Remaining orphans: " + counts.getLong(0) + " messages, " + counts.getLong(1) + " threads, " + counts.getLong(2) + " attachments (total: " + total + ")");
				} else {
					log.info("Orphan cleanup completed. No orphans remaining.");
				}
				return null;
			})
			.recover(err -> {
				// Don't fail for logging issues
				log.warn("Failed to count the remaining orphans: " + err.getMessage());
				return Future.succeededFuture();
			});
	}

	/** Flagged messages, threads and attachments, in this order, each up to 100000. Package-private for the tests. */
	Future<JsonArray> countRemainingOrphans() {
		return SqlUtil.preparedWithTimeout(Sql.getInstance(), COUNT_REMAINING_ORPHANS, new JsonArray(), sqlTimeout)
			.map(result -> result.getJsonArray("results").getJsonArray(0));
	}

	private static class StorageResult {
		final String attachmentId;
		final boolean success;
		final boolean missing;

		StorageResult(String attachmentId, boolean success, boolean missing) {
			this.attachmentId = attachmentId;
			this.success = success;
			this.missing = missing;
		}
	}

}
