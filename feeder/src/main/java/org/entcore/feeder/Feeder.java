/* Copyright © "Edifice", 2014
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

 *
 */

package org.entcore.feeder;

import fr.wseduc.cron.CronTrigger;
import fr.wseduc.mongodb.MongoDb;
import fr.wseduc.webutils.I18n;
import fr.wseduc.webutils.collections.SharedDataHelper;
import io.vertx.core.AsyncResult;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.eventbus.Message;
import io.vertx.core.file.FileSystem;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.apache.commons.lang3.tuple.Pair;
import org.entcore.common.bus.MessageReplyNotifier;
import org.entcore.common.email.EmailFactory;
import org.entcore.common.events.EventStoreFactory;
import org.entcore.common.neo4j.Neo4j;
import org.entcore.common.notification.TimelineHelper;
import org.entcore.common.storage.Storage;
import org.entcore.common.storage.StorageFactory;
import org.entcore.common.user.position.impl.DefaultUserPositionService;
import org.entcore.common.utils.StringUtils;
import org.entcore.feeder.aaf.AAFFilesCleanRequest;
import org.entcore.feeder.aaf.AAFFilesUploadRequest;
import org.entcore.feeder.aaf.AafFeeder;
import org.entcore.feeder.aaf1d.Aaf1dFeeder;
import org.entcore.feeder.csv.CsvFeeder;
import org.entcore.feeder.csv.CsvImportsLauncher;
import org.entcore.feeder.csv.CsvValidator;
import org.entcore.feeder.dictionary.structures.DuplicateUsers;
import org.entcore.feeder.dictionary.structures.GraphData;
import org.entcore.feeder.dictionary.structures.Group;
import org.entcore.feeder.dictionary.structures.Importer;
import org.entcore.feeder.dictionary.structures.ImporterTask;
import org.entcore.feeder.dictionary.structures.PostImport;
import org.entcore.feeder.dictionary.structures.Structure;
import org.entcore.feeder.dictionary.structures.Transition;
import org.entcore.feeder.dictionary.structures.User;
import org.entcore.feeder.export.Exporter;
import org.entcore.feeder.export.eliot.EliotExporter;
import org.entcore.feeder.timetable.AbstractTimetableImporter;
import org.entcore.feeder.timetable.ImportsLauncher;
import org.entcore.feeder.timetable.TimetableReport;
import org.entcore.feeder.timetable.UDTWebDAVImportsLauncher;
import org.entcore.feeder.timetable.edt.EDTFeederLauncher;
import org.entcore.feeder.timetable.edt.EDTImporter;
import org.entcore.feeder.timetable.edt.EDTUtils;
import org.entcore.feeder.timetable.udt.UDTImporter;
import org.entcore.feeder.dto.AddDirectionDTO;
import org.entcore.feeder.dto.AddHeadTeacherDTO;
import org.entcore.feeder.dto.AddUserGroupDTO;
import org.entcore.feeder.dto.RemoveUserGroupDTO;
import org.entcore.feeder.dto.UpdateEmailGroupDTO;
import org.entcore.feeder.dto.AddUserDTO;
import org.entcore.feeder.dto.RemoveDirectionDTO;
import org.entcore.feeder.dto.AddUsersDTO;
import org.entcore.feeder.dto.LinkUserPositionsDTO;
import org.entcore.feeder.dto.StructureAttachmentDTO;
import org.entcore.feeder.dto.StructureDetachmentDTO;
import org.entcore.feeder.dto.UpdateGroupLinkedPositionsDTO;
import org.entcore.feeder.dto.UpdateHeadTeacherDTO;
import org.entcore.feeder.dto.CreateGroupDTO;
import org.entcore.feeder.dto.CreateUserDTO;
import org.entcore.feeder.dto.DeleteGroupDTO;
import org.entcore.feeder.dto.DeleteUserDTO;
import org.entcore.feeder.dto.RemoveUserDTO;
import org.entcore.feeder.dto.RemoveUsersDTO;
import org.entcore.feeder.dto.RestoreUserDTO;
import org.entcore.feeder.dto.UpdateUserDTO;
import org.entcore.feeder.dto.UpdateUserLoginDTO;
import org.entcore.feeder.dto.AddGroupUsersDTO;
import org.entcore.feeder.dto.RemoveGroupUsersDTO;
import org.entcore.feeder.dto.RelativeStudentDTO;
import org.entcore.feeder.dto.UnlinkRelativeStudentDTO;
import org.entcore.feeder.dto.CheckDuplicatesIntegrityDTO;
import org.entcore.feeder.dto.ClassesMappingDTO;
import org.entcore.feeder.dto.FindUsersOldPlatformDTO;
import org.entcore.feeder.dto.UpdateUsersOldPlatformDTO;
import org.entcore.feeder.dto.ColumnsMappingDTO;
import org.entcore.feeder.dto.IgnoreDuplicateDTO;
import org.entcore.feeder.dto.ListDuplicatesDTO;
import org.entcore.feeder.dto.MergeByKeysDTO;
import org.entcore.feeder.dto.MergeDuplicateDTO;
import org.entcore.feeder.dto.ImportDTO;
import org.entcore.feeder.dto.ImportWithIdDTO;
import org.entcore.feeder.dto.InitTimetableStructureDTO;
import org.entcore.feeder.dto.TransitionDTO;
import org.entcore.feeder.dto.UnmergeByLoginsDTO;
import org.entcore.feeder.dto.ValidateDTO;
import org.entcore.feeder.dto.ValidateWithIdDTO;
import org.entcore.feeder.mapper.ClassMapper;
import org.entcore.feeder.mapper.FunctionMapper;
import org.entcore.feeder.mapper.ClassesMappingMapper;
import org.entcore.feeder.mapper.FindUsersOldPlatformMapper;
import org.entcore.feeder.mapper.UpdateUsersOldPlatformMapper;
import org.entcore.feeder.mapper.ColumnsMappingMapper;
import org.entcore.feeder.mapper.ImportMapper;
import org.entcore.feeder.mapper.ImportWithIdMapper;
import org.entcore.feeder.mapper.StructureMapper;
import org.entcore.feeder.mapper.SubjectMapper;
import org.entcore.feeder.mapper.TenantMapper;
import org.entcore.feeder.mapper.TimetableMapper;
import org.entcore.feeder.mapper.ValidateMapper;
import org.entcore.feeder.mapper.ValidateWithIdMapper;
import org.entcore.feeder.utils.AAFUploadDirectories;
import org.entcore.feeder.utils.Report;
import org.entcore.feeder.utils.ResultMessage;
import org.entcore.feeder.utils.TransactionManager;
import org.entcore.feeder.utils.Validator;
import org.vertx.java.busmods.BusModBase;

import java.nio.file.Paths;
import java.text.ParseException;
import java.time.OffsetTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;

