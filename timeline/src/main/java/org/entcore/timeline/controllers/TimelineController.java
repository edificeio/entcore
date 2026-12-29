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

package org.entcore.timeline.controllers;

import fr.wseduc.bus.BusAddress;
import fr.wseduc.rs.Delete;
import fr.wseduc.rs.Get;
import fr.wseduc.rs.Post;
import fr.wseduc.rs.Put;
import fr.wseduc.security.ActionType;
import fr.wseduc.security.MfaProtected;
import fr.wseduc.security.SecuredAction;
import fr.wseduc.webutils.Either;
import fr.wseduc.webutils.I18n;
import fr.wseduc.webutils.Utils;
import fr.wseduc.webutils.collections.TTLSet;
import fr.wseduc.webutils.http.BaseController;
import fr.wseduc.webutils.http.Renders;
import fr.wseduc.webutils.request.RequestUtils;
import fr.wseduc.webutils.security.SecureHttpServerRequest;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.eventbus.Message;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.impl.logging.Logger;
import io.vertx.core.impl.logging.LoggerFactory;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.entcore.common.cache.CacheService;
import org.entcore.common.events.EventHelper;
import org.entcore.common.events.EventStore;
import org.entcore.common.events.EventStoreFactory;
import org.entcore.common.http.filter.*;
import org.entcore.common.http.request.JsonHttpServerRequest;
import org.entcore.common.mute.MuteHelper;
import org.entcore.common.notification.NotificationUtils;
import org.entcore.common.notification.TimelineHelper;
import org.entcore.common.notification.TimelineNotificationsLoader;
import org.entcore.common.user.PreferenceHelper;
import org.entcore.common.user.UserInfos;
import org.entcore.common.user.UserUtils;
import org.entcore.timeline.Timeline;
import org.entcore.timeline.controllers.helper.NotificationHelper;
import org.entcore.timeline.events.*;
import org.entcore.timeline.events.TimelineEventStore.AdminAction;
import org.entcore.timeline.services.TimelineConfigService;
import org.entcore.timeline.services.TimelineMailerService;
import org.entcore.timeline.util.EleaNotificationAdapter;
import org.entcore.timeline.util.EleaNotificationAdapter.EleaError;
import org.vertx.java.core.http.RouteMatcher;

import java.io.StringReader;
import java.io.Writer;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static fr.wseduc.webutils.Utils.isEmpty;
import static java.util.Collections.emptySet;
import static org.entcore.common.http.response.DefaultResponseHandler.arrayResponseHandler;
import static org.entcore.common.http.response.DefaultResponseHandler.defaultResponseHandler;

public class TimelineController extends BaseController {

	private static final long IMMEDIATE_NOTIF_DELAY_BY_CHUNK = 30000L;
	private static final String TIMELINE_BETA_RIGHT = "org.entcore.timeline|betaActivation";
	private static final Logger log = LoggerFactory.getLogger(TimelineController.class);

	private TimelineEventStore store;
	private TimelineConfigService configService;
	private TimelineMailerService mailerService;
	private PreferenceHelper preferenceService;

	private Map<String, String> registeredNotifications;
	private Map<String, String> eventsI18n;
	private HashMap<String, JsonObject> lazyEventsI18n;
	private Set<String> antiFlood;

	//Declaring a TimelineHelper ensures the loading of the i18n/timeline folder.
	private TimelineHelper timelineHelper;
	private MuteHelper muteHelper;
	private JsonArray eventTypes; // cache to improve perfs
	private boolean refreshTypesCache;
	private NotificationHelper notificationHelper;
	protected I18n i18n = I18n.getInstance();

	// TEMPORARY to handle both timeline and timeline2 view
	private String defaultSkin;
	private Map<String, String> hostSkin;
	private JsonObject skinLevels;

	private EventHelper eventHelper;

	private final Map<String, Object> serverMap;

	public TimelineController(Map<String, Object> serverMap) {
		this.serverMap = serverMap;
	}

	public Future<Void> initAsync(Vertx vertx, JsonObject config, RouteMatcher rm,
			Map<String, fr.wseduc.webutils.security.SecuredAction> securedActions) {
		super.init(vertx, config, rm, securedActions);
		store = new DefaultTimelineEventStore();
		final Integer maxRecipientLength = config.getInteger("maxRecipientLength");
		if(config.getBoolean("isolate-mobile", false)){
			store = new MobileTimelineEventStore(store);
		}
		if(maxRecipientLength != null){
			store = new SplitTimelineEventStore(store, maxRecipientLength);
		}
		timelineHelper = new TimelineHelper(vertx, eb, config);
		muteHelper = new MuteHelper(vertx);
		antiFlood = new TTLSet<>(config.getLong("antiFloodDelay", 3000l),
				vertx, config.getLong("antiFloodClear", 3600 * 1000l));
		refreshTypesCache = config.getBoolean("refreshTypesCache", false);
    	Future<Void> future = Future.succeededFuture();
		if(config.getBoolean("cache", false)){
		  final Promise<Void> promise = Promise.promise();
		  CacheService.create(vertx, config).onSuccess(cacheService -> {
			final Integer cacheLen = config.getInteger("cache-size", PAGELIMIT);
			store = new CachedTimelineEventStore(store, cacheService, cacheLen, configService, registeredNotifications);
		  }).onFailure(promise::fail);
		  future = promise.future();
		}

		// TEMPORARY to handle both timeline and timeline2 view
		this.defaultSkin = config.getString("skin", "raw");
		this.hostSkin = new HashMap<>();
		JsonObject skins = (JsonObject) serverMap.get("skins");
		for (final String domain: skins.fieldNames()) {
			this.hostSkin.put(domain, skins.getString(domain));
		}
		this.skinLevels = (JsonObject) serverMap.get("skin-levels");

		final EventStore eventStore = EventStoreFactory.getFactory().getEventStore(Timeline.class.getSimpleName());
		this.eventHelper =  new EventHelper(eventStore);
    	return future;
	}

	/* Override i18n to use additional timeline translations and nested templates */
	@Override
	protected void setLambdaTemplateRequest(final HttpServerRequest request) {
		super.setLambdaTemplateRequest(request);
		TimelineLambda.setLambdaTemplateRequest(request, this.templateProcessor, eventsI18n, lazyEventsI18n);
	}

