package org.entcore.archive.services.impl;

import fr.wseduc.webutils.Either;
import fr.wseduc.webutils.I18n;

import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.eventbus.EventBus;
import io.vertx.core.eventbus.Message;
import io.vertx.core.eventbus.MessageConsumer;
import io.vertx.core.file.FileSystem;
import io.vertx.core.Handler;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonObject;
import io.vertx.core.json.JsonArray;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;

import org.entcore.archive.utils.DuplicationReport;
import org.entcore.common.explorer.ExplorerMessage;
import org.entcore.common.explorer.ExplorerPluginFactory;
import org.entcore.common.explorer.IExplorerPluginCommunication;
import org.entcore.common.explorer.IdAndVersion;
import org.entcore.common.explorer.impl.ExplorerResourceDetails;
import org.entcore.common.explorer.impl.ExplorerResourceDetailsQuery;
import org.entcore.common.storage.Storage;
import org.entcore.archive.services.DuplicationService;
import org.entcore.archive.services.ExportService;
import org.entcore.archive.services.ImportService;
import org.entcore.common.user.UserInfos;

import java.io.File;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static io.vertx.core.json.JsonObject.mapFrom;
import static java.lang.System.currentTimeMillis;

public class DefaultDuplicationService implements DuplicationService
{
    private static final Logger log = LoggerFactory.getLogger(DefaultDuplicationService.class);

    /** Default timeout for a duplication. Overloaded by {@code duplicate-timeout}. */
    public static final long DEFAULT_DUPLICATE_TIMEOUT_MS = 120_000L;
    /** Subfolder of {@code import-path} dedicated to duplication so it never clashes with export folder. */
    public static final String DUPLICATE_IMPORT_SUBDIR = "duplicate";

    private final Vertx vertx;
    private final EventBus eb;
    private final FileSystem fs;
    private final String exportPath;
    private final long duplicateTimeout;

    private final ExportService exportService;
    private final ImportService importService;
    private IExplorerPluginCommunication explorerPluginCommunication;

    public DefaultDuplicationService(Vertx vertx, JsonObject config, Storage storage, String importPath, PrivateKey signKey,
                                     PublicKey verifyKey, boolean forceEncryption, final Promise<Void> startPromise)
    {
      this(vertx, config, System.getProperty("java.io.tmpdir"),
        new FileSystemExportService(vertx, vertx.fileSystem(), vertx.eventBus(), System.getProperty("java.io.tmpdir"),
          "duplicate:export", null, storage, null, signKey, forceEncryption),
        new DefaultImportService(vertx, config, storage, getDuplicateImportPath(importPath), "duplicate:import",
          verifyKey, forceEncryption));
      vertx.fileSystem().mkdirs(getDuplicateImportPath(importPath))
        .compose(e -> ExplorerPluginFactory.getCommunication())
        .onSuccess(communication -> {
          this.explorerPluginCommunication = communication;
          startPromise.complete();
        })
        .onFailure(startPromise::fail);
    }

    DefaultDuplicationService(Vertx vertx, JsonObject config, String exportPath, ExportService exportService,
                              ImportService importService)
    {
      this.vertx = vertx;
      this.eb = vertx.eventBus();
      this.fs = vertx.fileSystem();
      this.exportPath = exportPath;
      this.duplicateTimeout = config.getLong("duplicate-timeout", DEFAULT_DUPLICATE_TIMEOUT_MS);
      this.exportService = exportService;
      this.importService = importService;
    }

    private static String getDuplicateImportPath(String importPath)
    {
      return importPath + File.separator + DUPLICATE_IMPORT_SUBDIR;
    }

    @Override
    public void duplicateSingleResource(UserInfos user, HttpServerRequest request, JsonArray apps, JsonArray resourcesIds,
      JsonObject config, Handler<Either<String, String>> handler)
    {
      final String locale = I18n.acceptLanguage(request);
      exportService.export(user, locale, apps, resourcesIds, true, true, request, result -> {
        if (result.isLeft()) {
          handler.handle(result);
        } else {
          new DuplicationTask(result.right().getValue(), user, locale, request, apps, resourcesIds, config, handler).start();
        }
      });
    }

