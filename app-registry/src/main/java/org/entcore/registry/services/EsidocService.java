package org.entcore.registry.services;

import io.vertx.core.Future;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

import java.util.List;

public interface EsidocService {

    /**
     * Books currently borrowed by a borrower in the libraries of his structures, the most urgent first.
     * A structure where e-sidoc does not know the borrower adds no loan.
     *
     * @param borrowerId id of the borrower in e-sidoc: the external id of the user, exported to BCDI as IDENTITE_ENT_M
     * @param uais       UAI of the structures of the borrower
     * @return the loans {@code {id, title, dueDate, overdue}}, failed only when e-sidoc failed for every structure
     */
    Future<JsonArray> getLoans(String borrowerId, List<String> uais);

    /**
     * Number of books currently borrowed by each child, and how many of them are overdue, without any detail on the books.
     *
     * @param childrenIds ids of the children
     * @return {@code {id, firstName, loansCount, overdueCount}} for each child attached to a structure
     */
    Future<JsonArray> getChildrenLoansCount(List<String> childrenIds);

    /**
     * Sends the XML directory of a structure to e-sidoc, which makes it available to the BCDI of the structure.
     *
     * @param uai UAI of the structure
     * @param xml directory in the e-sidoc format, without BOM
     * @return the e-sidoc response {@code {status, body}} whatever its status, failed only when e-sidoc could not be reached
     */
    Future<JsonObject> pushDirectory(String uai, String xml);

    /**
     * @param structureId id of the structure
     * @return URL of the RSS feed of the books selection of the structure, null when none is set
     */
    Future<String> getSelectionUrl(String structureId);

    /**
     * @param structureId id of the structure
     * @param url         URL of the RSS feed of the books selection, null to remove it
     */
    Future<Void> setSelectionUrl(String structureId, String url);

    /**
     * RSS feed of the books selection of the first of these structures that has one, fetched from its URL.
     *
     * @param structureIds ids of the structures of the user
     * @return the raw XML of the feed, null when no structure has a feed; failed when its URL does not return an RSS feed
     */
    Future<String> getSelection(List<String> structureIds);
}