import static fr.wseduc.webutils.Utils.*;
import static io.vertx.core.Future.failedFuture;
import static java.io.File.separator;
import static org.entcore.common.utils.Config.defaultDeleteUserDelay;
import static org.entcore.common.utils.Config.defaultPreDeleteUserDelay;
import static org.entcore.feeder.csv.CsvReport.MAPPINGS;
import static org.entcore.feeder.utils.Report.log;

public class Feeder extends BusModBase implements Handler<Message<JsonObject>> {

	public static final String USER_REPOSITORY = "user.repository";
	public static final String FEEDER_ADDRESS = "entcore.feeder";
	/** Event bus action answered without queueing, for health probes. */
	public static final String PING_ACTION = "ping";
	public static final String SUBJECT_SOURCE = "MANUAL";
	private String defaultFeed;
	private final Map<String, Feed> feeds = new HashMap<>();
	private ManualFeeder manual;
	private boolean allowManualActionsDuringFeeds = false;
	private Neo4j neo4j;
	private Exporter exporter;
	private DuplicateUsers duplicateUsers;
	private PostImport postImport;
	private final ConcurrentLinkedQueue<MessageReplyNotifier<JsonObject>> eventQueue = new ConcurrentLinkedQueue<>();
	private Storage storage;
	private TimelineHelper timeline;

	private User.DeleteTask userDeleteTask;
	private TimetableReport.EraseTask timetableReportEraseTask;

	public enum FeederEvent {
		IMPORT, DELETE_USER, CREATE_USER, MERGE_USER
	}

	private EDTUtils edtUtils;
	private ValidatorFactory validatorFactory;

	public void start(Promise<Void> startPromise) {
		super.start();
		final SharedDataHelper sharedDataHelper = SharedDataHelper.getInstance();
		sharedDataHelper.init(vertx);
		sharedDataHelper.<String, Object>getLocalMulti("server", "neo4jConfig", "node")
				.compose(feederConfigMap -> StorageFactory.build(vertx, config)
						.map(storageFactory -> Pair.of(feederConfigMap, storageFactory)))
				.compose(configPair -> initFeeder(configPair.getLeft(), configPair.getRight()))
				.onComplete(startPromise);
	}

	public Future<Void> initFeeder(Map<String,Object> feederMap, StorageFactory storageFactory) {
		storage = storageFactory.getStorage();
		EmailFactory.build(vertx, config);
		FeederLogger.init(config);
		String node = (String) feederMap.get("node");
		if (node == null) {
			node = "";
		}
		JsonObject neo4jConfig = config.getJsonObject("neo4jConfig");
		if (neo4jConfig != null) {
			neo4j = Neo4j.getInstance();
			neo4j.init(vertx, neo4jConfig.put("ignore-empty-statements-error", config.getBoolean("ignore-empty-statements-error", false)));
		}
		MongoDb.getInstance().init(vertx.eventBus(), node + "wse.mongodb.persistor");
		TransactionManager.getInstance().setNeo4j(neo4j);
		EventStoreFactory.getFactory().setVertx(vertx);
		Structure.initHeadTeacherGroupPolicy(config.getJsonArray("no-head-teacher-group-sources",
				Structure.DEFAULT_NO_HEAD_TEACHER_GROUP_SOURCES));
		Importer.initExcludedStructureNamePolicy(config.getJsonArray("excluded-structure-name-prefixes",
				Importer.DEFAULT_EXCLUDED_STRUCTURE_NAME_PREFIXES));
		defaultFeed = config.getString("feeder", "AAF");
		feeds.put("AAF", new AafFeeder(vertx, getFilesDirectory("AAF")));
		feeds.put("AAF1D", new Aaf1dFeeder(vertx, getFilesDirectory("AAF1D")));
		feeds.put("CSV", new CsvFeeder(vertx));
		this.allowManualActionsDuringFeeds = config.getBoolean("allow-manual-actions-during-feeds", false);
		final long deleteUserDelay = config.getLong("delete-user-delay", defaultDeleteUserDelay);
		final long preDeleteUserDelay = config.getLong("pre-delete-user-delay", defaultPreDeleteUserDelay);

		final String deleteCron = config.getString("delete-cron", "0 0 2 * * ? *");
		final String preDeleteCron = config.getString("pre-delete-cron", "0 0 3 * * ? *");
		final String importCron = config.getString("import-cron");
		final String timetableReportEraseCron = config.getString("timetable-report-erase-cron", "0 0 4 * * ? *");
		final Long timetableReportEraseAfterSeconds = config.getLong("timetable-report-erase-after-seconds");
		final JsonObject imports = config.getJsonObject("imports");
		final JsonObject preDelete = config.getJsonObject("pre-delete");
		final Long deleteDelay = config.getLong("delete-delay", 240l); // To small platform default value to 300 and to big platform put value 900 in config
		timeline = new TimelineHelper(vertx, eb, config);

		userDeleteTask = new User.DeleteTask(deleteUserDelay, eb, vertx, deleteDelay);
		timetableReportEraseTask = new TimetableReport.EraseTask(storage, timetableReportEraseAfterSeconds);

		try {
			// Schedule pre-deleted user deletion task from cron expression
			new CronTrigger(vertx, deleteCron).schedule(userDeleteTask);
			// Pre-deletion
			if (preDelete != null) {
				if (preDelete.size() == ManualFeeder.profiles.size() &&
						ManualFeeder.profiles.keySet().containsAll(preDelete.fieldNames())) {
					for (String profile : preDelete.fieldNames()) {
						final JsonObject profilePreDelete = preDelete.getJsonObject(profile);
						if (profilePreDelete == null || profilePreDelete.getString("cron") == null ||
								profilePreDelete.getLong("delay") == null) continue;
						new CronTrigger(vertx, profilePreDelete.getString("cron"))
								.schedule(new User.PreDeleteTask(profilePreDelete.getLong("delay"), profile, timeline));
					}
				}
			} else {
				new CronTrigger(vertx, preDeleteCron).schedule(new User.PreDeleteTask(preDeleteUserDelay, timeline));
			}
			// Imports
			if (imports != null) {
				if (feeds.keySet().containsAll(imports.fieldNames())) {
					for (String f : imports.fieldNames()) {
						final JsonObject i = imports.getJsonObject(f);
						if (i != null && i.getString("cron") != null) {
							new CronTrigger(vertx, i.getString("cron")).schedule(
									new ImporterTask(vertx, f, i.getBoolean("auto-export", false),
											config.getLong("auto-export-delay", 1800000l)));
						}
					}
				} else {
					logger.error("Invalid imports configuration.");
				}
			} else if (importCron != null && !importCron.trim().isEmpty()) {
				new CronTrigger(vertx, importCron).schedule(new ImporterTask(vertx, defaultFeed,
						config.getBoolean("auto-export", false), config.getLong("auto-export-delay", 1800000l)));
			}
			// Erase timetable reports
			new CronTrigger(vertx, timetableReportEraseCron).schedule(timetableReportEraseTask);
		} catch (ParseException e) {
			logger.fatal(e.getMessage(), e);
			vertx.close();
			return Future.failedFuture(e);
		}
		// Reinit login
		final String reinitLoginCron = config.getString("reinit-login-cron", null);
		Validator.initLogin(neo4j, vertx);
		if(reinitLoginCron != null) {
			try {
				new CronTrigger(vertx, reinitLoginCron).schedule((Handler<Long>) l -> {
					if(Importer.getInstance().isReady()) {
						logger.info("Reinit login cron");
						Validator.initLogin(neo4j, vertx);
					}
				});
			}
			catch (ParseException e) {
				logger.fatal(e.getMessage(), e);
			}
		}

		manual = new ManualFeeder(neo4j, eb, new DefaultUserPositionService(eb, false));
		manual.setLoginAliasValidatorForAD(config.getBoolean("ad-login-alias-validator", false));
		duplicateUsers = new DuplicateUsers(config.getBoolean("timetable", true),
				config.getBoolean("autoMergeOnlyInSameStructure", true), vertx.eventBus());
		postImport = new PostImport(vertx, duplicateUsers, config);
		vertx.eventBus().consumer(
				config.getString("address", FEEDER_ADDRESS), this);
		switch (config.getString("exporter", "")) {
			case "ELIOT" :
				exporter = new EliotExporter(config.getString("export-path", "/tmp"),
						config.getString("export-destination"),
						config.getBoolean("concat-export", false),
						config.getBoolean("delete-export", true), vertx);
				break;
		}
		final JsonObject edt = config.getJsonObject("edt");
		if (edt != null) {
			final String pronotePrivateKey = edt.getString("pronote-private-key");
			if (isNotEmpty(pronotePrivateKey)) {
				edtUtils = new EDTUtils(vertx, pronotePrivateKey,
						config.getString("pronote-partner-name", "NEO-Open"));

				feeds.put("PRONOTE", new EDTFeederLauncher(edtUtils, config.getString("mode", "prod")));
			}
		}
		final JsonObject udt = config.getJsonObject("udt");
		if (udt != null) {
			final JsonObject udtWebdav = udt.getJsonObject("webdav");
			setupImportCron(udtWebdav, new UDTWebDAVImportsLauncher(vertx, storage, null, postImport, null, false, false));

		}
		final JsonObject csv = config.getJsonObject("csv");
		if (csv != null) {
			final String csvPath = csv.getString("path");
			final String csvCron = csv.getString("cron");
			final JsonObject csvConfig = csv.getJsonObject("config");
			if (isNotEmpty(csvPath) && isNotEmpty(csvCron) && csvConfig != null) {
				try {
					new CronTrigger(vertx, csvCron).schedule(
							new CsvImportsLauncher(vertx, csvPath, csvConfig, postImport));
				} catch (ParseException e) {
					logger.error("Error in cron csv", e);
				}
			}
		}
		I18n.getInstance().init(vertx);
		validatorFactory = new ValidatorFactory(vertx, storage);
		if("true".equals(System.getenv("ALLOW_UPLOAD_AAF_FILES"))) {
			log.warn("Starting upload aaf files ");
			eb.localConsumer("feeder.upload-aaf", m -> {
				final AAFFilesUploadRequest request = ((JsonObject) m.body()).mapTo(AAFFilesUploadRequest.class);
				uploadAAFFiles(request)
				.onSuccess(e -> m.reply(new JsonObject().put("success", true)))
				.onFailure(th -> m.fail(statusCodeOf(th), th.getMessage()));
			});
			eb.localConsumer("feeder.clean-aaf", m -> {
				final AAFFilesCleanRequest request = ((JsonObject) m.body()).mapTo(AAFFilesCleanRequest.class);
				cleanAAFFiles(request)
				.onSuccess(removed -> m.reply(new JsonObject().put("success", true).put("removed", removed)))
				.onFailure(th -> m.fail(statusCodeOf(th), th.getMessage()));
			});
		} else {
			log.debug("No aaf files uploading is possible");
		}
		return Future.succeededFuture();
	}

