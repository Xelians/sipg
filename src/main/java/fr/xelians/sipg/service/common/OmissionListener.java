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

/**
 * L'interface OmissionListener permet d'être informé de chaque élément du modèle omis lors de la
 * conversion d'une archive. L'écouteur est appelé de manière synchrone, par la thread qui demande
 * la conversion.
 *
 * <p>En mode non strict, l'écouteur reçoit tous les éléments omis. En mode strict, un élément non
 * supporté provoque une exception, et l'écouteur ne reçoit que les éléments omis que le mode strict
 * tolère.
 *
 * @author Emmanuel Deviller
 * @see OmittedElement
 */
@FunctionalInterface
public interface OmissionListener {

  /**
   * Signale un élément omis.
   *
   * @param omittedElement l'élément omis et l'unité d'archive qui le porte
   */
  void elementOmitted(OmittedElement omittedElement);
}
