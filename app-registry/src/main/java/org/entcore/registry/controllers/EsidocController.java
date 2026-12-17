package org.entcore.registry.controllers;

import fr.wseduc.bus.BusAddress;
import fr.wseduc.rs.Get;
import fr.wseduc.rs.Put;
import fr.wseduc.security.MfaProtected;
import fr.wseduc.security.ActionType;
import fr.wseduc.security.SecuredAction;
import fr.wseduc.webutils.http.BaseController;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.eventbus.Message;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.entcore.common.http.filter.AdmlOfStructure;
import org.entcore.common.http.filter.ResourceFilter;
import org.entcore.common.user.UserUtils;
import org.entcore.common.utils.StringUtils;
import org.entcore.registry.services.EsidocService;
import org.entcore.registry.services.impl.DefaultEsidocService;
import org.entcore.registry.util.EsidocUtils;
import org.vertx.java.core.http.RouteMatcher;

import java.util.Map;

import static fr.wseduc.webutils.request.RequestUtils.bodyToJson;

public class EsidocController extends BaseController {

    /** Event bus address receiving the directories to send to e-sidoc. */
    private static final String PUSH_DIRECTORY_ADDRESS = "wse.app.registry.esidoc.push";
    /** Placeholder of the portal URL replaced by the UAI of the structure. */
    private static final String UAI_PLACEHOLDER = "{uai}";

    private EsidocService esidocService;
    private String portalUrl;

    @Override
    public void init(Vertx vertx, JsonObject config, RouteMatcher rm,
                     Map<String, fr.wseduc.webutils.security.SecuredAction> securedActions) {
        super.init(vertx, config, rm, securedActions);
        this.esidocService = new DefaultEsidocService(vertx, config.getJsonObject("esidoc-config"));
        this.portalUrl = config.getJsonObject("esidoc-config").getString("portal-url");
    }

    /**
     * Loans of the connected user, displayed by the library widget of the homepage.
     * A student gets the detail of his own loans, a relative only gets the number of books borrowed by each child.
     * Any other profile gets no loan, as does a user unknown to e-sidoc.
     */
    @Get("/esidoc/loans")
    @SecuredAction(value = "", type = ActionType.AUTHENTICATED)
    public void getLoans(final HttpServerRequest request) {
        UserUtils.getAuthenticatedUserInfos(eb, request).onSuccess(user -> {
            final Future<JsonObject> loans;
            if ("Student".equals(user.getType())) {
                loans = esidocService.getLoans(user.getExternalId(), user.getUai())
                        .map(studentLoans -> loansResponse(studentLoans, new JsonArray()));
            } else if ("Relative".equals(user.getType())) {
                loans = esidocService.getChildrenLoansCount(user.getChildrenIds())
                        .map(childrenLoansCount -> loansResponse(new JsonArray(), childrenLoansCount));
            } else {
                loans = Future.succeededFuture(loansResponse(new JsonArray(), new JsonArray()));
            }
            loans.onSuccess(response -> renderJson(request, response))
                    .onFailure(err -> {
                        log.error("[e-sidoc] Failed to fetch the loans of user " + user.getUserId(), err);
                        renderJson(request, new JsonObject().put("error", "esidoc.loans.unavailable"), 502);
                    });
        });
    }

    /**
     * Opens the e-sidoc portal of the structure of the connected user, where e-sidoc logs him in through the CAS
     * of the ENT. The URL comes from the {@code portal-url} configuration, in which {@code {uai}} is replaced by the
     * UAI of the user's first structure that has one.
     */
    @Get("/esidoc/portal")
    @SecuredAction(value = "", type = ActionType.AUTHENTICATED)
    public void openPortal(final HttpServerRequest request) {
        UserUtils.getAuthenticatedUserInfos(eb, request).onSuccess(user -> {
            final String uai = user.getUai() == null ? null
                    : user.getUai().stream().filter(structureUai -> !StringUtils.isEmpty(structureUai)).findFirst().orElse(null);
            if (StringUtils.isEmpty(portalUrl) || uai == null) {
                notFound(request);
                return;
            }
            request.response().setStatusCode(302)
                    .putHeader("Location", portalUrl.replace(UAI_PLACEHOLDER, uai))
                    .end();
        });
    }

