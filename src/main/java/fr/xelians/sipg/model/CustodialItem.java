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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import fr.xelians.sipg.utils.SipUtils;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.Temporal;
import java.util.Objects;
import org.apache.commons.lang3.Validate;

/**
 * La classe CustodialItem représente la description d'une période ou d'un événement précis dans
 * l'historique.
 *
 * <p>Supporté en SEDA v2.1 et FNTC v4 (étendu).
 *
 * @author Emmanuel Deviller
 */
public class CustodialItem {

  /** L'évènement. */
  protected final String value;

  /** La date de l'évènement. */
  protected final LocalDateTime when;

  /** Le décalage horaire de la date du changement, ou null s'il n'est pas connu. */
  protected final ZoneOffset whenOffset;

  /**
   * Instancie la classe avec l'évènement spécifié.
   *
   * @param value l'évènement
   */
  public CustodialItem(String value) {
    this(value, null, null);
  }

  /**
   * Instancie la classe avec l'évènement et la date de l'évènement.
   *
   * @param value l'évènement
   * @param when la date
   */
  public CustodialItem(String value, LocalDateTime when) {
    this(value, when, null);
  }

  /**
   * Crée un changement dont la date comporte un décalage horaire.
   *
   * @param value l'intitulé du changement
   * @param when la date du changement
   * @return le changement
   */
  public static CustodialItem ofOffset(String value, OffsetDateTime when) {
    return new CustodialItem(value, DateTimes.toLocal(when), DateTimes.toOffset(when));
  }

  private CustodialItem(String value, LocalDateTime when, ZoneOffset whenOffset) {
    Validate.notNull(value, SipUtils.NOT_NULL, "value");

    this.value = value;
    this.when = when;
    this.whenOffset = whenOffset;
  }

  @JsonCreator
  static CustodialItem fromJson(
      @JsonProperty("value") String value,
      @JsonProperty("when") @JsonDeserialize(using = DateTimes.Deserializer.class) Temporal when) {
    return new CustodialItem(value, DateTimes.toLocal(when), DateTimes.toOffset(when));
  }

  /**
   * Indique l'évènement.
   *
   * @return l'évènement
   */
  public String getValue() {
    return value;
  }

  /**
   * Indique la date de l'évènement.
   *
   * @return la date
   */
  @JsonIgnore
  public LocalDateTime getWhen() {
    return when;
  }

  /**
   * Indique la date du changement, avec son décalage horaire.
   *
   * @return la date, ou null si la date ou son décalage horaire n'est pas connu
   * @see #getWhen()
   */
  @JsonIgnore
  public OffsetDateTime getOffsetWhen() {
    return DateTimes.toOffsetDateTime(when, whenOffset);
  }

  // Forme json : la date et son décalage horaire forment une seule propriété
  @JsonProperty("when")
  Temporal whenToJson() {
    return DateTimes.join(when, whenOffset);
  }

  /**
   * Indique la valeur du hash code de l'objet.
   *
   * @return le hash code de l'objet
   */
  @Override
  public int hashCode() {
    int hash = 7;
    hash = 79 * hash + Objects.hashCode(this.value);
    hash = 79 * hash + Objects.hashCode(this.when);
    hash = 79 * hash + Objects.hashCode(this.whenOffset);
    return hash;
  }

  /**
   * Indique si un autre objet est égal à celui-ci.
   *
   * @param obj l'objet à vérifier
   * @return true si l'objet est identique, false sinon
   */
  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (obj == null) {
      return false;
    }
    if (getClass() != obj.getClass()) {
      return false;
    }
    final CustodialItem other = (CustodialItem) obj;
    if (!Objects.equals(this.value, other.value)) {
      return false;
    }
    return Objects.equals(this.when, other.when)
        && Objects.equals(this.whenOffset, other.whenOffset);
  }

  /**
   * Indique la représentation en tant que String de l'objet.
   *
   * @return la représentation en tant que String
   */
  @Override
  public String toString() {
    return "CustodialItem{" + "value=" + value + ", when=" + DateTimes.join(when, whenOffset) + '}';
  }
}