	private void setupImportCron(JsonObject cronConf, ImportsLauncher launcher)
	{
		if(cronConf != null)
		{
			final String path = cronConf.getString("path");
			final String cron = cronConf.getString("cron");
			final String from = cronConf.getString("from");
			final String to   = cronConf.getString("to");

			OffsetTime timeFromTmp = null;
			OffsetTime timeToTmp   = null;
			boolean toBeforeFromTmp = false;

			if (!StringUtils.isEmpty(from) && ! StringUtils.isEmpty(to)) {
				try {
					timeFromTmp = OffsetTime.parse(from);
					timeToTmp = OffsetTime.parse(to);
					toBeforeFromTmp = timeFromTmp.isAfter(timeToTmp);
				} catch (DateTimeParseException dtpe) {
					logger.error("Error in webdav from/to: " + dtpe.toString());
				}
			}

			final OffsetTime timeFrom = timeFromTmp;
			final OffsetTime timeTo = timeToTmp;
			final boolean toBeforeFrom = toBeforeFromTmp;

			if (isNotEmpty(path) && isNotEmpty(cron)) {
				try {
					launcher.setPath(path);
					new CronTrigger(vertx, cron).schedule(new Handler<Long>()
					{
						@Override
						public void handle(Long l)
						{
							if(timeFrom != null && timeTo != null)
							{
								OffsetTime now = OffsetTime.now();
								if(toBeforeFrom == true && (now.isAfter(timeTo) && now.isBefore(timeFrom)))
									return;
								else if(toBeforeFrom == false && (now.isAfter(timeTo) || now.isBefore(timeFrom)))
									return;
							}
							launcher.handle(l);
						}
					});
				} catch (ParseException e) {
					logger.error("Error in feeder cron " + e);
				}
			}
		}
	}

	private String getFilesDirectory(String feeder) {
		JsonObject imports = config.getJsonObject("imports");
		if (imports != null && imports.getJsonObject(feeder) != null && imports.getJsonObject(feeder).getString("files") != null) {
			return imports.getJsonObject(feeder).getString("files");
		}
		return config.getString("import-files");
	}

	@Override
	public void handle(Message<JsonObject> message)
	{
		String action = getOrElse(message.body().getString("action"), "");
		if (PING_ACTION.equals(action)) {
			replyPing(message);
			return;
		}
		MessageReplyNotifier<JsonObject> queueMessage = messageToReplyNotifier(message);

		if(!Importer.getInstance().isReady())
		{
			if((action.startsWith("manual-") && this.allowManualActionsDuringFeeds) == false)
			{
				eventQueue.add(queueMessage);
				return;
			}
		}
		
		this.handleAction(queueMessage);
	}

