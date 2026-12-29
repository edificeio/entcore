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

package org.entcore.directory.controllers;

import com.google.common.collect.Lists;
import fr.wseduc.bus.BusAddress;
import fr.wseduc.rs.Get;
import fr.wseduc.rs.Put;
import fr.wseduc.security.ActionType;
import fr.wseduc.security.SecuredAction;
import fr.wseduc.webutils.Either;
import fr.wseduc.webutils.I18n;
import fr.wseduc.webutils.Server;
import fr.wseduc.webutils.http.BaseController;
import fr.wseduc.webutils.http.HttpClientUtils;
import fr.wseduc.webutils.http.Renders;
import fr.wseduc.webutils.request.CookieHelper;
import fr.wseduc.webutils.request.RequestUtils;
import io.vertx.core.AsyncResult;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.eventbus.Message;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.entcore.common.events.EventStore;
import org.entcore.common.events.EventStoreFactory;
import org.entcore.common.http.request.JsonHttpServerRequest;
import org.entcore.common.neo4j.Neo;
import org.entcore.common.neo4j.Neo4jResult;
import org.entcore.common.notification.ConversationNotification;
import org.entcore.common.user.UserInfos;
import org.entcore.common.user.UserUtils;
import org.entcore.common.user.dto.UserPreferenceDto;
import org.entcore.common.user.position.UserPosition;
import org.entcore.common.user.position.UserPositionService;
import org.entcore.directory.services.ClassService;
import org.entcore.directory.services.PreferenceService;
import org.entcore.directory.services.SchoolService;
import org.entcore.directory.services.UserBookService;
import org.vertx.java.core.http.RouteMatcher;

import java.io.File;
import java.util.*;
import java.util.stream.Collectors;

import static fr.wseduc.webutils.Utils.getOrElse;
import static org.entcore.common.http.response.DefaultResponseHandler.*;
import static org.entcore.common.neo4j.Neo4jResult.validUniqueResultHandler;
import static org.entcore.common.user.SessionAttributes.BIRTHDAYS_ATTRIBUTE;
import static org.entcore.common.user.SessionAttributes.THEME_ATTRIBUTE;

public class UserBookController extends BaseController {

	private Neo neo;
	private JsonObject config;
	private JsonObject userBookData;
	private HttpClient client;
	private SchoolService schoolService;
	private ClassService classService;
	private UserBookService userBookService;
	private UserPositionService userPositionService;
	private EventStore eventStore;
	private ConversationNotification conversationNotification;
	protected enum DirectoryEvent { ACCESS }
	protected static final String ANNUAIRE_MODULE = "Annuaire";
	private Map<String, Map<String, String>> activationWelcomeMessage;
	private PreferenceService preferenceService;
	private final Map<String, Object> serverMap;
	private static final List<String> USER_FIELD_LIST = Lists.newArrayList("id", "displayName", "type");
	private static final Comparator<JsonObject> BY_TYPE_AND_NAME = (u1, u2) -> {
		 int result = u1.getString("type", "").compareTo(u2.getString("type", ""));
		 if( result != 0) {
			 return result;
		 }
		 return u1.getString("displayName", "").compareTo(u2.getString("displayName", ""));
	};

	private static final String THEME_VERSION = "themeVersion";

	public void setUserBookService(UserBookService userBookService) {
		this.userBookService = userBookService;
	}

	public void setPreferenceService(PreferenceService preferenceService) {
		this.preferenceService = preferenceService;
	}
	public void setUserPositionService(UserPositionService userPositionService) {
		this.userPositionService = userPositionService;
	}

	public UserBookController(Map<String, Object> serverMap) {
		this.serverMap = serverMap;
	}