    /**
     * URL of the RSS feed of the books selection of a structure, set by its ADML: {@code {url}}, url being null when none is set.
     */
    @Get("/esidoc/structures/:structureId/selection-url")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(AdmlOfStructure.class)
    @MfaProtected()
    public void getSelectionUrl(final HttpServerRequest request) {
        final String structureId = request.params().get("structureId");
        esidocService.getSelectionUrl(structureId)
                .onSuccess(url -> renderJson(request, new JsonObject().put("url", url)))
                .onFailure(err -> {
                    log.error("[e-sidoc] Failed to read the selection URL of structure " + structureId, err);
                    renderError(request);
                });
    }

    /**
     * Sets the URL of the RSS feed of the books selection of a structure, from {@code {url}}. An empty url removes it.
     */
    @Put("/esidoc/structures/:structureId/selection-url")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(AdmlOfStructure.class)
    @MfaProtected()
    public void setSelectionUrl(final HttpServerRequest request) {
        final String structureId = request.params().get("structureId");
        bodyToJson(request, body -> {
            final String url = StringUtils.trimToNull(body.getString("url"));
            if (!EsidocUtils.isValidSelectionUrl(url)) {
                badRequest(request, "esidoc.selection.url.invalid");
                return;
            }
            esidocService.setSelectionUrl(structureId, url)
                    .onSuccess(v -> renderJson(request, new JsonObject().put("url", url)))
                    .onFailure(err -> {
                        log.error("[e-sidoc] Failed to set the selection URL of structure " + structureId, err);
                        renderError(request);
                    });
        });
    }

    /**
     * RSS feed of the books selection of the student's structure, relayed as is so that the widget reads it without
     * being blocked by the browser (CORS). Responds 204 when the user is not a student or when his structures have no feed.
     */
    @Get("/esidoc/selection")
    @SecuredAction(value = "", type = ActionType.AUTHENTICATED)
    public void getSelection(final HttpServerRequest request) {
        UserUtils.getAuthenticatedUserInfos(eb, request).onSuccess(user -> {
            if (!"Student".equals(user.getType())) {
                noContent(request);
                return;
            }
            esidocService.getSelection(user.getStructures())
                    .onSuccess(selection -> {
                        if (selection == null) {
                            noContent(request);
                            return;
                        }
                        request.response().putHeader("Content-Type", "application/xml; charset=utf-8").end(selection);
                    })
                    .onFailure(err -> {
                        log.error("[e-sidoc] Failed to fetch the books selection of user " + user.getUserId(), err);
                        renderJson(request, new JsonObject().put("error", "esidoc.selection.unavailable"), 502);
                    });
        });
    }

    /**
     * Sends the XML directory of a structure to e-sidoc, for the admin console (through the directory module).
     * Replies {@code {status: "ok", message: <e-sidoc text>}}, or {@code {status: "error", message: <i18n key>}}:
     * esidoc.push.rejected when e-sidoc refused the directory (4xx), esidoc.push.unavailable otherwise.
     */
    @BusAddress(PUSH_DIRECTORY_ADDRESS)
    public void pushDirectory(final Message<JsonObject> message) {
        final String uai = message.body().getString("uai");
        final String xml = message.body().getString("xml");
        if (StringUtils.isEmpty(uai) || StringUtils.isEmpty(xml)) {
            message.reply(new JsonObject().put("status", "error").put("message", "invalid.parameters"));
            return;
        }
        esidocService.pushDirectory(uai, xml).onComplete(ar -> {
            if (ar.succeeded() && ar.result().getInteger("status") / 100 == 2) {
                message.reply(new JsonObject().put("status", "ok").put("message", ar.result().getString("body")));
                return;
            }
            final String error;
            if (ar.succeeded()) {
                log.error("[e-sidoc] Directory of structure " + uai + " refused: " + ar.result().encode());
                error = ar.result().getInteger("status") / 100 == 4 ? "esidoc.push.rejected" : "esidoc.push.unavailable";
            } else {
                log.error("[e-sidoc] Failed to push the directory of structure " + uai, ar.cause());
                error = "esidoc.push.unavailable";
            }
            message.reply(new JsonObject().put("status", "error").put("message", error));
        });
    }

    private static JsonObject loansResponse(JsonArray loans, JsonArray children) {
        return new JsonObject().put("loans", loans).put("children", children);
    }
}