	/**
	 * Health information for probes: reports whether an import holds the importer and since when, and how many
	 * actions are queued behind it. A long-running import means the feeder is stuck (e.g. an OutOfMemoryError
	 * thrown in an import callback skips {@code importer.clear()} and every later action is queued forever).
	 */
	private void replyPing(Message<JsonObject> message) {
		final long inUseSince = Importer.getInstance().getInUseSince();
		final JsonObject result = new JsonObject()
				.put("status", "ok")
				.put("importInProgress", !Importer.getInstance().isReady())
				.put("queuedActions", eventQueue.size());
		if (inUseSince > 0) {
			result.put("importStartedAt", inUseSince)
					.put("importDuration", System.currentTimeMillis() - inUseSince);
		}
		message.reply(result);
	}

	private MessageReplyNotifier messageToReplyNotifier(Message msg)
	{
		Message queueMessage = msg;
		if((msg instanceof MessageReplyNotifier) == false)
		{
			queueMessage = new MessageReplyNotifier(msg, new Handler<Void>()
			{
				@Override
				public void handle(Void v)
				{
					checkEventQueue();
				}
			});
		}

		return (MessageReplyNotifier) queueMessage;
	}

	private void handleAction(MessageReplyNotifier<JsonObject> message) {
		String action = getOrElse(message.body().getString("action"), "");
		switch (action) {
			case "manual-create-structure" :
				manual.createStructure(StructureMapper.toCreateStructureDTO(message.body()), message::reply);
				break;
			case "manual-update-structure" :
				manual.updateStructure(StructureMapper.toUpdateStructureDTO(message.body()), message::reply);
				break;
			case "manual-create-class" :
				manual.createClass(ClassMapper.toCreateClassDTO(message.body()), message::reply);
				break;
			case "manual-update-class" :
				manual.updateClass(ClassMapper.toUpdateClassDTO(message.body()), message::reply);
				break;
			case "manual-remove-class" :
				manual.removeClass(ClassMapper.toRemoveClassDTO(message.body()), message::reply);
				break;
			case "manual-create-user" :
				manual.createUser(new CreateUserDTO(message.body()), message::reply);
				break;
			case "manual-update-user" :
				manual.updateUser(new UpdateUserDTO(message.body()), message::reply);
				break;
			case "manual-update-user-login" :
				manual.updateUserLogin(new UpdateUserLoginDTO(message.body()), message::reply);
				break;
			case "manual-add-user" :
				manual.addUser(new AddUserDTO(message.body()), message::reply);
				break;
			case "manual-add-users" :
				manual.addUsers(new AddUsersDTO(message.body()), message::reply);
				break;
			case "manual-remove-user":
				manual.removeUser(new RemoveUserDTO(message.body()), message::reply);
				break;
			case "manual-remove-users":
				manual.removeUsers(new RemoveUsersDTO(message.body()), message::reply);
				break;
			case "manual-delete-user":
				manual.deleteUser(new DeleteUserDTO(message.body()), message::reply);
				break;
			case "manual-restore-user":
				manual.restoreUser(new RestoreUserDTO(message.body()), message::reply);
				break;
			case "manual-create-function":
				manual.createFunction(FunctionMapper.toCreateFunctionDTO(message.body()), message::reply);
				break;
			case "manual-delete-function":
				manual.deleteFunction(FunctionMapper.toDeleteFunctionDTO(message.body()), message::reply);
				break;
			case "manual-delete-function-group":
				manual.deleteFunctionGroup(FunctionMapper.toDeleteFunctionGroupDTO(message.body()), message::reply);
				break;
			case "manual-create-group":
				manual.createGroup(new CreateGroupDTO(message.body()), message::reply);
				break;
			case "manual-delete-group" : manual.deleteGroup(new DeleteGroupDTO(message.body()), message::reply);
				break;
			case "manual-add-group-users" : manual.addGroupUsers(new AddGroupUsersDTO(message.body()), message::reply);
				break;
			case "manual-remove-group-users" : manual.removeGroupUsers(new RemoveGroupUsersDTO(message.body()), message::reply);
				break;
			case "manual-relative-student" : manual.relativeStudent(new RelativeStudentDTO(message.body()), message::reply);
				break;
			case "manual-unlink-relative-student" : manual.unlinkRelativeStudent(new UnlinkRelativeStudentDTO(message.body()), message::reply);
				break;
			case "manual-add-user-function" : manual.addUserFunction(FunctionMapper.toAddUserFunctionDTO(message.body()), message::reply);
				break;
			case "manual-add-head-teacher" : manual.addUserHeadTeacherManual(new AddHeadTeacherDTO(message.body()), message::reply);
				break;
			case "manual-update-head-teacher" : manual.updateUserHeadTeacherManual(new UpdateHeadTeacherDTO(message.body()), message::reply);
				break;
			case "manual-add-subject" : manual.createManualSubject(SubjectMapper.toCreateSubjectDTO(message.body()), message::reply);
				break;
			case "manual-update-subject" : manual.updateManualSubject(SubjectMapper.toUpdateSubjectDTO(message.body()), message::reply);
				break;
			case "manual-delete-subject" : manual.deleteManualSubject(SubjectMapper.toDeleteSubjectDTO(message.body()), message::reply);
				break;
			case "manual-add-direction" : manual.addUserDirectionManual(new AddDirectionDTO(message.body()), message::reply);
				break;
			case "manual-remove-direction" : manual.removeUserDirectionManual(new RemoveDirectionDTO(message.body()), message::reply);
				break;
			case "manual-remove-user-function" : manual.removeUserFunction(FunctionMapper.toRemoveUserFunctionDTO(message.body()), message::reply);
				break;
			case "manual-add-user-group" : manual.addUserGroup(new AddUserGroupDTO(message.body()), message::reply);
				break;
			case "manual-remove-user-group" : manual.removeUserGroup(new RemoveUserGroupDTO(message.body()), message::reply);
				break;
			case "manual-update-email-group" : manual.updateEmailGroup(new UpdateEmailGroupDTO(message.body()), message::reply);
				break;
			case "manual-create-tenant" : manual.createOrUpdateTenant(TenantMapper.toCreateTenantDTO(message.body()), message::reply);
				break;
			case "manual-structure-attachment" : manual.structureAttachment(new StructureAttachmentDTO(message.body()), message::reply);
				break;
			case "manual-structure-detachment" : manual.structureDetachment(new StructureDetachmentDTO(message.body()), message::reply);
				break;
            case "manual-link-user-positions":
                manual.setManualGroupAutolinkUsersPositions(new LinkUserPositionsDTO(message.body()), message::reply);
                break;
            case "manual-update-group-linked-positions":
                manual.updateManualGroupsByUserPositions(new UpdateGroupLinkedPositionsDTO(message.body()), message::reply);
                break;
			case "transition" : launchTransition(new TransitionDTO(message.body()), false, message, message::reply);
				break;
			case "import" : launchImport(ImportMapper.toImportDTO(message.body()), message);
				break;
			case "import-with-auto-export" :
				launchImportWithAutoExport(message);
				break;
			case "import-csv" :
				launchImportCsv(message);
				break;
			case "importWithId" : importWithId(ImportWithIdMapper.toImportWithIdDTO(message.body()), message);
				break;
			case "export" : launchExport(message);
				break;
			case "validate" : launchImportValidation(ValidateMapper.toValidateDTO(message.body()), message::reply);
				break;
			case "validateWithId" : validateWithId(ValidateWithIdMapper.toValidateWithIdDTO(message.body()), (JsonObject json) -> message.reply(json));
				break;
			case "columnsMapping" : csvColumnMapping(ColumnsMappingMapper.toColumnsMappingDTO(message.body()), (JsonObject json) -> message.reply(json));
				break;
			case "classesMapping" : csvClassesMapping(ClassesMappingMapper.toClassesMappingDTO(message.body()), (JsonObject json) -> message.reply(json));
				break;
			case "delete-users" :
				userDeleteTask.handle(0L);
				message.reply(new JsonObject().put("status", "ok"));
				break;
			case "pre-delete-users" :
				preDeleteUsers(message);
				break;
			case "ignore-duplicate" :
				duplicateUsers.ignoreDuplicate(new IgnoreDuplicateDTO(message.body()), message::reply);
				break;
			case "list-duplicate" :
				duplicateUsers.listDuplicates(new ListDuplicatesDTO(message.body()), message::reply);
				break;
			case "merge-duplicate" :
				duplicateUsers.mergeDuplicate(new MergeDuplicateDTO(message.body()), message::reply);
				break;
			case "merge-by-keys" :
				duplicateUsers.mergeBykeys(new MergeByKeysDTO(message.body()), message::reply);
				break;
			case "unmerge-by-logins" : // Reverse operation of "merge-by-keys"
				duplicateUsers.unmergeByLogins(new UnmergeByLoginsDTO(message.body()), message::reply);
				break;
			case "mark-duplicates" :
				duplicateUsers.markDuplicates(message);
				break;
			case "automerge-duplicates" :
				duplicateUsers.autoMergeDuplicatesInStructure(new Handler<AsyncResult<JsonArray>>() {
					@Override
					public void handle(AsyncResult<JsonArray> event) {
						logger.info("auto merged : " + event.succeeded());
						message.reply(new JsonObject().put("status", "ok"));
					}
				});
				break;
			case "check-duplicates" :
				DuplicateUsers.checkDuplicatesIntegrity(new CheckDuplicatesIntegrityDTO(message.body()), message::reply);
				break;
			case "erase-timetable-reports" :
				timetableReportEraseTask.handle(0L);
				message.reply(new JsonObject().put("status", "ok"));
				break;
			case "manual-init-timetable-structure" :
				AbstractTimetableImporter.initStructure(eb, TimetableMapper.toInitTimetableStructureDTO(message.body()), message::reply);
				break;
			case "manual-edt":
				EDTImporter.launchImport(vertx, storage, edtUtils, config.getString("mode", "prod"),
						TimetableMapper.toEdtDTO(message.body()), postImport,
						config.getBoolean("edt-user-creation", false), config.getLong("edt-udt-force-timestamp"),
						message::reply);
				break;
			case "manual-udt":
				UDTImporter.launchImport(vertx, storage, TimetableMapper.toUdtDTO(message.body()), postImport,
						config.getBoolean("udt-user-creation", false), config.getLong("edt-udt-force-timestamp"),
						message::reply);
				break;
			case "reinit-logins" :
				Validator.initLogin(neo4j, vertx);
				message.reply(new JsonObject().put("status", "ok"));
				break;
			case "find-users-old-platform":
				User.findAndModifyUserFromOldPlatform(FindUsersOldPlatformMapper.toFindUsersOldPlatformDTO(message.body()), (JsonObject json) -> message.reply(json));
				break;
			case "update-users-old-platform":
				User.updateUsersFromOldPlatform(UpdateUsersOldPlatformMapper.toUpdateUsersOldPlatformDTO(message.body()), (JsonObject json) -> message.reply(json));
				break;
			case "search-users-old-platform":
				User.searchUserFromOldPlatform(vertx);
				message.reply(new JsonObject().put("status", "ok"));
				break;
			case "manual-link-autogroups":
				Group.runLinkRules();
				message.reply(new JsonObject().put("status", "ok"));
				break;
			default:
				sendError(message, "invalid.action");
		}
	}

