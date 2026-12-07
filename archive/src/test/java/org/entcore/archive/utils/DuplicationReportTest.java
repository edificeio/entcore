package org.entcore.archive.utils;

import io.vertx.core.json.Json;
import io.vertx.core.json.JsonObject;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class DuplicationReportTest {

  private static final String REPORT = "{\"scrapbook\":{\"resourcesNumber\":\"1\",\"mainResourceName\":\"scrapbook\","
    + "\"resourcesIdsMap\":{\"scrapbook\":{\"old-id\":\"new-id\"}}}}";

  @Test
  public void extractsIdFromLocalReportWithNestedJsonObjects() {
    final JsonObject rapport = new JsonObject().put("scrapbook", new JsonObject()
      .put("mainResourceName", "scrapbook")
      .put("resourcesIdsMap", new JsonObject().put("scrapbook", new JsonObject().put("old-id", "new-id"))));
    assertEquals(Optional.of("new-id"), DuplicationReport.extractDuplicatedId(rapport));
  }

  @Test
  public void extractsIdFromClusterReportWithNestedMaps() {
    // Forme d'un message reçu d'un autre nœud du cluster : objets imbriqués décodés en LinkedHashMap
    @SuppressWarnings("unchecked")
    final Map<String, Object> decoded = (Map<String, Object>) Json.decodeValue(REPORT, LinkedHashMap.class);
    final JsonObject rapport = new JsonObject(decoded);
    assertEquals(LinkedHashMap.class, rapport.getMap().get("scrapbook").getClass());
    assertEquals(Optional.of("new-id"), DuplicationReport.extractDuplicatedId(rapport));
  }

  @Test
  public void emptyWhenReportIsEmptyOrNull() {
    assertFalse(DuplicationReport.extractDuplicatedId(new JsonObject()).isPresent());
    assertFalse(DuplicationReport.extractDuplicatedId(null).isPresent());
  }

  @Test
  public void emptyWhenAppReportedAnError() {
    final JsonObject rapport = new JsonObject().put("scrapbook", new JsonObject().put("status", "error"));
    assertFalse(DuplicationReport.extractDuplicatedId(rapport).isPresent());
  }

  @Test
  public void emptyWhenMainResourceIsMissingFromIdsMap() {
    final JsonObject rapport = new JsonObject().put("scrapbook", new JsonObject()
      .put("mainResourceName", "scrapbook")
      .put("resourcesIdsMap", new JsonObject().put("other", new JsonObject().put("old-id", "new-id"))));
    assertFalse(DuplicationReport.extractDuplicatedId(rapport).isPresent());
  }

  @Test
  public void emptyWhenIdsMapIsEmpty() {
    final JsonObject rapport = new JsonObject().put("scrapbook", new JsonObject()
      .put("mainResourceName", "scrapbook")
      .put("resourcesIdsMap", new JsonObject().put("scrapbook", new JsonObject())));
    assertFalse(DuplicationReport.extractDuplicatedId(rapport).isPresent());
  }
}
