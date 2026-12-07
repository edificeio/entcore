package org.entcore.archive.services.impl;

import fr.wseduc.webutils.Either;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.Async;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import org.entcore.archive.services.ExportService;
import org.entcore.archive.services.ImportService;
import org.entcore.common.http.request.JsonHttpServerRequest;
import org.entcore.common.user.UserInfos;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(VertxUnitRunner.class)
public class DefaultDuplicationServiceTest {

  private static final String EXPORT_ID = "1700000000000_0a1b2c3d-0000-4000-8000-000000000001";
  private static final String EXPORT_ADDRESS = "export." + EXPORT_ID;
  private static final String IMPORT_ADDRESS = "import." + EXPORT_ID;

  private Vertx vertx;
  private FakeExportService exportService;
  private FakeImportService importService;

  @Before
  public void setUp() {
    vertx = Vertx.vertx();
    exportService = new FakeExportService();
    importService = new FakeImportService();
  }

  @After
  public void tearDown(TestContext context) {
    vertx.close(context.asyncAssertSuccess());
  }

  private DefaultDuplicationService service(long timeout) {
    return new DefaultDuplicationService(vertx, new JsonObject().put("duplicate-timeout", timeout),
      System.getProperty("java.io.tmpdir"), exportService, importService);
  }

  private void duplicate(DefaultDuplicationService service, Handler<Either<String, String>> handler) {
    final HttpServerRequest request = new JsonHttpServerRequest(new JsonObject()
      .put("headers", new JsonObject().put("Accept-Language", "fr").put("Host", "localhost")));
    final UserInfos user = new UserInfos();
    user.setUserId("0a1b2c3d-0000-4000-8000-000000000001");
    service.duplicateSingleResource(user, request, new JsonArray().add("scrapbook"), new JsonArray().add("old-id"),
      new JsonObject(), handler);
  }

  private static JsonObject report(String newId) {
    return new JsonObject().put("scrapbook", new JsonObject()
      .put("mainResourceName", "scrapbook")
      .put("resourcesIdsMap", new JsonObject().put("scrapbook", new JsonObject().put("old-id", newId))));
  }

  @Test
  public void succeedsWithDuplicatedId(TestContext context) {
    final Async async = context.async();
    importService.onLaunch = () -> vertx.eventBus().request(IMPORT_ADDRESS,
      new JsonObject().put("status", "ok").put("result", report("new-id")));
    vertx.runOnContext(v -> {
      duplicate(service(5_000L), result -> {
        context.assertTrue(result.isRight());
        context.assertEquals("new-id", result.right().getValue());
        context.assertEquals(1, exportService.deleteExportCalls.get());
        context.assertEquals(0, importService.deleteArchiveCalls.get());
        async.complete();
      });
      vertx.eventBus().request(EXPORT_ADDRESS, new JsonObject().put("status", "ok"));
    });
  }

  @Test
  public void failsAndCleansUpWhenExportFailed(TestContext context) {
    final Async async = context.async();
    vertx.runOnContext(v -> {
      duplicate(service(5_000L), result -> {
        context.assertEquals("export.error", result.left().getValue());
        context.assertEquals(1, exportService.deleteExportCalls.get());
        context.assertEquals(1, importService.deleteArchiveCalls.get());
        context.assertEquals(0, importService.launchCalls.get());
        async.complete();
      });
      vertx.eventBus().request(EXPORT_ADDRESS, new JsonObject().put("status", "error").put("message", "export.error"));
    });
  }

  @Test
  public void failsWhenImportStatusIsError(TestContext context) {
    assertImportFailure(context, new JsonObject().put("status", "error"));
  }

  @Test
  public void failsWhenReportIsEmpty(TestContext context) {
    assertImportFailure(context, new JsonObject().put("status", "ok").put("result", new JsonObject()));
  }

  @Test
  public void failsWhenAppReportedAnError(TestContext context) {
    assertImportFailure(context, new JsonObject().put("status", "ok")
      .put("result", new JsonObject().put("scrapbook", new JsonObject().put("status", "error"))));
  }

  @Test
  public void failsWhenReportIsMalformed(TestContext context) {
    assertImportFailure(context, new JsonObject().put("status", "ok").put("result", "not-an-object"));
  }

  private void assertImportFailure(TestContext context, JsonObject importMessage) {
    final Async async = context.async();
    final Async replied = context.async();
    importService.onLaunch = () -> vertx.eventBus().request(IMPORT_ADDRESS, importMessage)
      .onComplete(context.asyncAssertSuccess(r -> replied.complete()));
    vertx.runOnContext(v -> {
      duplicate(service(5_000L), result -> {
        context.assertEquals("duplicate.error", result.left().getValue());
        context.assertEquals(1, exportService.deleteExportCalls.get());
        context.assertEquals(1, importService.deleteArchiveCalls.get());
        async.complete();
      });
      vertx.eventBus().request(EXPORT_ADDRESS, new JsonObject().put("status", "ok"));
    });
  }

