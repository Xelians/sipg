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
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * La classe SedaUnitLocator suit l'unité d'archive en cours d'écriture. La validation XSD étant
 * réalisée au fil de l'écriture, l'unité courante au moment d'une erreur de validation est l'unité
 * en cause. Les erreurs que le schéma ne détecte qu'à la fin du document, comme une référence IDREF
 * sans cible, ne sont pas localisées.
 *
 * @author Emmanuel Deviller
 */
public class SedaUnitLocator extends SedaListener {

  private final Deque<ArchiveUnit> units = new ArrayDeque<>();
  private final ConversionContext context;
  private final boolean trace;

  /**
   * Instancie la classe.
   *
   * @param context le contexte de la conversion dont est issu le document à écrire
   * @param trace si les objets écrits doivent être tracés
   */
  public SedaUnitLocator(ConversionContext context, boolean trace) {
    this.context = context;
    this.trace = trace;
  }

  /**
   * Fournit l'unité d'archive en cours d'écriture.
   *
   * @return l'unité d'archive, ou {@code null} en dehors d'une unité d'archive
   */
  public ArchiveUnit getArchiveUnit() {
    return units.peek();
  }

  @Override
  public void beforeMarshal(Object source) {
    ArchiveUnit unit = context.unitOf(source);
    if (unit != null) {
      units.push(unit);
    }
    if (trace) {
      super.beforeMarshal(source);
    }
  }

  @Override
  public void afterMarshal(Object source) {
    if (trace) {
      super.afterMarshal(source);
    }
    if (context.unitOf(source) != null) {
      units.pop();
    }
  }
}
