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
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.Temporal;
import java.util.Objects;

/**
 * La classe TimestampingInformation contient les informations d'horodatage dans un contexte de
 * signature.
 *
 * <p>Supporté en SEDA v2.3, et en SEDA v2.2 si l'option seda22SigningInformation est activée
 *
 * @author Emmanuel Deviller
 * @see SigningInformation
 */
public class TimestampingInformation {

  /** Horodatage de la signature. */
  protected LocalDateTime timeStamp;

  /** Décalage horaire de l'horodatage de la signature, ou null s'il n'est pas connu. */
  protected ZoneOffset timeStampOffset;

  /** Information d'horodatage additionnelle. */
  protected String additionalTimestampingInformation;

  /** Instancie la classe. */
  public TimestampingInformation() {
    // Needed for jackson
  }

  /**
   * Instancie la classe.
   *
   * @param timeStamp l'horodatage de la signature
   * @param additionalTimestampingInformation l'information d'horodatage additionnelle
   */
  public TimestampingInformation(
      LocalDateTime timeStamp, String additionalTimestampingInformation) {
    this.timeStamp = timeStamp;
    this.additionalTimestampingInformation = additionalTimestampingInformation;
  }

  /**
   * Indique l'horodatage de la signature
   *
   * @return l'horodatage de la signature.
   */
  @JsonIgnore
  public LocalDateTime getTimeStamp() {
    return timeStamp;
  }

  /**
   * Spécifie l'horodatage de la signature.
   *
   * @param timeStamp l'horodatage de la signature
   */
  @JsonIgnore
  public void setTimeStamp(LocalDateTime timeStamp) {
    this.timeStamp = timeStamp;
    this.timeStampOffset = null;
  }

  /**
   * Spécifie l'horodatage de la signature, avec son décalage horaire.
   *
   * @param timeStamp l'horodatage de la signature
   */
  @JsonIgnore
  public void setOffsetTimeStamp(OffsetDateTime timeStamp) {
    this.timeStamp = DateTimes.toLocal(timeStamp);
    this.timeStampOffset = DateTimes.toOffset(timeStamp);
  }

  /**
   * Indique l'horodatage de la signature, avec son décalage horaire.
   *
   * @return la date, ou null si la date ou son décalage horaire n'est pas connu
   * @see #getTimeStamp()
   */
  @JsonIgnore
  public OffsetDateTime getOffsetTimeStamp() {
    return DateTimes.toOffsetDateTime(timeStamp, timeStampOffset);
  }

  // Forme json : la date et son décalage horaire forment une seule propriété
  @JsonProperty("timeStamp")
  Temporal timeStampToJson() {
    return DateTimes.join(timeStamp, timeStampOffset);
  }

  @JsonProperty("timeStamp")
  @JsonDeserialize(using = DateTimes.Deserializer.class)
  void timeStampFromJson(Temporal timeStamp) {
    this.timeStamp = DateTimes.toLocal(timeStamp);
    this.timeStampOffset = DateTimes.toOffset(timeStamp);
  }

  /**
   * Indique l'information d'horodatage additionnelle.
   *
   * @return l'information d'horodatage additionnelle
   */
  public String getAdditionalTimestampingInformation() {
    return additionalTimestampingInformation;
  }

  /**
   * Spécifie l'information d'horodatage additionnelle.
   *
   * @param additionalTimestampingInformation l'information d'horodatage additionnelle
   */
  public void setAdditionalTimestampingInformation(String additionalTimestampingInformation) {
    this.additionalTimestampingInformation = additionalTimestampingInformation;
  }

  @Override
  public boolean equals(Object o) {
    if (o == null || getClass() != o.getClass()) return false;

    TimestampingInformation that = (TimestampingInformation) o;
    return Objects.equals(getTimeStamp(), that.getTimeStamp())
        && Objects.equals(getOffsetTimeStamp(), that.getOffsetTimeStamp())
        && Objects.equals(
            getAdditionalTimestampingInformation(), that.getAdditionalTimestampingInformation());
  }

  @Override
  public int hashCode() {
    int result = Objects.hashCode(getTimeStamp());
    result = 31 * result + Objects.hashCode(getOffsetTimeStamp());
    result = 31 * result + Objects.hashCode(getAdditionalTimestampingInformation());
    return result;
  }
}
