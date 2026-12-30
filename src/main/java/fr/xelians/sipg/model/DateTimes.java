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

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.Temporal;

/**
 * La classe DateTimes regroupe les opérations sur les dates et heures du modèle, dont le décalage
 * horaire est facultatif. En json, la date et son décalage forment une seule chaîne ISO 8601.
 *
 * @author Emmanuel Deviller
 */
final class DateTimes {

  private DateTimes() {}

  /** Réunit la date et son décalage horaire : OffsetDateTime si le décalage est connu. */
  static Temporal join(LocalDateTime dateTime, ZoneOffset offset) {
    return dateTime == null || offset == null ? dateTime : dateTime.atOffset(offset);
  }

  /** Réunit la date et son décalage horaire, ou null si l'un des deux n'est pas connu. */
  static OffsetDateTime toOffsetDateTime(LocalDateTime dateTime, ZoneOffset offset) {
    return dateTime == null || offset == null ? null : dateTime.atOffset(offset);
  }

  /** Extrait la date locale d'une date avec ou sans décalage horaire. */
  static LocalDateTime toLocal(Temporal temporal) {
    return temporal instanceof OffsetDateTime odt
        ? odt.toLocalDateTime()
        : (LocalDateTime) temporal;
  }

  /** Extrait le décalage horaire d'une date, ou null si la date n'en a pas. */
  static ZoneOffset toOffset(Temporal temporal) {
    return temporal instanceof OffsetDateTime odt ? odt.getOffset() : null;
  }

  /** Lit une date avec ou sans décalage horaire. */
  static class Deserializer extends StdDeserializer<Temporal> {

    private static final long serialVersionUID = 1L;

    Deserializer() {
      super(Temporal.class);
    }

    @Override
    public Temporal deserialize(JsonParser parser, DeserializationContext context)
        throws IOException {
      if (parser.hasToken(JsonToken.VALUE_STRING)) {
        try {
          return (Temporal)
              DateTimeFormatter.ISO_DATE_TIME.parseBest(
                  parser.getText().trim(), OffsetDateTime::from, LocalDateTime::from);
        } catch (DateTimeParseException ex) {
          // Les autres formes de date restent lues, ou rejetées, par Jackson
        }
      }
      return LocalDateTimeDeserializer.INSTANCE.deserialize(parser, context);
    }
  }
}