	private boolean isLightmode(){
		final JsonObject publicConf =  config.getJsonObject("publicConf", new JsonObject());
		return publicConf.getBoolean("lightmode", false);
	}

	private JsonObject lightModeResult(HttpServerRequest request){
		final JsonObject publicConf =  config.getJsonObject("publicConf", new JsonObject());
		final String messageKey = publicConf.getString("lightmodeI18Key", "lightmode.timeline.notifications.html");
		final JsonArray list = new JsonArray();
		final JsonObject res = new JsonObject();
		final JsonObject first = new JsonObject();
		final String msg = I18n.getInstance().translate(messageKey, getHost(request), I18n.acceptLanguage(request));
		first.put("date", new JsonObject().put("$date", System.currentTimeMillis()));
		first.put("event-type", "");
		first.put("message", msg);
		first.put("preview", new JsonObject().put("text", msg).put("images", new JsonArray()));
		first.put("params", new JsonObject());
		first.put("recipients", new JsonArray());
		first.put("type", "");
		first.put("_id", System.currentTimeMillis()+"");
		list.add(first);
		res.put("results", list );
		res.put("number", 1);
		return res;
	}

	@Get("/timeline")
	@SecuredAction(value = "timeline.view", type = ActionType.AUTHENTICATED)
	public void view(HttpServerRequest request) {
		eventHelper.onAccess(request);
		// =================
		// /!\ TEMPORARY /!\
		// =================
		// handle both new and old timeline app depending on user theme
		// if 2D then new timeline else default timeline
		if (this.skinLevels == null) {
			renderView(request, new JsonObject().put("lightMode", isLightmode()).put("cache", config.getBoolean("cache", false)));
			return;
		}

		UserUtils.getTheme(eb, request, this.hostSkin, userTheme -> {
			if (isEmpty(userTheme)) {
				renderView(request, new JsonObject().put("lightMode", isLightmode()).put("cache", config.getBoolean("cache", false)));
				return;
			}

			JsonArray userSkinLevels = this.skinLevels.getJsonArray(userTheme);
			if (userSkinLevels != null && userSkinLevels.contains("2d")) {
				renderTimeline2dOrBeta(request);
			} else {
				renderView(request, new JsonObject().put("lightMode", isLightmode()).put("cache", config.getBoolean("cache", false)));
			}
		});
	}

	/**
	 * TODO #IMPULS-6352 Supprimer le bandeau + bouton de switch beta.
	 * Endpoint to create the workflow right to show beta switch on timeline front
	 * @param request
	 */
	@Get("/beta-right")
	@SecuredAction(value = "timeline.beta", right = TIMELINE_BETA_RIGHT)
	public void beta(HttpServerRequest request) {
		Renders.ok(request);
	}

	private void renderTimeline2dOrBeta(HttpServerRequest request) {
		UserUtils.getUserInfos(eb, request, user -> {
			preferenceService.getPreferences(request)
					.onSuccess(preferences -> {
						String host = getHost(request);
						JsonArray specificHomepagesHost = config.getJsonArray("specific-homepages-host");
						if(specificHomepagesHost != null && !specificHomepagesHost.isEmpty() && host != null && !host.isEmpty() && specificHomepagesHost.contains(host)) {
							renderView(request, new JsonObject().put("lightMode", isLightmode()).put("cache", config.getBoolean("cache", false)), "homepage-crna.html", null);
						}
						else if (preferences.getHomePage() == null || preferences.getHomePage().isBetaEnabled()) {
							// New homepage by default (betaEnabled undefined) ; only an explicit betaEnabled=false serves the legacy timeline
							renderView(request, new JsonObject().put("lightMode", isLightmode()).put("cache", config.getBoolean("cache", false)), "homepage.html", null);
						} else {
							renderView(request, new JsonObject().put("lightMode", isLightmode()).put("cache", config.getBoolean("cache", false)), "timeline2.html", null);
						}
					}).onFailure( e -> {
						log.error("Error while retreiving user preferences", e);
						renderView(request, new JsonObject().put("lightMode", isLightmode()).put("cache", config.getBoolean("cache", false)), "homepage.html", null);
					});
		});
	}

	@Get("/timeline2")
	@SecuredAction(value = "timeline.view", type = ActionType.AUTHENTICATED)
	public void view2(HttpServerRequest request) {
		final boolean cache = config.getBoolean("cache", false);
		renderTimeline2dOrBeta(request);
		eventHelper.onAccess(request);
	}

	@Get("/preferencesView")
	@SecuredAction(value = "timeline.preferencesView", type = ActionType.AUTHENTICATED)
	public void preferencesView(HttpServerRequest request) {
		renderView(request);
	}

	@Get("/historyView")
	@SecuredAction(value = "timeline.historyView")
	public void historyView(HttpServerRequest request) {
		final JsonObject publicConf =  config.getJsonObject("publicConf", new JsonObject());
		renderView(request, new JsonObject().put("lightMode",isLightmode()));
	}

	@Get("/i18nNotifications")
	@SecuredAction(value = "timeline.i18n", type = ActionType.AUTHENTICATED)
	public void i18n(HttpServerRequest request) {
		String language = Utils.getOrElse(
				I18n.acceptLanguage(request), "fr", false);
		language = I18n.getLocale(language).getLanguage();
		if (!eventsI18n.containsKey(language)) {
			language = "fr";
		}
		final JsonObject i18Notif = TimelineLambda.getTimelineI18n(language, eventsI18n, lazyEventsI18n).copy();
		if("true".equals(request.params().get("mergeall"))){
			final JsonObject original = this.i18n.load(request);
			renderJson(request, i18Notif.mergeIn(original));
		}else{
			renderJson(request, i18Notif);
		}
	}

	@Get("/registeredNotifications")
	@SecuredAction(value = "", type = ActionType.AUTHENTICATED)
	public void registeredNotifications(HttpServerRequest request) {
		JsonArray reply = new JsonArray();
		for (String key : registeredNotifications.keySet()) {
			JsonObject notif = new JsonObject(registeredNotifications.get(key))
					.put("key", key);
			notif.remove("template");
			reply.add(notif);
		}
		renderJson(request, reply);
	}

	@Get("/calendar")
	@SecuredAction(value = "timeline.calendar", type = ActionType.AUTHENTICATED)
	public void calendar(HttpServerRequest request) {
		renderView(request);
	}

