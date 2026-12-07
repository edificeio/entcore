package org.entcore.archive.utils;

import io.vertx.core.json.JsonObject;

import java.util.Optional;

/**
 * Lecture du rapport d'import produit par les applications lors d'une duplication.
 * <p>
 * Le rapport est de la forme {@code {"<app>": {"mainResourceName": "...", "resourcesIdsMap": {"<resourceName>": {"<oldId>": "<newId>"}}}}}.
 * Selon le pod qui l'a émis, les objets imbriqués sont des {@link JsonObject} (message local, passé par {@code copy()})
 * ou des {@code Map} brutes (message reçu d'un autre nœud du cluster). Seuls les getters typés de {@link JsonObject}
 * gèrent les deux cas : ne jamais parcourir {@code getMap()} en castant les valeurs.
 */
public final class DuplicationReport {

  private DuplicationReport() {
  }

  /**
   * @param rapport rapport d'import agrégé par application (champ {@code result} du message {@code import.<id>})
   * @return l'identifiant de la ressource dupliquée, ou vide si le rapport est vide, en erreur ou incomplet
   */
  public static Optional<String> extractDuplicatedId(final JsonObject rapport) {
    if (rapport == null) {
      return Optional.empty();
    }
    for (final String app : rapport.fieldNames()) {
      final Object appValue = rapport.getValue(app);
      if (!(appValue instanceof JsonObject)) {
        continue;
      }
      final JsonObject appReport = (JsonObject) appValue;
      final String mainResourceName = appReport.getString("mainResourceName");
      final JsonObject idsMap = appReport.getJsonObject("resourcesIdsMap");
      if (mainResourceName == null || idsMap == null) {
        continue;
      }
      final JsonObject mainIdsMap = idsMap.getJsonObject(mainResourceName);
      if (mainIdsMap == null) {
        continue;
      }
      for (final String oldId : mainIdsMap.fieldNames()) {
        final Object newId = mainIdsMap.getValue(oldId);
        if (newId != null && !newId.toString().isEmpty()) {
          return Optional.of(newId.toString());
        }
      }
    }
    return Optional.empty();
  }
}
