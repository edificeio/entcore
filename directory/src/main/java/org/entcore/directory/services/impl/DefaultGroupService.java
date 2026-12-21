/*
 * Copyright © "Open Digital Education", 2014
 *
 * This program is published by "Open Digital Education".
 * You must indicate the name of the software and the company in any production /contribution
 * using the software and indicate on the home page of the software industry in question,
 * "powered by Open Digital Education" with a reference to the website: https://opendigitaleducation.com/.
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

package org.entcore.directory.services.impl;

import fr.wseduc.webutils.Either;
import fr.wseduc.webutils.collections.Joiner;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.eventbus.EventBus;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.entcore.common.neo4j.Neo4j;
import org.entcore.common.neo4j.StatementsBuilder;
import org.entcore.common.user.UserInfos;
import org.entcore.common.validation.StringValidation;
import org.entcore.directory.Directory;
import org.entcore.directory.services.GroupService;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static fr.wseduc.webutils.Utils.getOrElse;
import static fr.wseduc.webutils.Utils.handlerToAsyncHandler;
import static fr.wseduc.webutils.Utils.isEmpty;
import static org.entcore.common.neo4j.Neo4jResult.*;
import static org.entcore.common.user.DefaultFunctions.ADMIN_LOCAL;
import static org.entcore.common.user.DefaultFunctions.SUPER_ADMIN;

public class DefaultGroupService implements GroupService {

	/** Creates a group that is not a manual group, with its labels: null properties are not written. */
	private static final String CREATE_QUERY =
			"CREATE (g:Group:Visible%s {id: {id}, name: {name}, groupDisplayName: {name}, " +
			"displayNameSearchField: {displayNameSearchField}, filter: {filter}, externalId: {externalId}}) " +
			"RETURN g.id as id";
	/** Renames a group that is not a manual group. */
	private static final String UPDATE_QUERY =
			"MATCH (g:Group {id: {id}}) " +
			"SET g.name = {name}, g.groupDisplayName = {name}, g.displayNameSearchField = {displayNameSearchField} " +
			"RETURN g.id as id";
	/** Deletes a group that is not a manual group, with its relationships. */
	private static final String DELETE_QUERY =
			"MATCH (g:Group {id: {id}}) DETACH DELETE g";
	/** Adds users to a group that is not a manual group, like the feeder for the manual groups. */
	private static final String ADD_USERS_QUERY =
			"MATCH (u:User), (g:Group {id: {groupId}}) WHERE u.id IN {userIds} " +
			"CREATE UNIQUE (u)-[:IN {source:'MANUAL'}]->(g)";
	/** Removes users from a group that is not a manual group: membership and communication links. */
	private static final String REMOVE_USERS_QUERY =
			"MATCH (u:User)-[r:IN|COMMUNIQUE]-(g:Group {id: {groupId}}) WHERE u.id IN {userIds} DELETE r";
	/** Updates the number of users of a group. */
	private static final String COUNT_USERS_QUERY =
			"MATCH (g:Group {id: {groupId}}) OPTIONAL MATCH (g)<-[:IN]-(u:User) " +
			"WITH g, count(u) as cu SET g.nbUsers = cu";

	private final Neo4j neo = Neo4j.getInstance();
	private final EventBus eventBus;

	public DefaultGroupService(EventBus eventBus) {
		this.eventBus = eventBus;
	}

	@Override
	public void listAdmin(String structureId, Boolean onlyAutomaticGroups, Boolean recursive, UserInfos userInfos, JsonArray expectedTypes,
			Handler<Either<String, JsonArray>> results) {
		if (userInfos == null) {
			results.handle(new Either.Left<String, JsonArray>("invalid.user"));
			return;
		}
		String recursion = "";
		if(recursive.booleanValue() == true)
		{
			recursion = "<-[:HAS_ATTACHMENT*0..]-(:Structure)";
		}

		String condition;
		if (expectedTypes != null && expectedTypes.size() > 0) {
			for (Object groupType: expectedTypes) {
				if (!GROUP_TYPES.contains(groupType)) {
					results.handle(new Either.Left<>("invalid.group.type"));
					return;
				}
			}
			condition = "WHERE (g:" + Joiner.on(" OR g:").join(expectedTypes) + ") ";
		} else {
			condition = "WHERE g:Group ";
		}
		if(onlyAutomaticGroups.booleanValue() == true)
			condition += " AND EXISTS(g.filter) ";

		JsonObject params = new JsonObject();
		if (!userInfos.getFunctions().containsKey(SUPER_ADMIN) &&
				!userInfos.getFunctions().containsKey(ADMIN_LOCAL)) {
			results.handle(new Either.Left<String, JsonArray>("forbidden"));
			return;
		} else if (userInfos.getFunctions().containsKey(ADMIN_LOCAL) && !userInfos.getFunctions().containsKey(SUPER_ADMIN)) {
			UserInfos.Function f = userInfos.getFunctions().get(ADMIN_LOCAL);
			List<String> scope = f.getScope();
			if (scope != null && !scope.isEmpty()) {
				condition += "AND s.id IN {structures} ";
				params.put("structures", new JsonArray(scope));
			}
		}

		if (structureId != null && !structureId.trim().isEmpty()) {
			condition += " AND s.id = {structure} ";
			params.put("structure", structureId);
		}
		String query =
				"MATCH (s:Structure)" + recursion + "<-[:BELONGS*0..1]-()<-[:DEPENDS]-(g) " + condition +
				"OPTIONAL MATCH (g)-[:DEPENDS]->(c:Class) " +
				"WITH g, collect({name: c.name, id: c.id}) as classes, collect( distinct {name: s.name, id: s.id}) as structures, " +
				"HEAD(filter(x IN labels(g) WHERE x <> 'Visible' AND x <> 'Group')) as type " +
				"RETURN DISTINCT g.id as id, g.name as name, g.displayName as displayName, g.filter as filter, labels(g) as labels, " +
				"g.createdAt as createdAt, g.createdByName as createdByName, g.modifiedAt as modifiedAt, g.modifiedByName as modifiedByName, " +
                        "g.manualGroupAutolinkUsersPositions as manualGroupAutolinkUsersPositions, " +
                        "g.autolinkTargetAllStructs as autolinkTargetAllStructs, " +
				"g.autolinkTargetStructs as autolinkTargetStructs," +
				"g.autolinkUsersFromGroups as autolinkUsersFromGroups, " +
				"g.autolinkUsersFromPositions as autolinkUsersFromPositions, " +
				"g.autolinkUsersFromLevels as autolinkUsersFromLevels," +
				"type, g.users as internalCommunicationRule, "+
				"g.lockDelete AS lockDelete, g.lockCompose AS lockCompose, coalesce(g.nbUsers,0) as nbUsers, " +
				"CASE WHEN any(x in classes where x <> {name: null, id: null}) THEN classes END as classes," +
				"CASE WHEN any(x in structures where x <> {name: null, id: null}) THEN structures END as structures, " +
				"CASE WHEN (g: ProfileGroup)-[:DEPENDS]-(:Structure) THEN 'StructureGroup' " +
					" WHEN (g: ProfileGroup)-[:DEPENDS]->(:Class) THEN 'ClassGroup' " +
					" WHEN HAS(g.subType) THEN g.subType " +
					" WHEN (g: ManualGroup) AND (" +
						" g.autolinkTargetAllStructs = true " +
						" OR size(coalesce(g.autolinkUsersFromGroups, [])) > 0 " +
						" OR size(coalesce(g.autolinkUsersFromLevels, [])) > 0 " +
						" OR size(coalesce(g.autolinkTargetStructs, [])) > 0 " +
						" OR size(coalesce(g.autolinkUsersFromPositions, [])) > 0 " +
				 	") THEN 'BroadcastGroup' " +
				"END as subType";
		neo.execute(query, params, validResultHandler(results));
	}

	@Override
	public void createOrUpdateManual(JsonObject group, String structureId, String classId,
			Handler<Either<String, JsonObject>> result) {
		group.put("groupDisplayName", group.getString("name"));
		JsonObject action = new JsonObject()
				.put("action", "manual-create-group")
				.put("structureId", structureId)
				.put("classId", classId)
				.put("group", group);
		eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validUniqueResultHandler(0, result)));
	}

    @Override
    public void setManualGroupAutolinkUsersPositions(String groupId, JsonArray manualGroupAutolinkUsersPositions,
                                                     Handler<Either<String, JsonObject>> result) {
        JsonObject action = new JsonObject()
                .put("action", "manual-link-user-positions")
                .put("groupId", groupId)
                .put("manualGroupAutolinkUsersPositions", manualGroupAutolinkUsersPositions);
        eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validEmptyHandler(result)));
    }

    @Override
    public void updateManualGroupsByUserPositions(String userPosition, Handler<Either<String, JsonObject>> result) {
        JsonObject action = new JsonObject()
                .put("action", "manual-update-group-linked-positions")
                .put("userPosition", userPosition);
        eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validEmptyHandler(result)));
    }

    @Override
	public void deleteManual(String groupId, Handler<Either<String, JsonObject>> result) {
		JsonObject action = new JsonObject()
				.put("action", "manual-delete-group")
				.put("groupId", groupId);
		eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validEmptyHandler(result)));
	}

	@Override
	public void list(String structureId, String type, boolean subGroups, Handler<Either<String, JsonArray>> results) {
		String condition = "";
		JsonObject params = new JsonObject();
		if (structureId != null && !structureId.trim().isEmpty()) {
			condition = "WHERE s.id = {structureId} ";
			params.put("structureId", structureId);
		}
		if (type == null || type.trim().isEmpty()) {
			type = "Group";
		} else if (!GROUP_TYPES.contains(type)) {
			results.handle(new Either.Left<>("invalid.group.type"));
			return;
		}
		String sub = "";
		if (subGroups) {
			sub = "*1..2";
		}
		String query =
				"MATCH (s:Structure)<-[:DEPENDS" + sub + "]-(g:" + type + ") " + condition +
				"RETURN g.id as id, g.name as name, g.displayName as displayName, g.filter as filter";
		neo.execute(query, params, validResultHandler(results));
	}
	
	@Override
	public void addUsers(String groupId, JsonArray userIds, Handler<Either<String, JsonObject>> result) {
		JsonObject action = new JsonObject()
				.put("action", "manual-add-group-users")
				.put("groupId", groupId)
				.put("userIds", userIds);
		eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validEmptyHandler(result)));
	}
	
	@Override
	public void removeUsers(String groupId, JsonArray userIds, Handler<Either<String, JsonObject>> result) {
		JsonObject action = new JsonObject()
				.put("action", "manual-remove-group-users")
				.put("groupId", groupId)
				.put("userIds", userIds);
		eventBus.request(Directory.FEEDER, action, handlerToAsyncHandler(validEmptyHandler(result)));
	}

	@Override
	public void getInfos(String groupId, Handler<Either<String, JsonObject>> handler) {
		final String query =
				"MATCH (g:Group {id:{id}}) " +
				"RETURN g.id as id, g.name as name, g.nbUsers as nbUsers, " +
				"CASE WHEN (g: ProfileGroup)-[:DEPENDS]->(:Structure) THEN 'StructureGroup' " +
				"     WHEN (g: ProfileGroup)-[:DEPENDS]->(:Class) THEN 'ClassGroup' " +
				"     WHEN HAS(g.subType) THEN g.subType END as type ";
		final JsonObject params = new JsonObject().put("id", groupId);
		neo.execute(query, params, validUniqueResultHandler(handler));
	}

	@Override
	public void getBatchInfos(JsonArray groupIds, int fieldMask, Handler<Either<String, JsonArray>> handler) {
		final boolean withDisplayName = Field.DISPLAY_NAME.isSetIn(fieldMask);
		final boolean withTypeSubType = Field.TYPE_SUBTYPE.isSetIn(fieldMask);
		final boolean withNbUsers = Field.NB_USERS.isSetIn(fieldMask);
		final String query =
			"MATCH (g:Group) WHERE g.id IN {groupIds} " +
			"WITH g " +
			(withTypeSubType ? ", HEAD(filter(x IN labels(g) WHERE x <> 'Visible' AND x <> 'Group')) as type " : "") +
			"RETURN DISTINCT g.id as id, g.name as name " +
			(withDisplayName ? ", g.displayName as displayName " : "") +
			(withNbUsers ? ", coalesce(g.nbUsers,0) as nbUsers " : "") +
			(withTypeSubType ? ", type, CASE " +
				" WHEN (g: ProfileGroup)-[:DEPENDS]-(:Structure) THEN 'StructureGroup' " +
				" WHEN (g: ProfileGroup)-[:DEPENDS]->(:Class) THEN 'ClassGroup' " +
				" WHEN HAS(g.subType) THEN g.subType " +
				" WHEN (g: ManualGroup) AND (" +
					" g.autolinkTargetAllStructs = true " +
					" OR size(coalesce(g.autolinkUsersFromGroups, [])) > 0 " +
					" OR size(coalesce(g.autolinkUsersFromLevels, [])) > 0 " +
					" OR size(coalesce(g.autolinkTargetStructs, [])) > 0 " +
					" OR size(coalesce(g.autolinkUsersFromPositions, [])) > 0 " +
				") THEN 'BroadcastGroup' END as subType" : "");

		final JsonObject params = new JsonObject().put("groupIds", getOrElse(groupIds, new JsonArray()));
		neo.execute(query, params, validResultHandler(handler));
	}

	@Override
	public void getFuncAndDisciplinesGroups(String structureId, Boolean recursive, UserInfos userInfos, Handler<Either<String, JsonArray>> results) {
		if (userInfos == null) {
			results.handle(new Either.Left<String, JsonArray>("invalid.user"));
			return;
		}

		String recursion = "";
		if (recursive.booleanValue() == true) {
			recursion = "<-[:HAS_ATTACHMENT*0..]-(:Structure)";
		}

		String structureCondition = "";
		JsonObject params = new JsonObject();
		if (!userInfos.getFunctions().containsKey(SUPER_ADMIN) &&
				!userInfos.getFunctions().containsKey(ADMIN_LOCAL)) {
			results.handle(new Either.Left<String, JsonArray>("forbidden"));
			return;
		} else if (userInfos.getFunctions().containsKey(ADMIN_LOCAL) && !userInfos.getFunctions().containsKey(SUPER_ADMIN)) {
			UserInfos.Function f = userInfos.getFunctions().get(ADMIN_LOCAL);
			List<String> scope = f.getScope();
			if (scope != null && !scope.isEmpty()) {
				structureCondition += " AND s.id IN {structures} ";
				params.put("structures", new JsonArray(scope));
			}
		}

		if (structureId != null && !structureId.trim().isEmpty()) {
			structureCondition += " AND s.id = {structure} ";
			params.put("structure", structureId);
		}

		String query =
				"MATCH (s:Structure)" + recursion + "<-[:BELONGS*0..1]-()<-[:DEPENDS]-(g:Group) " +
				"WHERE EXISTS(g.filter) " + structureCondition + " AND ('FuncGroup' in labels(g) OR 'DisciplineGroup' in labels(g)) " +
				"RETURN g.id as id, g.name as name, g.displayName as displayName, g.filter as filter, labels(g) as labels";
		neo.execute(query, params, validResultHandler(results));
	}

	/**
	 * This method is used to get the community group
	 * if the structureId is not null, it will get the community group of the structure
	 * else it will get all the community group
	 * The community group is not a group dependant of a structure, it is a group that can be used to communicate with all the users of the platform
	 * for this reason, it is not dependant of a structure
	 *
	 * @param structureId : the structure id
	 * @param results     : the result handler
	 */
	@Override
	public void getCommunityGroup(String structureId, Handler<Either<String, JsonArray>> results) {
		String query = "";
		String returnStructure = "";
		JsonObject params = new JsonObject();

		if (structureId != null && !structureId.trim().isEmpty()) {
			query = "MATCH (s:Structure)<-[:DEPENDS]-(pg:ProfileGroup)<-[:IN]-(u:User), u-[:IN]->(g:CommunityGroup) WHERE s.id = {structureId} WITH g, collect( distinct {name: s.name, id: s.id}) as structures, ";
			returnStructure = ", CASE WHEN any(x in structures where x <> {name: null, id: null}) THEN structures END as structures";
			params.put("structureId", structureId);
		} else {
			query = "MATCH (g:CommunityGroup) WITH g, ";
		}

		query = query +
				"HEAD(filter(x IN labels(g) WHERE x <> 'Visible' AND x <> 'Group')) as type " +
				"RETURN DISTINCT g.id as id, g.name as name, g.displayName as displayName, g.filter as filter, labels(g) as labels, type, " +
				"g.lockDelete AS lockDelete, coalesce(g.nbUsers,0) as nbUsers" +
				returnStructure;

		neo.execute(query, params, validResultHandler(results));
	}

	@Override
	public Future<JsonObject> getGroupByExternalId(String externalId) {
		final Promise<JsonObject> promise = Promise.promise();
		final String query =
				"MATCH (g:Group {externalId:{externalId}}) RETURN g.id as id, g.name as name";
		final JsonObject params = new JsonObject().put("externalId", externalId);
		neo.execute(query, params, validUniqueResultHandler(event -> {
			if (event.isLeft()) {
				promise.fail(event.left().getValue());
			} else {
				promise.complete(event.right().getValue());
			}
		}));
		return promise.future();
	}

	/**
	 * Add a label to a Group node identified by its ID
	 * This method allows adding a specific Neo4j label to a group node,
	 * which can be used to categorize groups for specific use cases.
	 *
	 * @param groupId The ID of the group to modify
	 * @param label The label to add to the group
	 * @return Future with the modified group information or failure
	 */
	@Override
	public Future<JsonObject> addLabelsToGroup(String groupId, List<String> labels) {
		final Promise<JsonObject> promise = Promise.promise();
		
		if (groupId == null || groupId.trim().isEmpty()) {
			return Future.failedFuture("invalid.group.id");
		}
		
		if (labels == null || labels.isEmpty()) {
			return Future.failedFuture("invalid.labels");
		}
		
		final List<String> sanitizedLabels = sanitizeLabels(labels);
		
		if (sanitizedLabels.isEmpty()) {
			return Future.failedFuture("invalid.labels.format");
		}
		
		// Build dynamic SET clause for multiple labels
		final StringBuilder setClause = new StringBuilder("SET ");
		for (int i = 0; i < sanitizedLabels.size(); i++) {
			if (i > 0) setClause.append(", ");
			setClause.append("g:").append(sanitizedLabels.get(i));
		}
		
		final String query = "MATCH (g:Group {id:{groupId}}) " +
					 setClause.toString() + " " +
					 "RETURN g.id as id, g.name as name, g.displayName as displayName, " +
					 "labels(g) as labels";
		
		final JsonObject params = new JsonObject().put("groupId", groupId);
		
		neo.execute(query, params, validUniqueResultHandler(event -> {
			if (event.isRight()) {
				final JsonObject result = event.right().getValue();
				promise.complete(result);
			} else {
				promise.fail(event.left().getValue());
			}
		}));
		
		return promise.future();
	}

	@Override
	public void createOrUpdateGroup(JsonObject group, List<String> labels, Handler<Either<String, JsonObject>> result) {
		final String name = group.getString("name");
		final JsonObject params = new JsonObject()
				.put("name", name)
				.put("displayNameSearchField", StringValidation.sanitize(name));
		final String query;
		if (isEmpty(group.getString("id"))) {
			params.put("id", UUID.randomUUID().toString())
					.put("filter", isEmpty(group.getString("filter")) ? null : group.getString("filter"))
					.put("externalId", group.getString("externalId"));
			final StringBuilder labelsPattern = new StringBuilder();
			if (labels != null) {
				sanitizeLabels(labels).forEach(label -> labelsPattern.append(':').append(label));
			}
			query = String.format(CREATE_QUERY, labelsPattern);
		} else {
			params.put("id", group.getString("id"));
			query = UPDATE_QUERY;
		}
		neo.execute(query, params, validUniqueResultHandler(result));
	}

	@Override
	public void deleteGroup(String groupId, Handler<Either<String, JsonObject>> result) {
		neo.execute(DELETE_QUERY, new JsonObject().put("id", groupId), validEmptyHandler(result));
	}

	@Override
	public void addUsersToGroup(String groupId, JsonArray userIds, Handler<Either<String, JsonObject>> result) {
		changeGroupUsers(ADD_USERS_QUERY, groupId, userIds, result);
	}

	@Override
	public void removeUsersFromGroup(String groupId, JsonArray userIds, Handler<Either<String, JsonObject>> result) {
		changeGroupUsers(REMOVE_USERS_QUERY, groupId, userIds, result);
	}

	/**
	 * Changes the users of a group and updates its number of users, in one transaction.
	 */
	private void changeGroupUsers(String query, String groupId, JsonArray userIds, Handler<Either<String, JsonObject>> result) {
		final JsonObject params = new JsonObject().put("groupId", groupId).put("userIds", userIds);
		final StatementsBuilder statements = new StatementsBuilder()
				.add(query, params)
				.add(COUNT_USERS_QUERY, params);
		neo.executeTransaction(statements.build(), null, true, validEmptyHandler(result));
	}

	/**
	 * The labels without spaces and special characters, to avoid injection: they cannot be query parameters.
	 */
	private static List<String> sanitizeLabels(List<String> labels) {
		return labels.stream()
				.map(label -> label.replaceAll("\\W", ""))
				.filter(label -> !label.isEmpty())
				.collect(Collectors.toList());
	}
}
