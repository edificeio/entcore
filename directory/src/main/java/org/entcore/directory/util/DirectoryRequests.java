package org.entcore.directory.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.edifice.directory.v1.*;
import org.apache.commons.lang3.StringUtils;

import java.util.List;

/**
 * Validation and description of the requests of the DirectoryService contract, whose generated DTOs have neither.
 * The rules are the ones of the former broker-api DTOs.
 */
public final class DirectoryRequests {

    /** Writes a request as JSON, for the logs. */
    private static final ObjectMapper mapper = new ObjectMapper();

    private DirectoryRequests() {
    }

    /** A name is required. A group that is not a manual group is attached to no structure or class. */
    public static boolean isValid(CreateGroupRequest request) {
        return request != null && StringUtils.isNotBlank(request.getName())
                && (request.isManual() || (StringUtils.isEmpty(request.getStructureId()) && StringUtils.isEmpty(request.getClassId())));
    }

    /** The group (ID or external ID) and the new name are required. */
    public static boolean isValid(UpdateGroupRequest request) {
        return request != null && hasOne(request.getId(), request.getExternalId()) && StringUtils.isNotBlank(request.getName());
    }

    /** The group (ID or external ID) is required. */
    public static boolean isValid(DeleteGroupRequest request) {
        return request != null && hasOne(request.getId(), request.getExternalId());
    }

    /** The user and the group (ID or external ID) are required. */
    public static boolean isValid(AddGroupMemberRequest request) {
        return request != null && StringUtils.isNotBlank(request.getUserId())
                && hasOne(request.getGroupId(), request.getGroupExternalId());
    }

    /** The user and the group (ID or external ID) are required. */
    public static boolean isValid(RemoveGroupMemberRequest request) {
        return request != null && StringUtils.isNotBlank(request.getUserId())
                && hasOne(request.getGroupId(), request.getGroupExternalId());
    }

    /** The external ID is required. */
    public static boolean isValid(FindGroupByExternalIdRequest request) {
        return request != null && StringUtils.isNotBlank(request.getExternalId());
    }

    /** At least one group ID is required. */
    public static boolean isValid(GetGroupsByIdsRequest request) {
        return request != null && isNotEmpty(request.getGroupIds());
    }

    /** At least one user ID is required. */
    public static boolean isValid(GetUserDisplayNamesRequest request) {
        return request != null && isNotEmpty(request.getUserIds());
    }

    /** At least one user ID is required. */
    public static boolean isValid(GetUsersByIdsRequest request) {
        return request != null && isNotEmpty(request.getUserIds());
    }

    /** At least one group ID is required. */
    public static boolean isValid(GetUsersFromGroupsRequest request) {
        return request != null && isNotEmpty(request.getGroupIds());
    }

    /** The user ID is required. */
    public static boolean isValid(GetClassAdminRequest request) {
        return request != null && StringUtils.isNotBlank(request.getUserId());
    }

    /** The class ID and the type of the users are required. */
    public static boolean isValid(GetUserInClassWithParamsRequest request) {
        return request != null && StringUtils.isNotBlank(request.getClassId()) && StringUtils.isNotBlank(request.getType());
    }

    /** The structure ID is required. */
    public static boolean isValid(GetStructureUsersRequest request) {
        return request != null && StringUtils.isNotBlank(request.getStructureId());
    }

    /**
     * The request as JSON, for the logs: the generated DTOs have no toString.
     */
    public static String describe(Object request) {
        try {
            return mapper.writeValueAsString(request);
        } catch (Exception e) {
            return String.valueOf(request);
        }
    }

    private static boolean hasOne(String id, String externalId) {
        return StringUtils.isNotBlank(id) || StringUtils.isNotBlank(externalId);
    }

    private static boolean isNotEmpty(List<String> values) {
        return values != null && !values.isEmpty();
    }
}