	@Get("/lastNotifications")
	@SecuredAction(value = "timeline.events", type = ActionType.AUTHENTICATED)
	public void lastEvents(final HttpServerRequest request) {
		if(isLightmode()){
			renderJson(request, lightModeResult(request));
			return;
		}
		final boolean mine = request.params().contains("mine");
		final boolean both = request.params().contains("both");
		final String version = RequestUtils.acceptVersion(request);
		final boolean receivedOnly = "3.0".equals(version) && request.params().contains("receivedOnly");

		UserUtils.getUserInfos(eb, request, user -> {
            if (user != null) {
                getExternalNotifications(notifs -> {
                    if (notifs.isLeft()) {
                        badRequest(request, notifs.left().getValue());
                        return;
                    }

                    String page = request.params().get("page");
                    List<String> types = request.params().getAll("type");
                    int offset = 0;
                    try {
                        offset = PAGELIMIT * Integer.parseInt(page);
                    } catch (NumberFormatException e) {}

                    store.get(user, types, offset, PAGELIMIT, notifs.right().getValue(), mine, both, receivedOnly, version, res -> {
                        if (res != null && "ok".equals(res.getString("status"))) {
                            if ("2.0".equals(version)) {
                                renderJson(request, res);
                                return;
                            }
                            JsonArray results = res.getJsonArray("results", new JsonArray());
                            final JsonArray compiledResults = new JsonArray();

                            final AtomicInteger countdown = new AtomicInteger(results.size());
                            final Handler<Void> endHandler = new Handler<Void>() {
                                public void handle(Void v) {
                                    if (countdown.decrementAndGet() <= 0) {
                                        res.put("results", compiledResults);
                                        renderJson(request, res);
                                    }
                                }
                            };
                            if (results.size() == 0)
                                endHandler.handle(null);

                            for (Object notifObj : results) {
                                if (!(notifObj instanceof JsonObject)) continue;
                                final JsonObject notif = (JsonObject) notifObj;
                                if (!Utils.getOrElse(notif.getString("message"), "").isEmpty()) {
                                    compiledResults.add(notif);
                                    endHandler.handle(null);
                                    continue;
                                }

                                String key = notif.getString("type", "").toLowerCase()
                                    + "."
                                    + notif.getString("event-type", "").toLowerCase();

                                String stringifiedRegisteredNotif = registeredNotifications.get(key);
                                if (stringifiedRegisteredNotif == null) {
                                    log.error("Failed to retrieve registered from the shared map notification with key : " + key);
                                    endHandler.handle(null);
                                    continue;
                                }
                                JsonObject registeredNotif = new JsonObject(stringifiedRegisteredNotif);

                                StringReader reader = new StringReader(registeredNotif.getString("template", ""));
                                processTemplate(request,notif.getJsonObject("params",new JsonObject()),key, reader, new Handler<Writer>() {
                                    public void handle(Writer writer) {
                                        notif.put("message", writer.toString());
                                        compiledResults.add(notif);
                                        endHandler.handle(null);
                                    }
                                });
                            }
                        } else {
                            renderError(request, res);
                        }
                    });
                });

            } else {
                unauthorized(request);
            }
        });
	}

	@Get("/notifications/since")
	@SecuredAction(value = "", type = ActionType.AUTHENTICATED)
	public void notificationsSince(final HttpServerRequest request) {
		final String date = request.params().get("date");
		final Date since;
		try {
			since = Date.from(OffsetDateTime.parse(date == null ? "" : date).toInstant());
		} catch (DateTimeParseException e) {
			badRequest(request, "timeline.invalid.date");
			return;
		}
		UserUtils.getUserInfos(eb, request, user -> {
			if (user == null) {
				unauthorized(request);
				return;
			}
			getExternalNotifications(notifs -> {
				if (notifs.isLeft()) {
					badRequest(request, notifs.left().getValue());
					return;
				}
				store.listReceivedSince(user, since, notifs.right().getValue(), res -> {
					if (res != null && "ok".equals(res.getString("status"))) {
						renderJson(request, res);
					} else {
						renderError(request, res);
					}
				});
			});
		});
	}

	@Get("/types")
	@SecuredAction(value = "timeline.auth", type = ActionType.AUTHENTICATED)
	public void listTypes(final HttpServerRequest request) {
		if (eventTypes != null && !eventTypes.isEmpty()) {
			renderJson(request, eventTypes);
		} else {
			store.listTypes(new Handler<JsonArray>() {

				@Override
				public void handle(JsonArray res) {
					renderJson(request, res);
					eventTypes = res;
				}
			});
		}
	}

	@Post("/publish")
	@SecuredAction("timeline.publish")
	public void publish(final HttpServerRequest request) {
		RequestUtils.bodyToJson(request, pathPrefix + "publish",
				new Handler<JsonObject>() {
					@Override
					public void handle(JsonObject json) {
						store.add(json, new Handler<JsonObject>() {
							@Override
							public void handle(JsonObject res) {
								if ("ok".equals(res.getString("status"))) {
									created(request);
								} else {
									badRequest(request,
											res.getString("message"));
								}
							}
						});
					}
				});
	}

	@Get("/admin-console")
	@SecuredAction(value = "", type = ActionType.RESOURCE)
	@ResourceFilter(SuperAdminFilter.class)
	@MfaProtected()
	public void adminPage(final HttpServerRequest request) {
		renderView(request);
	}

	@Get("/admin-history")
	@SecuredAction(value = "", type = ActionType.RESOURCE)
	@ResourceFilter(AdminFilter.class)
	@MfaProtected()
	public void adminHistory(final HttpServerRequest request) {
		renderView(request);
	}

	@Get("/config")
	@SecuredAction(type = ActionType.AUTHENTICATED, value = "")
	public void getConfig(final HttpServerRequest request) {
		configService.list(arrayResponseHandler(request));
	}

	@Put("/config")
	@SecuredAction(type = ActionType.RESOURCE, value = "")
	@ResourceFilter(SuperAdminFilter.class)
	@MfaProtected()
	public void updateConfig(final HttpServerRequest request) {
		RequestUtils.bodyToJson(request, new Handler<JsonObject>() {
			public void handle(JsonObject data) {
				configService.upsert(data, defaultResponseHandler(request));
			}
		});
	}

