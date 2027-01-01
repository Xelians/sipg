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
package fr.xelians.sipg.service.sedav2;

import fr.xelians.sipg.service.common.OmissionListener;
import java.util.concurrent.Executor;

/**
 * La classe Sedav2ConfigBuilder facilite la création d'un objet Sedav2Config en suivant le principe
 * de conception du pattern builder.
 *
 * @author Emmanuel Deviller
 * @see SedaConfig
 */
public class SedaConfigBuilder {

  private boolean validate = true;
  private boolean format = false;
  private int indent = 3;
  private int thread = 0;
  private boolean strict = true;
  private boolean checkBinary = true;
  private boolean checkSize = true;
  private boolean checkDigest = true;
  private boolean useMemory = false;
  private boolean identifyFileFormat = true;
  private boolean seda22SigningInformation = false;
  private OmissionListener omissionListener;
  private boolean storeCompressed = true;
  private Executor executor;

  private SedaConfigBuilder() {}

  /**
   * Instancie le builder.
   *
   * @return le builder
   */
  public static SedaConfigBuilder builder() {
    return new SedaConfigBuilder();
  }

  /**
   * Spécifie si une validation doit être réalisée lors de la conversion. True par défaut.
   *
   * @param validate si une validation doit être réalisée
   * @return le builder
   */
  public SedaConfigBuilder validate(boolean validate) {
    this.validate = validate;
    return this;
  }

  /**
   * Spécifie si le fichier de description doit être formaté (pretty-print). False par défaut.
   *
   * @param format si le fichier de description doit être formaté
   * @return le builder
   */
  public SedaConfigBuilder format(boolean format) {
    this.format = format;
    return this;
  }

  /**
   * Spécifie la valeur de l'indentation lors du formatage. Par défaut 3.
   *
   * @param indent la valeur de l'indentation
   * @return le builder
   */
  public SedaConfigBuilder indent(int indent) {
    this.indent = indent;
    return this;
  }

  /**
   * Spécifie le nombre de threads à utiliser lors de la conversion et de la vérification des
   * empreintes, thread appelant compris. Le nombre de cœurs du CPU par défaut.
   *
   * @param thread le nombre de threads
   * @return le builder
   */
  public SedaConfigBuilder thread(int thread) {
    this.thread = thread;
    return this;
  }

  /**
   * Spécifie si la conversion doit être stricte. En mode strict, un élément du modèle que la
   * version du SEDA ne supporte pas provoque une exception. En mode non strict, il est omis et
   * signalé à l'écouteur des éléments omis. True par défaut.
   *
   * @param strict si la conversion doit être stricte
   * @return le builder
   * @see #omissionListener(OmissionListener)
   */
  public SedaConfigBuilder strict(boolean strict) {
    this.strict = strict;
    return this;
  }

  /**
   * Spécifie si la validation doit vérifier les objets binaires.
   *
   * @param checkBinary si la validation doit vérifier les objets binaires
   * @return le builder
   */
  public SedaConfigBuilder checkBinary(boolean checkBinary) {
    this.checkBinary = checkBinary;
    return this;
  }

  /**
   * Spécifie si la validation doit vérifier la taille des objets binaires.
   *
   * @param checkSize si la validation doit vérifier la taille des objets binaires
   * @return le builder
   */
  public SedaConfigBuilder checkSize(boolean checkSize) {
    this.checkSize = checkSize;
    return this;
  }

  /**
   * Spécifie si la validation doit vérifier l'empreinte des objets binaires.
   *
   * @param checkDigest si la validation doit vérifier l'empreinte des objets binaires
   * @return le builder
   */
  public SedaConfigBuilder checkDigest(boolean checkDigest) {
    this.checkDigest = checkDigest;
    return this;
  }

  /**
   * Spécifie si la génération du sip utilise davantage de mémoire pour éviter les fichiers
   * temporaires. Chaque thread garde en mémoire jusqu'à 10 Mo d'un fichier, au lieu de 1 Mo par
   * défaut. Au-delà, un fichier temporaire est créé à côté du sip, ou le fichier est relu.
   *
   * @param useMemory si la génération du sip utilise davantage de mémoire
   * @return le builder
   */
  public SedaConfigBuilder useMemory(boolean useMemory) {
    this.useMemory = useMemory;
    return this;
  }

  /**
   * Spécifie si le format de fichier des objets binaires doit etre identifié.
   *
   * @param identifyFileFormat si le format de fichier des objets binaires doit etre identifié.
   * @return le builder
   */
  public SedaConfigBuilder identifyFileFormat(boolean identifyFileFormat) {
    this.identifyFileFormat = identifyFileFormat;
    return this;
  }

  /**
   * Spécifie si l'élément SigningInformation, y compris son bloc Extended, est écrit en SEDA v2.2.
   * False par défaut. Cet élément est toléré par le schéma SEDA v2.2 de Vitam, avec lequel SipG
   * valide les archives. Un destinataire qui utilise un autre schéma SEDA v2.2 peut donc refuser
   * l'archive. Si l'option est désactivée, l'élément est traité comme un élément non supporté.
   *
   * <p>L'option est sans effet en SEDA v2.1, qui ne supporte pas cet élément, et en SEDA v2.3, où
   * il est toujours écrit.
   *
   * @param seda22SigningInformation si l'élément SigningInformation est écrit en SEDA v2.2
   * @return le builder
   * @see #strict(boolean)
   */
  public SedaConfigBuilder seda22SigningInformation(boolean seda22SigningInformation) {
    this.seda22SigningInformation = seda22SigningInformation;
    return this;
  }

  /**
   * Spécifie l'écouteur des éléments omis lors de la conversion d'une archive. Il permet, en mode
   * non strict, de connaître les éléments du modèle que l'archive générée ne transporte pas, avec
   * l'unité d'archive concernée. Aucun écouteur par défaut.
   *
   * @param omissionListener l'écouteur des éléments omis, ou null
   * @return le builder
   * @see #strict(boolean)
   */
  public SedaConfigBuilder omissionListener(OmissionListener omissionListener) {
    this.omissionListener = omissionListener;
    return this;
  }

  /**
   * Spécifie si les fichiers déjà compressés (jpeg, pdf, mp4...) sont stockés tels quels dans le
   * sip. Les compresser à nouveau prend du temps et ne réduit presque pas leur taille. True par
   * défaut. Si l'option est désactivée, tous les fichiers sont compressés.
   *
   * @param storeCompressed si les fichiers déjà compressés sont stockés tels quels
   * @return le builder
   */
  public SedaConfigBuilder storeCompressed(boolean storeCompressed) {
    this.storeCompressed = storeCompressed;
    return this;
  }

  /**
   * Spécifie l'exécuteur des tâches, que l'application peut partager entre plusieurs appels pour
   * limiter le nombre total de threads. L'exécuteur n'est jamais arrêté par la librairie. Par
   * défaut, chaque appel crée puis arrête ses propres threads.
   *
   * <p>Le thread appelant participe aux tâches. L'option {@link #thread(int)} limite toujours le
   * nombre de tâches simultanées d'un même appel.
   *
   * @param executor l'exécuteur des tâches, ou null
   * @return le builder
   */
  public SedaConfigBuilder executor(Executor executor) {
    this.executor = executor;
    return this;
  }

  /**
   * Instancie la classe Sedav2Config selon les paramètres précédemment spécifiés dans le builder.
   *
   * @return la configuration SEDA v2
   */
  public SedaConfig build() {
    return new SedaConfig(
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
        seda22SigningInformation,
        omissionListener,
        storeCompressed,
        executor);
  }
}
