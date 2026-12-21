package org.entcore.directory.listeners;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import fr.wseduc.webutils.Either;
import io.edifice.directory.events.DirectoryBrokerListener;
import io.edifice.directory.v1.*;
import io.vertx.core.Handler;
import org.entcore.directory.services.GroupService;
import org.entcore.directory.services.UserService;
import org.entcore.directory.services.SchoolService;
import org.entcore.directory.services.ClassService;
import org.entcore.directory.services.impl.DefaultGroupService;
import org.entcore.directory.util.UserMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.entcore.directory.util.DirectoryRequests.describe;
import static org.entcore.directory.util.DirectoryRequests.isValid;

/**
 * Implements the DirectoryService contract of edifice-events-definition
 */
public class DirectoryBrokerListenerImpl extends DirectoryBrokerListener {
    
    private static final Logger log = LoggerFactory.getLogger(DirectoryBrokerListenerImpl.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();
    private final GroupService groupService;
    private final UserService userService;
    private final SchoolService structureService;
    private final ClassService classService;

    /**
     * Constructor for DirectoryBrokerListenerImpl.
     *
     * @param vertx The Vertx instance
     * @param userService The user service to handle user operations
     * @param structureService The structure service to handle structure operations
     */
    public DirectoryBrokerListenerImpl(Vertx vertx, UserService userService, SchoolService structureService, ClassService classService) {
        this(vertx, new DefaultGroupService(vertx.eventBus()), userService, structureService, classService);
    }
    
    /**
     * Constructor for DirectoryBrokerListenerImpl.
     *
     * @param vertx The Vertx instance
     * @param groupService The group service to handle group operations
     * @param userService The user service to handle user operations
     */
    public DirectoryBrokerListenerImpl(Vertx vertx, GroupService groupService, UserService userService, SchoolService structureService, ClassService classService) {
        super(vertx);
        this.groupService = groupService;
        this.userService = userService;
        this.structureService = structureService;
        this.classService = classService;
    }

    /**
     * Creates a manual group in the directory.
     *
     * @param request The request containing group details
     * @return Response with the created group information
     */
    @Override
    protected Future<CreateGroupResponse> onCreateManualGroup(CreateGroupRequest request) {
        final Promise<CreateGroupResponse> promise = Promise.promise();
        // Check if the request is valid
        if (!isValid(request)) {
            log.error("Invalid request for createManualGroup: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }

        // Create group data
        final JsonObject group = new JsonObject()
                .put("name", request.getName())
                .put("filter", request.getFilter() != null ? request.getFilter() : "")
                // an empty id means a new group
                .put("id", "");
        // an empty externalId means no externalId
        if (request.getExternalId() != null) {
            group.put("externalId", request.getExternalId());
        }
        // an empty structureId means no structure
        final String structureId = request.getStructureId() != null ? request.getStructureId(): "";
        // an empty classId means no class
        final String classId = request.getClassId() != null ? request.getClassId(): "";

        // Create group using existing service
        createOrUpdate(request.isManual(), group, structureId, classId, request.getLabels(), event -> {
            if (event.isRight()) {
                final String id = event.right().getValue().getString("id");
                
                // Check if labels are provided in the request (a group that is not a manual group is created with them)
                if (request.isManual() && request.getLabels() != null && !request.getLabels().isEmpty()) {
                    // Add the labels to the created group
                    groupService.addLabelsToGroup(id, request.getLabels())
                        .onSuccess(labelResult -> {
                            log.debug("Successfully added labels {} to group {}", request.getLabels(), id);
                            promise.complete(new CreateGroupResponse(id));
                        })
                        .onFailure(error -> {
                            log.error("Failed to add labels {} to group {}: {}", request.getLabels(), id, error.getMessage());
                            // We still consider the group creation as successful even if label addition fails
                            promise.complete(new CreateGroupResponse(id));
                        });
                } else {
                    // No labels to add, complete directly
                    promise.complete(new CreateGroupResponse(id));
                }
            } else {
                log.error("Error creating group: {}", event.left().getValue());
                promise.fail(event.left().getValue());
            }
        });

        return promise.future();
    }

    /**
     * Updates an existing manual group in the directory.
     *
     * @param request The request containing updated group details
     * @return Response with the update result
     */
    @Override
    protected Future<UpdateGroupResponse> onUpdateManualGroup(UpdateGroupRequest request) {
        final Promise<UpdateGroupResponse> promise = Promise.promise();
        // Check if the request is valid
        if (!isValid(request)) {
            log.error("Invalid request for updateManualGroup: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }
        // If groupExternalId is provided, fetch the group ID from the database
        final Future<String> groupIdFuture = request.getId() != null ? Future.succeededFuture(request.getId()) : groupService.getGroupByExternalId(request.getExternalId()).map(group -> group.getString("id"));
        groupIdFuture.onSuccess(groupId -> {
            // Create update data
            final JsonObject group = new JsonObject().put("id", groupId);

            if (request.getName() != null) {
                group.put("name", request.getName());
            }
            // classId is needed only when creating
            final String classId = "";
            // structureId is needed only when creating
            final String structureId = "";
            // Update group using existing service
            createOrUpdate(request.isManual(), group, structureId, classId, null, event -> {
                if (event.isRight()) {
                    promise.complete(new UpdateGroupResponse(true));
                } else {
                    log.error("Error updating group: {}", event.left().getValue());
                    promise.fail(event.left().getValue());
                }
            });
        }).onFailure(promise::fail);

        return promise.future();
    }

    /**
     * Deletes an existing manual group from the directory.
     *
     * @param request The request containing the ID of the group to be deleted
     * @return Response with the deletion result
     */
    @Override
    protected Future<DeleteGroupResponse> onDeleteManualGroup(DeleteGroupRequest request) {
        final Promise<DeleteGroupResponse> promise = Promise.promise();
        // Check if the request is valid
        if (!isValid(request)) {
            log.error("Invalid request for deleteManualGroup: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }
        // If groupExternalId is provided, fetch the group ID from the database
        final Future<String> groupIdFuture = request.getId() != null ? Future.succeededFuture(request.getId()) : groupService.getGroupByExternalId(request.getExternalId()).map(group -> group.getString("id"));

        groupIdFuture.onSuccess(groupId -> {
            // Delete group using existing service
            delete(request.isManual(), groupId, event -> {
                if (event.isRight()) {
                    promise.complete(new DeleteGroupResponse(true));
                } else {
                    log.error("Error deleting group: {}", event.left().getValue());
                    promise.fail(event.left().getValue());
                }
            });
        }).onFailure(promise::fail);

        return promise.future();
    }

    /**
     * Adds a user as a member to an existing group.
     *
     * @param request The request containing group and user IDs
     * @return Response with the result of the addition
     */
    @Override
    protected Future<AddGroupMemberResponse> onAddGroupMember(AddGroupMemberRequest request) {
        final Promise<AddGroupMemberResponse> promise = Promise.promise();
        // Check if the request is valid
        if (!isValid(request)) {
            log.error("Invalid request for addGroupMember: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }
        final JsonArray userIds = new JsonArray().add(request.getUserId());
        // If groupExternalId is provided, fetch the group ID from the database
        final Future<String> groupIdFuture = request.getGroupId() != null ? Future.succeededFuture(request.getGroupId()) : groupService.getGroupByExternalId(request.getGroupExternalId()).map(group -> group.getString("id"));
        groupIdFuture.onSuccess(groupId -> addUsers(request.isManual(), groupId, userIds, event -> {
            if(event.isRight()){
                promise.complete(new AddGroupMemberResponse(true));
            }else{
                log.error("Error adding user to group: {}", event.left().getValue());
                promise.fail(event.left().getValue());
            }
        })).onFailure(promise::fail);

        return promise.future();
    }

    /**
     * Removes a user from a group.
     *
     * @param request The request containing group and user IDs
     * @return Response with the result of the removal
     */
    @Override
    protected Future<RemoveGroupMemberResponse> onRemoveGroupMember(RemoveGroupMemberRequest request) {
        final Promise<RemoveGroupMemberResponse> promise = Promise.promise();
        // Check if the request is valid
        if (!isValid(request)) {
            log.error("Invalid request for removeGroupMember: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }

        final JsonArray userIds = new JsonArray().add(request.getUserId());
        // If groupExternalId is provided, fetch the group ID from the database
        final Future<String> groupIdFuture = request.getGroupId() != null ? Future.succeededFuture(request.getGroupId()) : groupService.getGroupByExternalId(request.getGroupExternalId()).map(group -> group.getString("id"));
        groupIdFuture.onSuccess(groupId -> removeUsers(request.isManual(), groupId, userIds, event -> {
            if(event.isRight()){
                promise.complete(new RemoveGroupMemberResponse(true));
            }else{
                log.error("Error adding user to group: {}", event.left().getValue());
                promise.fail(event.left().getValue());
            }
        })).onFailure(promise::fail);

        return promise.future();
    }

    /**
     * Finds a group by its external ID.
     *
     * @param request The request containing the external ID of the group
     * @return Response with the found group information
     */
    @Override
    protected Future<FindGroupByExternalIdResponse> onFindGroupByExternalId(FindGroupByExternalIdRequest request) {
        final Promise<FindGroupByExternalIdResponse> promise = Promise.promise();
        // Check if the request is valid
        if (!isValid(request)) {
            log.error("Invalid request for findGroupByExternalId: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }
        // Find group by external ID using existing service
        groupService.getGroupByExternalId(request.getExternalId()).onSuccess(group -> {
            if (group != null) {
                final String id = group.getString("id");
                final String name = group.getString("name");
                promise.complete(new FindGroupByExternalIdResponse(new Group(id, name)));
            } else {
                promise.fail("directory.group.notfound");
            }
        }).onFailure(error -> {
            log.error("Error finding group by external ID: ", error);
            promise.fail(error);
        });

        return promise.future();
    }

    /**
     * Retrieves display names for multiple users by their ENT IDs.
     *
     * @param request The request containing a list of user IDs
     * @return Response with a map of user IDs to their display names
     */
    @Override
    protected Future<GetUserDisplayNamesResponse> onGetUserDisplayNames(GetUserDisplayNamesRequest request) {
        final Promise<GetUserDisplayNamesResponse> promise = Promise.promise();
        
        // Check if the request is valid
        if (!isValid(request)) {
            log.error("Invalid request for getUserDisplayNames: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }
        
        // Convert list of user IDs to JsonArray
        final JsonArray userIdsArray = new JsonArray(request.getUserIds());
        
        // Use the UserService to get display names
        userService.getUsersDisplayNames(userIdsArray)
            .onSuccess(result -> {
                // Convert JsonObject to Map<String, String>
                final Map<String, String> displayNamesMap = new HashMap<>();
                for (String userId : result.fieldNames()) {
                    displayNamesMap.put(userId, result.getString(userId));
                }
                
                // Return response DTO with the map
                promise.complete(new GetUserDisplayNamesResponse(displayNamesMap));
            })
            .onFailure(error -> {
                log.error("Error retrieving user display names: ", error);
                promise.fail(error);
            });
        
        return promise.future();
    }

    /**
     * Retrieves users by their ENT IDs including profile and function information
     *
     * @param request The request containing a list of user IDs
     * @return Response with detailed user information
     */
    @Override
    protected Future<GetUsersByIdsResponse> onGetUsersByIds(GetUsersByIdsRequest request) {
        final Promise<GetUsersByIdsResponse> promise = Promise.promise();
        
        // Check if the request is valid
        if (!isValid(request)) {
            log.error("Invalid request for getUsersByIds: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }
        
        // Convert list of user IDs to JsonArray
        final JsonArray userIdsArray = new JsonArray(request.getUserIds());
        
        // Use the UserService to get users by IDs
        userService.getUsersByIds(userIdsArray)
            .onSuccess(usersArray -> {
                // Transform JsonArray of users to List<User>
                List<User> usersList = new ArrayList<>();
                
                for (int i = 0; i < usersArray.size(); i++) {
                    JsonObject userJson = usersArray.getJsonObject(i);
                    
                    String id = userJson.getString("id");
                    String displayName = userJson.getString("displayName");
                    
                    // Extract the first profile from the list or empty string if none
                    String profile = "";
                    JsonArray profilesArray = userJson.getJsonArray("profiles");
                    if (profilesArray != null && profilesArray.size() > 0) {
                        profile = profilesArray.getString(0);
                    }
                    
                    // Handle functions - convert Neo4j array format to map
                    Map<String, List<String>> functions = new HashMap<>();
                    JsonArray functionsArray = userJson.getJsonArray("functions");
                    if (functionsArray != null) {
                        for (int j = 0; j < functionsArray.size(); j++) {
                            JsonArray functionEntry = functionsArray.getJsonArray(j);
                            if (functionEntry != null && functionEntry.size() >= 2) {
                                String functionCode = functionEntry.getString(0);
                                if (functionCode != null) {
                                    // Extract scope from the second element
                                    List<String> scope = new ArrayList<>();
                                    Object scopeObj = functionEntry.getValue(1);
                                    
                                    if (scopeObj instanceof JsonArray) {
                                        JsonArray scopeArray = (JsonArray) scopeObj;
                                        for (int k = 0; k < scopeArray.size(); k++) {
                                            String scopeItem = scopeArray.getString(k);
                                            if (scopeItem != null) {
                                                scope.add(scopeItem);
                                            }
                                        }
                                    } else if (scopeObj instanceof String) {
                                        scope.add((String) scopeObj);
                                    }
                                    
                                    functions.put(functionCode, scope);
                                }
                            }
                        }
                    }
                    
                    usersList.add(new User(id, displayName, profile, functions));
                }
                
                // Return the response DTO with the list of users
                promise.complete(new GetUsersByIdsResponse(usersList));
            })
            .onFailure(error -> {
                log.error("Error retrieving users by IDs: ", error);
                promise.fail(error);
            });

        return promise.future();
    }

    /**
     * Retrieves user by its ENT ID with basic profile information, classes informations and hobbies
     *
     * @param request The request containing a user ID
     * @return Response with detailed user information
     */
    @Override
    protected Future<GetClassAdminResponse> onGetClassAdminUsers(GetClassAdminRequest request) {
        final Promise<GetClassAdminResponse> promise = Promise.promise();

        if (!isValid(request)) {
            log.error("Invalid request for getClassAdminUsers: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }

        String userId = request.getUserId();
        if (userId == null || userId.trim().isEmpty()) {
            promise.fail("request.parameters.userid.invalid");
            return promise.future();
        }

        this.userService.getUserInfos(request.getUserId(), request.getIncludes() == null ? null : new HashSet<>(request.getIncludes()), result -> {
            if (result.isRight()) {
                if (result.right().getValue() != null && !result.right().getValue().isEmpty()) {
                    try {
                        JsonObject userInfoJson = result.right().getValue();
                        UserProfileClassAdmin userProfile = objectMapper.readValue(
                            userInfoJson.toString(),
                            UserProfileClassAdmin.class
                        );
                        promise.complete(new GetClassAdminResponse(userProfile));
                    } catch (Exception e) {
                        log.error("Error converting JsonObject to UserProfileClassAdmin", e);
                        promise.fail("Error processing user data");
                    }
                } else {
                    log.warn("No user infos could be found for " + request.getUserId());
                    promise.fail("No user found");
                }
            } else {
                final String reason = result.left().getValue();
                log.warn("An error occurred while fetching user infos for " + request.getUserId() + " : " + reason);
                promise.fail(reason);
            }
        });
        return promise.future();
    }

    /**
     * Retrieves user linked to a class with basic profile information, classes informations, hobbies
     * and INE + relatives if requested
     * with additional parameters to specify the type of users to retrieve
     *
     * @param request The request containing a user ID
     * @return Response with detailed user information
     */
    @Override
    protected Future<GetUserInClassWithParamsResponse> onGetUserInClassWithParams(GetUserInClassWithParamsRequest request) {
        final Promise<GetUserInClassWithParamsResponse> promise = Promise.promise();

        if (!isValid(request)) {
            log.error("Invalid request for getUserInClassWithParams: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }

        String classId = request.getClassId();
        JsonArray types = new JsonArray().add(request.getType());
        boolean collectRelative = request.isCollectRelative();
        boolean ine = request.isIne();
        if (classId == null || classId.trim().isEmpty()) {
            promise.fail("request.parameters.classid.invalid");
            return promise.future();
        }

        classService.findUsers(classId, types, collectRelative, ine, result -> {
            if (result.isRight()) {
                if (result.right().getValue() != null && !result.right().getValue().isEmpty()) {
                    try {
                        JsonArray jsonArray = result.right().getValue();
                        List<UserProfileInClass> userProfiles = objectMapper.readValue(
                            jsonArray.toString(),
                            new TypeReference<List<UserProfileInClass>>() {}
                        );
                        promise.complete(new GetUserInClassWithParamsResponse(userProfiles));
                    } catch (Exception e) {
                        log.error("Error converting JsonArray to List<UserProfileInClass>", e);
                        promise.fail("Error processing user data");
                    }
                } else {
                    log.warn("No user infos could be found in class " + request.getClassId());
                    promise.fail("No users found in class");
                }
            } else {
                final String reason = result.left().getValue();
                log.warn("An error occurred while fetching user infos in class " + request.getClassId() + " : " + reason);
                promise.fail(reason);
            }
        });
        return promise.future();
    }

    /**
     * Retrieves all users linked to a structure with basic profile information, classes informations and hobbies
     *
     * @param request The request containing a structure ID
     * @return Response with a list of detailed user information
     */
    @Override
    protected Future<GetStructureUsersResponse> onGetStructureUsers(GetStructureUsersRequest request) {
        final Promise<GetStructureUsersResponse> promise = Promise.promise();

        if (!isValid(request)) {
            log.error("Invalid request for getStructureUsers: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }

        String structureId = request.getStructureId();
        if (structureId == null || structureId.trim().isEmpty()) {
            promise.fail("request.parameters.structureid.invalid");
            return promise.future();
        }

        // The boolean params might be used to filter deleted users
        // TODO: update the method to find if the user is an admc or not (third params)
        // As we do not have acces to the user informations in the broker
        // we default to false for now
        // In directory > src > ... > controllers > StructureController.java:
        // final boolean isAdmc = (user.getFunctions() != null && user.getFunctions().containsKey(DefaultFunctions.SUPER_ADMIN));
        this.structureService.userList(request.getStructureId(), false, false, result -> {
            if (result.isRight()) {
                if (result.right().getValue() != null && !result.right().getValue().isEmpty()) {
                    try {
                        JsonArray jsonArray = result.right().getValue();
                        List<UserProfileStructure> userProfiles = UserMapper.toStructureUsers(jsonArray);
                        promise.complete(new GetStructureUsersResponse(userProfiles));
                    } catch (Exception e) {
                        log.error("Error converting JsonArray to List<UserProfileStructure>", e);
                        promise.fail("Error processing user data");
                    }
                } else {
                    log.warn("No users found for structure " + request.getStructureId());
                    promise.fail("No users found for structure");
                }
            } else {
                final String reason = result.left().getValue();
                log.warn("An error occurred while fetching structure " + request.getStructureId() + " : " + reason);
                promise.fail(reason);
            }
        });
        return promise.future();
    }



    @Override
    protected Future<GetUsersFromGroupsResponse> onGetUsersFromGroups(GetUsersFromGroupsRequest request) {
        final Promise<GetUsersFromGroupsResponse> promise = Promise.promise();

        // Check if the request is valid
        if (!isValid(request)) {
            log.error("Invalid request for getUsersFromGroups: {}", describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }

        // Convert list of group IDs to JsonArray
        final JsonArray groupIdsArray = new JsonArray(request.getGroupIds());

        userService.list(groupIdsArray, new JsonArray(), true, null, event -> {
            if(event.isRight()) {
                JsonArray usersArray = event.right().getValue();
                try {
                    // Transform JsonArray of users to List<User> (using util method)
                    List<User> usersList = new ArrayList<>();
                    for (int i = 0; i < usersArray.size(); i++) {
                        JsonObject userJson = usersArray.getJsonObject(i);

                        String id = userJson.getString("id");
                        String displayName = userJson.getString("username");
                        String profile = userJson.getString("type");

                        // functions are not returned by the query inside "userService.list" : use empty map
                        Map<String, List<String>> functions = new HashMap<>();

                        usersList.add(new User(id, displayName, profile, functions));
                    }
                    promise.complete(new GetUsersFromGroupsResponse(usersList));
                } catch (Exception err) {
                    log.error("Error while parsing user array", err);
                    promise.fail(err);
                }
            } else {
                log.error("Error getting users from groups", event.left().getValue());
                promise.fail(event.left().getValue());
            }
        });

        return promise.future();
    }

    /**
     * Retrieves groups by their ENT IDs with basic information (id, name).
     * Unlike communication-rights-filtered lookups, this returns every group
     * found regardless of the caller's communication rights or structure
     * attachment.
     *
     * @param request The request containing the list of group IDs
     * @return Response with the found groups
     */
    @Override
    protected Future<GetGroupsByIdsResponse> onGetGroupsByIds(GetGroupsByIdsRequest request) {
        final Promise<GetGroupsByIdsResponse> promise = Promise.promise();

        // Check if the request is valid
        if (!isValid(request)) {
            log.error("Invalid request for getGroupsByIds: " + describe(request));
            promise.fail("request.parameters.invalid");
            return promise.future();
        }

        // Convert list of group IDs to JsonArray
        final JsonArray groupIdsArray = new JsonArray(request.getGroupIds());

        groupService.getBatchInfos(groupIdsArray, GroupService.Field.DISPLAY_NAME.value(), event -> {
            if (event.isRight()) {
                final JsonArray groupsArray = event.right().getValue();
                try {
                    // Transform JsonArray of groups to List<Group>
                    final List<Group> groupsList = new ArrayList<>();
                    for (int i = 0; i < groupsArray.size(); i++) {
                        final JsonObject groupJson = groupsArray.getJsonObject(i);
                        final String displayName = groupJson.getString("displayName", groupJson.getString("name"));
                        groupsList.add(new Group(groupJson.getString("id"), displayName));
                    }
                    promise.complete(new GetGroupsByIdsResponse(groupsList));
                } catch (Exception err) {
                    log.error("Error while parsing group array", err);
                    promise.fail(err);
                }
            } else {
                log.error("Error getting groups by IDs: " + event.left().getValue());
                promise.fail(event.left().getValue());
            }
        });

        return promise.future();
    }

    /**
     * Not served yet: answers with an error.
     */
    @Override
    protected Future<SearchStructuresResponse> onSearchStructures(SearchStructuresRequest request) {
        return Future.failedFuture("not.implemented");
    }

    /* Group requests: a manual group through the feeder, or with manual = false a group without the ManualGroup label */

    private void createOrUpdate(boolean manual, JsonObject group, String structureId, String classId, List<String> labels,
                                Handler<Either<String, JsonObject>> handler) {
        if (manual) {
            groupService.createOrUpdateManual(group, structureId, classId, handler);
        } else {
            groupService.createOrUpdateGroup(group, labels, handler);
        }
    }

    private void delete(boolean manual, String groupId, Handler<Either<String, JsonObject>> handler) {
        if (manual) {
            groupService.deleteManual(groupId, handler);
        } else {
            groupService.deleteGroup(groupId, handler);
        }
    }

    private void addUsers(boolean manual, String groupId, JsonArray userIds, Handler<Either<String, JsonObject>> handler) {
        if (manual) {
            groupService.addUsers(groupId, userIds, handler);
        } else {
            groupService.addUsersToGroup(groupId, userIds, handler);
        }
    }

    private void removeUsers(boolean manual, String groupId, JsonArray userIds, Handler<Either<String, JsonObject>> handler) {
        if (manual) {
            groupService.removeUsers(groupId, userIds, handler);
        } else {
            groupService.removeUsersFromGroup(groupId, userIds, handler);
        }
    }
}