	private void csvClassesMapping(final ClassesMappingDTO dto, final Handler<JsonObject> replyHandler) {
		final CsvValidator v = new CsvValidator(vertx, dto.getLanguage(), dto.toJson(), storage);
		v.classesMapping(dto.getPath(), event -> {
			final JsonObject result = new JsonObject().put("result", v.getResult());
			if (!v.containsErrors()) {
				result.getJsonObject("result").remove("errors");
			}
			replyHandler.handle(result.put("status", "ok"));
		});
	}

	private void importWithId(final ImportWithIdDTO dto, final Message<JsonObject> message) {
		final String importId = dto.getId();
		if (isEmpty(importId)) {
			sendError(message, "missing.import.id");
			return;
		}
		validatorFactory.validator(importId, event -> {
			if (event.succeeded()) {
				event.result().exportIfValid(exported -> {
					final JsonObject errors = exported.getJsonObject("errors");
					if (errors != null && errors.size() > 0) {
						sendOK(message, new JsonObject().put("result", exported));
					} else {
						message.body().mergeIn(exported);
						message.body().put("not-persist-report", true);
						launchImport(message);
					}
				});
			} else {
				sendError(message, event.cause().getMessage());
			}
		});
	}

	private void validateWithId(final ValidateWithIdDTO dto, final Handler<JsonObject> replyHandler) {
		final String importId = dto.getId();
		if (isEmpty(importId)) {
			replyHandler.handle(new JsonObject().put("status", "error").put("message", "missing.import.id"));
			return;
		}
		validatorFactory.validator(importId, event -> {
			if (event.succeeded()) {
				event.result().validate(dto.getAdmlStructures(), result ->
						replyHandler.handle(new JsonObject().put("status", "ok")
								.put("result", ((Report) event.result()).getResult())));
			} else {
				replyHandler.handle(new JsonObject().put("status", "error").put("message", event.cause().getMessage()));
			}
		});
	}

	private void csvColumnMapping(final ColumnsMappingDTO dto, final Handler<JsonObject> replyHandler) {
		final CsvValidator v = new CsvValidator(vertx, dto.getLanguage(),
				this.config.getJsonObject("csvMappings", new JsonObject()), storage);
		v.columnsMapping(dto.getPath(), event -> {
			final JsonObject result = v.getResult().put("availableFields", v.getColumnsMapper().availableFields());
			if (!v.containsErrors()) {
				result.remove("errors");
			}
			replyHandler.handle(new JsonObject().put("status", "ok").mergeIn(result));
		});
	}