  @Test
  public void timesOutOnceAndIgnoresLateReport(TestContext context) {
    final Async async = context.async();
    final AtomicInteger calls = new AtomicInteger();
    vertx.runOnContext(v -> {
      duplicate(service(200L), result -> {
        calls.incrementAndGet();
        context.assertEquals("duplicate.timeout", result.left().getValue());
        context.assertEquals(1, exportService.deleteExportCalls.get());
        context.assertEquals(1, importService.deleteArchiveCalls.get());
        // Rapport tardif : plus de consumer, le handler n'est pas rappelé
        vertx.eventBus().request(IMPORT_ADDRESS, new JsonObject().put("status", "ok").put("result", report("late")))
          .onComplete(late -> {
            context.assertTrue(late.failed());
            vertx.setTimer(100L, t -> {
              context.assertEquals(1, calls.get());
              async.complete();
            });
          });
      });
    });
  }

  @Test
  public void answersOnlyOnceOnDuplicateImportReports(TestContext context) {
    final Async async = context.async();
    final AtomicInteger calls = new AtomicInteger();
    importService.onLaunch = () -> {
      final JsonObject ok = new JsonObject().put("status", "ok").put("result", report("new-id"));
      vertx.eventBus().send(IMPORT_ADDRESS, ok);
      vertx.eventBus().send(IMPORT_ADDRESS, ok);
    };
    vertx.runOnContext(v -> {
      duplicate(service(5_000L), result -> calls.incrementAndGet());
      vertx.eventBus().request(EXPORT_ADDRESS, new JsonObject().put("status", "ok"));
      vertx.setTimer(300L, t -> {
        context.assertEquals(1, calls.get());
        async.complete();
      });
    });
  }

  private static class FakeExportService implements ExportService {
    final AtomicInteger deleteExportCalls = new AtomicInteger();

    @Override
    public void export(UserInfos user, String locale, JsonArray apps, JsonArray resourcesIds, boolean exportDocuments,
                       boolean exportSharedResources, HttpServerRequest request, Handler<Either<String, String>> handler) {
      handler.handle(new Either.Right<>(EXPORT_ID));
    }

    @Override public void deleteExport(String exportId) { deleteExportCalls.incrementAndGet(); }
    @Override public String getExportBusAddress(String exportId) { return "export." + exportId; }
    @Override public void userExportExists(UserInfos user, Handler<Boolean> handler) { handler.handle(false); }
    @Override public void userExportId(UserInfos user, Handler<String> handler) { handler.handle(null); }
    @Override public Future<Boolean> userExportExists(String exportId) { return Future.succeededFuture(false); }
    @Override public void waitingExport(String exportId, Handler<Boolean> handler) { handler.handle(false); }
    @Override public void exportPath(String exportId, Handler<Either<String, String>> handler) { handler.handle(new Either.Right<>(null)); }
    @Override public void onExportDone(String exportId, String status, String locale, String host, String app) { }
    @Override public Future<Void> setDownloadInProgress(String exportId) { return Future.succeededFuture(); }
    @Override public Future<Boolean> downloadIsInProgress(String exportId) { return Future.succeededFuture(false); }
    @Override public void clearUserExport(String string) { }
    @Override public Future<Map<String, Long>> getUserExportInProgress() { return Future.succeededFuture(); }
    @Override public Future<Void> removeUserExportInProgress(String key) { return Future.succeededFuture(); }
  }

  private static class FakeImportService implements ImportService {
    final AtomicInteger deleteArchiveCalls = new AtomicInteger();
    final AtomicInteger launchCalls = new AtomicInteger();
    final List<String> launched = new ArrayList<>();
    Runnable onLaunch = () -> { };

    @Override
    public void copyArchive(String archivePath, Handler<Either<String, String>> handler) {
      handler.handle(new Either.Right<>(archivePath));
    }

    @Override
    public void analyzeArchive(UserInfos user, String importId, String locale, JsonObject config,
                               Handler<Either<String, JsonObject>> handler) {
      handler.handle(new Either.Right<>(new JsonObject().put("importId", importId)
        .put("apps", new JsonObject().put("scrapbook", new JsonObject().put("folder", "Scrapbook").put("size", 0L)))));
    }

    @Override
    public void launchImport(String userId, String userLogin, String userName, String importId, String locale,
                             String host, JsonObject apps) {
      launchCalls.incrementAndGet();
      launched.add(importId);
      onLaunch.run();
    }

    @Override public void deleteArchive(String importId) { deleteArchiveCalls.incrementAndGet(); }
    @Override public String getImportBusAddress(String exportId) { return "import." + exportId; }
    @Override public void uploadArchive(HttpServerRequest request, UserInfos user, Handler<Either<String, String>> handler) { }
    @Override public void importFromFile(String fileName, String userId, String userLogin, String userName, String locale, String host, JsonObject archiveConfig) { }
    @Override public void imported(String importId, String app, JsonObject importRapport) { }
    @Override public Future<Boolean> isUserAlreadyImporting(String userId) { return Future.succeededFuture(false); }
    @Override public void clear() { }
  }
}