	@Override
	public void init(final Vertx vertx, JsonObject config, RouteMatcher rm,
					 Map<String, fr.wseduc.webutils.security.SecuredAction> securedActions) {
		pathPrefix = "/userbook";
		super.init(vertx, config, rm, securedActions);
		this.neo = new Neo(vertx, Server.getEventBus(vertx),log);
		this.config = config;
		userBookData= config.getJsonObject("user-book-data");
		final HttpClientOptions options = new HttpClientOptions()
				.setDefaultHost(config.getString("workspace-url"))
				.setDefaultPort(config.getInteger("workspace-port"))
				.setMaxPoolSize(16)
				.setKeepAlive(false);
		client = vertx.createHttpClient(options);
		getWithRegEx(".*", "proxyDocument");
		eventStore = EventStoreFactory.getFactory().getEventStore(ANNUAIRE_MODULE);
		if (config.getBoolean("activation-welcome-message", false)) {
			activationWelcomeMessage = new HashMap<>();
			String assetsPath = config.getString("assetPath");
			Map<String, Object> skins = getOrElse((JsonObject) serverMap.get("skins"), new JsonObject()).getMap();
			if (skins != null) {
				activationWelcomeMessage = new HashMap<>();
				for (final Map.Entry<String, Object> e: skins.entrySet()) {
					String path = assetsPath + "/assets/themes/" + e.getValue() + "/template/directory/welcome/";
					vertx.fileSystem().readDir(path, new Handler<AsyncResult<List<String>>>() {
						@Override
						public void handle(AsyncResult<List<String>> event) {
							if (event.succeeded()) {
								final Map<String, String> messages = new HashMap<>();
								activationWelcomeMessage.put(e.getKey(), messages);
								for (final String file : event.result()) {
									vertx.fileSystem().readFile(file, new Handler<AsyncResult<Buffer>>() {
										@Override
										public void handle(AsyncResult<Buffer> event) {
											if (event.succeeded()) {
												String filename = file.substring(
														file.lastIndexOf(File.separator) + 1, file.lastIndexOf("."));
												messages.put(filename, event.result().toString());
												if (log.isDebugEnabled()) {
													log.debug("Load welcome message " + file + " as " + filename);
												}
											}
										}
									});
								}
							}
						}
					});
				}
			}
		}
	}

	@Get("/mon-compte")
	@SecuredAction(value = "userbook.authent", type = ActionType.AUTHENTICATED)
	public void monCompte(HttpServerRequest request) {
		JsonObject configuration = new JsonObject().put("hidePersonalData", serverMap.get("hidePersonalData"));
		renderView(request, configuration, "mon-compte.html", null);
		eventStore.createAndStoreEvent(DirectoryEvent.ACCESS.name(), request, new JsonObject().put("override-module", "MyAccount"));
	}

	@Get("/birthday")
	@SecuredAction(value = "userbook.authent", type = ActionType.AUTHENTICATED)
	public void birthday(HttpServerRequest request) {
		renderView(request);
	}

	@Get("/mood")
	@SecuredAction(value = "userbook.authent", type = ActionType.AUTHENTICATED)
	public void mood(HttpServerRequest request) {
		renderView(request);
	}

	@Get("/annuaire")
	@SecuredAction(value = "userbook.authent", type = ActionType.AUTHENTICATED)
	public void annuaire(HttpServerRequest request) {
		renderView(request);
		eventStore.createAndStoreEvent(DirectoryEvent.ACCESS.name(), request);
	}

	@Get("/api/person")
	@SecuredAction(value = "userbook.authent", type = ActionType.AUTHENTICATED)
	public void person(final HttpServerRequest request) {
		UserUtils.getUserInfos(eb, request, user -> {
			if (user != null) {
				final String userId = request.params().get("id");
				final boolean forceReload = "true".equals(request.params().get("force"));
				if (userId == null || userId.equals(user.getUserId())) {
					userBookService.getCurrentUserInfos(user, forceReload, defaultResponseHandler(request));
				} else {
					Future<JsonArray> visible = UserUtils.filterFewOrGetAllVisibles(eb, user.getUserId(), new JsonArray(Lists.newArrayList(userId)), false);
					visible.onSuccess( arr -> {
						boolean filter = arr.stream().noneMatch(o -> ((JsonObject)o).getString("id").equals(userId));
						userBookService.getPersonInfos(userId, filter, defaultResponseHandler(request));
					});
					visible.onFailure(err -> unauthorized(request));
				}
			} else {
				unauthorized(request);
			}
		});
	}

