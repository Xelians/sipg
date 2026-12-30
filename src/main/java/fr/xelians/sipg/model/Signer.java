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
package fr.xelians.sipg.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.Temporal;
import java.util.Objects;

/**
 * La classe Signer représente le signataire de la transaction ou de l'objet.
 *
 * <p>Supporté en SEDA v2.1
 *
 * @author Emmanuel Deviller
 * @see Agent
 */
@JsonDeserialize(builder = SignerBuilder.class)
public class Signer extends Agent {

  /** Date et heure de signature. */
  protected LocalDateTime signingTime;

  /** Décalage horaire de la date et heure de signature, ou null s'il n'est pas connu. */
  protected ZoneOffset signingTimeOffset;

  /** Instancie la classe. */
  public Signer() {
    super();
  }

  /**
   * Instancie la classe avec l'identifiant de l'agent.
   *
   * @param signingTime la date et heure de signature
   */
  public Signer(LocalDateTime signingTime) {
    super();
    this.signingTime = signingTime;
  }

  /**
   * Instancie la classe avec l'identifiant de l'agent.
   *
   * @param identifier l'identifiant
   * @param signingTime la date et heure de signature
   */
  public Signer(String identifier, LocalDateTime signingTime) {
    super(identifier);
    this.signingTime = signingTime;
  }

  /**
   * Instancie la classe selon les paramètres indiqués.
   *
   * @param firstName le prénom
   * @param birthName le nom de naissance
   * @param fullName le nom complet
   * @param givenName le nom d'usage
   * @param gender le sexe
   * @param birthDate la date de naissance
   * @param birthPlace le lieu de naissance
   * @param deathDate la date de décès
   * @param deathPlace le lieu de décès
   * @param corpName l'entité
   * @param signingTime la date et heure de signature
   */
  public Signer(
      String firstName,
      String birthName,
      String fullName,
      String givenName,
      String gender,
      LocalDate birthDate,
      Place birthPlace,
      LocalDate deathDate,
      Place deathPlace,
      String corpName,
      LocalDateTime signingTime) {

    super(
        firstName,
        birthName,
        fullName,
        givenName,
        gender,
        birthDate,
        birthPlace,
        deathDate,
        deathPlace,
        corpName);
    this.signingTime = signingTime;
  }

  /**
   * Indique la date et l'heure de la signature.
   *
   * @return la date et heure de validation
   */
  @JsonIgnore
  public LocalDateTime getSigningTime() {
    return signingTime;
  }

  /**
   * Spécifie la date et l'heure de la signature.
   *
   * @param signingTime la date et heure de validation
   */
  @JsonIgnore
  public void setSigningTime(LocalDateTime signingTime) {
    this.signingTime = signingTime;
    this.signingTimeOffset = null;
  }

  /**
   * Spécifie la date et heure de signature, avec son décalage horaire.
   *
   * @param signingTime la date et heure de signature
   */
  @JsonIgnore
  public void setOffsetSigningTime(OffsetDateTime signingTime) {
    this.signingTime = DateTimes.toLocal(signingTime);
    this.signingTimeOffset = DateTimes.toOffset(signingTime);
  }

  /**
   * Indique la date et heure de signature, avec son décalage horaire.
   *
   * @return la date, ou null si la date ou son décalage horaire n'est pas connu
   * @see #getSigningTime()
   */
  @JsonIgnore
  public OffsetDateTime getOffsetSigningTime() {
    return DateTimes.toOffsetDateTime(signingTime, signingTimeOffset);
  }

  // Forme json : la date et son décalage horaire forment une seule propriété
  @JsonProperty("signingTime")
  Temporal signingTimeToJson() {
    return DateTimes.join(signingTime, signingTimeOffset);
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    if (!super.equals(o)) {
      return false;
    }
    Signer signer = (Signer) o;
    return Objects.equals(signingTime, signer.signingTime)
        && Objects.equals(signingTimeOffset, signer.signingTimeOffset);
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), signingTime, signingTimeOffset);
  }
}