  /**
   * Instances of this class handle the duplication process from start to end.
   *
   * Duplication ends ({@link #finish}) when one of the following events occur :
   * <ul>
   *     <li>success</li>
   *     <li>error</li>
   *     <li>timeout of the duplication</li>
   *     <li>closure of the client connection</li>
   * </ul>
   * When en error occurs, all export and import resources are cleaned (lock {@code export.exists}, Mongo document, files).
   */
  private final class DuplicationTask
  {
    private final String exportId;
    private final UserInfos user;
    private final String locale;
    private final String host;
    private final HttpServerRequest request;
    private final JsonArray apps;
    private final JsonArray resourcesIds;
    private final JsonObject config;
    private final Handler<Either<String, String>> handler;
    private final AtomicBoolean done = new AtomicBoolean(false);
    private final AtomicBoolean exportDeleted = new AtomicBoolean(false);
    private MessageConsumer<JsonObject> exportConsumer;
    private MessageConsumer<JsonObject> importConsumer;
    private long timerId = -1;

    private DuplicationTask(String exportId, UserInfos user, String locale, HttpServerRequest request, JsonArray apps,
                            JsonArray resourcesIds, JsonObject config, Handler<Either<String, String>> handler)
    {
      this.exportId = exportId;
      this.user = user;
      this.locale = locale;
      this.host = request.headers() == null ? null : request.headers().get("Host");
      this.request = request;
      this.apps = apps;
      this.resourcesIds = resourcesIds;
      this.config = config;
      this.handler = handler;
    }

    private void start()
    {
      exportConsumer = eb.consumer(exportService.getExportBusAddress(exportId), this::onExported);
      importConsumer = eb.consumer(importService.getImportBusAddress(exportId), this::onImported);
      timerId = vertx.setTimer(duplicateTimeout, t -> {
        log.warn("Duplication " + exportId + " timed out after " + duplicateTimeout + " ms");
        finish(new Either.Left<>("duplicate.timeout"), true);
      });
      if (request.response() != null) {
        request.response().closeHandler(v -> finish(new Either.Left<>("duplicate.client.closed"), false));
      }
    }

    private void onExported(Message<JsonObject> event)
    {
      event.reply(new JsonObject().put("status", "ok").put("sendNotifications", false));
      exportConsumer.unregister();
      deleteLocalExportDirectory();
      if (done.get()) {
        return;
      }
      final JsonObject body = event.body();
      if (body == null || !"ok".equals(body.getString("status"))) {
        log.error("Export " + exportId + " of duplication failed : " + (body == null ? null : body.getString("message")));
        finish(new Either.Left<>("export.error"), true);
        return;
      }
      importService.copyArchive(exportId, copied -> {
        deleteExportOnce();
        if (copied.isLeft()) {
          finish(new Either.Left<>(copied.left().getValue()), true);
          return;
        }
        importService.analyzeArchive(user, exportId, locale, config, analysed -> {
          if (analysed.isLeft()) {
            finish(new Either.Left<>(analysed.left().getValue()), true);
            return;
          }
          final JsonObject importApps = analysed.right().getValue().getJsonObject("apps");
          if (importApps == null || importApps.isEmpty()) {
            log.error("Duplication " + exportId + " : no application to import");
            finish(new Either.Left<>("duplicate.error"), true);
            return;
          }
          if (done.get()) {
            return;
          }
          importService.launchImport(user.getUserId(), user.getLogin(), user.getUsername(), exportId, locale, host, importApps);
        });
      });
    }