	@Get("/notifications-defaults")
	@SecuredAction("timeline.external.notifications")
	public void mixinConfig(final HttpServerRequest request){
		configService.list(new Handler<Either<String,JsonArray>>() {
			public void handle(Either<String, JsonArray> event) {
				if(event.isLeft()){
					badRequest(request);
					return;
				}
				JsonArray admcDefaults = event.right().getValue();
				JsonArray reply = new JsonArray();

				for (String key : registeredNotifications.keySet()) {
					JsonObject notif = new JsonObject(registeredNotifications.get(key)).put("key", key);
					notif.remove("template");
					for(Object admcDefaultObj : admcDefaults){
						JsonObject admcDefault = (JsonObject) admcDefaultObj;
						if(admcDefault.getString("key", "").equals(key)){
							notif.mergeIn(admcDefault);
							notif.remove("_id");
							break;
						}
					}
					reply.add(notif);
				}
				renderJson(request, reply);
			}
		});

	}

	@Get("/performDailyMailing")
	@SecuredAction(type = ActionType.RESOURCE, value = "")
	@ResourceFilter(SuperAdminFilter.class)
	@MfaProtected()
	public void performDailyMailing(final HttpServerRequest request) {
		if(request.params().contains("forday")){
			try{
				final LocalDate ldate = LocalDate.parse(request.params().get("forday"));
				final Date date = Date.from(ldate.atStartOfDay(ZoneOffset.UTC).toInstant());
				mailerService.sendDailyMails(date, 0, defaultResponseHandler(request));
			} catch (Exception e) {
				renderError(request, new JsonObject().put("message", e.getMessage()));
			}
		}else{
			mailerService.sendDailyMails(0, defaultResponseHandler(request));
		}
	}

	@Get("/performWeeklyMailing")
	@SecuredAction(type = ActionType.RESOURCE, value = "")
	@ResourceFilter(SuperAdminFilter.class)
	@MfaProtected()
	public void performWeeklyMailing(final HttpServerRequest request) {
		if(request.params().contains("forday")){
			try{
				final LocalDate ldate = LocalDate.parse(request.params().get("forday"));
				final Date date = Date.from(ldate.atStartOfDay(ZoneOffset.UTC).toInstant());
				mailerService.sendWeeklyMails(date, 0, defaultResponseHandler(request));
			}catch(Exception e){
				renderError(request, new JsonObject().put("message", e.getMessage()));
			}
		}else{
			mailerService.sendWeeklyMails(0, defaultResponseHandler(request));
		}
	}

	@Get("/allowLanguages")
	@SecuredAction("timeline.allowLanguages")
	public void allowLanguages(final HttpServerRequest request) {
		// This route is used to create allowLanguages Workflow right, nothing to do
		return;
	}

