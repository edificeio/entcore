package org.entcore.registry.controllers;

import fr.wseduc.rs.Get;
import fr.wseduc.rs.Put;
import fr.wseduc.security.ActionType;
import fr.wseduc.security.MfaProtected;
import fr.wseduc.security.SecuredAction;
import fr.wseduc.webutils.http.BaseController;
import fr.wseduc.webutils.http.Renders;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonObject;
import org.entcore.common.http.filter.ResourceFilter;
import org.entcore.common.user.UserInfos;
import org.entcore.common.user.UserUtils;
import org.entcore.registry.filters.SuperAdminFilter;
import org.entcore.registry.services.AvantagesWidgetService;
import org.entcore.registry.services.impl.DefaultAvantagesWidgetService;
import org.entcore.registry.services.impl.DefaultMongoWidgetExternalCacheService;
import org.entcore.registry.utils.AvantagesConfigValidator;
import org.vertx.java.core.http.RouteMatcher;

import java.util.Map;

import static fr.wseduc.webutils.request.RequestUtils.bodyToJson;

/**
 * Homepage "Mes avantages" widget: its configuration (link of the "see more"
 * action and benefits) is edited by the super admins, for the whole platform
 * or for one tenant (SaaS).
 */
public class AvantagesWidgetController extends BaseController {

    /** Name of the widget in the platform catalog (`user.widgets`). */
    public static final String WIDGET_NAME = "avantages-widget";
    /** Default lifetime of the tenant of a structure in the widgets cache, in seconds. */
    private static final int DEFAULT_TENANT_CACHE_TTL = 3600;

    private AvantagesWidgetService avantagesWidgetService;

    @Override
    public void init(Vertx vertx, JsonObject config, RouteMatcher rm,
                     Map<String, fr.wseduc.webutils.security.SecuredAction> securedActions) {
        super.init(vertx, config, rm, securedActions);
        final JsonObject widgetConfig = config.getJsonObject("avantages-widget-config", new JsonObject());
        this.avantagesWidgetService = new DefaultAvantagesWidgetService(
                new DefaultMongoWidgetExternalCacheService(),
                widgetConfig.getInteger("tenant-cache-ttl", DEFAULT_TENANT_CACHE_TTL));
    }

    /**
     * Configuration shown to the user: the one of their tenant, else the one of the
     * platform. Like the widgets cache, it is only given to users who have the widget.
     */
    @Get("/avantages/widget")
    @SecuredAction(value = "", type = ActionType.AUTHENTICATED)
    public void getWidget(final HttpServerRequest request) {
        UserUtils.getUserInfos(eb, request, user -> {
            if (user == null) {
                unauthorized(request);
                return;
            }
            if (!hasWidget(user)) {
                renderJson(request, new JsonObject().put("error", "widget.avantages.unauthorized"));
                return;
            }
            avantagesWidgetService.getConfigForUser(user, Renders.getHost(request))
                    .onSuccess(config -> renderJson(request, config))
                    .onFailure(err -> renderError(request, new JsonObject().put("error", "widget.avantages.failure")));
        });
    }

    @Get("/avantages/widget/config")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(SuperAdminFilter.class)
    @MfaProtected()
    public void getConfig(final HttpServerRequest request) {
        avantagesWidgetService.getConfig(request.params().get("tenantId"))
                .onSuccess(config -> renderJson(request, config))
                .onFailure(err -> renderError(request, new JsonObject().put("error", "widget.avantages.failure")));
    }

    @Put("/avantages/widget/config")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(SuperAdminFilter.class)
    @MfaProtected()
    public void saveConfig(final HttpServerRequest request) {
        UserUtils.getUserInfos(eb, request, user -> bodyToJson(request, body -> {
            final String error = AvantagesConfigValidator.validatePayload(body);
            if (error != null) {
                badRequest(request, error);
                return;
            }
            avantagesWidgetService.saveConfig(request.params().get("tenantId"), body, user)
                    .onSuccess(config -> renderJson(request, config))
                    .onFailure(err -> renderError(request, new JsonObject().put("error", "widget.avantages.failure")));
        }));
    }

    @Get("/avantages/widget/tenants")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(SuperAdminFilter.class)
    @MfaProtected()
    public void listTenants(final HttpServerRequest request) {
        avantagesWidgetService.listTenants()
                .onSuccess(tenants -> renderJson(request, tenants))
                .onFailure(err -> renderError(request, new JsonObject().put("error", "widget.avantages.failure")));
    }

    private static boolean hasWidget(UserInfos user) {
        return user.getWidgets() != null && user.getWidgets().stream()
                .anyMatch(widget -> WIDGET_NAME.equals(widget.getName()));
    }
}
