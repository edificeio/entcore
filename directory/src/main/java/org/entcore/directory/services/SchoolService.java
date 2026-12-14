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

package org.entcore.directory.services;

import fr.wseduc.webutils.Either;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.entcore.common.user.UserInfos;
import org.entcore.directory.pojo.structure.DefaultAuthModeConfig;

import java.util.List;

public interface SchoolService {

	void create(JsonObject school, Handler<Either<String, JsonObject>> result);

	void get(String id, Handler<Either<String, JsonObject>> result);

	void getByClassId(String classId, Handler<Either<String, JsonObject>> result);

	void listByUserId(String userId, Handler<Either<String, JsonArray>> results);

	void listAdmin(UserInfos userInfos, Handler<Either<String, JsonArray>> results);

	void link(String structureId, String userId, Handler<Either<String, JsonObject>> result);

	void unlink(String structureId, String userId, Handler<Either<String, JsonObject>> result);

	void isParent(String structureId, String parentStructureId, Handler<Either<String, Boolean>> handler);

	void defineParent(String structureId, String parentStructureId, Handler<Either<String,JsonObject>> handler);

	void removeParent(String structureId, String parentStructureId, Handler<Either<String,JsonObject>> handler);

	void listChildren(String structureId, Handler<Either<String, JsonArray>> results);

	/**
	 * Retrieve all structures. Fields to retrieve can be specified by the fields param,
	 * a filter on structureIds can be specified by the param structureIds
	 *
	 * @param fields list of string of field on structure in neo4j
	 * @param structureIds list of ids of structure for filter them
	 * @param results structures
	 */
	void list(JsonArray fields, JsonArray structureIds, Handler<Either<String, JsonArray>> results);

	void updateAndLog(UserInfos user, String structureId, JsonObject body, Handler<Either<String,JsonObject>> eitherHandler);

	void update(String structureId, JsonObject body, Handler<Either<String,JsonObject>> eitherHandler);

	void getLevels(String structureId, boolean inherit, UserInfos userInfos, Handler<Either<String, JsonArray>> results);

	void setLevelsOfEducation(String structureId, List<Integer> levelsOfEducations, Handler<Either<String, JsonObject>> handler);

	void setDistributions(String structureId, List<String> distributions, Handler<Either<String, JsonObject>> handler);

	void getMetrics(String structureId, Handler<Either<String, JsonObject>> results);

	void listSources(String structureId, Handler<Either<String, JsonArray>> result);
	
	void listAafFunctions(String structureId, Handler<Either<String, JsonArray>> result);
	
	void quickSearchUsers(String structureId, String input, Handler<Either<String, JsonArray>> handler);
	
	void userList(String structureId, boolean listRemovedUsersInsteadOfNormalUsers, boolean isAdmc, Handler<Either<String, JsonArray>> handler);

	/**
	 * Lists, page by page, the users created by an AAF import (sources AAF and AAF1D) on a given day,
	 * in the structure and all its sub-structures.
	 *
	 * @param structureId the root structure
	 * @param date the creation day, formatted as yyyy-MM-dd
	 * @param lastName optional beginning of the last name (accents, case, spaces, hyphens and apostrophes ignored)
	 * @param firstName optional beginning of the first name, same rules as the last name
	 * @param offset index of the first user returned
	 * @param limit maximum number of users returned
	 * @return {@code {total, offset, limit, users: [{id, lastName, firstName, type, structures: [{id, name}]}]}}
	 */
	Future<JsonObject> listAafUsersCreatedAt(String structureId, String date, String lastName, String firstName,
											 int offset, int limit);

	void blockUsers(String structureId, String profile, boolean block, boolean isAdmc, Handler<JsonObject> handler);

	void searchCriteria(List<String> structures, boolean getClassesForMonoEtabOnly, Handler<Either<String, JsonObject>> handler);

	void getClasses(String structureId, Handler<Either<String, JsonObject>> handler);

	void massDistributionEducationMobileApp(JsonArray data, Integer transactionId, Boolean commit, Handler<Either<String, JsonObject>> handler);

	void resetName(String string, Handler<Either<String, JsonObject>> defaultResponseHandler);

	void getActivationInfos(JsonArray structureIds, Handler<Either<String, JsonArray>> handler);

	void getUsersActivity(JsonArray userIds, Handler<Either<String, JsonArray>> handler);

	void getStructureNameByUAI(JsonArray uais, Handler<Either<String, JsonArray>> handler);

	void duplicateStructureSettings(String structureId, JsonArray targetUAIs, JsonObject options,
	                                Handler<Either<String, JsonObject>> handler);

	void checkGAR(JsonArray uais, Handler<Either<String, JsonArray>> handler);

	void activateGar(String garId, JsonArray targetUAIs, String groupName, String appName, String roleName, JsonObject raAssignmentPolicy, Handler<Either<String, JsonObject>> handler);

    Future<JsonArray> listContacts(String structureId);

	/**
	 * Userbook content of a structure, restricted to what the user can see : the personnel, the classes
	 * of the visible groups attached to a class, those groups, and the manual groups attached to the structure
	 * or to one of its classes.
	 * @param userId id of the user doing the request
	 * @param structureId id of the structure
	 * @return { users: [{type, id, displayName, mood, photo}], classes: [{id, name, level}],
	 * profileGroups: [{id, name, groupDisplayName}], manualGroups: [{id, name, groupDisplayName}] }
	 */
	Future<JsonObject> getVisibleUserbookStructure(String userId, String structureId);

    /**
     * Retrieve structure quiet hours preferences (notificationTimezone + notificationQuietHours).
     */
    Future<JsonObject> getQuietHoursPreferences(String structureId);

    /**
     * Save structure-level quiet hours/timezone preferences.
     */
    Future<JsonObject> setQuietHoursPreferences(String structureId, JsonObject body);

    /**
     * Cascade structure quiet hours/timezone preferences to all users in the structure.
     * Only updates users whose preferences are not managed by the user themselves (managedBy=USER).
     */
    Future<JsonObject> cascadeQuietHoursPreferences(String structureId);

	/**
	 * Add default autheentication method of the structure
	 * @param user Current user
	 * @param structureId target structure
	 * @param config List of authentication method by profile
	 * @return
	 */
    Future<Void> updateDefaultAuth(UserInfos user, String structureId, DefaultAuthModeConfig config);

	/**
	 * Get current authentication default method by structure
	 * @param structureId
	 * @return
	 */
	Future<DefaultAuthModeConfig> getDefaultAuth(String structureId);
}