    private void onImported(Message<JsonObject> event)
    {
      event.reply(new JsonObject().put("status", "ok"));
      importConsumer.unregister();
      try {
        final JsonObject body = event.body();
        if (body == null || !"ok".equals(body.getString("status"))) {
          log.error("Import " + exportId + " of duplication failed : " + (body == null ? null : body.encode()));
          finish(new Either.Left<>("duplicate.error"), true);
          return;
        }
        final Optional<String> duplicatedId = DuplicationReport.extractDuplicatedId(body.getJsonObject("result"));
        if (!duplicatedId.isPresent()) {
          log.error("Import " + exportId + " of duplication returned no duplicated resource : " + body.encode());
          finish(new Either.Left<>("duplicate.error"), true);
          return;
        }
        // The import service automatically deletes the archive
        if (finish(new Either.Right<>(duplicatedId.get()), true)) {
          moveDuplicatedResourceToOriginalResourceFolder(resourcesIds, apps, duplicatedId.get(), user);
        }
      } catch (Exception e) {
        log.error("An error occurred while reading the import report of duplication " + exportId, e);
        finish(new Either.Left<>("duplicate.error"), true);
      }
    }

    /**
     * End duplication (it is idempotent so it can be called multiple times).
     * @param respond {@code false} when the client is gone so the HTTP handler is not called
     * @return {@code true} if it ended with a duplication
     */
    private boolean finish(Either<String, String> result, boolean respond)
    {
      if (!done.compareAndSet(false, true)) {
        return false;
      }
      vertx.cancelTimer(timerId);
      exportConsumer.unregister();
      importConsumer.unregister();
      if (result.isLeft()) {
        log.warn("Duplication " + exportId + " failed : " + result.left().getValue());
        deleteExportOnce();
        importService.deleteArchive(exportId);
      }
      if (respond) {
        handler.handle(result);
      }
      return true;
    }

    private void deleteExportOnce()
    {
      if (exportDeleted.compareAndSet(false, true)) {
        exportService.deleteExport(exportId);
      }
    }

    /** Local export directory left on this pod when the export finish has been processed by another pod. */
    private void deleteLocalExportDirectory()
    {
      final String exportDirectory = exportPath + File.separator + exportId;
      fs.exists(exportDirectory)
        .compose(exists -> exists ? fs.deleteRecursive(exportDirectory, true) : Future.<Void>succeededFuture())
        .onFailure(th -> log.debug("Could not delete local export directory " + exportDirectory + " : " + th.getMessage()));
    }
  }

  private void moveDuplicatedResourceToOriginalResourceFolder(final JsonArray resourcesIds, final JsonArray apps,
                                                              final String duplicatedId, final UserInfos userInfos) {
    final String resourceId = resourcesIds.getString(0);
    final String app = apps.getString(0);
    eb.request("explorer.resources.details", mapFrom(new ExplorerResourceDetailsQuery(resourceId, app, userInfos.getUserId())), e -> {
      if(e.succeeded()) {
        final ExplorerResourceDetails details = ((JsonObject) e.result().body()).mapTo(ExplorerResourceDetails.class);
        if(details.getParentId() == null) {
          log.debug("Resource {0}@{1} is already in root folder", duplicatedId, app);
        } else if (explorerPluginCommunication == null) {
          log.warn("Explorer plugin communication not available, duplicated resource {0}@{1} stays in root folder", duplicatedId, app);
        } else {
          log.debug("Sending a message to move duplicated resource {0}@{1} to right folder", duplicatedId, app);
          final ExplorerMessage message = ExplorerMessage.move(
              new IdAndVersion(duplicatedId, currentTimeMillis()), details.getParentId(),
              app, details.getResourceType(), details.getEntityType(),
            userInfos);
          explorerPluginCommunication.pushMessage(message)
            .onSuccess(ok -> log.debug("Successfully sent a message to move the newly duplicated resource"))
            .onFailure(th -> log.warn("An error occurred while sending a message to move the newly duplicated resource {0}@{1} to right folder", duplicatedId, app, th));
        }
      } else {
        log.error("An error occurred while fetching resource {0}@{1} details", resourceId, app, e.cause());
      }
    });
  }

  @Override
  public void onExportDone(final String exportId, String status, final String locale, final String host, final String app)
  {
    this.exportService.onExportDone(exportId, status, locale, host, app);
  }

  @Override
  public void imported(String importId, String app, JsonObject importRapport)
  {
    this.importService.imported(importId, app, importRapport);
  }
}