	private void launchImportValidation(final ValidateDTO dto, final Handler<JsonObject> replyHandler) {
		final String acceptLanguage = getOrElse(dto.getLanguage(), "fr");
		final String source = getOrElse(dto.getFeeder(), defaultFeed);
		// TODO make validator factory
		switch (source) {
			case "AAF":
			case "AAF1D":
			case "PRONOTE":
				replyHandler.handle(new JsonObject().put("status", "ok").put("result", new Report(acceptLanguage).getResult()));
				return;
			case "CSV":
				break;
			default:
				replyHandler.handle(new JsonObject().put("status", "error").put("message", "invalid.type"));
				return;
		}
		final ImportValidator v = new CsvValidator(vertx, acceptLanguage, dto.toJson(), storage);
		doValidate(v, source, dto.getStructureExternalId(), getOrElse(dto.getPreDelete(), false),
				dto.getPath(), dto.getAdmlStructures(),
				r -> replyHandler.handle(new JsonObject().put("status", "ok").put("result", r.getResult())));
	}

	private void launchImportValidation(final Message<JsonObject> message, final Handler<Report> handler) {
		logger.info(message.body().encodePrettily());
		final String acceptLanguage = getOrElse(message.body().getString("language"), "fr");
		final String source = getOrElse(message.body().getString("feeder"), defaultFeed);
		// TODO make validator factory
		switch (source) {
			case "AAF":
			case "AAF1D":
			case "PRONOTE":
				handler.handle(new Report(acceptLanguage));
				return;
			case "CSV":
				break;
			default:
				sendError(message, "invalid.type");
				return;
		}
		final ImportValidator v = new CsvValidator(vertx, acceptLanguage, message.body(), storage);
		final List<String> admlStructures = message.body().getJsonArray("adml-structures") != null ?
				message.body().getJsonArray("adml-structures").getList() : null;
		doValidate(v, source, message.body().getString("structureExternalId"),
				getOrElse(message.body().getBoolean("preDelete"), false),
				message.body().getString("path"), admlStructures, handler);
	}

	private void doValidate(final ImportValidator v, final String source, final String structureExternalId,
			final boolean preDelete, final String path, final List<String> admlStructures,
			final Handler<Report> reportHandler) {
		v.validate(path, admlStructures, result -> {
			final Report r = (Report) v;
			final Handler<Message<JsonObject>> persistHandler = event -> {};
			if (preDelete && structureExternalId != null && !r.containsErrors()) {
				final JsonArray externalIds = r.getUsersExternalId();
				final JsonArray profiles = r.getResult().getJsonArray(Report.PROFILES);
				new User.PreDeleteTask(0).findMissingUsersInStructure(
						structureExternalId, source, externalIds, profiles, event -> {
					final JsonArray res = event.body().getJsonArray("result");
					if ("ok".equals(event.body().getString("status")) && res != null) {
						for (Object o : res) {
							if (!(o instanceof JsonObject)) continue;
							JsonObject j = (JsonObject) o;
							r.addUser(j.getString("profile"), j
									.put("state", r.translate(Report.State.DELETED.name()))
									.put("translatedProfile", r.translate(j.getString("profile")))
									.put("oState", Report.State.DELETED.name()));
						}
						r.getResult().put("usersExternalIds", externalIds);
					} else {
						r.addError("error.find.preDelete");
					}
					reportHandler.handle(r);
					r.persist(persistHandler);
				});
			} else {
				reportHandler.handle(r);
				r.persist(persistHandler);
			}
		});
	}

	private void launchExport(final Message<JsonObject> message) {
		if (exporter == null) {
			sendError(message, "exporter.not.found");
			return;
		}
		try {
			final long start = System.currentTimeMillis();
			exporter.export(new Handler<Message<JsonObject>>() {
				@Override
				public void handle(Message<JsonObject> m) {
					logger.info("Elapsed time " + (System.currentTimeMillis() - start) + " ms.");
					logger.info(m.body().encode());
					message.reply(m.body());
					eb.publish(USER_REPOSITORY, new JsonObject()
							.put("action", "exported")
							.put("exportFormat", exporter.getName())
					);
				}
			});
		} catch (Exception e) {
			sendError(message, e.getMessage(), e);
		}
	}

	/**
	 * Lance la transition ; si le graphe n'est pas prêt, remet le message en file d'attente.
	 */
	private void launchTransition(final TransitionDTO dto, final boolean purgeCsvPositions, final Message<JsonObject> message, final Handler<JsonObject> replyHandler) {
		if (GraphData.isReady()) {
			final String structureExternalId = dto.getStructureExternalId();
			Transition transition = new Transition(vertx,
					getOrElse(config.getLong("delayBetweenStructure"), 5000l),
					getOrElse(dto.getOnlyRemoveShare(), false),
					purgeCsvPositions);
			transition.launch(structureExternalId, m -> {
                if (m != null && "ok".equals(m.body().getString("status"))) {
                    AbstractTimetableImporter.transition(structureExternalId);
                    replyHandler.handle(m.body());
                } else if (m != null) {
                    logger.error(m.body().getString("message"));
                    replyHandler.handle(m.body());
                } else {
                    logger.error("Transition return null value.");
                    replyHandler.handle(new JsonObject().put("status", "error").put("message", "transition.error"));
                }
                GraphData.clear();
                checkEventQueue();
            });
		} else {
			eventQueue.add(messageToReplyNotifier(message));
		}
	}

	private void launchImport(final Message<JsonObject> message) {
		launchImport(ImportMapper.toImportDTO(message.body()), message);
	}

	private void launchImport(final ImportDTO dto, final Message<JsonObject> message) {
		final FeederLogger logger = new FeederLogger(e -> "Feeder.launchImport");
		final String source = getOrElse(dto.getFeeder(), defaultFeed);
		final Feed feed = feeds.get(source);
		if (feed == null) {
			sendError(message, "invalid.feeder");
			logger.error(e -> String.format("message: invalid feeder | source: %s", source));
			return;
		}

		final boolean preDelete = getOrElse(dto.getPreDelete(), false);
		final String structureExternalId = dto.getStructureExternalId();

		if (getOrElse(dto.getTransition(), false)) {
			logger.error(e -> "START transition");
			final TransitionDTO transitionDTO = new TransitionDTO()
					.setStructureExternalId(structureExternalId)
					.setOnlyRemoveShare(dto.getOnlyRemoveShare());
			launchTransition(transitionDTO, "CSV".equals(source), message, result -> {
				if ("ok".equals(result.getString("status"))) {
					validateAndImport(message, feed, preDelete, structureExternalId, source);
					logger.error(e -> "SUCCEED transition");
				} else {
					sendError(message, "transition.error");
					logger.error(e -> String.format("FAILED transition | details: %s", result));
				}
			});
		} else {
			logger.info(e -> "START import without transition");
			validateAndImport(message, feed, preDelete, structureExternalId, source);
		}
	}

