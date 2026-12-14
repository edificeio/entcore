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

package org.entcore.directory.services.impl;

import fr.wseduc.webutils.Either;
import io.vertx.core.AsyncResult;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.eventbus.EventBus;
import io.vertx.core.eventbus.Message;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import org.entcore.common.neo4j.Neo4j;
import org.entcore.common.neo4j.Neo4jResult;
import org.entcore.common.neo4j.StatementsBuilder;
import org.entcore.common.user.UserInfos;
import org.entcore.common.user.UserUtils;
import org.entcore.common.user.dto.ManagedBy;
import org.entcore.common.user.dto.QuietHoursPreference;
import org.entcore.common.user.dto.TimezonePreference;
import org.entcore.common.utils.StringUtils;
import org.entcore.common.validation.StringValidation;
import org.entcore.directory.Directory;
import org.entcore.directory.pojo.structure.DefaultAuthModeConfig;
import org.entcore.directory.services.SchoolService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collector;
import java.util.stream.Collectors;

import static fr.wseduc.webutils.Utils.handlerToAsyncHandler;
import static org.entcore.common.neo4j.Neo4jResult.*;
import static org.entcore.common.user.DefaultFunctions.*;

public class DefaultSchoolService implements SchoolService {
	private static final Logger log = LoggerFactory.getLogger(DefaultSchoolService.class);
	private final int firstLevel = 1;
	private final int secondLevel = 2;
	private final JsonArray defaultStructureLevelsOfEducation = new JsonArray()
			.add(firstLevel)
			.add(secondLevel);
	private final JsonArray defaultStructureDistributions = new JsonArray();

	private final Neo4j neo = Neo4j.getInstance();
	private final EventBus eventBus;
	private String listUserMode = "multi";

	static final String EXCLUDE_ADMC_QUERY_FILTER = " NOT((u)-[:HAS_FUNCTION]->(:Function {externalId:'SUPER_ADMIN'})) ";

	/** Feeder sources of the accounts listed by {@link #listAafUsersCreatedAt}. */
	private static final List<String> AAF_CREATED_USERS_SOURCES = Arrays.asList("AAF", "AAF1D");

	public DefaultSchoolService(EventBus eventBus) {
		this.eventBus = eventBus;
	}

	public DefaultSchoolService setListUserMode(String listUserMode) {
		this.listUserMode = listUserMode;
		return this;
	}

