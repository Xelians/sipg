/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package fr.xelians.sipg.service.sedajson;

import fr.xelians.sipg.service.common.OmissionListener;
import java.util.concurrent.Executor;

/**
 * La classe SedaJsonConfig représente la configuration utilisée lors de la conversion et de la
 * validation d'une archive au standard SEDA JSON. Les valeurs par défaut sont définies dans la
 * classe SedaJsonConfigBuilder.
 *
 * @param validate spécifie si une validation par schéma JSON doit être réalisée lors de la
 *     conversion
 * @param format spécifie si le manifeste doit être formaté (pretty-print)
 * @param indent spécifie la valeur de l'indentation lors du formatage
 * @param thread spécifie le nombre de threads de la conversion et de la validation
 * @param strict spécifie si la conversion doit être stricte
 * @param checkBinary spécifie si la validation vérifie les objets binaires
 * @param checkSize spécifie si la validation vérifie la taille des objets binaires
 * @param checkDigest spécifie si la validation vérifie l'empreinte des objets binaires
 * @param useMemory spécifie si la génération du sip utilise davantage de mémoire
 * @param identifyFileFormat spécifie si le format de fichier des objets binaires doit être
 *     identifié
 * @param xmlId spécifie si un identifiant unique XmlId est généré pour chaque unité d'archive et
 *     chaque objet de données
 * @param maxManifestSize spécifie la taille maximale en octets du manifeste lors de la validation
 * @param signingInformationExtended spécifie si le bloc libre Extended de SigningInformation est
 *     écrit
 * @param omissionListener spécifie l'écouteur des éléments omis, ou null
 * @param storeCompressed spécifie si les fichiers déjà compressés sont stockés tels quels dans le
 *     sip
 * @param executor spécifie l'exécuteur des tâches, ou null pour créer les threads nécessaires
 * @author Emmanuel Deviller
 * @see SedaJsonConfigBuilder
 */
public record SedaJsonConfig(
    boolean validate,
    boolean format,
    int indent,
    int thread,
    boolean strict,
    boolean checkBinary,
    boolean checkSize,
    boolean checkDigest,
    boolean useMemory,
    boolean identifyFileFormat,
    boolean xmlId,
    long maxManifestSize,
    boolean signingInformationExtended,
    OmissionListener omissionListener,
    boolean storeCompressed,
    Executor executor) {

  /** The constant DEFAULT. */
  public static final SedaJsonConfig DEFAULT = SedaJsonConfigBuilder.builder().build();

  /**
   * Instancie une configuration qui stocke tels quels les fichiers déjà compressés, et crée les
   * threads nécessaires.
   *
   * @param validate voir SedaJsonConfig
   * @param format voir SedaJsonConfig
   * @param indent voir SedaJsonConfig
   * @param thread voir SedaJsonConfig
   * @param strict voir SedaJsonConfig
   * @param checkBinary voir SedaJsonConfig
   * @param checkSize voir SedaJsonConfig
   * @param checkDigest voir SedaJsonConfig
   * @param useMemory voir SedaJsonConfig
   * @param identifyFileFormat voir SedaJsonConfig
   * @param xmlId voir SedaJsonConfig
   * @param maxManifestSize voir SedaJsonConfig
   * @param signingInformationExtended voir SedaJsonConfig
   * @param omissionListener voir SedaJsonConfig
   */
  public SedaJsonConfig(
      boolean validate,
      boolean format,
      int indent,
      int thread,
      boolean strict,
      boolean checkBinary,
      boolean checkSize,
      boolean checkDigest,
      boolean useMemory,
      boolean identifyFileFormat,
      boolean xmlId,
      long maxManifestSize,
      boolean signingInformationExtended,
      OmissionListener omissionListener) {
    this(
        validate,
        format,
        indent,
        thread,
        strict,
        checkBinary,
        checkSize,
        checkDigest,
        useMemory,
        identifyFileFormat,
        xmlId,
        maxManifestSize,
        signingInformationExtended,
        omissionListener,
        true,
        null);
  }

  /**
   * Instancie une configuration sans écouteur des éléments omis, ni bloc Extended dans
   * SigningInformation.
   *
   * @param validate voir SedaJsonConfig
   * @param format voir SedaJsonConfig
   * @param indent voir SedaJsonConfig
   * @param thread voir SedaJsonConfig
   * @param strict voir SedaJsonConfig
   * @param checkBinary voir SedaJsonConfig
   * @param checkSize voir SedaJsonConfig
   * @param checkDigest voir SedaJsonConfig
   * @param useMemory voir SedaJsonConfig
   * @param identifyFileFormat voir SedaJsonConfig
   * @param xmlId voir SedaJsonConfig
   * @param maxManifestSize voir SedaJsonConfig
   */
  public SedaJsonConfig(
      boolean validate,
      boolean format,
      int indent,
      int thread,
      boolean strict,
      boolean checkBinary,
      boolean checkSize,
      boolean checkDigest,
      boolean useMemory,
      boolean identifyFileFormat,
      boolean xmlId,
      long maxManifestSize) {
    this(
        validate,
        format,
        indent,
        thread,
        strict,
        checkBinary,
        checkSize,
        checkDigest,
        useMemory,
        identifyFileFormat,
        xmlId,
        maxManifestSize,
        false,
        null);
  }
}
