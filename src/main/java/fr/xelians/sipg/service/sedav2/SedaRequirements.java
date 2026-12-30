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

import fr.xelians.sipg.model.Agent;
import fr.xelians.sipg.model.Event;
import fr.xelians.sipg.model.Signature;
import fr.xelians.sipg.model.Signer;
import fr.xelians.sipg.model.SigningInformation;
import fr.xelians.sipg.model.Validator;
import fr.xelians.sipg.utils.SipException;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;

/**
 * La classe SedaRequirements contrôle, avant l'écriture, les champs obligatoires des signatures,
 * des agents et des évènements. Les règles sont celles des schémas SEDA v2.1, v2.2 et v2.3, qui
 * restent la référence : ces contrôles n'ont pour but que de fournir un message lisible. Ils ne
 * sont donc réalisés que si la validation est demandée. Note. Il est fortement déconseillé
 * d'utiliser cette classe en dehors de la librairie.
 *
 * @author Emmanuel Deviller
 */
public final class SedaRequirements {

  private final boolean enabled;

  /**
   * Instancie la classe.
   *
   * @param enabled si les contrôles sont réalisés, c'est-à-dire si le document converti est validé
   */
  public SedaRequirements(boolean enabled) {
    this.enabled = enabled;
  }

  /**
   * Contrôle les champs obligatoires d'une signature.
   *
   * @param signature la signature
   */
  public void check(Signature signature) {
    require(!signature.getSigners().isEmpty(), "A Signature requires at least one Signer");
    require(signature.getValidator() != null, "A Signature requires a Validator");
  }

  /**
   * Contrôle les champs obligatoires d'un bloc SigningInformation.
   *
   * @param signing le bloc SigningInformation
   */
  public void check(SigningInformation signing) {
    require(
        !signing.getSigningRoles().isEmpty(),
        "A SigningInformation requires at least one SigningRole");
  }

  /**
   * Contrôle les champs obligatoires d'un agent.
   *
   * @param agent l'agent, le signataire ou le validateur
   */
  public void check(Agent agent) {
    if (!enabled) {
      return;
    }
    String type = agent.getClass().getSimpleName();
    if (agent instanceof Signer signer) {
      require(signer.getSigningTime() != null, "A Signer requires a SigningTime");
    } else if (agent instanceof Validator validator) {
      require(validator.getValidationTime() != null, "A Validator requires a ValidationTime");
    }
    require(
        StringUtils.isBlank(agent.getCorpName()) || !isPerson(agent),
        type + " cannot be both an entity (Corpname) and a person (names, birth, death...)");
  }

  /**
   * Contrôle les champs obligatoires d'un évènement.
   *
   * @param event l'évènement
   */
  public void check(Event event) {
    require(event.getDateTime() != null, "An Event requires an EventDateTime");
  }

  private static boolean isPerson(Agent agent) {
    return !StringUtils.isAllBlank(
            agent.getFirstName(),
            agent.getBirthName(),
            agent.getFullName(),
            agent.getGivenName(),
            agent.getGender())
        || !agent.getNationalities().isEmpty()
        || ObjectUtils.anyNotNull(
            agent.getBirthDate(),
            agent.getBirthPlace(),
            agent.getDeathDate(),
            agent.getDeathPlace());
  }

  private void require(boolean condition, String message) {
    if (enabled && !condition) {
      throw new SipException(message);
    }
  }
}