	@Get("/structures")
	@SecuredAction(value = "userbook.my.structures", type = ActionType.AUTHENTICATED)
	public void showStructures(final HttpServerRequest request) {
		UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {

			@Override
			public void handle(UserInfos user) {
				if (user != null) {
					schoolService.listByUserId(user.getUserId(), arrayResponseHandler(request));
				} else {
					unauthorized(request);
				}
			}
		});
	}

	@Get("/structure/:structId")
	@SecuredAction(value = "userbook.structure.classes.personnel", type = ActionType.AUTHENTICATED)
	public void showStructure(final HttpServerRequest request) {
		final String structureId = request.params().get("structId");
		UserUtils.getUserInfos(eb, request, user -> {
			if (user == null) {
				unauthorized(request);
				return;
			}
			schoolService.getVisibleUserbookStructure(user.getUserId(), structureId)
					.onSuccess(result -> renderJson(request, result))
					.onFailure(e -> {
						log.error("[UserBookController.showStructure] failed to load structure " + structureId, e);
						renderError(request);
					});
		});
	}

	/**
	 * Use by the old version of community, must be removed
	 * @param request
	 */
	@Get("/visible/users/:groupId")
	@SecuredAction(value = "userbook.visible.users.group", type = ActionType.AUTHENTICATED)
	@Deprecated
	public void visibleUsersGroup(final HttpServerRequest request) {
		String groupId = request.params().get("groupId");
		UserUtils.getAuthenticatedUserInfos(eb, request)
				.onSuccess( ui -> {
					// The group is a set : its visible members, whatever the path they are visible through
					UserUtils.findVisibleMembersOfGroups(eb, ui.getUserId(), Lists.newArrayList(groupId), true)
							.onSuccess( members -> {
								List<JsonObject> users = members.stream()
										.map(JsonObject.class::cast)
										.collect(Collectors.toList());
								users.forEach(member -> {
									final JsonArray profiles = member.getJsonArray("profiles", new JsonArray());
									member.put("profile", profiles.isEmpty() ? null : profiles.getString(0));
								});
								toCommunityUsers(users);
								renderJson(request, new JsonArray(users));
							}).onFailure(t -> {
								log.error("error while retrieving visible ", t );
								renderError(request, new JsonObject().put("error", t.getMessage()));});
				})
				.onFailure(t -> {log.error("error while retrieving userInfo " + t.getMessage()); unauthorized(request);});
	}

	private static void toCommunityUsers(List<JsonObject> users) {
		users.forEach( user -> {
			user.put("type", user.getString("profile"));
			keepOnly(user, USER_FIELD_LIST);
		});
		users.sort(BY_TYPE_AND_NAME);
	}

	private static void keepOnly(JsonObject visible, List<String> fields) {
		visible.getMap().entrySet().removeIf(entry -> !fields.contains(entry.getKey()));
	}

	@Get("/api/class")
	@SecuredAction(value = "userbook.authent", type = ActionType.AUTHENTICATED)
	public void myClass(final HttpServerRequest request) {
		final String classId = request.params().get("id");
		UserUtils.getAuthenticatedUserInfos(eb, request)
				.onSuccess(userInfos -> classService.listUserbookClassMembers(userInfos.getUserId(), classId)
						.onSuccess(members -> renderJson(request, members))
						.onFailure(e -> {
							log.error("[UserBookController.myClass] failed to load class " + classId, e);
							renderError(request);
						}));
	}

	@Get("/api/edit-userbook-info")
	@SecuredAction(value = "userbook.authent", type = ActionType.AUTHENTICATED)
	public void editUserBookInfo(final HttpServerRequest request) {
		UserUtils.getUserInfos(eb, request,new Handler<UserInfos>() {
			@Override
			public void handle(final UserInfos user) {
				if (user != null) {
					String prop = request.params().get("prop");
					if (prop != null && (prop.startsWith("theme") || "userPreferencesBirthdayClass".equals(prop))) {
						final boolean isTheme = prop.startsWith("theme");
						String attr = prop.replaceAll("\\W+", "");
						String neoRequest =
								"MATCH (n:User)-[:USERBOOK]->(m:UserBook)" +
								"WHERE n.id = {id} SET m." + attr + "={value}";
						Map<String, Object> params = new HashMap<>();
						params.put("id", user.getUserId());
						params.put("value", request.params().get("value"));
						neo.send(neoRequest, params, new Handler<Message<JsonObject>>() {

							@Override
							public void handle(Message<JsonObject> res) {
								if(isTheme){
									CookieHelper.set(THEME_VERSION, System.currentTimeMillis()+"", request);
								}
								renderJson(request, res.body());
							}
						});
						UserUtils.removeSessionAttribute(eb, user.getUserId(), THEME_ATTRIBUTE + getHost(request), null);
					} else {
						badRequest(request);
					}
				} else {
					unauthorized(request);
				}
			}
		});
	}

	@Get("/api/set-visibility")
	@SecuredAction(value = "userbook.authent", type = ActionType.AUTHENTICATED)
	public void setVisibility(final HttpServerRequest request) {
		UserUtils.getUserInfos(eb, request, user -> {
			if (user != null) {
				final String category = request.params().get("category");
				if (!UserBookService.ALLOWED_HOBBIES.contains(category)) {
					badRequest(request);
					return;
				}
				final String visibility = request.params().get("value");
				userBookService.setHobbyVisibility(user, category, visibility, defaultResponseHandler(request));
			} else {
				unauthorized(request);
			}
		});
	}

	@SecuredAction(value = "userbook.authent", type = ActionType.AUTHENTICATED)
	public void proxyDocument(final HttpServerRequest request) {
		String defaultImg = request.params().get("userbook-dimg");
		JsonObject defaultContent = null;
		log.debug(defaultImg);
		if (defaultImg != null) {
			defaultContent = new JsonObject()
			.put("type", "file")
			.put("content", defaultImg);
		}
		HttpClientUtils.proxy(request, client, "\\" + pathPrefix,
				config.getString("workspace-prefix"), defaultContent);
	}

	@SecuredAction("userbook.show.motto.mood")
	public void userBookMottoMood(){}

	@SecuredAction("userbook.switch.theme")
	public void userBookSwitchTheme(){}

	@BusAddress("activation.ack")
	public void initUserBookNode(final Message<JsonObject> message){
		//prepare params
		final String userId = message.body().getString("userId");
		final String theme = message.body().getString("theme");
		final JsonObject headers = message.body().getJsonObject("request", new JsonObject()).getJsonObject("headers", new JsonObject());
		final String defaultLanguage = userBookData.getString("default-language", "fr");
		final JsonArray languages = I18n.getInstance().getLanguages(headers.getString("Host"));
		final String lang = headers.getString("Accept-Language", defaultLanguage);
		final String locale = Locale.forLanguageTag(lang.split(",")[0].split("-")[0]).toString();
		final String localeAvailable = (languages.contains(locale)) ? locale : defaultLanguage;
		final JsonObject uacLanguage = new JsonObject().put(I18n.DEFAULT_DOMAIN, localeAvailable);
		//init userbook
		userBookService.initUserbook(userId, theme, uacLanguage);
		welcomeMessage(message);
	}

	@BusAddress("send.welcome.message")
	public void welcomeMessage(Message<JsonObject> message) {
		if (activationWelcomeMessage != null) {
			final HttpServerRequest request = new JsonHttpServerRequest(message.body().getJsonObject("request", new JsonObject()));
			Map<String, String> messages = activationWelcomeMessage.get(getHost(request));
			if (messages != null) {
				String welcomeMessage = messages.get(message.body().getString("profile"));
				if (welcomeMessage == null) {
					welcomeMessage = messages.get("default");
				}
				if (welcomeMessage != null) {
					conversationNotification.notify(request, "", new JsonArray().add(message.body().getString("userId")),
							null, I18n.getInstance().translate("welcome.subject", getHost(request), I18n.acceptLanguage(request)),
							welcomeMessage, new Handler<Either<String, JsonObject>>() {

								@Override
								public void handle(Either<String, JsonObject> r) {
									if (r.isLeft()) {
										log.error(r.left().getValue());
									}
								}
							});
				}
			}
		}
	}

	@BusAddress("userbook.preferences")
	public void getUserPreferences(final Message<JsonObject> message){
		final HttpServerRequest request = new JsonHttpServerRequest(message.body().getJsonObject("request"));
		final String application = message.body().getString("application");
		final String action = message.body().getString("action");

		if (action == null) {
			log.warn("[@BusAddress](userbook.preferences) Invalid action.");
			message.reply(new JsonObject().put("status", "error")
					.put("message", "Invalid action."));
			return;
		}

		switch(action){
			case "v1.get.currentuser" :
				UserUtils.getUserInfos(eb, request, userInfos -> {
					UserUtils.getSession(eb, request, session -> {
						preferenceService.getPreferences(userInfos, session)
								.onSuccess(pref -> {
									JsonObject result = new JsonObject().put("message", JsonObject.mapFrom(pref));
									result.put("status", "ok");
									message.reply(result);
								})
								.onFailure( e -> {
									message.reply(new JsonObject()
											.put("status", "error")
											.put("message", e.getMessage()));
								});
					});
				});
				break;
			case "v1.set.currentuser" :
				UserUtils.getUserInfos(eb, request, userInfos -> {
					UserUtils.getSession(eb, request, session -> {
						JsonObject jsonPreference = message.body().getJsonObject("message", new JsonObject());
						preferenceService.updatePreferences( jsonPreference.mapTo(UserPreferenceDto.class), userInfos, session)
								.onSuccess(pref -> {
									JsonObject result = new JsonObject().put("message", JsonObject.mapFrom(pref));
									result.put("status", "ok");
									message.reply(result);
								})
								.onFailure( e -> {
									message.reply(new JsonObject()
											.put("status", "error")
											.put("message", e.getMessage()));
								});
					});
				});
				break;
			case "get.currentuser":
				UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {
					public void handle(UserInfos user) {
						getUserPrefs(user, request, application, new Handler<Either<String, JsonObject>>() {
							public void handle(Either<String, JsonObject> result) {
								if(result.isLeft()){
									message.reply(new JsonObject()
										.put("status", "error")
										.put("message", result.left().getValue()));
								} else {
									message.reply(new JsonObject()
										.put("status", "ok")
										.put("value", result.right().getValue()));
								}
							}
						});
					}
				});
				break;
			case "get.userlist":
				final JsonArray userIds = message.body().getJsonArray("userIds", new JsonArray());
				String query =
						"MATCH (u:User) " +
						message.body().getString("additionalMatch", "") +
						"WHERE u.id IN {userIds} AND u.activationCode IS NULL " +
						message.body().getString("additionalWhere", "") +
						"OPTIONAL MATCH (u)-[:PREFERS]->(uac:UserAppConf) " +
						"WITH DISTINCT u, uac " +
						"RETURN COLLECT(DISTINCT {userId: u.id, userMail: u.email, lastDomain: u.lastDomain, preferences: uac"+
						message.body().getString("additionalCollectFields", "") +
						"}) AS preferences";
				neo.execute(query,
					new JsonObject().put("userIds", userIds),
					Neo4jResult.validResultHandler(new Handler<Either<String,JsonArray>>() {
						public void handle(Either<String, JsonArray> event) {
							if(event.isLeft()){
								message.reply(new JsonObject().put("status", "error")
									.put("message", event.left().getValue()));
								return;
							}
							JsonArray results = (event.right().getValue().getJsonObject(0)).getJsonArray("preferences", new JsonArray());
							for(Object resultObj : results){
								JsonObject result = (JsonObject) resultObj;
								JsonObject prefs = new JsonObject();
								try {
									prefs = new JsonObject(getOrElse(getOrElse(getOrElse(result.getJsonObject("preferences"), new JsonObject(), false)
											.getJsonObject("data"), new JsonObject(), false).getString(application), "{}", false));
								} catch(Exception e) {
									log.error("UserId [" + result.getString("userId", "") + "] - Bad application preferences format");
								}
								result.put("preferences", prefs);
							}
							message.reply(new JsonObject().put("status", "ok")
								.put("results", results));
						}
					}));
				break;
			case "v1.get.fromUserId" :
					preferenceService.getPreferences(message.body().getString("userId"))
							.onSuccess(pref -> {
								JsonObject result = new JsonObject().put("message", JsonObject.mapFrom(pref));
								result.put("status", "ok");
								message.reply(result);
							})
							.onFailure( e -> {
								message.reply(new JsonObject()
										.put("status", "error")
										.put("message", e.getMessage()));
							});
				break;
			case "cascade.structure.quiethours.preferences":
				final String structureId = message.body().getString("structureId");
				if (structureId == null) {
					message.reply(new JsonObject()
							.put("status", "error")
							.put("message", "structureId is required"));
					break;
				}
				schoolService.cascadeQuietHoursPreferences(structureId)
						.onSuccess(result -> message.reply(new JsonObject()
								.put("status", "ok")
								.put("message", result)))
						.onFailure(error -> message.reply(new JsonObject()
								.put("status", "error")
								.put("message", error.getMessage())));
				break;
			default:
				message.reply(new JsonObject().put("status", "error")
						.put("message", "Invalid action."));
				break;
		}


	}



	@Get("/avatar/")
	public void getAvatarNotFound(final HttpServerRequest request) {
		Renders.notFound(request, "avatar.not.found");
	}

	@Get("/avatar/:id")
	public void getAvatar(final HttpServerRequest request) {
		String id = request.params().get("id");
		// Ugly fix for query string parameters starting by '&' and not '?' from mobile app
		if (id.indexOf('&') > 0) {
			id = id.substring(0, id.indexOf('&'));
		}
		String thumbnail = request.params().get("thumbnail");
		String defAVatar = userBookData.getString("default-avatar");
		this.userBookService.getAvatar(id, Optional.ofNullable(thumbnail), defAVatar, request);
	}

	@Get("/person/birthday")
	@SecuredAction(value = "userbook.authent", type = ActionType.AUTHENTICATED)
	public void personBirthday(final HttpServerRequest request) {
		UserUtils.getUserInfos(eb, request,new Handler<UserInfos>() {
			@Override
			public void handle(final UserInfos user) {
				if (user != null) {
					Object birthdays = user.getAttribute(BIRTHDAYS_ATTRIBUTE);
					if (birthdays != null) {
						renderJson(request, new JsonArray(birthdays.toString()));
						return;
					}

					final int month = Calendar.getInstance().get(Calendar.MONTH) + 1;
					userBookService.listVisibleBirthdays(user.getUserId(), month)
							.onSuccess(users -> {
								UserUtils.addSessionAttribute(eb, user.getUserId(), BIRTHDAYS_ATTRIBUTE, users.encode(), null);
								renderJson(request, users);
							})
							.onFailure(e -> {
								log.error("[UserBookController.personBirthday] failed to load birthdays", e);
								renderError(request);
							});
				} else {
					unauthorized(request);
				}
			}
		});
	}

	@Get("/api/edit-user-info-visibility")
	@SecuredAction(value = "userbook.authent", type = ActionType.AUTHENTICATED)
	public void editUserInfoVisibility(final HttpServerRequest request) {
		final List<String> infos = Arrays.asList("email", "mail", "phone", "mobile", "birthdate", "health");
		final String info = request.params().get("info");
		if (info == null || !infos.contains(info)) {
			badRequest(request);
			return;
		}
		UserUtils.getUserInfos(eb, request, user -> {
			if (user != null) {
				final String state = request.params().get("state");
				userBookService.setInfosVisibility(user, state, info, defaultResponseHandler(request));
			} else {
				unauthorized(request);
			}
		});
	}

	@Get("/user-preferences")
	@SecuredAction(value = "userbook.preferences", type = ActionType.AUTHENTICATED)
	public void userPreferences(final HttpServerRequest request) {
		UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {
			@Override
			public void handle(UserInfos user) {
				if (user != null) {
					Map<String, Object> params = new HashMap<>();
					params.put("id", user.getUserId());
					String query =
							"MATCH (n:User)-[:USERBOOK]->u " +
							"WHERE n.id = {id} " +
							"RETURN u.userPreferencesBirthdayClass as userPreferencesBirthdayClass";
					neo.send(query, params, request.response());
				} else {
					unauthorized(request);
				}
			}
		});
	}

	@Get("/preference/:application")
	@SecuredAction(value = "user.preference", type = ActionType.AUTHENTICATED)
	public void getPreference(final HttpServerRequest request) {
		UserUtils.getUserInfos(eb, request, new Handler<UserInfos>() {
			@Override
			public void handle(final UserInfos user) {
				if (user != null) {
					final String application = request.params().get("application").replaceAll("\\W+", "");
					getUserPrefs(user, request, application, event -> {
                        if(event.isLeft()){
                            badRequest(request, event.left().getValue());
                        } else {
                            renderJson(request, event.right().getValue());
                        }
                    });
				} else {
					badRequest(request);
				}
			}
		});
	}

	private void getUserPrefs(final UserInfos user, final HttpServerRequest request, final String application, final Handler<Either<String, JsonObject>> handler){
		if (user != null) {
			UserUtils.getSession(eb, request, session -> {
                final JsonObject cache = session.getJsonObject("cache");

                if(cache.containsKey("preferences")){
                    handler.handle(new Either.Right<String, JsonObject>(
                            new JsonObject().put("preference", cache.getJsonObject("preferences").getString(application))));
					return;
                }
				refreshPreferences(user, request, event -> {
                    if(event.isLeft()) {
                        log.error(event.left().getValue());
                        handler.handle(new Either.Left<String, JsonObject>("refresh.preferences.failed"));
                    } else {
                        handler.handle(new Either.Right<String, JsonObject>(
                            new JsonObject().put("preference", event.right().getValue().getString(application))));
                    }
                });
            });
		} else {
			handler.handle(new Either.Left<String, JsonObject>("bad.user"));
		}
	}

	private void refreshPreferences(final UserInfos user, final HttpServerRequest request, final Handler<Either<String, JsonObject>> handler){
		String query =
				"MATCH (u:User {id:{userId}})-[:PREFERS]->(uac:UserAppConf) RETURN uac AS preferences";

		neo.execute(query,
			new JsonObject().put("userId", user.getUserId()),
			Neo4jResult.fullNodeMergeHandler("preferences", new Handler<Either<String, JsonObject>>() {
				@Override
				public void handle(final Either<String, JsonObject> result) {
					if (result.isRight()) {
						UserUtils.addSessionAttribute(eb, user.getUserId(), "preferences", result.right().getValue(), new Handler<Boolean>() {
							public void handle(Boolean event) {
								if(Boolean.FALSE.equals(event)) {
									log.error("Could not add preferences attribute to session.");
								}
							}
						});
					}
					handler.handle(result);
				}
		}));
	}

	@Put("/api/preferences")
	@SecuredAction(value = "user.preference", type = ActionType.AUTHENTICATED)
	public void updatePreferenceV1(final HttpServerRequest request) {
		UserUtils.getSession(eb, request, session -> {
			RequestUtils.bodyToJson(request, json -> {
				UserPreferenceDto applicationPreference = json.mapTo(UserPreferenceDto.class);
				//populate with application present in the body
				applicationPreference.populateApplicationPreferences(json.getMap().keySet());
				UserUtils.getUserInfos(eb, request, user -> preferenceService.updatePreferences(applicationPreference, user, session)
						.onSuccess(updatedPreferences -> {
							//need to reset cookie if pref on lang or theme are impacted
							if (updatedPreferences.getPreferences().contains(UserPreferenceDto.Application.LANGUAGE)) {
								CookieHelper.set("langVersion", System.currentTimeMillis()+"", request);
							}
							if (updatedPreferences.getPreferences().contains((UserPreferenceDto.Application.THEME))) {
								CookieHelper.set(THEME_VERSION, System.currentTimeMillis()+"", request);
								updatedPreferences.getLegacyPreferences().remove(THEME_ATTRIBUTE + getHost(request));
								UserUtils.removeSessionAttribute(eb,  user.getUserId(), THEME_ATTRIBUTE + getHost(request), null);
							}
							render(request, updatedPreferences);
						})
						.onFailure(e -> renderError(request)));
				});
		});
	}

	@Get("/api/preferences")
	@SecuredAction(value = "user.preference", type = ActionType.AUTHENTICATED)
	public void getPreferenceV1(final HttpServerRequest request) {
			UserUtils.getUserInfos(eb, request, user -> {
				UserUtils.getSession(eb, request, session -> preferenceService.getPreferences(user, session)
                        .onSuccess(preferenceDto -> render(request, preferenceDto))
                        .onFailure(e -> renderError(request)));
			});
	}

	@Put("/preference/:application")
	@SecuredAction(value = "user.preference", type = ActionType.AUTHENTICATED)
	public void updatePreference(final HttpServerRequest request) {
		UserUtils.getUserInfos(eb, request, new Handler<UserInfos>(){
			@Override
			public void handle(final UserInfos user) {
				if (user != null) {
					final JsonObject params = new JsonObject().put("userId", user.getUserId());
					final String application = request.params().get("application").replaceAll("\\W+", "");
					request.bodyHandler(new Handler<Buffer>() {
						@Override
						public void handle(Buffer body) {
							params.put("conf", body.toString("UTF-8"));
							String query =
									"MATCH (u:User {id:{userId}})"
											+"MERGE (u)-[:PREFERS]->(uac:UserAppConf)"
											+" ON CREATE SET uac."+ application +" = {conf}"
											+" ON MATCH SET uac."+ application +" = {conf}";
							neo.execute(query, params, validUniqueResultHandler(new Handler<Either<String, JsonObject>>() {
								@Override
								public void handle(Either<String, JsonObject> result) {
									if (result.isRight()) {
										final long now = System.currentTimeMillis();
										if("language".equals(application)){
											CookieHelper.set("langVersion", now+"", request);
										}
										if("theme".equals(application)){
											CookieHelper.set("themeVersion", now+"", request);
										}
										final JsonObject response = result.right().getValue();
										UserUtils.getSession(eb, request, new Handler<JsonObject>() {
											public void handle(JsonObject session) {
												final JsonObject cache = session != null ? session.getJsonObject("cache") : null;
												if (cache == null || !cache.containsKey("preferences")) {
													log.debug("Refreshing preferences cache for user " + user.getUserId());
													refreshPreferences(user, request, refreshed -> renderJson(request, response));
													return;
												}
												JsonObject prefs = cache.getJsonObject("preferences");
												prefs.put(application, params.getString("conf"));
												if ("theme".equals(application)) {
													prefs.remove(THEME_ATTRIBUTE + getHost(request));
												}
												UserUtils.addSessionAttribute(eb, user.getUserId(), "preferences", prefs, new Handler<Boolean>() {
													public void handle(Boolean event) {
														if(!Boolean.TRUE.equals(event))
															log.error("Could not add preferences attribute to session.");
														UserUtils.removeSessionAttribute(eb, user.getUserId(), THEME_ATTRIBUTE + getHost(request),
																removed -> renderJson(request, response));
													}
												});
											}
										});
									} else {
										leftToResponse(request,result.left());
									}
								}
							}));
						}
					});
				} else {
					badRequest(request);
				}
			}
		});
	}

	@Get("/search/criteria")
	@SecuredAction(value = "", type = ActionType.AUTHENTICATED)
	public void searchCriteria(HttpServerRequest request) {
		final boolean getClassesMonoStructureOnly = Boolean.parseBoolean(request.params().get("getClassesMonoStructureOnly"));
		UserUtils.getUserInfos(eb, request, user -> {
			if (user != null) {
				userPositionService.getUserPositions(user)
				.onComplete( ar -> {
					Set<UserPosition> positions;
					if(ar.failed()) {
						log.debug("Unable to get UserPositions, considering it empty.");
						positions = Collections.emptySet();
					} else {
						positions = ar.result();
					}

					schoolService.searchCriteria(
						user.getStructures(), 
						getClassesMonoStructureOnly, 
						(Either<String, JsonObject> either) -> {
							if (either.isRight()) {
								JsonObject result = either.right().getValue();
								if(result != null) {
									// Add UserPositions to the resulting JsonObject
									final JsonArray positionsArray = new JsonArray();
									positions.forEach(position -> positionsArray.add(position.toJsonObject()));
									result.put("positions", positionsArray);
								}
							}
							defaultResponseHandler(request).handle(either);
						}
					);
			 	});
			} else {
				badRequest(request, "invalid.user");
			}
		});
	}

	@Get("/search/criteria/:structureId/classes")
	@SecuredAction(value = "", type = ActionType.AUTHENTICATED)
	public void getClasses(HttpServerRequest request) {
		String structureId = request.getParam("structureId");
		if (structureId != null) {
			schoolService.getClasses(structureId, defaultResponseHandler(request));
		} else {
			badRequest(request, "structureId is empty");
			return;
		}
	}

	public void setSchoolService(SchoolService schoolService) {
		this.schoolService = schoolService;
	}

	public void setClassService(ClassService classService) {
		this.classService = classService;
	}

	public void setConversationNotification(ConversationNotification conversationNotification) {
		this.conversationNotification = conversationNotification;
	}

}
