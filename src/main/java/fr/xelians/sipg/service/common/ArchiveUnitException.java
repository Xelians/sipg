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
package fr.xelians.sipg.service.common;

import fr.xelians.sipg.model.ArchiveUnit;
import fr.xelians.sipg.utils.SipException;

/**
 * La classe ArchiveUnitException définit une exception dont la cause est localisée dans une unité
 * d'archive. Le message de l'exception désigne l'unité par son identifiant et son titre.
 *
 * @author Emmanuel Deviller
 */
public class ArchiveUnitException extends SipException {

  static final long serialVersionUID = 1L;

  private final transient ArchiveUnit archiveUnit;

  /**
   * Instancie une nouvelle exception.
   *
   * @param message le message, qui désigne l'unité d'archive
   * @param cause la cause, ou {@code null}
   * @param archiveUnit l'unité d'archive en cause
   */
  public ArchiveUnitException(String message, Throwable cause, ArchiveUnit archiveUnit) {
    super(message, cause);
    this.archiveUnit = archiveUnit;
  }

  /**
   * Fournit l'unité d'archive en cause.
   *
   * @return l'unité d'archive, ou {@code null} si l'exception a été désérialisée
   */
  public ArchiveUnit getArchiveUnit() {
    return archiveUnit;
  }
}
