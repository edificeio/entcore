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

package org.entcore.directory.services;

import java.util.Arrays;
import java.util.List;
import java.util.Collections;

import io.vertx.core.Future;
import org.entcore.common.user.UserInfos;

import fr.wseduc.webutils.Either;
import io.vertx.core.Handler;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

public interface GroupService {

	List<String> GROUP_TYPES = Arrays.asList("Group", "Visible", "ProfileGroup", "HTGroup", "DefaultProfileGroup",
			"FunctionGroup", "ManualGroup", "FuncGroup", "DeleteGroup", "DirectionGroup", "FunctionalGroup",
			"DisciplineGroup", "CommunityGroup");

	enum Field {
		@SuppressWarnings("PointlessBitwiseExpression")
		DISPLAY_NAME(1<<0),
		TYPE_SUBTYPE(1<<1),
		NB_USERS(1<<2),
		ALL(~0);

		private int mask;
		private Field(int mask) {
			this.mask = mask;
		}
		public int value() {
			return mask;
		}
		public boolean isSetIn(int value) {
			return ( mask==(value & this.mask) );
		}
	}

	void listAdmin(String structureId, Boolean onlyAutomaticGroups, Boolean recursive, UserInfos userInfos, JsonArray expectedTypes,
			Handler<Either<String, JsonArray>> results);

	void createOrUpdateManual(JsonObject group, String structureId, String classId,
			Handler<Either<String, JsonObject>> result);

	void deleteManual(String groupId, Handler<Either<String, JsonObject>> result);

	void list(String structureId, String type, boolean subGroups, Handler<Either<String, JsonArray>> results);
	
	void addUsers(String groupId, JsonArray userIds, Handler<Either<String, JsonObject>> result);
	
	void removeUsers(String groupId, JsonArray userIds, Handler<Either<String, JsonObject>> result);

    void setManualGroupAutolinkUsersPositions(String groupId, JsonArray manualGroupAutolinkUsersPositions, Handler<Either<String, JsonObject>> result);

    void updateManualGroupsByUserPositions(String userPositionName, Handler<Either<String, JsonObject>> eitherHandler);

    void getInfos(String groupId, Handler<Either<String, JsonObject>> handler);

	void getBatchInfos(JsonArray groupIds, int fieldMask, Handler<Either<String, JsonArray>> handler);

	void getFuncAndDisciplinesGroups(String structureId, Boolean recursive, UserInfos userInfos, Handler<Either<String, JsonArray>> results);

	void getCommunityGroup(String structureId, Handler<Either<String, JsonArray>> results);

	Future<JsonObject> getGroupByExternalId(String externalId);

	/**
	 * Add multiple labels to a Group node identified by its ID
	 * 
	 * @param groupId The ID of the group to modify
	 * @param labels The list of labels to add to the group
	 * @return Future with the modified group information or failure
	 */
	Future<JsonObject> addLabelsToGroup(String groupId, List<String> labels);

	/**
	 * Add a label to a Group node identified by its ID
	 * @param groupId The ID of the group to modify
	 * @param label The label to add to the group
	 * @return Future with the modified group information or failure
	 */
	default Future<JsonObject> addLabelToGroup(String groupId, String label) {
		if (label == null || label.trim().isEmpty()) {
			return Future.failedFuture("invalid.label");
		}
		return addLabelsToGroup(groupId, Collections.singletonList(label));
	}

	/**
	 * Creates or renames a group, directly in Neo4j.
	 * Not for a manual group: use createOrUpdateManual, the feeder handles them.
	 * @param group The group: name, and id to rename it, or filter and externalId to create it
	 * @param labels The labels of the created group, in addition to Group and Visible
	 * @param result The ID of the group
	 */
	void createOrUpdateGroup(JsonObject group, List<String> labels, Handler<Either<String, JsonObject>> result);

	/**
	 * Deletes a group and its relationships, directly in Neo4j.
	 * Not for a manual group: use deleteManual, the feeder handles them.
	 */
	void deleteGroup(String groupId, Handler<Either<String, JsonObject>> result);

	/**
	 * Adds users to a group, directly in Neo4j.
	 * Not for a manual group: use addUsers, the feeder handles them.
	 */
	void addUsersToGroup(String groupId, JsonArray userIds, Handler<Either<String, JsonObject>> result);

	/**
	 * Removes users from a group, directly in Neo4j.
	 * Not for a manual group: use removeUsers, the feeder handles them.
	 */
	void removeUsersFromGroup(String groupId, JsonArray userIds, Handler<Either<String, JsonObject>> result);
}
