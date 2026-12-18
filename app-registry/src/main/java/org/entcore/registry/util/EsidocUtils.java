package org.entcore.registry.util;

import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.Json;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.StringReader;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stateless helpers to call the e-sidoc API and read its loans responses.
 */
public final class EsidocUtils {

    /** Path of the e-sidoc route returning the loans of a borrower, followed by the UAI and the borrower id. */
    private static final String LOANS_PATH = "/utilisateurs_externe/prets/edifice/";
    /** Path of the e-sidoc route receiving the XML directory of a structure, followed by its UAI. */
    private static final String DIRECTORY_PATH = "/utilisateurs_externe/interconnexion/annuaire/edifice/";
    /** e-sidoc bucket of the loans still borrowed and not yet due. */
    private static final String CURRENT_LOANS = "en_cours";
    /** e-sidoc bucket of the loans still borrowed after their return date. */
    private static final String OVERDUE_LOANS = "en_retard";
    /** URL of a books selection RSS feed, fetched by the server: only HTTP(S) to keep other protocols out. */
    /** Root element of an RSS 2.0 feed, the only format read by the library widget. */
    private static final String RSS_ROOT_ELEMENT = "rss";
    private static final Pattern SELECTION_URL = Pattern.compile("^https?://\\S+$", Pattern.CASE_INSENSITIVE);
    /** e-sidoc return date as an ISO date, possibly followed by a time: its date part is kept. */
    private static final Pattern ISO_DUE_DATE = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})");
    /** e-sidoc return date in the French format dd/MM/yyyy. */
    private static final Pattern FRENCH_DUE_DATE = Pattern.compile("^(\\d{2})/(\\d{2})/(\\d{4})");

    private EsidocUtils() {
    }

    /**
     * @return the path of the e-sidoc route returning the loans of a borrower in a structure
     */
    public static String loansPath(String uai, String borrowerId) {
        return LOANS_PATH + encodePathSegment(uai) + "/" + encodePathSegment(borrowerId);
    }

    /**
     * @return the path of the e-sidoc route receiving the XML directory of a structure
     */
    public static String directoryPath(String uai) {
        return DIRECTORY_PATH + encodePathSegment(uai);
    }

    /**
     * @return whether the URL can be saved as the books selection RSS feed of a structure: HTTP(S), or empty to remove it
     */
    public static boolean isValidSelectionUrl(String url) {
        return url == null || url.isEmpty() || SELECTION_URL.matcher(url).matches();
    }

    /**
     * Whether a response can be relayed to the students as their books selection: an XML document whose root is
     * {@code <rss>}. The feed URL is chosen by an ADML, so this keeps the server from relaying any other resource
     * it can reach, such as an internal service (SSRF).
     */
    public static boolean isRssFeed(String xml) {
        final XMLInputFactory factory = XMLInputFactory.newInstance();
        // No DTD nor external entity, which could read files or call URLs from the server (XXE)
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try {
            final XMLStreamReader reader = factory.createXMLStreamReader(new StringReader(xml.replaceFirst("^\uFEFF", "")));
            try {
                while (reader.hasNext()) {
                    if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                        return RSS_ROOT_ELEMENT.equals(reader.getLocalName());
                    }
                }
                return false;
            } finally {
                reader.close();
            }
        } catch (XMLStreamException e) {
            return false;
        }
    }

    /**
     * @return the value encoded for an {@code application/x-www-form-urlencoded} body
     */
    public static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            // UTF-8 is supported by every JVM
            throw new IllegalStateException(e);
        }
    }

    /**
     * Read the body of an e-sidoc loans response. e-sidoc serializes an empty object as an empty array,
     * which is read as an empty response.
     *
     * @throws DecodeException when the body is neither a JSON object nor an empty JSON array
     */
    public static JsonObject parseLoansResponse(Buffer body) {
        final Object json = Json.decodeValue(body);
        if (json instanceof JsonObject) {
            return (JsonObject) json;
        }
        if (json instanceof JsonArray && ((JsonArray) json).isEmpty()) {
            return new JsonObject();
        }
        throw new DecodeException("Unexpected e-sidoc loans response: " + body);
    }

    /**
     * Books still borrowed in an e-sidoc loans response, as displayed by the library widget:
     * {@code {id, title, dueDate, overdue}}. The returned books are left out of the history.
     *
     * @param uai structure of the response, prefixing the loan ids since a borrower may have loans in several structures
     */
    public static JsonArray currentLoans(JsonObject response, String uai) {
        final JsonObject loans = response.getJsonObject("prets", new JsonObject());
        final JsonObject items = loans.getValue("items") instanceof JsonObject ? loans.getJsonObject("items") : new JsonObject();
        final JsonArray currentLoans = new JsonArray();
        addLoans(currentLoans, items.getValue(OVERDUE_LOANS), uai, true);
        addLoans(currentLoans, items.getValue(CURRENT_LOANS), uai, false);
        return currentLoans;
    }

    /**
     * @return the loans of several structures in a single list, the most urgent first
     */
    public static JsonArray mergeByDueDate(List<JsonArray> loansByStructure) {
        final List<JsonObject> loans = new ArrayList<>();
        for (JsonArray structureLoans : loansByStructure) {
            for (Object loan : structureLoans) {
                if (loan instanceof JsonObject) {
                    loans.add((JsonObject) loan);
                }
            }
        }
        // ISO dates sort chronologically as strings
        loans.sort(Comparator.comparing((JsonObject loan) -> loan.getString("dueDate"),
                Comparator.nullsLast(Comparator.<String>naturalOrder())));
        return new JsonArray(new ArrayList<Object>(loans));
    }

    private static void addLoans(JsonArray currentLoans, Object bucket, String uai, boolean overdue) {
        // e-sidoc returns a bucket as an object keyed by loan id, or as an array when it is empty
        if (bucket instanceof JsonObject) {
            for (Map.Entry<String, Object> loan : (JsonObject) bucket) {
                addLoan(currentLoans, loan.getKey(), loan.getValue(), uai, overdue);
            }
        } else if (bucket instanceof JsonArray) {
            final JsonArray loans = (JsonArray) bucket;
            for (int i = 0; i < loans.size(); i++) {
                addLoan(currentLoans, String.valueOf(i), loans.getValue(i), uai, overdue);
            }
        }
    }

    private static void addLoan(JsonArray currentLoans, String loanId, Object loan, String uai, boolean overdue) {
        if (!(loan instanceof JsonObject)) {
            return;
        }
        final JsonObject esidocLoan = (JsonObject) loan;
        currentLoans.add(new JsonObject()
                .put("id", uai + "-" + loanId)
                .put("title", esidocLoan.getString("titre", ""))
                .put("dueDate", normaliseDueDate(esidocLoan.getString("date_retour")))
                .put("overdue", overdue));
    }

    /**
     * @return the e-sidoc return date as YYYY-MM-DD, null when it is missing or in an unknown format
     */
    static String normaliseDueDate(String date) {
        if (date == null) {
            return null;
        }
        final Matcher iso = ISO_DUE_DATE.matcher(date.trim());
        if (iso.find()) {
            return iso.group(1);
        }
        final Matcher french = FRENCH_DUE_DATE.matcher(date.trim());
        if (french.find()) {
            return french.group(3) + "-" + french.group(2) + "-" + french.group(1);
        }
        return null;
    }

    private static String encodePathSegment(String value) {
        // URLEncoder targets form bodies, where a space is a "+"
        return encode(value).replace("+", "%20");
    }
}
