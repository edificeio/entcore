package org.entcore.directory.util;

import org.entcore.common.utils.StringUtils;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/**
 * Validation and parsing of the parameters of the list of users created on a given day
 * ({@code GET /directory/structure/:id/date/users}).
 */
public final class CreatedUsersParams {

    /** Number of users returned by default. */
    public static final int DEFAULT_LIMIT = 100;
    /** Maximum number of users returned per call. */
    public static final int MAX_LIMIT = 500;
    /** Expected date format: {@code yyyy-MM-dd}. */
    private static final Pattern DATE_PATTERN = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

    private CreatedUsersParams() {
    }

    /**
     * Validates the request parameters.
     *
     * @param date   the creation day, formatted as {@code yyyy-MM-dd}
     * @param offset index of the first user returned, optional
     * @param limit  number of users returned, optional
     * @return the error key, or {@code null} if the parameters are valid
     */
    public static String validate(String date, String offset, String limit) {
        if (!isValidDate(date)) {
            return "invalid.date";
        }
        if (!StringUtils.isEmpty(offset) && parseInt(offset) < 0) {
            return "invalid.offset";
        }
        if (!StringUtils.isEmpty(limit)) {
            final int l = parseInt(limit);
            if (l < 1 || l > MAX_LIMIT) {
                return "invalid.limit";
            }
        }
        return null;
    }

    /**
     * @param offset the {@code offset} parameter, already validated
     * @return the offset, 0 if missing
     */
    public static int parseOffset(String offset) {
        return StringUtils.isEmpty(offset) ? 0 : parseInt(offset);
    }

    /**
     * @param limit the {@code limit} parameter, already validated
     * @return the limit, {@link #DEFAULT_LIMIT} if missing
     */
    public static int parseLimit(String limit) {
        return StringUtils.isEmpty(limit) ? DEFAULT_LIMIT : parseInt(limit);
    }

    private static boolean isValidDate(String date) {
        if (date == null || !DATE_PATTERN.matcher(date).matches()) {
            return false;
        }
        try {
            LocalDate.parse(date);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    /** @return the parsed integer, or -1 if the value is not an integer */
    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