	@Delete("/:id")
	@SecuredAction("timeline.delete.own.notification")
	public void deleteNotification(final HttpServerRequest request) {
		final String id = request.params().get("id");
		UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {
			public void handle(final UserInfos user) {
				if(user == null){
					unauthorized(request);
					return;
				}
				store.delete(id, user.getUserId(), defaultResponseHandler(request));
			}
		});
	}

	@Put("/:id")
	@SecuredAction("timeline.discard.notification")
	public void discardNotification(final HttpServerRequest request) {
		final String id = request.params().get("id");
		UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {
			public void handle(final UserInfos user) {
				if(user == null){
					unauthorized(request);
					return;
				}
				store.discard(id, user.getUserId(), defaultResponseHandler(request));
			}
		});
	}

	@Put("/:id/report")
	@SecuredAction("timeline.report.notification")
	public void reportNotification(final HttpServerRequest request) {
		final String id = request.params().get("id");
		UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {
			public void handle(final UserInfos user) {
				if(user == null){
					unauthorized(request);
					return;
				}
				store.report(id, user, new Handler<Either<String,JsonObject>>() {
					public void handle(Either<String, JsonObject> event) {
						defaultResponseHandler(request).handle(event);

						if(event.isLeft() || event.right().getValue().getInteger("number", 0) == 0) {
							return;
						}

						final List<String> structureIds = user.getStructures();
						final JsonObject params = new JsonObject()
							.put("username", user.getUsername())
							.put("uri", "/userbook/annuaire#" + user.getUserId() + "#" + user.getType());

						final AtomicInteger countdown = new AtomicInteger(structureIds.size());
						final Set<String> recipientsSet = new HashSet<>();
						final Handler<Void> finalHandler = new Handler<Void>() {
							public void handle(Void v) {
								if(countdown.decrementAndGet() == 0){
									ArrayList<String> recipients = new ArrayList<>();
									recipients.addAll(recipientsSet);
									timelineHelper.notifyTimeline(
											request,
											"timeline.notify-report",
											null,
											recipients,
											id,
											params);
								}
							}
						};

						for(final String structureId : structureIds){
							JsonObject message = new JsonObject()
								.put("action", "list-adml")
								.put("structureId", structureId);

							eb.request("directory", message, result -> {
								if (result.succeeded()) {
									JsonArray users = (JsonArray) result.result().body();
									for (Object userObj : users) {
										JsonObject user = (JsonObject) userObj;
										recipientsSet.add(user.getString("id"));
									}
								} else {
									log.error("Error list adml", result.cause());
								}
								finalHandler.handle(null);
							});
						}
					}
				});
			}
		});
	}

	final int PAGELIMIT = 25;

	@Get("/reported")
	@SecuredAction(type = ActionType.RESOURCE, value = "")
	@ResourceFilter(AdmlOfStructures.class)
	@MfaProtected()
	public void listReportedNotifications(final HttpServerRequest request) {
		final String structure = request.params().get("structure");
		final boolean pending = Boolean.parseBoolean(request.params().get("pending"));
		int page = 0;
		if(request.params().contains("page")){
			try {
				page = Integer.parseInt(request.params().get("page"));
			} catch(NumberFormatException e) {
				//silent
			}
		}
		store.listReported(structure, pending, PAGELIMIT*page, PAGELIMIT, new Handler<Either<String,JsonArray>>() {
			public void handle(Either<String, JsonArray> event) {
				if(event.isLeft()){
					renderError(request);
					return;
				}

				final JsonArray results = event.right().getValue();
				final JsonArray compiledResults = new JsonArray();

				final AtomicInteger countdown = new AtomicInteger(results.size());
				final Handler<Void> endHandler = new Handler<Void>() {
					public void handle(Void v) {
						if (countdown.decrementAndGet() <= 0) {
							renderJson(request, compiledResults);
						}
					}
				};
				if (results.size() == 0)
					endHandler.handle(null);

				for (Object notifObj : results) {
					final JsonObject notif = (JsonObject) notifObj;
					if (!notif.getString("message", "").isEmpty()) {
						compiledResults.add(notif);
						endHandler.handle(null);
						continue;
					}

					String key = notif.getString("type", "").toLowerCase()
							+ "."
							+ notif.getString("event-type", "").toLowerCase();

					String stringifiedRegisteredNotif = registeredNotifications.get(key);
					if (stringifiedRegisteredNotif == null) {
						log.error("Failed to retrieve registered from the shared map notification with key : " + key);
						endHandler.handle(null);
						continue;
					}
					JsonObject registeredNotif = new JsonObject(stringifiedRegisteredNotif);

					StringReader reader = new StringReader(registeredNotif.getString("template", ""));
					processTemplate(request,notif.getJsonObject("params",new JsonObject()),key, reader, new Handler<Writer>() {
						public void handle(Writer writer) {
							notif.put("message", writer.toString());
							compiledResults.add(notif);
							endHandler.handle(null);
						}
					});
				}
			}
		});
	}

	@Put("/:id/action/keep")
	@SecuredAction(type = ActionType.RESOURCE, value = "")
	@ResourceFilter(AdmlOfStructures.class)
	@MfaProtected()
	public void adminKeepAction(final HttpServerRequest request) {
		final String id = request.params().get("id");
		final String structureId = request.params().get("structure");
		UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {
			public void handle(UserInfos user) {
				if(user == null){
					unauthorized(request);
					return;
				}
				store.performAdminAction(id, structureId, user, AdminAction.KEEP, new Handler<Either<String,JsonObject>>() {
					public void handle(Either<String, JsonObject> event) {
						if(event.isRight()){
							store.deleteReportNotification(id, new Handler<Either<String,JsonObject>>() {
								public void handle(Either<String, JsonObject> event) {
									if(event.isLeft()){
										log.error(event.left().getValue());
									}
								}
							});
						}
						defaultResponseHandler(request).handle(event);
					}
				});
			}
		});
	}

	@Put("/:id/action/delete")
	@SecuredAction(type = ActionType.RESOURCE, value = "")
	@ResourceFilter(AdmlOfStructures.class)
	@MfaProtected()
	public void adminDeleteAction(final HttpServerRequest request) {
		final String id = request.params().get("id");
		final String structureId = request.params().get("structure");
		UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {
			public void handle(UserInfos user) {
				if(user == null){
					unauthorized(request);
					return;
				}
				store.performAdminAction(id, structureId, user, AdminAction.DELETE, new Handler<Either<String,JsonObject>>() {
					public void handle(Either<String, JsonObject> event) {
						if(event.isRight()){
							store.deleteReportNotification(id, new Handler<Either<String,JsonObject>>() {
								public void handle(Either<String, JsonObject> event) {
									if(event.isLeft()){
										log.error(event.left().getValue());
									}
								}
							});
						}
						defaultResponseHandler(request).handle(event);
					}
				});
			}
		});
	}


	@Trace(value = "FCM_LIST_TOKENS", retentionDays = 5, body = false)
	@Get("/pushNotif/fcmTokens")
	@SecuredAction(value = "timeline.api", type = ActionType.AUTHENTICATED)
	public void getFcmTokens(final HttpServerRequest request){
		UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {
			@Override
			public void handle(final UserInfos user) {
				if (user != null) {
					NotificationUtils.getFcmTokensByUser(user.getUserId(), new Handler<Either<String,JsonArray>>() {
						@Override
						public void handle(Either<String, JsonArray> result) {
							if(result.isRight()){
								renderJson(request, result.right().getValue());
							} else {
								JsonObject error = new JsonObject()
										.put("error", result.left().getValue());
								renderJson(request, error, 400);
							}
						}
					});
				} else {
					unauthorized(request);
				}
			}
		});
	}

	@Trace(value = "FCM_UPDATE_TOKEN", retentionDays = 5, body = false)
	@Put("/pushNotif/fcmToken")
	@SecuredAction(value = "timeline.api", type = ActionType.AUTHENTICATED)
	public void putFcmToken(final HttpServerRequest request){
		final String token= request.params().get("fcmToken");
		if(token != null && !token.trim().isEmpty()) {
			UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {
				@Override
				public void handle(final UserInfos user) {
					if (user != null) {
						NotificationUtils.putFcmToken(user.getUserId(), token, new Handler<Either<String, JsonObject>>() {
							@Override
							public void handle(Either<String, JsonObject> result) {
								if (result.isRight()) {
									renderJson(request, result.right().getValue());
								} else {
									JsonObject error = new JsonObject()
											.put("error", result.left().getValue());
									renderJson(request, error, 400);
								}
							}
						});
					} else {
						unauthorized(request);
					}
				}
			});
		}else{
			badRequest(request);
		}
	}

	@Trace(value = "FCM_DELETE_TOKEN", retentionDays = 5, body = false)
	@Delete("/pushNotif/fcmToken")
	@SecuredAction(value = "timeline.api", type = ActionType.AUTHENTICATED)
	public void deleteFcmToken(final HttpServerRequest request){
		final String token= request.params().get("fcmToken");
		if(token != null && !token.trim().isEmpty()) {
			UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {
				@Override
				public void handle(final UserInfos user) {
					if (user != null) {
						NotificationUtils.deleteFcmToken(user.getUserId(), token, new Handler<Either<String, JsonObject>>() {
							@Override
							public void handle(Either<String, JsonObject> result) {
								if (result.isRight()) {
									renderJson(request, result.right().getValue());
								} else {
									JsonObject error = new JsonObject()
											.put("error", result.left().getValue());
									renderJson(request, error, 400);
								}
							}
						});
					} else {
						unauthorized(request);
					}
				}
			});
		}else{
			badRequest(request);
		}
	}

	@BusAddress("wse.timeline")
	public void busApi(final Message<JsonObject> message) {
		if (message == null) {
			return;
		}
		final JsonObject json = message.body();
		if (json == null) {
			message.reply(new JsonObject().put("status", "error")
					.put("message", "Invalid body."));
			return;
		}

		final Handler<JsonObject> handler = new Handler<JsonObject>() {
			public void handle(JsonObject event) {
				message.reply(event);
			}
		};

		String action = json.getString("action");
		if (action == null) {
			log.warn("Invalid action.");
			message.reply(new JsonObject().put("status", "error")
					.put("message", "Invalid action."));
			return;
		}

		switch (action) {
		case "add":
			final String sender = json.getString("sender");
			final boolean disableAntiFlood = json.getBoolean("disableAntiFlood", false);

			log.info(String.format("[Timeline.add] Add new notification from sender %s with antiflood activation = %s from module %s for resources %s ",
					sender, !disableAntiFlood, json.getString("type", ""), json.getString("resource", "")));
			final boolean mustCheckAntiflood = (sender != null && !sender.startsWith("no-reply") && !disableAntiFlood);

			if (mustCheckAntiflood && antiFlood.contains(sender)) {
				log.info(String.format("[Timeline.add] Sender %s has activate antiflood ", sender));
			}
			if ( !mustCheckAntiflood || antiFlood.add(sender)) {
				this.removeMutersFromRecipientList(json)
				.onComplete(notificationResult -> {
					final JsonObject notification = notificationResult.succeeded() ? notificationResult.result() : json;
					final JsonArray recipientsIds = notification.getJsonArray("recipientsIds", new JsonArray());
					if (recipientsIds.isEmpty()) {
						store.add(notification, result -> {
							handler.handle(result);
						});
					} else {
						notificationHelper.resolveUsersAndMarkDeferredRecipients(recipientsIds, notification, userList ->
							storeAndSendImmediate(notification, recipientsIds, userList, handler::handle)
						);
					}
				});
				if (refreshTypesCache && eventTypes != null && !eventTypes.contains(json.getString("type"))) {
					eventTypes = null;
				}
			} else {
				message.reply(new JsonObject().put("status", "error")
						.put("message", "flood"));
			}
			break;
		case "get":
			UserInfos u = new UserInfos();
			u.setUserId(json.getString("recipient"));
			u.setExternalId(json.getString("externalId"));
			store.get(u, null, json.getInteger("offset", 0),
					json.getInteger("limit", PAGELIMIT), null, false, false, false, "", handler);
			break;
		case "delete":
			store.delete(json.getString("resource"), handler);
			break;
		case "deleteSubResource":
			store.deleteSubResource(json.getString("sub-resource"), handler);
			break;
		case "list-types":
			store.listTypes(new Handler<JsonArray>() {
				@Override
				public void handle(JsonArray types) {
					message.reply(new JsonObject().put("status", "ok")
							.put("types", types));
				}
			});
			break;
		default:
			message.reply(new JsonObject().put("status", "error")
					.put("message", "Invalid action."));
		}
	}

	/**
	 * <p>
	 * Retrieve users who muted this resource from the list by calling mute service and remove them from the notification.
	 * </p>
	 * <p>
	 *     <strong>NB : </strong> The parameter is modified.
	 * </p>
	 * @param originalNotification Original notification received from the notifier service whose recipients should be
	 *                             stripped from muters
	 * @return The same notification but whose recipients have been cleaned from users who didn't want to receive it.
	 */
	private Future<JsonObject> removeMutersFromRecipientList(final JsonObject originalNotification) {
			return muteHelper.fetResourceMutesByEntId(originalNotification.getString("resource"))
		.otherwise(emptySet())
		.map(muters -> {
			final JsonArray recipientsIds = originalNotification.getJsonArray("recipientsIds");
			final List<String> recipientsIdsWithoutMuters = recipientsIds.stream()
					.filter(recipient -> !muters.contains(recipient))
					.map(e -> (String)e)
					.collect(Collectors.toList());

			final JsonArray recipients = originalNotification.getJsonArray("recipients");
			final List<JsonObject> recipientsWithoutMuters = recipients.stream()
					.map(recipient -> (JsonObject)recipient)
					.filter(recipient -> !muters.contains(recipient.getString("userId")))
					.collect(Collectors.toList());
			originalNotification.put("recipientsIds", new JsonArray(recipientsIdsWithoutMuters));
			originalNotification.put("recipients", new JsonArray(recipientsWithoutMuters));
			return originalNotification;
		});
	}

	private void storeAndSendImmediate(JsonObject notification, JsonArray recipientsIds, JsonArray resolvedUserList, Handler<JsonObject> onStored) {
		final Set<String> deferredUserIds;
		final JsonArray immediateUserList;
		if (resolvedUserList == null) {
			log.warn("[Timeline] Neo4j unavailable, deferring ALL " + recipientsIds.size() + " recipients (fail-close)");
			notificationHelper.markAllRecipientsDeferred(notification);
			deferredUserIds = new HashSet<>();
			for (int i = 0; i < recipientsIds.size(); i++) {
				String uid = recipientsIds.getString(i);
				if (uid != null) deferredUserIds.add(uid);
			}
			immediateUserList = new JsonArray();
		} else {
			deferredUserIds = notificationHelper.extractDeferredUserIds(notification);
			immediateUserList = resolvedUserList;
		}

		store.add(notification, result -> {
			if (result.containsKey(SplitTimelineEventStore.CHUNKED_NOTIFICATIONS)) {
				final JsonArray chunkedNotifications = result.getJsonArray(SplitTimelineEventStore.CHUNKED_NOTIFICATIONS);
				result.remove(SplitTimelineEventStore.CHUNKED_NOTIFICATIONS);
				for (int i = 0; i < chunkedNotifications.size(); i++) {
					final JsonObject chunkNotification = chunkedNotifications.getJsonObject(i);
					vertx.setTimer((i * IMMEDIATE_NOTIF_DELAY_BY_CHUNK) + 1000L, t -> {
						final JsonArray chunkRecipientsIds = chunkNotification.getJsonArray("recipientsIds");
						log.info("Launch chunked immediate notification. Recipients: " + (chunkRecipientsIds != null ? chunkRecipientsIds.size() : 0));
						notificationHelper.sendImmediateNotifications(
								new JsonHttpServerRequest(chunkNotification.getJsonObject("request")),
								chunkNotification, deferredUserIds, immediateUserList
						);
					});
				}
			} else {
				notification.put("_id", result.getString("_id"));
				notificationHelper.sendImmediateNotifications(
						new JsonHttpServerRequest(notification.getJsonObject("request")),
						notification, deferredUserIds, immediateUserList
				);
			}
			onStored.handle(result);
		});
	}

	private void getExternalNotifications(final Handler<Either<String, JsonObject>> handler) {
		configService.list(new Handler<Either<String, JsonArray>>() {
			public void handle(Either<String, JsonArray> event) {
				if (event.isLeft()) {
					handler.handle(new Either.Left<String, JsonObject>(event.left().getValue()));
					return;
				}
				final JsonObject restricted = new JsonObject();
				for (String key : registeredNotifications.keySet()) {
					JsonObject notif = new JsonObject(registeredNotifications.get(key));
					String restriction = notif.getString("restriction",TimelineNotificationsLoader.Restrictions.NONE.name());
					for (Object notifConfigObj : event.right().getValue()) {
						JsonObject notifConfig = (JsonObject) notifConfigObj;
						if (notifConfig.getString("key", "").equals(key)) {
							restriction = notifConfig.getString("restriction", restriction);
							break;
						}
					}
					if (restriction.equals(TimelineNotificationsLoader.Restrictions.EXTERNAL.name()) ||
							restriction.equals(TimelineNotificationsLoader.Restrictions.HIDDEN.name())) {
						String notifType = notif.getString("type");
						if (!restricted.containsKey(notifType)) {
							restricted.put(notifType, new JsonArray());
						}
						restricted.getJsonArray(notifType).add(notif.getString("event-type"));
					}
				}
				handler.handle(new Either.Right<String, JsonObject>(restricted));
			}
		});
	}

	public void setConfigService(TimelineConfigService configService) {
		this.configService = configService;
	}

	public void setMailerService(TimelineMailerService mailerService) {
		this.mailerService = mailerService;
	}

	public void setRegisteredNotifications(Map<String, String> registeredNotifications) {
		this.registeredNotifications = registeredNotifications;
	}

	public void setNotificationHelper(NotificationHelper notificationHelper) {
		this.notificationHelper = notificationHelper;
	}

	public void setPreferenceService(PreferenceHelper preferenceService) {
		this.preferenceService = preferenceService;
	}

	public void setEventsI18n(Map<String, String> eventsI18n) {
		this.eventsI18n = eventsI18n;
	}

	public void setLazyEventsI18n(HashMap<String, JsonObject> lazyEventsI18n) {
		this.lazyEventsI18n = lazyEventsI18n;
	}

	@Post("/external/notification/:projectId")
	@SecuredAction(value = "", type = ActionType.RESOURCE)
	@ResourceFilter(AdminFilter.class)
	public void externalNotifications(final HttpServerRequest request) {

		final String projectId = request.params().get("projectId");
		if (projectId == null || projectId.isEmpty()) {
			badRequest(request, "Invalid projectId");
			return;
		}

		RequestUtils.bodyToJson(request,
				new Handler<JsonObject>() {
					@Override
					public void handle(JsonObject json) {
						final JsonArray recipientsId = json.getJsonArray("recipients", new JsonArray());
						final String body = json.getString("body", "");

						if (recipientsId == null || recipientsId.isEmpty() || body.isEmpty()) {
							badRequest(request, "Invalid recipients or body");
							return;
						}

						sendExternalNotification(projectId, json, request, result -> {
							if (result.isLeft()) {
								badRequest(request, result.left().getValue());
							} else {
								ok(request);
							}
						});
					}
				});
	}

	/**
	 * Notification envoyée par ELEA, dans le format imposé par ELEA (voir {@link EleaNotificationAdapter}).
	 * Réservée aux clients OAuth2 client_credentials dont le scope contient cette méthode :
	 * sans ResourceFilter, une session utilisateur est refusée.
	 */
	@Post("/external/elea/notification")
	@SecuredAction(value = "", type = ActionType.RESOURCE)
	public void eleaNotification(final HttpServerRequest request) {
		// Corps lu à la main : RequestUtils.bodyToJson répondrait à un JSON invalide hors de l'enveloppe ELEA
		request.bodyHandler(buffer -> {
			final JsonObject payload = EleaNotificationAdapter.parse(buffer.toString("UTF-8"));
			final EleaError invalidPayload = EleaNotificationAdapter.validate(payload);
			if (invalidPayload != null) {
				renderEleaError(request, invalidPayload);
				return;
			}
			final String recipientExternalId = EleaNotificationAdapter.getRecipient(payload);
			final String senderExternalId = EleaNotificationAdapter.getSender(payload);
			final String clientId = request instanceof SecureHttpServerRequest
					? ((SecureHttpServerRequest) request).getAttribute("client_id") : null;
			log.info(String.format("[Timeline.elea] Notification from client %s for recipient %s (sender %s, school %s, context %s)",
					clientId, recipientExternalId, senderExternalId, payload.getValue("school"), payload.getValue("context")));

			// Destinataire et émetteur sont des externalId AAF, résolus en une seule requête
			final Set<String> externalIds = new HashSet<>();
			externalIds.add(recipientExternalId);
			if (senderExternalId != null) {
				externalIds.add(senderExternalId);
			}
			notificationHelper.findUsersByExternalIds(externalIds).onComplete(lookup -> {
				if (lookup.failed()) {
					log.error("[Timeline.elea] Failed to resolve users " + externalIds, lookup.cause());
					renderEleaError(request, EleaError.SERVICE_UNAVAILABLE);
					return;
				}
				final JsonObject recipient = lookup.result().get(recipientExternalId);
				if (recipient == null || isEmpty(recipient.getString("id"))) {
					renderEleaError(request, EleaError.INVALID_RECIPIENT);
					return;
				}
				final String recipientId = recipient.getString("id");
				// Émetteur facultatif : inconnu, la notification part sans nom ni lien vers son profil
				final JsonObject sender = senderExternalId != null ? lookup.result().get(senderExternalId) : null;
				if (senderExternalId != null && sender == null) {
					log.warn("[Timeline.elea] Unknown sender " + senderExternalId + ", notification sent without sender");
				}
				sendExternalNotification(EleaNotificationAdapter.ELEA_PROJECT_ID,
						EleaNotificationAdapter.toExternalNotification(payload, recipientId, sender), request, result -> {
							if (result.isRight() && "ok".equals(result.right().getValue().getString("status"))) {
								renderJson(request, EleaNotificationAdapter.success());
							} else {
								log.error("[Timeline.elea] Failed to send notification to " + recipientId + " : "
										+ (result.isLeft() ? result.left().getValue() : result.right().getValue().encode()));
								renderEleaError(request, EleaError.INTERNAL_ERROR);
							}
						});
			});
		});
		try {
			// Reprise du corps s'il a été mis en pause par les filtres de sécurité
			request.resume();
		} catch (Exception e) {
			// Corps déjà en lecture
		}
	}

	private void renderEleaError(final HttpServerRequest request, final EleaError error) {
		renderJson(request, error.toJson(), error.getStatus());
	}

	/**
	 * Cœur commun aux routes de notification externe : construit les paramètres du template
	 * {projectId}.{resource} à partir du payload générique, puis publie la notification.
	 *
	 * @param projectId Le dossier du template, utilisé comme nom d'application
	 * @param json Le payload générique (recipients, body, subject, senderId, username, pushMobile...)
	 * @param request La requête HTTP, dont les en-têtes servent au rendu des mails
	 * @param handler Left si le template est introuvable, sinon Right avec le résultat du stockage
	 */
	private void sendExternalNotification(final String projectId, final JsonObject json,
			final HttpServerRequest request, final Handler<Either<String, JsonObject>> handler) {
		final JsonArray recipientsId = json.getJsonArray("recipients", new JsonArray());
		final String body = json.getString("body", "");
		final String senderId = json.getString("senderId", "");
		final boolean pushMobile = json.getBoolean("pushMobile", false);
		final String mobileTitle = json.getString("mobileTitle", "");
		final String mobileBody = json.getString("mobileBody", "");

		JsonObject params = new JsonObject().put("body", body);

		final String username = json.getString("username", "");
		if(senderId != null && !senderId.isEmpty() && !username.isEmpty()) {
			params.put("username", username);
			params.put("uri", "/userbook/annuaire#" + senderId + "#");
		}
		final String resourceUri = json.getString("resourceUri", "");
		if (resourceUri != null && !resourceUri.isEmpty()) {
			params.put("resourceUri", resourceUri);
		}
		final String subject = json.getString("subject", "");
		if(subject != null && !subject.isEmpty()) {
			params.put("subject", subject);
		}
		if (pushMobile && !mobileTitle.isEmpty()) {
			JsonObject pushNotif = new JsonObject()
					.put("title", mobileTitle)
					.put("body", mobileBody);

			params.put("pushNotif", pushNotif);
		}

		// Ajouter le projectId dans les params pour utilisation dans le template
		params.put("projectId", projectId);

		final String resource = json.getString("resource", "external_notification");
		final String resourceId = String.valueOf(System.currentTimeMillis()) + resource;
		final List<String> recipientsList = recipientsId.getList();
		// Utiliser le projectId comme nom d'application
		// Construire le nom de la notification : {projectId}.external_notification
		// Exemple: "elea.external_notification" ou "monapp.external_notification"
		final String notificationName = (projectId + "." + resource).toLowerCase();

		// Récupérer la notification directement sans passer par le bus
		TimelineNotificationsLoader.getInstance(vertx).getNotification(notificationName, notification -> {
			if (notification == null || notification.isEmpty()) {
				handler.handle(new Either.Left<String, JsonObject>("Invalid notification name: " + notificationName));
				return;
			}
			log.info("Using notification template: " + notificationName);
			processNotificationWithTemplate(notification, notificationName, request,
					recipientsList, resourceId, senderId, params,
					stored -> handler.handle(new Either.Right<String, JsonObject>(stored)));
		});
	}

	/**
	 * Traite une notification avec le template spécifié.
	 * Cette méthode exécute directement la logique du case "add" sans passer par le bus.
	 *
	 * @param notification Le JsonObject de la notification chargée
	 * @param notificationName Le nom complet de la notification (ex: "elea.external_notification")
	 * @param request La requête HTTP
	 * @param recipientsList La liste des IDs des destinataires
	 * @param resourceId L'ID de la ressource
	 * @param senderId L'ID de l'expéditeur
	 * @param params Les paramètres à passer au template (incluant projectId)
	 * @param onStored Reçoit le résultat du stockage de la notification
	 */
	private void processNotificationWithTemplate(final JsonObject notification, final String notificationName,
		final HttpServerRequest request, final List<String> recipientsList, final String resourceId,
		final String senderId, final JsonObject params, final Handler<JsonObject> onStored) {

		// Construire le JsonObject event comme le fait notifyTimeline
		JsonArray recipients = new JsonArray();
		for (String userId : recipientsList) {
			recipients.add(new JsonObject().put("userId", userId).put("unread", 1));
		}

		final JsonObject event = new JsonObject()
			.put("action", "add")
			.put("type", notification.getString("type"))
			.put("event-type", notification.getString("event-type"))
			.put("recipients", recipients)
			.put("recipientsIds", new JsonArray(recipientsList))
			.put("resource", resourceId)
			.put("sender", senderId) // Pour éviter l'anti-flood
			.put("disableAntiFlood", true)
			.put("pushNotif", params.remove("pushNotif"));
		// Ajouter les paramètres et la notification
		event.put("params", params)
				.put("notificationName", notificationName)
				.put("notification", notification)
				.put("request", new JsonObject().put("headers",
						new JsonObject()
								.put("Host", Renders.getHost(request))
								.put("X-Forwarded-Proto", Renders.getScheme(request))
								.put("Accept-Language", request.headers().get("Accept-Language"))
			));

		this.removeMutersFromRecipientList(event)
			.onComplete(notificationResult -> {
			final JsonObject notificationToAdd = notificationResult.succeeded() ? notificationResult.result() : event;
			final JsonArray recipientsIds = notificationToAdd.getJsonArray("recipientsIds", new JsonArray());
			if (recipientsIds.isEmpty()) {
				store.add(notificationToAdd, onStored);
			} else {
				notificationHelper.resolveUsersAndMarkDeferredRecipients(recipientsIds, notificationToAdd, userList ->
					storeAndSendImmediate(notificationToAdd, recipientsIds, userList, onStored)
				);
			}
		});
		if (refreshTypesCache && eventTypes != null && !eventTypes.contains(event.getString("type"))) {
			eventTypes = null;
		}
	}

	public TimelineEventStore getStore() {
		return store;
	}
}
