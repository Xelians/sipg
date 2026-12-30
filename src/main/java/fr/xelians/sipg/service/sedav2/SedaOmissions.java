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

import fr.xelians.sipg.model.ArchiveUnit;
import fr.xelians.sipg.service.common.ConversionContext;
import org.apache.commons.lang3.StringUtils;

/**
 * La classe SedaOmissions rapporte les éléments d'une unité d'archive que SipG n'écrit dans aucune
 * version du SEDA v2. Note. Il est fortement déconseillé d'utiliser cette classe en dehors de la
 * librairie.
 *
 * @author Emmanuel Deviller
 */
public final class SedaOmissions {

  private SedaOmissions() {}

  /**
   * Rapporte les éléments de l'unité d'archive qui ne sont pas écrits.
   *
   * @param unit l'unité d'archive
   * @param context le contexte de la conversion
   * @param version la version du SEDA, par exemple 2.2
   */
  public static void report(ArchiveUnit unit, ConversionContext context, String version) {
    if (!unit.getDataObjectSystemIds().isEmpty()) {
      context.unsupported(
          "DataObjectSystemId",
          "SEDA " + version + " does not support deprecated DataObjectSystemId.");
    }
    if (unit.getNeedAuthorization() != null) {
      context.omitted(
          "NeedAuthorization", "SipG does not write NeedAuthorization in SEDA " + version);
    }
    if (unit.getClassificationRules() != null
        && unit.getClassificationRules().getNeedReassessingAuthorization() != null) {
      context.omitted(
          "NeedReassessingAuthorization",
          "SipG does not write NeedReassessingAuthorization in SEDA " + version);
    }
    if (StringUtils.isNotBlank(unit.getSignatureStatus())) {
      context.omitted("SignatureStatus", "SEDA " + version + " does not support SignatureStatus");
    }
    if (unit.getMeasure() != 0) {
      context.omitted("Measure", "SipG does not write Measure in SEDA " + version);
    }
  }
}