	private void launchImportWithAutoExport(final Message<JsonObject> message) {
		String feederType = message.body().getString("feeder");
		Boolean autoExport = message.body().getBoolean("auto-export", false);
		Long autoExportDelay = message.body().getLong("auto-export-delay", 1800000l);
		if (feeds.containsKey(feederType)) {
			ImporterTask importerTask = new ImporterTask(vertx, feederType, autoExport, autoExportDelay);
			importerTask.handle(0L);
			message.reply(new JsonObject().put("status", "ok"));
		} else {
			String errorMessage = "Invalid feeder type: " + feederType;
			logger.error(errorMessage);
			message.fail(400, errorMessage);
		}
	}

	private void launchImportCsv(final Message<JsonObject> message) {
		String csvPath = message.body().getString("path");
		JsonObject config = message.body().getJsonObject("config");
		CsvImportsLauncher csvImportsLauncher = new CsvImportsLauncher(vertx, csvPath, config, postImport);
		csvImportsLauncher.handle(0L);
		message.reply(new JsonObject().put("status", "ok"));
	}

	private void preDeleteUsers(final Message<JsonObject> message) {
		String profile = message.body().getString("profile");
		Long delay = message.body().getLong("delay", defaultPreDeleteUserDelay);
		User.PreDeleteTask preDeleteTask = new User.PreDeleteTask(delay, profile, timeline);
		preDeleteTask.handle(0L);
		message.reply(new JsonObject().put("status", "ok"));
	}

	private void validateAndImport(final Message<JsonObject> message, final Feed feed, final boolean preDelete,
			final String structureExternalId, final String source) {
		final FeederLogger logger = new FeederLogger(e -> "Feeder.validateAndImport", e-> String.format("preDelete: %s | source: %s | structure: %s", preDelete, source, structureExternalId));
		logger.info(e -> "START validation");
		launchImportValidation(message, new Handler<Report>() {
			@Override
			public void handle(final Report report) {
				if (report != null && !report.containsErrors()) {
					if (report.isNotReverseFilesOrder()) {
						message.body().put("notReverseFilesOrder", true);
					}
					logger.info(e -> "START import");
					doImport(message, feed, new Handler<Report>() {
						@Override
						public void handle(final Report importReport) {
							if (importReport == null) {
								sendError(message, "import.error");
								logger.error(e -> "FAILED import : "+ message.body());
								return;
							}
							final JsonObject ir = importReport.getResult();
							final JsonArray existingUsers = ir.getJsonArray("usersExternalIds");
							final JsonArray profiles = ir.getJsonArray(Report.PROFILES);
							if (preDelete && structureExternalId != null && existingUsers != null &&
									existingUsers.size() > 0 && !importReport.containsErrors()) {
								logger.info(e -> "START preDeleteTask");
								new User.PreDeleteTask(0).preDeleteMissingUsersInStructure(
										structureExternalId, source, existingUsers, profiles, new Handler<Message<JsonObject>>() {
									@Override
									public void handle(Message<JsonObject> event) {
										if (!"ok".equals(event.body().getString("status"))) {
											importReport.addError("preDelete.error");
											logger.error(e -> "FAILED preDeleteTask | details: "+event.body());
										}else{
											logger.info(e -> "SUCCEED preDeleteTask");
										}
										sendOK(message, new JsonObject().put("result", importReport.getResult()));
									}
								});
							} else {
								logger.info(e -> "SUCCEED validation and import without predelete");
								sendOK(message, new JsonObject().put("result", importReport.getResult()));
							}
						}
					});
				} else if (report != null) {
					sendOK(message, new JsonObject().put("result", report.getResult()));
					logger.error(e -> "FAILED validation | details: "+report.getResult());
				} else {
					sendError(message, "validation.error");
					logger.error(e -> "FAILED validation with error | details: "+message.body());
				}
			}
		});
	}

	private void doImport(final Message<JsonObject> message, final Feed feed, final Handler<Report> h) {
		final String acceptLanguage = getOrElse(message.body().getString("language"), "fr");
		final String importPath = message.body().getString("path");
		final boolean executePostImport = getOrElse(message.body().getBoolean("postImport"), true);
		final boolean notReverseFilesOrder = message.body().getBoolean("notReverseFilesOrder", false);
		// when true, the reply waits for the end of the post import (duplicates, communication rules...)
		final boolean waitPostImport = message.body().getBoolean("waitPostImport", false);
		final FeederLogger logger = new FeederLogger(t -> "Feeder.doImport", t -> String.format("withPostImport: %s", executePostImport));
		final Importer importer = Importer.getInstance();
		if (importer.isReady()) {
			logger.info(t -> "START init import with path: "+importPath, true);
			final long start = System.currentTimeMillis();
			importer.init(neo4j, vertx, feed.getFeederSource(), acceptLanguage, config.getBoolean("block-create-by-ine", false),
					config.getBoolean("support-perseducnat-1d-2d", false),
					config.getBoolean("check-exists-relationships", false),
					new Handler<Message<JsonObject>>() {
				@Override
				public void handle(Message<JsonObject> res) {
					if (!"ok".equals(res.body().getString("status"))) {
						logger.error(t -> "FAILED to init import | details: " + res.body().getString("message"));
						importer.clear();
						h.handle(new Report(acceptLanguage).addError("init.importer.error"));
						return;
					}else{
						logger.info(t -> "SUCCEED init import with path: "+importPath);
					}
					final Report report = importer.getReport();
					if (notReverseFilesOrder) {
						report.setNotReverseFilesOrder(true);
					}
					try {
						final Future<Void>[] postImportEnded = new Future[1];
						Handler<Message<JsonObject>> handler = new Handler<Message<JsonObject>>() {
							@Override
							public void handle(Message<JsonObject> m) {
								if (m != null && "ok".equals(m.body().getString("status"))) {
									logger.info(t -> "SUCCEED to launch feeder | details: "+m.body().encode(), true);
									if (executePostImport) {
										final HashSet<String> importedStructures = new HashSet<String>(importer.getStructureImportedExternalId());
										if (waitPostImport) {
											final Promise<Void> postImportEnd = Promise.promise();
											postImportEnded[0] = postImportEnd.future();
											postImport.execute(feed.getFeederSource(), importedStructures, v -> postImportEnd.tryComplete());
										} else {
											postImport.execute(feed.getFeederSource(), importedStructures);
										}
									}
								} else {
									Validator.initLogin(neo4j, vertx);
									if (m != null) {
										logger.error(t -> "FAILED to launch feeder | details: "+m.body().getString("message"));
										report.addError(m.body().getString("message"));
									} else if (report.getResult().getJsonObject("errors").size() < 1) {
										logger.error(t -> "FAILED to launch feeder | details: Import return null value.");
										report.addError("import.error");
									}
								}
								report.setUsersExternalId(new JsonArray(new ArrayList<>(importer.getUserImportedExternalId())));
								final long endTime = System.currentTimeMillis();
								report.setEndTime(endTime);
								report.setStartTime(start);
								report.sendEmails(vertx, config,feed.getFeederSource());
								logger.info(t -> "Elapsed time " + (endTime - start) + " ms.", true);
								importer.clear();
								if (postImportEnded[0] != null) {
									postImportEnded[0].onComplete(ar -> h.handle(report));
								} else {
									h.handle(report);
								}
							}
						};
						if (importPath != null && !importPath.trim().isEmpty()) {
							logger.info(t -> "START to launch feeder from path: "+importPath);
							feed.launch(importer, importPath, message.body().getJsonObject(MAPPINGS), handler);
						} else {
							logger.info(t -> "START to launch feeder from default path");
							feed.launch(importer, handler);
						}
					} catch (Exception e) {
						Validator.initLogin(neo4j, vertx);
						importer.clear();
						h.handle(report.addError("import.error"));
						logger.error(t -> "FAILED to launch feeder | details: "+e.getMessage(), e);
					}
				}
			});
		} else {
			eventQueue.add(messageToReplyNotifier(message));
		}
	}

