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

/**
 * La classe OmittedElement décrit un élément du modèle qui n'a pas été écrit dans l'archive
 * générée, parce que le standard cible ne permet pas de le transporter.
 *
 * @param element le nom de l'élément omis (par exemple {@code SigningInformation})
 * @param message la raison de l'omission
 * @param archiveUnit l'unité d'archive qui porte l'élément, ou {@code null} si l'élément est porté
 *     par le message lui-même
 * @author Emmanuel Deviller
 * @see OmissionListener
 */
public record OmittedElement(String element, String message, ArchiveUnit archiveUnit) {}