	@Override
	public void create(JsonObject school, Handler<Either<String, JsonObject>> result) {
		JsonObject action = new JsonObject().put("action", "manual-create-structure")
				.put("data", school);
		eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validUniqueResultHandler(result)));
	}

	@Override
	public void get(String id, Handler<Either<String, JsonObject>> result) {
		String query =
				"match (s:`Structure`) where s.id = {id} or s.UAI = {id}" +
				"return s.id as id, s.externalId as externalId, s.UAI as UAI, s.name as name, s.city as city, s.address, " +
						"s.phone as phone , s.email as email, s.zipCode as zipCode, s.type as type";
		neo.execute(query, new JsonObject().put("id", id), validUniqueResultHandler(result));
	}
	@Override
	public void getByClassId(String classId, Handler<Either<String, JsonObject>> result) {
		String query =
				"match (c:`Class` {id : {id}})-[:BELONGS]->(s:`Structure`) " +
				"return s.id as id, s.UAI as UAI, s.name as name, s.externalId as externalId ";
		neo.execute(query, new JsonObject().put("id", classId), validUniqueResultHandler(result));
	}

	@Override
	public void listByUserId(String userId, Handler<Either<String, JsonArray>> results) {
		String query =
				"MATCH (u:User { id: {id}})-[:IN]->(g: Group)-[:DEPENDS]->(s:Structure) " +
				"OPTIONAL MATCH (s)-[r:HAS_ATTACHMENT]->(ps:Structure) " +
				"WITH s, COLLECT(DISTINCT {id: ps.id, name: ps.name}) as parents " +
				"RETURN DISTINCT s.id as id, s.UAI as UAI, s.name as name, " +
				"CASE WHEN any(p in parents where p <> {id: null, name: null}) THEN parents END as parents";
		neo.execute(query, new JsonObject().put("id", userId), validResultHandler(results));
	}

	@Override
	public void listAdmin(UserInfos userInfos, Handler<Either<String, JsonArray>> results) {
		if (userInfos == null) {
			results.handle(new Either.Left<String, JsonArray>("invalid.user"));
			return;
		}
		String condition = "";
		JsonObject params = new JsonObject();
		if (!userInfos.getFunctions().containsKey(SUPER_ADMIN) && !userInfos.getFunctions().containsKey(ADMIN_LOCAL)) {
			results.handle(new Either.Left<String, JsonArray>("forbidden"));
			return;
		} else if (!userInfos.getFunctions().containsKey(SUPER_ADMIN) && userInfos.getFunctions().containsKey(ADMIN_LOCAL)) {
			UserInfos.Function f = userInfos.getFunctions().get(ADMIN_LOCAL);
			List<String> scope = f.getScope();
			if (scope != null && !scope.isEmpty()) {
				condition = "WHERE s.id IN {structures} ";
				params.put("structures", new JsonArray(scope));
			}
		}
		String query =
				"MATCH (s:Structure) " + condition +
				"OPTIONAL MATCH (s)-[r:HAS_ATTACHMENT]->(ps:Structure) " +
				"WITH s, COLLECT({id: ps.id, name: ps.name}) as parents " +
				"RETURN s.id as id, s.UAI as UAI, s.name as name, s.externalId as externalId, s.timetable as timetable, s.punctualTimetable AS punctualTimetable, " +
				"s.hasApp as hasApp, s.ignoreMFA as ignoreMFA, s.levelsOfEducation as levelsOfEducation, s.distributions as distributions, s.manualName AS manualName, " +
				"s.feederName AS feederName, s.source AS source, s.exports as exports, " +
				"CASE WHEN any(p in parents where p <> {id: null, name: null}) THEN parents END as parents";

		neo.execute(query, params, result -> {
			Either<String, JsonArray> resultAsArray = validResult(result);
			if(resultAsArray.isRight()) {
				JsonArray structures = resultAsArray
						.right()
						.getValue()
						.stream()
						.map(JsonObject.class::cast)
						.map(structure -> structure
								.put("levelsOfEducation", structure.getJsonArray("levelsOfEducation", defaultStructureLevelsOfEducation))
								.put("distributions", structure.getJsonArray("distributions", defaultStructureDistributions)))
						.collect(Collector.of(JsonArray::new, JsonArray::add, JsonArray::add));
				resultAsArray = new Either.Right<>(structures);
			}
			results.handle(resultAsArray);
		});
	}

	@Override
	public void link(String structureId, String userId, Handler<Either<String, JsonObject>> result) {
		JsonObject action = new JsonObject()
				.put("action", "manual-add-user")
				.put("structureId", structureId)
				.put("userId", userId);
		eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validUniqueResultHandler(result)));
	}

	@Override
	public void unlink(String structureId, String userId, Handler<Either<String, JsonObject>> result) {
		JsonObject action = new JsonObject()
				.put("action", "manual-remove-user")
				.put("structureId", structureId)
				.put("userId", userId);
		eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validUniqueResultHandler(result)));
	}

	@Override
	public void isParent(String structureId, String parentStructureId, Handler<Either<String, Boolean>> handler) {
		final String query = "MATCH (s:Structure {id: {structureId}}) RETURN EXISTS(s-[:HAS_ATTACHMENT*1..]->(:Structure {id: {parentStructureId}})) AS exists";
		JsonObject params = new JsonObject().put("structureId", structureId).put("parentStructureId", parentStructureId);
		neo.execute(query.toString(), params, validUniqueResultHandler(exists -> {
			if (exists.isRight()) {
				Boolean res = exists.right().getValue().getBoolean("exists");
				handler.handle(new Either.Right<>(res != null ? res.booleanValue() : true));
			} else {
				handler.handle(new Either.Left<>(exists.left().getValue()));
			}
		}));
	}

	@Override
	public void defineParent(String structureId, String parentStructureId, Handler<Either<String, JsonObject>> handler) {
		JsonObject action = new JsonObject()
				.put("action", "manual-structure-attachment")
				.put("structureId", structureId)
				.put("parentStructureId", parentStructureId);
		eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validUniqueResultHandler(0, handler)));
	}

	@Override
	public void removeParent(String structureId, String parentStructureId, Handler<Either<String, JsonObject>> handler) {
		JsonObject action = new JsonObject()
			.put("action", "manual-structure-detachment")
			.put("structureId", structureId)
			.put("parentStructureId", parentStructureId);
		eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validUniqueResultHandler(handler)));
	}

	@Override
	public void listChildren(String structureId, Handler<Either<String, JsonArray>> results) {
		final String query = "MATCH (Structure {id: {structureId}})<-[r:HAS_ATTACHMENT*1..]-(s:Structure) RETURN COLLECT(s.id) AS children";
		JsonObject params = new JsonObject().put("structureId", structureId);
		neo.execute(query.toString(), params, validUniqueResultHandler(handler -> {
			if (handler.isRight()) {
				JsonArray children = handler.right().getValue().getJsonArray("children");
				results.handle(new Either.Right<>(children != null ? children : new JsonArray()));
			} else {
				results.handle(new Either.Left<>(handler.left().getValue()));
			}
		}));
	}


	@Override
	public void list(JsonArray fields, JsonArray structureIds, Handler<Either<String, JsonArray>> results) {
		if (fields == null || fields.isEmpty()) {
			fields = new JsonArray().add("id").add("externalId").add("name").add("UAI");
		}
		JsonObject params = new JsonObject();
		StringBuilder query = new StringBuilder();
		String filter = "";
		if (structureIds != null && !structureIds.isEmpty()) {
			filter = " WHERE s.id IN {ids} ";
			params.put("ids", structureIds);
		}
		query.append("MATCH (s:Structure) ").append(filter).append(" RETURN ");
		for (Object field : fields) {
			query.append(" s.").append(field).append(" as ").append(field).append(",");
		}
		query.deleteCharAt(query.length() - 1);
		neo.execute(query.toString(), params, validResultHandler(results));
	}

	@Override
	public void updateAndLog(UserInfos user, String structureId, JsonObject body, Handler<Either<String, JsonObject>> result) {
		JsonObject action = new JsonObject()
				.put("action", "manual-update-structure")
				.put("structureId", structureId)
				.put("data", body)
				.put("userId", user.getUserId())
				.put("userLogin", user.getLogin());
		eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validUniqueResultHandler(result)));
	}

	@Override
	public void update(String structureId, JsonObject body, Handler<Either<String, JsonObject>> result) {
		JsonObject action = new JsonObject()
				.put("action", "manual-update-structure")
				.put("structureId", structureId)
				.put("data", body);
		eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validUniqueResultHandler(result)));
	}

	@Override
	public void getLevels(String structureId, boolean inherit, UserInfos userInfos, Handler<Either<String, JsonArray>> results){
		String filter = inherit 
			  ? "MATCH (parent:Structure {id: {structureId}})<-[:HAS_ATTACHMENT*0..]-(s:Structure)<-[:DEPENDS]-(g:ProfileGroup)<-[:IN]-(u:User) "
			  : "MATCH (s:Structure {id: {structureId}})<-[:DEPENDS]-(g:ProfileGroup)<-[:IN]-(u:User) ";
		String condition =
				"WHERE has(u.level) ";
		String filter2 =
				"MATCH u-[:IN]->(:ProfileGroup)-[:DEPENDS]->(class:Class)-[:BELONGS]->(n) "+
				"WITH distinct u.level as name, collect(distinct {id: class.id, name: class.name}) as classes "+
				"RETURN distinct name, classes";

		JsonObject params = new JsonObject().put("structureId", structureId);

		//Admin check
		if (!userInfos.getFunctions().containsKey(SUPER_ADMIN) &&
				!userInfos.getFunctions().containsKey(ADMIN_LOCAL) &&
				!userInfos.getFunctions().containsKey(CLASS_ADMIN)) {
			results.handle(new Either.Left<String, JsonArray>("forbidden"));
			return;
		} else if (userInfos.getFunctions().containsKey(ADMIN_LOCAL)) {
			UserInfos.Function f = userInfos.getFunctions().get(ADMIN_LOCAL);
			List<String> scope = f.getScope();
			if (scope != null && !scope.isEmpty()) {
				condition += "AND s.id IN {scope} ";
				params.put("scope", new JsonArray(scope));
			}
		} else if(userInfos.getFunctions().containsKey(CLASS_ADMIN)){
			UserInfos.Function f = userInfos.getFunctions().get(CLASS_ADMIN);
			List<String> scope = f.getScope();
			if (scope != null && !scope.isEmpty()) {
				condition = "AND class.id IN {scope} ";
				params.put("scope", new JsonArray(scope));
			}
		}

		String query = filter + condition + filter2;

		neo.execute(query.toString(), params, validResultHandler(results));
	}

	@Override
	public void setLevelsOfEducation(String structureId, List<Integer> levelsOfEducations, Handler<Either<String, JsonObject>> handler) {
		String query =
				"MATCH (s:Structure {id: {structureId}}) " +
				"SET s.levelsOfEducation = {levelsOfEducation} " +
				"RETURN s.id as id, s.levelsOfEducation as levelsOfEducation";

		JsonObject params = new JsonObject()
				.put("structureId", structureId)
				.put("levelsOfEducation", levelsOfEducations);

		neo.execute(query, params, validUniqueResultHandler(handler));
	}

    @Override
    public void setDistributions(String structureId, List<String> distributions, Handler<Either<String, JsonObject>> handler) {
        String query =
                "MATCH (s:Structure {id: {structureId}}) " +
                        "SET s.distributions = {distributions} " +
                        "RETURN s.id as id, s.distributions as distributions";

        JsonObject params = new JsonObject()
                .put("structureId", structureId)
                .put("distributions", distributions);

        neo.execute(query, params, validUniqueResultHandler(handler));
    }


	@Override
	public void listSources(String structureId, Handler<Either<String, JsonArray>> result) {
		String query = 
			"MATCH (u:User)-[:IN]->(pg: ProfileGroup)-[:DEPENDS]->(s:Structure) " +
			"WHERE s.id = {structureId} " + 
			"RETURN collect(distinct u.source) as sources";

		JsonObject params = new JsonObject().put("structureId", structureId);
		neo.execute(query, params, Neo4jResult.validResultHandler(result));
	}
	
	@Override
	public void listAafFunctions(String structureId, Handler<Either<String, JsonArray>> result) {
		String query = 
			"MATCH (u:User)-[:IN]->(pg: ProfileGroup)-[:DEPENDS]->(s:Structure) " +
			"WHERE s.id = {structureId} " + 
			"RETURN collect(DISTINCT EXTRACT(function IN u.functions | split(function, \"$\"))) as aafFunctions";

		JsonObject params = new JsonObject().put("structureId", structureId);
		neo.execute(query, params, Neo4jResult.validResultHandler(result));
	}

	@Override
	public void getMetrics(String structureId, Handler<Either<String, JsonObject>> results){
		String query = "MATCH (s:Structure) " +
				"WHERE s.id = {structureId} " +
				"MATCH (u:User)-[:IN]->(pg:ProfileGroup)-[:DEPENDS]->(s)," +
				"(pg)-[:HAS_PROFILE]->(p:Profile) " +
				"WITH p, collect(distinct u) as allUsers " +
				"WITH p, FILTER(u IN allUsers WHERE u.activationCode IS NULL) as active, " +
				"FILTER(u IN allUsers WHERE NOT(u.activationCode IS NULL)) as inactive " +
				"WITH p, length (active) as active, length(inactive) as inactive " +
				"RETURN collect({profile: p.name, active: active, inactive: inactive}) as metrics";

		JsonObject params = new JsonObject().put("structureId", structureId);

		neo.execute(query.toString(), params, validUniqueResultHandler(results));
	}
	
	@Override
	public void quickSearchUsers(String structureId, String input, Handler<Either<String, JsonArray>> handler) {
		final String search = StringValidation.sanitize(input);
		String query =
			"MATCH (u:User)-[:IN]->(pg:ProfileGroup)-[:DEPENDS]->(s:Structure {id: {id}}) " +
			"WHERE u.displayNameSearchField CONTAINS {search} " +
			"OR u.lastNameSearchField CONTAINS {search} " +
			"OR u.firstNameSearchField CONTAINS {search} " +
			"RETURN distinct u.id as id, u.firstName as firstName, u.lastName as lastName, u.displayName as displayName " +
			"ORDER BY u.lastName";

		JsonObject params = new JsonObject()
				.put("id", structureId)
				.put("search", search);
		neo.execute(query, params, Neo4jResult.validResultHandler(handler));
	}

	@Override
	public void userList(String structureId, boolean listRemovedUsersInsteadOfNormalUsers, boolean isAdmc, Handler<Either<String, JsonArray>> handler) {
		String filter = "";
		if (!isAdmc) {
			filter = (listRemovedUsersInsteadOfNormalUsers ? "AND " : "WHERE ") + EXCLUDE_ADMC_QUERY_FILTER;
		}
		String userStructMatcher = listRemovedUsersInsteadOfNormalUsers == false
			? "MATCH (u:User)-[:IN]->(pg:ProfileGroup)-[:DEPENDS]->(s:Structure {id:{structureId}}) "
			: "MATCH (s:Structure {id:{structureId}}), " +
				"(u:User)-[:IN]->(pg:ProfileGroup) WHERE EXISTS(u.removedFromStructures) AND s.externalId IN (coalesce(u.removedFromStructures, [])) ";
		String query =
			userStructMatcher + filter +
			"OPTIONAL MATCH (u)-[:IN]->(:ProfileGroup)-[:DEPENDS]->(class: Class) " +
			"  WITH distinct u, s, CASE WHEN class IS NULL THEN [] ELSE COLLECT(distinct {id: class.id, name: class.name, externalId : class.externalId}) END as classes  ";
		if (!listRemovedUsersInsteadOfNormalUsers) {
			query += "OPTIONAL MATCH (u)-[dd: DUPLICATE]-(dupDet: User) " +
					" WHERE EXISTS(dupDet.removedFromStructures) AND SIZE(dupDet.removedFromStructures) > 0 " +
					"	AND (NOT EXISTS(dupDet.structures) OR SIZE(dupDet.structures) = 0) " +
					" WITH  u, s, classes, dupDet, dd, " +
					" CASE WHEN dupDet IS NULL THEN [] ELSE COLLECT(distinct { id: dupDet.id, firstName: dupDet.firstName, lastName: dupDet.lastName, score: dd.score, code: dupDet.activationCode, structures: [] }) END as dupsDet ";
		} else {
			query += " WITH u, s, classes, [] as  dupsDet ";
		}
		query += "OPTIONAL MATCH (u)-[d: DUPLICATE]-(duplicate: User)-[:IN]->(:ProfileGroup)-[:DEPENDS]->(sd: Structure) " +
			"  WITH distinct u, classes, collect({id: sd.id, name: sd.name}) as structuresDup, duplicate, d, dupsDet " +
			"OPTIONAL MATCH (u)-[:IN]->(:ProfileGroup)-[:DEPENDS]->(struct: Structure) " +
			"  WITH distinct u, classes, structuresDup, " +
			"  CASE WHEN duplicate IS NULL THEN [] ELSE COLLECT(distinct { id: duplicate.id, firstName: duplicate.firstName, lastName: duplicate.lastName, score: d.score, code: duplicate.activationCode, structures: structuresDup }) END + dupsDet as duplicates, " +
			"  COLLECT (distinct {id: struct.id, name: struct.name, externalId: struct.externalId}) as structures " +
			"OPTIONAL MATCH (u)-[:IN]->(fgroup: FunctionalGroup) " +
			"  WITH distinct u, classes, structuresDup, duplicates, structures, CASE WHEN fgroup IS NULL THEN [] ELSE COLLECT(distinct fgroup.name) END as functionalGroups " +
			"OPTIONAL MATCH (u)-[:IN]->(mgroup: ManualGroup) " +
			"  WITH distinct u, classes, structuresDup, duplicates, structures, functionalGroups, CASE WHEN mgroup IS NULL THEN [] ELSE COLLECT(distinct mgroup.name) END as manualGroups " +
			"OPTIONAL MATCH (u)-[rf:HAS_FUNCTION]->(f:Function) " +
			"  WITH distinct u, classes, structuresDup, duplicates, structures, functionalGroups, manualGroups, CASE WHEN f IS NULL THEN [] ELSE COLLECT(distinct [f.externalId, rf.scope]) END as functions " +
			"OPTIONAL MATCH (u)-[:HAS_POSITION]->(p:UserPosition)-[:IN]->(:Structure {id:{structureId}}) " +
			"  WITH distinct u, classes, structuresDup, duplicates, structures, functionalGroups, manualGroups, functions, CASE WHEN p IS NULL THEN [] ELSE COLLECT(distinct {id: p.id}) END as userPositions " +
			"RETURN DISTINCT " +
			"u.id as id, u.profiles[0] as type, u.activationCode as code, u.login as login," +
			"u.firstName as firstName, u.lastName as lastName, u.displayName as displayName," +
			"u.source as source, u.deleteDate as deleteDate, u.disappearanceDate as disappearanceDate, u.blocked as blocked, u.created as creationDate, u.removedFromStructures AS removedFromStructures, " +
			"EXTRACT(function IN u.functions | split(function, \"$\")) as aafFunctions," +
			" classes, functionalGroups, manualGroups, functions, duplicates, structures, userPositions " +
			"ORDER BY lastName, firstName ";
		if("none".equals(listUserMode)){
			//do not include presuppressed user
		}else if("mono".equals(listUserMode)){
			//include presuppressed (mono etab)
			query += " UNION " +
					"MATCH (s: Structure) WHERE s.id = {structureId} WITH s " +
					"MATCH (u: User)-[:HAS_RELATIONSHIPS]->(b: Backup) WHERE {structureId} IN b.structureIds AND EXISTS(u.deleteDate)" +
					"WITH u, b, s " +
					"RETURN DISTINCT u.id as id, u.profiles[0] as type, u.activationCode as code, u.login as login, u.firstName as firstName, u.lastName as lastName, u.displayName as displayName, " +
					"u.source as source, u.deleteDate as deleteDate, u.disappearanceDate as disappearanceDate, u.blocked as blocked, u.created as creationDate, u.removedFromStructures as removedFromStructures, " +
					"[] as aafFunctions, [] as classes, [] as functionalGroups, [] as manualGroups, [] as functions, [] as duplicates, " +
					"COLLECT(distinct {id: s.id, name: s.name, externalId: s.externalId}) as structures, [] as userPositions " +
					"ORDER BY lastName, firstName ";
		}else{
			//include presuppressed (multi etab)
			query += " UNION " +
					"MATCH (u: User)-[:HAS_RELATIONSHIPS]->(b: Backup) " +
					"WHERE {structureId} IN b.structureIds AND EXISTS(u.deleteDate)" +
					"MATCH (s: Structure) " +
					"WHERE s.id IN b.structureIds " +
					"WITH u, b, s " +
					"RETURN DISTINCT u.id as id, u.profiles[0] as type, u.activationCode as code, u.login as login, u.firstName as firstName, u.lastName as lastName, u.displayName as displayName, " +
					"u.source as source, u.deleteDate as deleteDate, u.disappearanceDate as disappearanceDate, u.blocked as blocked, u.created as creationDate, u.removedFromStructures as removedFromStructures, " +
					"[] as aafFunctions, [] as classes, [] as functionalGroups, [] as manualGroups, [] as functions, [] as duplicates, " +
					"COLLECT(distinct {id: s.id, name: s.name, externalId: s.externalId}) as structures, [] as userPositions " +
					"ORDER BY lastName, firstName ";
		}
		JsonObject params = new JsonObject().put("structureId", structureId);
		neo.execute(query, params, Neo4jResult.validResultHandler(handler));
	}

	@Override
	public Future<JsonObject> listAafUsersCreatedAt(String structureId, String date, String lastName, String firstName,
													int offset, int limit) {
		final JsonObject params = new JsonObject()
				.put("structureId", structureId)
				.put("date", date)
				.put("sources", new JsonArray(new ArrayList<>(AAF_CREATED_USERS_SOURCES)))
				.put("offset", offset)
				.put("limit", limit);

		final String baseQuery = "MATCH (:Structure {id: {structureId}})<-[:HAS_ATTACHMENT*0..]-(:Structure)<-[:DEPENDS]-(:ProfileGroup)<-[:IN]-(u:User) " +
						"WHERE u.source IN {sources} AND u.created STARTS WITH {date} ";

		final StringBuilder match = new StringBuilder(baseQuery);
		// Same normalization as the feeder uses to fill lastNameSearchField / firstNameSearchField
		final String lastNameSearch = StringUtils.isEmpty(lastName) ? "" : StringValidation.sanitize(lastName);
		if (!lastNameSearch.isEmpty()) {
			match.append("AND u.lastNameSearchField STARTS WITH {lastName} ");
			params.put("lastName", lastNameSearch);
		}
		final String firstNameSearch = StringUtils.isEmpty(firstName) ? "" : StringValidation.sanitize(firstName);
		if (!firstNameSearch.isEmpty()) {
			match.append("AND u.firstNameSearchField STARTS WITH {firstName} ");
			params.put("firstName", firstNameSearch);
		}

		final String countQuery = match + "RETURN count(DISTINCT u) as total";
		// The page is cut before fetching the structures, so that only the users of the page are expanded.
		// Ordering on the id after the names keeps the pages stable between two calls.
		final String listQuery = match +
				"WITH DISTINCT u " +
				"ORDER BY u.lastName, u.firstName, u.id " +
				"SKIP {offset} LIMIT {limit} " +
				"OPTIONAL MATCH (u)-[:IN]->(:ProfileGroup)-[:DEPENDS]->(s:Structure) " +
				"WITH u, COLLECT(DISTINCT CASE WHEN s IS NULL THEN NULL ELSE {id: s.id, name: s.name} END) as structures " +
				"RETURN u.id as id, u.lastName as lastName, u.firstName as firstName, " +
				"head(u.profiles) as type, structures " +
				"ORDER BY lastName, firstName, id";

		final Promise<JsonObject> countPromise = Promise.promise();
		neo.execute(countQuery, params, validUniqueResultHandler(either -> {
			if (either.isRight()) {
				countPromise.complete(either.right().getValue());
			} else {
				countPromise.fail(either.left().getValue());
			}
		}));
		final Promise<JsonArray> usersPromise = Promise.promise();
		neo.execute(listQuery, params, validResultHandler(either -> {
			if (either.isRight()) {
				usersPromise.complete(either.right().getValue());
			} else {
				usersPromise.fail(either.left().getValue());
			}
		}));

		return Future.all(countPromise.future(), usersPromise.future())
				.map(all -> new JsonObject()
						.put("total", countPromise.future().result().getInteger("total", 0))
						.put("offset", offset)
						.put("limit", limit)
						.put("users", usersPromise.future().result()))
				.onFailure(th -> log.error("[listAafUsersCreatedAt] Error listing the users created on " + date
						+ " in structure " + structureId, th));
	}

	@Override
	public void blockUsers(String structureId, String profile, boolean block, boolean isAdmc, Handler<JsonObject> handler) {
		String filter = "";
		if (!isAdmc) {
			filter = "AND " + EXCLUDE_ADMC_QUERY_FILTER;
		}
		String query =
			"MATCH (s:Structure {id:{structureId}})<-[:DEPENDS]-(g:ProfileGroup)<-[:IN]-(u:User) " +
			"WHERE g.name ENDS WITH {profile} " + filter +
			"SET u.blocked = {blocked} " +
			"RETURN COLLECT(DISTINCT u.id) as usersId";
		JsonObject params = new JsonObject()
				.put("structureId", structureId)
				.put("profile", profile)
				.put("blocked", block);
		neo.execute(query, params, new Handler<Message<JsonObject>>() {
			@Override
			public void handle(Message<JsonObject> r) { ;
				handler.handle(r.body());
			}
		});
	}

	@Override
	public void searchCriteria(List<String> structures, boolean getClassesForMonoEtabOnly, Handler<Either<String, JsonObject>> handler) {
		final StringBuilder query = new StringBuilder();
		query.append("MATCH (s:Structure) WHERE s.id IN {structures} ");

		if (getClassesForMonoEtabOnly) {
			if(structures != null && structures.size() == 1) {
				query.append("OPTIONAL MATCH (s)<-[:BELONGS]-(c:Class) ");
			}
		} else {
			query.append("OPTIONAL MATCH (s)<-[:BELONGS]-(c:Class) ");
		}

		query.append("OPTIONAL MATCH (s)<-[:DEPENDS]-(fg:FunctionGroup) ");
		query.append("OPTIONAL MATCH (s)<-[:DEPENDS]-(htg:HTGroup) ");
		query.append("OPTIONAL MATCH (s)<-[:DEPENDS]-(dirg:DirectionGroup) WHERE {1d} IN COALESCE(s.levelsOfEducation, {defLoe})");
		query.append("RETURN COLLECT(DISTINCT { id: s.id, name: s.name}) as structures, ");

		if (getClassesForMonoEtabOnly) {
			if (structures != null && structures.size() == 1) {
				query.append("FILTER(c IN COLLECT(DISTINCT { id: c.id, name: c.name}) WHERE NOT(c.id IS NULL)) as classes, ");
			}
		} else {
			query.append("FILTER(c IN COLLECT(DISTINCT { id: c.id, name: c.name}) WHERE NOT(c.id IS NULL)) as classes, ");
		}

		query.append("COLLECT(DISTINCT fg.filter) " +
									" + CASE WHEN LENGTH(COLLECT(distinct htg)) = 0 THEN [] ELSE 'HeadTeacher' END " +
									" + CASE WHEN LENGTH(COLLECT(distinct dirg)) = 0 THEN [] ELSE 'Direction' END " +
									" as functions, ");
		query.append("['Teacher', 'Personnel', 'Student', 'Relative', 'Guest'] as profiles, ");
		query.append("['ManualGroup','FunctionalGroup','CommunityGroup'] as groupTypes");

		JsonObject params = new JsonObject().put("structures", new JsonArray(structures)).put("1d", firstLevel).put("defLoe", defaultStructureLevelsOfEducation);
		neo.execute(query.toString(), params, validUniqueResultHandler(handler));
	}

	@Override
	public void getClasses(String structureId, Handler<Either<String, JsonObject>> handler) {
		String query = "MATCH (s: Structure {id: {structureId}})<-[:BELONGS]-(c:Class) " +
				"RETURN FILTER(c IN COLLECT(DISTINCT { id: c.id, label: c.name }) WHERE NOT(c.id IS NULL)) as classes";
		neo.execute(query, new JsonObject().put("structureId", structureId), validUniqueResultHandler(handler));
	}

	@Override
	public void massDistributionEducationMobileApp(JsonArray data, Integer transactionId, Boolean commit, Handler<Either<String, JsonObject>> handler) {

		StatementsBuilder s = new StatementsBuilder();

		data.forEach(entry -> {

			JsonObject jo = (JsonObject) entry;
			String structureId = jo.getString("ent_structure_id");
			String distribution = jo.getString("distribution");
			List<String> distributions = StringUtils.isEmpty(distribution) ? Collections.EMPTY_LIST :
					Arrays.stream(distribution.split(",")).collect(Collectors.toList());
			String education = jo.getString("education");
			List<Long> education_levels = StringUtils.isEmpty(education) ? Collections.EMPTY_LIST :
					Arrays.stream(education.split(",")).mapToLong(Long::parseLong).boxed().collect(Collectors.toList());
			Boolean hasApp = jo.getBoolean("hasApp");
			Boolean ignoreMFA = jo.getBoolean("ignoreMFA");

			if (structureId != null) {
				String query = "MATCH (s:Structure {id: {structureId}}) " +
						"SET s.levelsOfEducation = {levelsOfEducation} " +
						"SET s.distributions = {distributions} " +
						"SET s.ignoreMFA = {ignoreMFA} " +
						"SET s.hasApp = {hasApp}";

				JsonObject params = new JsonObject().put("structureId", structureId)
						.put("levelsOfEducation", education_levels)
						.put("distributions", distributions)
						.put("ignoreMFA", ignoreMFA)
						.put("hasApp", hasApp);

				s.add(query, params);
			}

		});

		neo.executeTransaction(s.build(), transactionId, commit.booleanValue(), validEmptyHandler(handler));
	}

	@Override
	public void resetName(String structureId, Handler<Either<String, JsonObject>> handler)
	{
		String query = "MATCH (s:Structure {id:{structureId}}) SET s.manualName = false, s.name = coalesce(s.feederName, s.name)";
		JsonObject params = new JsonObject().put("structureId", structureId);
		neo.execute(query, params, validEmptyHandler(handler));
	}

	@Override
	public void getActivationInfos(JsonArray structureIds, Handler<Either<String, JsonArray>> handler) {
		StringBuilder query = new StringBuilder();
		query.append("MATCH (s:Structure) WHERE s.id IN {structures} WITH s ");
		query.append("MATCH (u:User)-[:IN]->(pg:ProfileGroup)-[:DEPENDS]->(s)" );
		query.append("WITH s, COLLECT(DISTINCT u) AS uu ");
		query.append("UNWIND uu AS u ");
		query.append("WITH s, HEAD(u.profiles) AS p, HAS(u.activationCode) AS unactive ");
		query.append("RETURN s.id AS id, ");
		query.append("SUM(CASE WHEN NOT(unactive) THEN 1 ELSE 0 END) AS activated, ");
		query.append("SUM(CASE WHEN unactive THEN 1 ELSE 0 END) AS notactivated, ");
		query.append("SUM(CASE WHEN p = \"Teacher\" AND NOT(unactive) THEN 1 ELSE 0 END) AS teacherActivated, ");
		query.append("SUM(CASE WHEN p = \"Teacher\" AND unactive THEN 1 ELSE 0 END) AS teacherUnactivated, ");
		query.append("SUM(CASE WHEN p = \"Student\" AND NOT(unactive) THEN 1 ELSE 0 END) AS studentActivated, ");
		query.append("SUM(CASE WHEN p = \"Student\" AND unactive THEN 1 ELSE 0 END) AS studentUnactivated ");

		JsonObject params = new JsonObject().put("structures", structureIds);
		neo.execute(query.toString(), params, validResultHandler(handler));
	}

	@Override
	public void getUsersActivity(JsonArray userIds, Handler<Either<String, JsonArray>> handler) {
		StringBuilder query = new StringBuilder();

		query.append("MATCH (u:User) WHERE u.id IN {users} ");
		query.append("RETURN u.id as id, u.lastLogin AS lastlogin, ");
		query.append("(CASE WHEN u.lastLogin IS NULL THEN FALSE ELSE TRUE END) AS isactive");

		JsonObject params = new JsonObject().put("users", userIds);
		neo.execute(query.toString(), params, validResultHandler(handler));
	}

	@Override
	public void getStructureNameByUAI(JsonArray uais, Handler<Either<String, JsonArray>> handler) {
		StringBuilder query = new StringBuilder();
		query.append("MATCH (s:Structure) WHERE s.UAI IN {uais} ");
		query.append("RETURN s.name AS name, s.UAI as UAI");
		JsonArray uaiUppercase = new JsonArray(uais.stream().map(uai -> uai.toString().toUpperCase()).collect(Collectors.toList()));
		JsonObject params = new JsonObject().put("uais", uaiUppercase);
		neo.execute(query.toString(), params, validResultHandler(handler));
	}

	@Override
	public void duplicateStructureSettings(String structureId, JsonArray targetUAIs, JsonObject options,
					 Handler<Either<String, JsonObject>> handler) {
		List<String> list = targetUAIs.getList();
		StatementsBuilder builder = new StatementsBuilder();
		for (int i = 0; i < list.size(); i+=10) {
			List<String> sublist = list.subList(i, Math.min((i+10), list.size()));
			duplicate(structureId, new JsonArray(sublist), options, builder);
		}
		neo.executeTransaction(builder.build(), null, true, validEmptyHandler(handler));
	}

	private void duplicate(String structureId, JsonArray targetUAIs, JsonObject options, StatementsBuilder builder) {
		final boolean setApplications = options.getBoolean("setApplications", true),
				setWidget = options.getBoolean("setWidgets", true),
				setDistribution = options.getBoolean("setDistribution", true),
				setEducation = options.getBoolean("setEducation", true),
				setHasApp = options.getBoolean("setHasApp", true),
				setDefaultAuth = options.getBoolean("setDefaultAuth", false),
				setQuietHoursSetting = options.getBoolean("setQuietHoursSetting", false);
		if (setApplications) {
			buildDuplicateQuery(structureId, targetUAIs, builder, "Role", "ProfileGroup");
			buildDuplicateQuery(structureId, targetUAIs, builder, "Role", "FunctionGroup");
		}
		if (setWidget) {
			buildDuplicateQuery(structureId, targetUAIs, builder, "Widget", "ProfileGroup");
			buildDuplicateQuery(structureId, targetUAIs, builder, "Widget", "FunctionGroup");
		}
		if (setDefaultAuth) {
			buildDuplicateDefaultAuthQuery(structureId, targetUAIs, builder);
		}
		if (setDistribution || setEducation || setHasApp || setQuietHoursSetting) {
			String structureUpdateQuery = "MATCH (s:Structure {id:{structureId}}), (s2:Structure) " +
					"WHERE s2.UAI IN {uais} SET ";
			if (setDistribution) {
				structureUpdateQuery += "s2.distributions = s.distributions,";
			}
			if (setEducation) {
				structureUpdateQuery += "s2.levelsOfEducation = s.levelsOfEducation,";
			}
			if (setHasApp) {
				structureUpdateQuery += "s2.hasApp = s.hasApp,";
			}
			if (setQuietHoursSetting) {
				structureUpdateQuery += " s2.notificationTimezone =  s.notificationTimezone, s2.notificationQuietHours = s.notificationQuietHours,";
			}
			// removing lastComma
			structureUpdateQuery = structureUpdateQuery.substring(0, structureUpdateQuery.length()-1);

			final JsonObject params = new JsonObject().put("structureId", structureId).put("uais", targetUAIs);
			builder.add(structureUpdateQuery, params);
		}
		if (setQuietHoursSetting) {
			final String updateQuery =
					"MATCH (s:Structure) " +
					"WHERE s.UAI in {uais} AND (s.notificationTimezone IS NOT NULL OR s.notificationQuietHours IS NOT NULL) " +
					"WITH s " +
					"MATCH (s)<-[:DEPENDS]-(:ProfileGroup)<-[:IN]-(u:User) " +
					"WITH s, collect(DISTINCT u) AS allUsers " +
					"UNWIND allUsers AS u " +
					"OPTIONAL MATCH (u)-[:PREFERS]->(uac:UserAppConf) " +
					"WITH s, u, uac, " +
					"  (s.notificationTimezone IS NOT NULL AND (uac IS NULL OR uac.timezone IS NULL OR NOT uac.timezone CONTAINS {userManagedMarker})) AS shouldUpdateTimezone, " +
					"  (s.notificationQuietHours IS NOT NULL AND (uac IS NULL OR uac.quietHours IS NULL OR NOT uac.quietHours CONTAINS {userManagedMarker})) AS shouldUpdateQuietHours " +
					"WHERE shouldUpdateTimezone OR shouldUpdateQuietHours " +
					"MERGE (u)-[:PREFERS]->(uac2:UserAppConf) " +
					"FOREACH (_ IN CASE WHEN shouldUpdateTimezone THEN [1] ELSE [] END | SET uac2.timezone = s.notificationTimezone) " +
					"FOREACH (_ IN CASE WHEN shouldUpdateQuietHours THEN [1] ELSE [] END | SET uac2.quietHours = s.notificationQuietHours) ";
			final JsonObject params = new JsonObject().put("uais", targetUAIs).put("userManagedMarker", USER_MANAGED_MARKER);;
			builder.add(updateQuery, params);
		}
	}

	private void buildDuplicateQuery(String structureId, JsonArray targetUAIs, StatementsBuilder builder, String nodeType, String groupType) {
		final JsonObject params = new JsonObject().put("structureId", structureId).put("uais", targetUAIs);
		final String deleteExistingQuery = "MATCH (r:"+nodeType+")<-[a:AUTHORIZED]-(:"+groupType+")-[:DEPENDS]->(s:Structure) " +
				"WHERE s.UAI in {uais} " +
				"AND NOT (:External)-[:PROVIDE]->(:Action)<-[:AUTHORIZE]-(r) " +
				"DELETE a";
		builder.add(deleteExistingQuery, params);
		final String duplicateQuery = "MATCH (s:Structure {id:{structureId}})<-[:DEPENDS]-(g1:"+groupType+")-[a:AUTHORIZED]->(r:"+nodeType+"), " +
				"(s2:Structure)<-[:DEPENDS]-(g2:"+groupType+") " +
				"WHERE NOT (:External)-[:PROVIDE]->(:Action)<-[:AUTHORIZE]-(r) " +
				"AND s2.UAI IN {uais} AND g2.name ENDS WITH LAST(SPLIT(g1.name, '-')) AND g1.id <> g2.id " +
				"MERGE (g2)-[a2:AUTHORIZED]->(r)" +
				"ON CREATE SET a2.mandatory = a.mandatory";
		builder.add(duplicateQuery, params);
	}

	private void buildDuplicateDefaultAuthQuery(String structureId, JsonArray targetUAIs, StatementsBuilder builder) {
		final JsonObject params = new JsonObject().put("structureId", structureId).put("uais", targetUAIs);
		final String deleteExistingQuery = "MATCH (s2:Structure)-[:HAS_AUTH_DEFAULT]->(d:AuthDefault) " +
				"WHERE s2.UAI IN {uais} " +
				"DETACH DELETE d";
		builder.add(deleteExistingQuery, params);
		final String duplicateQuery = "MATCH (s:Structure {id:{structureId}})-[:HAS_AUTH_DEFAULT]->(d:AuthDefault), (s2:Structure) " +
				"WHERE s2.UAI IN {uais} " +
				"MERGE (s2)-[:HAS_AUTH_DEFAULT]->(:AuthDefault { profile: d.profile, auth: d.auth })";
		builder.add(duplicateQuery, params);
	}

	@Override
	public void checkGAR(JsonArray uais, Handler<Either<String, JsonArray>> handler) {
		final String query = "MATCH (s:Structure) WHERE s.source IN ['AAF', 'AAF1D'] AND s.UAI IN {uais} " +
				"MATCH s<-[:DEPENDS]-(g:ProfileGroup)<-[:IN]-(u:User) " +
				"WITH s, count(u) as users where users > 0 RETURN DISTINCT s.name AS name, s.UAI as UAI";
		JsonArray uaiUppercase = new JsonArray(uais.stream().map(uai -> uai.toString().toUpperCase()).collect(Collectors.toList()));
		JsonObject params = new JsonObject().put("uais", uaiUppercase);
		neo.execute(query, params, validResultHandler(handler));
	}

	@Override
	public void activateGar(String garId, JsonArray targetUAIs, String groupName, String appName, String roleName, JsonObject raAssignmentPolicy, Handler<Either<String, JsonObject>> handler) {
		final List<String> list = targetUAIs.getList();
		final AtomicInteger countDown = new AtomicInteger(list.size());
		final JsonArray errors = new JsonArray();

		for (String uai : list) {
			activateGar(garId, uai, groupName, appName, roleName, raAssignmentPolicy, result -> {
				if (result.isLeft()) {
					final JsonObject error = result.left().getValue();
					errors.add(error.getString("uai"));
					log.error(error.getString("error") + error.getString("uai"));
				}

				if (countDown.decrementAndGet() == 0) {
					handler.handle(new Either.Right<>(new JsonObject().put("errors", errors)));
				}
            });
		}
	}

	private void activateGar(String garId, String uai, String groupName, String appName, String roleName, JsonObject raAssignmentPolicy, Handler<Either<JsonObject, JsonObject>> handler) {
		final String query = "MATCH (s:Structure {UAI:{uai}}) OPTIONAL MATCH (s)<-[:DEPENDS]-(g:ManualGroup{name:{groupName}}) SET " +
				"s.exports = CASE WHEN ('GAR-' + {garId}) IN coalesce(s.exports, []) then s.exports " +
				"WHEN ANY(x IN coalesce(s.exports, []) WHERE x starts WITH 'GAR-') then [x IN s.exports | CASE WHEN x STARTS WITH 'GAR-' THEN 'GAR-' + {garId} ELSE x END] " +
				"ELSE coalesce(s.exports, []) + ('GAR-' + {garId}) END return s.id as structureId, s.source as source, g.id as groupId";

		final JsonObject params = new JsonObject().put("uai", uai).put("garId", garId).put("groupName", groupName);
		neo.execute(query, params, validUniqueResultHandler(either -> {
			if (either.isLeft()) {
				handler.handle(new Either.Left<>(new JsonObject().put("error", "Failed to deploy GAR structure : ").put("uai", uai)));
				return;
			}
			JsonObject result = either.right().getValue();
			if (result.getValue("structureId") == null) {
				handler.handle(new Either.Left<>(new JsonObject().put("error", "Failed to deploy GAR structure : ").put("uai", uai)));
				return;
			}
			final String source = result.getString("source");

			final JsonObject group = new JsonObject().put("name", groupName).put("groupDisplayName", groupName);
			group.put("id", result.getValue("groupId"));
			group.put("lockDelete", true);

			JsonObject action = new JsonObject()
					.put("action", "manual-create-group")
					.put("structureId", result.getValue("structureId"))
					.put("group", group);
			eventBus.request("entcore.feeder", action, (Handler<AsyncResult<Message<JsonObject>>>) groupResult -> {
				if (groupResult.failed()) {
					handler.handle(new Either.Left<>(new JsonObject().put("error", "Failed to create GAR group : ").put("uai", uai)));
					return;
				}

				String groupId = groupResult.result().body()
						.getJsonArray("results")
						.getJsonArray(0)
						.getJsonObject(0).getString("id");

				StatementsBuilder builder = new StatementsBuilder();
				final String authorizedQuery = "MATCH (a:Application {name:{appName}})-[]->(ac:Action)<-[]-(r:Role), (g:Group {id:{groupId}}) " +
						" CREATE UNIQUE (g)-[:AUTHORIZED]->(r)";
				final JsonObject authorizedParams = new JsonObject().put("appName", appName).put("groupId", groupId);
				builder.add(authorizedQuery, authorizedParams);

				String populateQuery = "MATCH (s:Structure {UAI: {uai}})<-[:DEPENDS]-(g:ManualGroup {id: {groupId} }), (s)<-[:DEPENDS]-(pg:ProfileGroup)<-[:IN]-(u:User) ";

				if ("AAF1D".equals(source) && raAssignmentPolicy != null && raAssignmentPolicy.containsKey(garId) && "teacher".equalsIgnoreCase(raAssignmentPolicy.getString(garId))) {
					populateQuery += "WHERE pg.filter = 'Teacher' ";
				} else {
					populateQuery += "WHERE pg.filter IN ['Teacher','Personnel'] AND ANY(function IN u.functions WHERE function CONTAINS '$DIR$' OR function CONTAINS '$DOC$' OR function CONTAINS '$DIRECTION') ";
				}
				populateQuery += "CREATE UNIQUE u-[:IN {source:'MANUAL'}]->g";
				final JsonObject populateParams = new JsonObject().put("uai", uai).put("groupId", groupId);
				builder.add(populateQuery, populateParams);

				final String affectQuery = "MATCH (r:Role {name : {roleName}}), (s:Structure {UAI:{uai}})-[:DEPENDS]-(pg:ProfileGroup) WHERE NOT pg.filter IN ['Guest','Relative'] " +
						"CREATE UNIQUE (pg)-[:AUTHORIZED]->(r)";
				final JsonObject affectParams = new JsonObject().put("roleName", roleName).put("uai", uai);
				builder.add(affectQuery, affectParams);

				neo.executeTransaction(builder.build(), null, true, res -> {
                    if ("ok".equals(res.body().getString("status"))) {
                        handler.handle(new Either.Right<>(new JsonObject()));
                    } else {
                        handler.handle(new Either.Left<>(new JsonObject().put("error", "Failed to authorise and populate GAR group : ").put("uai", uai)));
                    }
                });
			});
		}));
	}

	@Override
	public Future<JsonArray> listContacts(String structureId) {
		final Promise<JsonArray> promise = Promise.promise();
		final String query =
				"MATCH (s:Structure {id: {structureId}})<-[:DEPENDS]-(g:Group)<-[:IN]-(u:User) " +
				"WHERE has(u.email) AND ((g:ProfileGroup AND g.filter IN ['Personnel', 'Teacher']) " +
				"OR (g:FunctionGroup AND g.filter = 'AdminLocal')) " +
				"RETURN DISTINCT u.id AS userId, u.email AS email, head(u.profiles) AS profile";
		final JsonObject params = new JsonObject().put("structureId", structureId);

		neo.execute(query, params, validResultHandler(results -> {
			if (results.isRight()) {
				promise.complete(results.right().getValue());
			} else {
				promise.fail(results.left().getValue());
			}
		}));
		return promise.future();
	}

	@Override
	public Future<JsonObject> getVisibleUserbookStructure(String userId, String structureId) {
		return listUserbookStructureCandidates(structureId).compose(candidates -> {
			final Set<String> candidateIds = new LinkedHashSet<>();
			for (String key : Arrays.asList("users", "classGroups", "manualGroups")) {
				candidates.getJsonArray(key).forEach(o -> candidateIds.add(((JsonObject) o).getString("id")));
			}
			return UserUtils.filterFewOrGetAllVisibles(eventBus, userId, new JsonArray(new ArrayList<>(candidateIds)), false)
					.map(visibles -> keepVisibles(candidates, visibles.stream()
							.map(o -> ((JsonObject) o).getString("id"))
							.collect(Collectors.toSet())));
		});
	}

	/**
	 * Every user and group the userbook page of a structure may show, without any visibility filter.
	 * The class groups are not restricted to profile groups : like the query this replaces, any group
	 * attached to a class counts. A group attached to several classes gives one row per class.
	 * @return { users: [{type, id, displayName, mood, photo}],
	 * classGroups: [{id, name, groupDisplayName, classId, className, classLevel}],
	 * manualGroups: [{id, name, groupDisplayName}] }
	 */
	Future<JsonObject> listUserbookStructureCandidates(String structureId) {
		final Promise<JsonObject> promise = Promise.promise();
		final JsonObject params = new JsonObject().put("structureId", structureId);
		final StatementsBuilder statements = new StatementsBuilder()
				.add("MATCH (s:Structure {id: {structureId}})<-[:DEPENDS]-(pg:ProfileGroup)" +
						"-[:HAS_PROFILE]->(p:Profile {name: 'Personnel'}), (u:User)-[:IN]->pg " +
						"OPTIONAL MATCH (u)-[:USERBOOK]->(ub:UserBook) " +
						"RETURN DISTINCT p.name as type, u.id as id, u.displayName as displayName, " +
						"ub.mood as mood, ub.picture as photo " +
						"ORDER BY type DESC, displayName ", params)
				.add("MATCH (s:Structure {id: {structureId}})<-[:BELONGS]-(c:Class)<-[:DEPENDS]-(g:Group) " +
						"RETURN DISTINCT g.id as id, g.name as name, g.groupDisplayName as groupDisplayName, " +
						"c.id as classId, c.name as className, c.level as classLevel ", params)
				.add("MATCH (s:Structure {id: {structureId}})<-[:BELONGS*0..1]-(c)<-[:DEPENDS]-(g:ManualGroup) " +
						"WHERE ALL(label IN labels(c) WHERE label IN ['Structure', 'Class']) " +
						"RETURN DISTINCT g.id as id, g.name as name, g.groupDisplayName as groupDisplayName " +
						"ORDER BY name ASC ", params);
		neo.executeTransaction(statements.build(), null, true, validResultsHandler(results -> {
			if (results.isRight()) {
				final JsonArray r = results.right().getValue();
				promise.complete(new JsonObject()
						.put("users", r.getJsonArray(0))
						.put("classGroups", r.getJsonArray(1))
						.put("manualGroups", r.getJsonArray(2)));
			} else {
				promise.fail(results.left().getValue());
			}
		}));
		return promise.future();
	}

	/**
	 * Keep the candidates whose id is visible, and shape them as the userbook structure response :
	 * a class is listed as soon as one of its groups is visible.
	 */
	static JsonObject keepVisibles(JsonObject candidates, Set<String> visibleIds) {
		final Map<String, JsonObject> classes = new LinkedHashMap<>();
		final Map<String, JsonObject> classGroups = new LinkedHashMap<>();
		candidates.getJsonArray("classGroups").stream()
				.map(JsonObject.class::cast)
				.filter(row -> visibleIds.contains(row.getString("id")))
				.forEach(row -> {
					classes.putIfAbsent(row.getString("classId"), new JsonObject()
							.put("id", row.getString("classId"))
							.put("name", row.getString("className"))
							.put("level", row.getValue("classLevel")));
					classGroups.putIfAbsent(row.getString("id"), new JsonObject()
							.put("id", row.getString("id"))
							.put("name", row.getString("name"))
							.put("groupDisplayName", row.getValue("groupDisplayName")));
				});
		return new JsonObject()
				.put("users", filterByIds(candidates.getJsonArray("users"), visibleIds))
				.put("classes", new JsonArray(new ArrayList<>(classes.values())))
				.put("profileGroups", new JsonArray(new ArrayList<>(classGroups.values())))
				.put("manualGroups", filterByIds(candidates.getJsonArray("manualGroups"), visibleIds));
	}

	private static JsonArray filterByIds(JsonArray rows, Set<String> ids) {
		return rows.stream()
				.filter(o -> ids.contains(((JsonObject) o).getString("id")))
				.collect(Collector.of(JsonArray::new, JsonArray::add, JsonArray::addAll));
	}

	@Override
	public Future<JsonObject> getQuietHoursPreferences(String structureId) {
		Promise<JsonObject> promise = Promise.promise();
		String query = "MATCH (s:Structure {id: {structureId}}) RETURN s.notificationTimezone as notificationTimezone, s.notificationQuietHours as notificationQuietHours";
		JsonObject params = new JsonObject().put("structureId", structureId);
		neo.execute(query, params, validUniqueResultHandler(either -> {
			if (either.isRight()) {
				promise.complete(either.right().getValue());
			} else {
				promise.fail(either.left().getValue());
			}
		}));
		return promise.future();
	}

	@Override
	public Future<JsonObject> setQuietHoursPreferences(String structureId, JsonObject body) {
		Promise<JsonObject> promise = Promise.promise();

		final QuietHoursPreference quietHours = buildQuietHoursPreference(body);
		if (quietHours == null) {
			promise.fail("invalid.preference.data");
			return promise.future();
		}

		final boolean overwriteTimezone = hasExplicitTimezone(body);
		final TimezonePreference timezonePreference = overwriteTimezone ? buildTimezonePreferenceFromBody(body) : null;

		if (timezonePreference != null && !timezonePreference.validate()) {
			promise.fail("invalid.preference.data");
			return promise.future();
		}
		
		if (!quietHours.validate()) {
			promise.fail("invalid.preference.data");
			return promise.future();
		}

		doUpdate(structureId, timezonePreference, quietHours, either -> {
			if (either.isRight()) {
				promise.complete(either.right().getValue());
			} else {
				promise.fail(either.left().getValue());
			}
		});
		return promise.future();
	}

	private static boolean hasExplicitTimezone(JsonObject body) {
		final String value = body.getString("timezone");
		return !StringUtils.isEmpty(value);
	}

	private static TimezonePreference buildTimezonePreferenceFromBody(JsonObject body) {
		final TimezonePreference timezone = new TimezonePreference();
		final String value = body.getString("timezone");
		if (!StringUtils.isEmpty(value)) {
			timezone.setTimezone(value);
		}
		timezone.setManagedBy(ManagedBy.STRUCTURE);
		return timezone;
	}

	private QuietHoursPreference buildQuietHoursPreference(JsonObject body) {
		final JsonObject quietHoursBody = body.getJsonObject("quietHours", new JsonObject());
		final JsonArray schedule = quietHoursBody.getJsonArray("schedule", new JsonArray());
		if (schedule.size() > 7) return null;

		final Boolean enabled = quietHoursBody.getBoolean("enabled");
		if (enabled == null) return null;

		final int[][] converted;
		try {
			converted = convertSchedule(schedule);
		} catch (IllegalArgumentException parsingError) {
			return null;
		}

		final QuietHoursPreference quietHours = new QuietHoursPreference();
		quietHours.setSchedule(converted);
		quietHours.setEnabled(enabled);
		quietHours.setManagedBy(ManagedBy.STRUCTURE);
		
		return quietHours;
	}

	private void doUpdate(String structureId, TimezonePreference timezonePreference,
			QuietHoursPreference quietHoursPreference, Handler<Either<String, JsonObject>> handler) {

		final JsonObject params = new JsonObject()
				.put("structureId", structureId)
				.put("notificationQuietHours", quietHoursPreference.encode());

		final StringBuilder setClauses = new StringBuilder("s.notificationQuietHours = {notificationQuietHours}");
		if (timezonePreference != null) {
			setClauses.append(", s.notificationTimezone = {notificationTimezone}");
			params.put("notificationTimezone", timezonePreference.encode());
		}

		final String query = "MATCH (s:Structure {id: {structureId}}) SET " + setClauses + " RETURN s.notificationTimezone as notificationTimezone, s.notificationQuietHours as notificationQuietHours";
		neo.execute(query, params, validUniqueResultHandler(handler));
	}

	// CONTAINS is supported since Neo4j 2.3, safe for our target version
	private static final String USER_MANAGED_MARKER = "\"managedBy\":\"USER\"";

	@Override
	public Future<JsonObject> cascadeQuietHoursPreferences(String structureId) {
		Promise<JsonObject> promise = Promise.promise();

		// Step 1: count total users in the structure
		final String countQuery =
			"MATCH (s:Structure {id: {structureId}}) " +
			"WHERE s.notificationTimezone IS NOT NULL OR s.notificationQuietHours IS NOT NULL " +
			"WITH s " +
			"MATCH (s)<-[:DEPENDS]-(:ProfileGroup)<-[:IN]-(u:User) " +
			"RETURN count(DISTINCT u) AS totalUsers";

		// Step 2: cascade update (only users not managed by themselves)
		final String updateQuery =
			"MATCH (s:Structure {id: {structureId}}) " +
			"WHERE s.notificationTimezone IS NOT NULL OR s.notificationQuietHours IS NOT NULL " +
			"WITH s " +
			"MATCH (s)<-[:DEPENDS]-(:ProfileGroup)<-[:IN]-(u:User) " +
			"WITH s, collect(DISTINCT u) AS allUsers " +
			"UNWIND allUsers AS u " +
			"OPTIONAL MATCH (u)-[:PREFERS]->(uac:UserAppConf) " +
			"WITH s, u, uac, " +
			"  (s.notificationTimezone IS NOT NULL AND (uac IS NULL OR uac.timezone IS NULL OR NOT uac.timezone CONTAINS {userManagedMarker})) AS shouldUpdateTimezone, " +
			"  (s.notificationQuietHours IS NOT NULL AND (uac IS NULL OR uac.quietHours IS NULL OR NOT uac.quietHours CONTAINS {userManagedMarker})) AS shouldUpdateQuietHours " +
			"WHERE shouldUpdateTimezone OR shouldUpdateQuietHours " +
			"MERGE (u)-[:PREFERS]->(uac2:UserAppConf) " +
			"FOREACH (_ IN CASE WHEN shouldUpdateTimezone THEN [1] ELSE [] END | SET uac2.timezone = s.notificationTimezone) " +
			"FOREACH (_ IN CASE WHEN shouldUpdateQuietHours THEN [1] ELSE [] END | SET uac2.quietHours = s.notificationQuietHours) " +
			"RETURN count(DISTINCT u) AS updatedUsers";

		final JsonObject params = new JsonObject()
				.put("structureId", structureId)
				.put("userManagedMarker", USER_MANAGED_MARKER);

		// Count first, then cascade
		neo.execute(countQuery, params, validUniqueResultHandler(countEvent -> {
			final int totalUsers;
			if (countEvent.isRight() && countEvent.right().getValue() != null) {
				totalUsers = countEvent.right().getValue().getInteger("totalUsers", 0);
			} else {
				totalUsers = 0;
			}

			neo.execute(updateQuery, params, validUniqueResultHandler(updateEvent -> {
				final int updatedUsers;
				if (updateEvent.isRight() && updateEvent.right().getValue() != null) {
					updatedUsers = updateEvent.right().getValue().getInteger("updatedUsers", 0);
				} else {
					updatedUsers = 0;
				}

				promise.complete(new JsonObject()
						.put("updatedUsers", updatedUsers)
						.put("skippedUsers", totalUsers - updatedUsers));
			}));
		}));

		return promise.future();
	}

	private static int[][] convertSchedule(JsonArray schedule) {
		if (schedule == null || schedule.isEmpty()) {
			return new int[0][];
		}
		
		int[][] result = new int[schedule.size()][];
		for (int dayIndex = 0; dayIndex < result.length; dayIndex++) {
			final Object dayValue = schedule.getValue(dayIndex);
			if (!(dayValue instanceof JsonArray)) {
				throw new IllegalArgumentException("Each day must be an array");
			}

			JsonArray day = (JsonArray) dayValue;
			result[dayIndex] = new int[day.size()];
			
			for (int hourIndex = 0; hourIndex < day.size(); hourIndex++) {
				final Object hourValue = day.getValue(hourIndex);
				if (!(hourValue instanceof Integer)) {
					throw new IllegalArgumentException("Schedule must contain integers only");
				}
				result[dayIndex][hourIndex] = (Integer) hourValue;
			}
		}
		
		return result;
	}

	public Future<DefaultAuthModeConfig> getDefaultAuth(String structureId) {
		final Promise<DefaultAuthModeConfig> promise = Promise.promise();
		final StringBuilder query = new StringBuilder(
				"MATCH (s:Structure {id: {structureId}})-[:HAS_AUTH_DEFAULT]->(d:AuthDefault) ")
				.append(" WITH collect({ profile: d.profile, auth: d.auth }) as defaultAuthConfig ")
				.append("RETURN defaultAuthConfig ");
		final JsonObject params = new JsonObject().put("structureId", structureId);

		neo.execute(query.toString(), params, validUniqueResultHandler( results -> {
			if (results.isRight()) {
				JsonArray data = results.right().getValue().getJsonArray("defaultAuthConfig");
				DefaultAuthModeConfig config = new DefaultAuthModeConfig();
				for (Object o : data) {
					JsonObject json = (JsonObject) o;
					config.getDefaultAuthModes().put(
							DefaultAuthModeConfig.Profile.fromNeo4j(json.getString("profile")),
							DefaultAuthModeConfig.DefaultAuthMode.valueOf(json.getString("auth")));
				}
				for (DefaultAuthModeConfig.Profile profile : DefaultAuthModeConfig.Profile.values()){
					if (!config.getDefaultAuthModes().containsKey(profile)){
						config.getDefaultAuthModes().put(profile, DefaultAuthModeConfig.DefaultAuthMode.ENT);
					}
				}
				promise.complete(config);
			} else {
				promise.fail(results.left().getValue());
			}
		}));
		return promise.future();
	}

	public Future<Void> updateDefaultAuth(UserInfos user, String structureId, DefaultAuthModeConfig body) {
		final Promise<Void> promise = Promise.promise();
		final StringBuilder query = new StringBuilder(
				"MATCH (s:Structure {id: {structureId}}) ")
				.append("OPTIONAL MATCH (s)-[:HAS_AUTH_DEFAULT]->(d:AuthDefault) ")
				.append("DETACH DELETE d ");
		for (Map.Entry<DefaultAuthModeConfig.Profile, DefaultAuthModeConfig.DefaultAuthMode> entry : body.getDefaultAuthModes().entrySet()) {
			query.append(String.format(" MERGE (s)-[:HAS_AUTH_DEFAULT]->(:AuthDefault { profile: '%s', auth: '%s' }) ",
					entry.getKey().getNeo4jName(),
					entry.getValue().name()));
		}
		final JsonObject params = new JsonObject().put("structureId", structureId);

		neo.execute(query.toString(), params, validResultHandler(results -> {
			if (results.isRight()) {
				promise.complete();
			} else {
				promise.fail(results.left().getValue());
			}
		}));
		return promise.future();
	}

}