	private void checkEventQueue() {
		Message<JsonObject> event = eventQueue.poll();
		if (event != null) {
			handle(event);
		}
	}

	/**
	 * @param feeder The feeder (AAF, AAF1D) whose import directory is wanted, or {@code null} for the default one
	 * @return The import directory in which the files of the feeder are uploaded
	 * @throws AAFUploadDirectories.RefusedException If the feeder does not read AAF files
	 */
	private String getUploadRoot(final String feeder) throws AAFUploadDirectories.RefusedException {
		if (isEmpty(feeder)) {
			return this.config.getString("import-files");
		}
		if (!"AAF".equals(feeder) && !"AAF1D".equals(feeder)) {
			throw new AAFUploadDirectories.RefusedException(400, "invalid.feeder");
		}
		return getFilesDirectory(feeder);
	}

	private static int statusCodeOf(final Throwable th) {
		return th instanceof AAFUploadDirectories.RefusedException ? ((AAFUploadDirectories.RefusedException) th).getStatusCode() : 500;
	}

	public Future<Void> uploadAAFFiles(final AAFFilesUploadRequest request) {
		final String importFiles;
		try {
			importFiles = getUploadRoot(request.getFeeder());
		} catch (AAFUploadDirectories.RefusedException e) {
			logger.warn(request.getFeeder() + " is not an acceptable feeder");
			return failedFuture(e);
		}
		final String subPath = request.getSubPath();
		if(!checkPathIsStraightForward(subPath)) {
			logger.warn(subPath + " is not an acceptable path");
			return failedFuture(new AAFUploadDirectories.RefusedException(400, "subPath.not.acceptable"));
		}
		for (String key : request.getFiles().keySet()) {
			if(!checkPathIsStraightForward(key)) {
				logger.warn(key + " is not an acceptable path");
				return failedFuture(new AAFUploadDirectories.RefusedException(400, "filename.not.acceptable"));
			}
		}
		final FileSystem fs = vertx.fileSystem();
		final String parentDir = importFiles + separator + subPath;
		return fs.mkdirs(parentDir)
		.compose(e -> {
			final List<Future<Void>> futures = request.getFiles().entrySet().stream().map(fileEntry -> {
				final String fileName = fileEntry.getKey();
				final String fileContent = fileEntry.getValue();
				final String filePath = parentDir + separator + fileName;
				return vertx.fileSystem().writeFile(filePath, Buffer.buffer().appendString(fileContent))
						.onSuccess(h -> logger.info("Successfully written file " + filePath))
						.onFailure(th -> logger.warn("Error while writing file " + filePath, th));
			}).collect(Collectors.toList());
			return Future.all(futures).mapEmpty();
		})
		.compose(e -> StringUtils.isEmpty(subPath) ? Future.<Void>succeededFuture() :
				fs.writeFile(parentDir + separator + AAFUploadDirectories.UPLOAD_MARKER, Buffer.buffer()))
		.compose(e -> updateAAFDirectories(importFiles, subPath));
	}

	/**
	 * Registers the uploaded directory in the file listing the directories imported by the feeders.
	 * @param importFiles The import directory containing the listing
	 * @param subPath The uploaded directory
	 */
	private Future<Void> updateAAFDirectories(final String importFiles, final String subPath) {
		if(StringUtils.isEmpty(subPath)) {
			return Future.succeededFuture();
		}
		final String importDirectoriesPath = importFiles + separator + AAFUploadDirectories.IMPORT_DIRECTORIES_JSON;
		final FileSystem fs = vertx.fileSystem();
		return fs.exists(importDirectoriesPath)
		.compose(exists -> exists ? Future.<Void>succeededFuture() : fs.writeFile(importDirectoriesPath, Buffer.buffer("[]")))
		.compose(v -> fs.readFile(importDirectoriesPath))
		.compose(data -> {
			final JsonArray directories = data.toJsonArray();
			if(directories.contains(subPath)) {
				return Future.<Void>succeededFuture();
			}
			directories.add(subPath);
			return fs.writeFile(importDirectoriesPath, Buffer.buffer(directories.encode()));
		});
	}

	/**
	 * Removes the directories created by {@link #uploadAAFFiles(AAFFilesUploadRequest)}. Directories supplied by
	 * the academies are never touched (see {@link AAFUploadDirectories}) and nothing is removed while an import is
	 * running.
	 * @return The names of the removed directories
	 */
	public Future<JsonArray> cleanAAFFiles(final AAFFilesCleanRequest request) {
		if (!Importer.getInstance().isReady()) {
			return failedFuture(new AAFUploadDirectories.RefusedException(409, "import.in.progress"));
		}
		final String root;
		try {
			root = getUploadRoot(request.getFeeder());
		} catch (AAFUploadDirectories.RefusedException e) {
			return failedFuture(e);
		}
		return vertx.<List<String>>executeBlocking(() -> AAFUploadDirectories.clean(Paths.get(root), request.getSubPath()), false)
		.map(removed -> {
			logger.info("Cleaned AAF import directory " + root + " | requested: " + request.getSubPath() + " | removed: " + removed);
			return new JsonArray(removed);
		});
	}

	/**
	 * @param path The path to check
	 * @return {@code true} iff the supplied path is :
	 * <ul>
	 *     <li>empty string</li>
	 *     <li>a path containing only a forward path (i.e. no .. and ~ allowed)</li>
	 *     <li>no special characters</li>
	 * </ul>
	 */
	public static boolean checkPathIsStraightForward(final String path) {
		if("".equals(path)) {
			return true;
		}
		if(path.matches("^[A-Za-z0-9_\\-\\./]+$")) {
			return !path.contains("..");
		}
		return false;
	}

}
