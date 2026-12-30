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
import fr.xelians.sipg.model.Text;
import fr.xelians.sipg.utils.SipException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.function.Supplier;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * La classe ConversionContext suit l'unité d'archive en cours de conversion, afin de la désigner
 * dans les erreurs et de rapporter les éléments omis. Note. Il est fortement déconseillé d'utiliser
 * cette classe en dehors de la librairie. La classe n'est pas thread safe et un nouvel objet est
 * créé à chaque conversion.
 *
 * @author Emmanuel Deviller
 * @see OmissionListener
 * @see ArchiveUnitException
 */
public final class ConversionContext {

  private static final Logger LOGGER = LoggerFactory.getLogger(ConversionContext.class);
  private static final int MAX_TITLE_LENGTH = 100;

  private final boolean strict;
  private final OmissionListener listener;
  private final Map<Object, ArchiveUnit> units = new IdentityHashMap<>();
  private final List<Runnable> deferredActions = new ArrayList<>();
  private ArchiveUnit currentUnit;

  /**
   * Instancie le contexte.
   *
   * @param strict si un élément non supporté provoque une exception
   * @param listener l'écouteur des éléments omis, ou {@code null}
   */
  public ConversionContext(boolean strict, OmissionListener listener) {
    this.strict = strict;
    this.listener = listener;
  }

  /**
   * Associe l'objet converti à l'unité d'archive dont il est issu.
   *
   * @param converted l'objet converti
   * @param unit l'unité d'archive
   */
  public void register(Object converted, ArchiveUnit unit) {
    units.put(converted, unit);
  }

  /**
   * Fournit l'unité d'archive dont l'objet converti est issu.
   *
   * @param converted l'objet converti
   * @return l'unité d'archive, ou {@code null} si l'objet n'est pas issu d'une unité d'archive
   */
  public ArchiveUnit unitOf(Object converted) {
    return units.get(converted);
  }

  /**
   * Exécute l'action dans le contexte de l'unité d'archive : les erreurs de l'action et les
   * éléments qu'elle omet sont rapportés à cette unité.
   *
   * @param <T> le type du résultat
   * @param unit l'unité d'archive
   * @param action l'action
   * @return le résultat de l'action
   */
  public <T> T inUnit(ArchiveUnit unit, Supplier<T> action) {
    ArchiveUnit previousUnit = currentUnit;
    currentUnit = unit;
    try {
      return action.get();
    } catch (ArchiveUnitException ex) {
      throw ex;
    } catch (SipException | IllegalArgumentException ex) {
      throw new ArchiveUnitException(locate(ex.getMessage(), unit), ex, unit);
    } finally {
      currentUnit = previousUnit;
    }
  }

  /**
   * Diffère une action qui a besoin que toutes les unités d'archive soient converties. L'action
   * sera exécutée dans le contexte de l'unité d'archive courante.
   *
   * @param action l'action
   * @see #runDeferredActions()
   */
  public void defer(Runnable action) {
    ArchiveUnit unit = currentUnit;
    deferredActions.add(
        () ->
            inUnit(
                unit,
                () -> {
                  action.run();
                  return null;
                }));
  }

  /** Exécute les actions différées, dans l'ordre où elles l'ont été. */
  public void runDeferredActions() {
    deferredActions.forEach(Runnable::run);
    deferredActions.clear();
  }

  /**
   * Traite un élément que le standard cible ne supporte pas : l'élément provoque une exception en
   * mode strict et est omis en mode non strict.
   *
   * @param element le nom de l'élément
   * @param message la raison pour laquelle l'élément n'est pas supporté
   */
  public void unsupported(String element, String message) {
    if (strict) {
      throw new SipException(message);
    }
    LOGGER.warn("{} omitted - {}", element, locate(message, currentUnit));
    notifyListener(element, message);
  }

  /**
   * Rapporte un élément omis que le mode strict tolère : l'élément ne provoque jamais d'exception.
   *
   * @param element le nom de l'élément
   * @param message la raison de l'omission
   */
  public void omitted(String element, String message) {
    if (LOGGER.isDebugEnabled()) {
      LOGGER.debug("{} omitted - {}", element, locate(message, currentUnit));
    }
    notifyListener(element, message);
  }

  private void notifyListener(String element, String message) {
    if (listener != null) {
      listener.elementOmitted(new OmittedElement(element, message, currentUnit));
    }
  }

  /**
   * Crée l'exception d'un traitement interrompu par une erreur. Le message donne la cause première
   * et désigne l'unité d'archive en cause lorsqu'elle est connue.
   *
   * @param message le message du traitement
   * @param cause l'erreur
   * @param unit l'unité d'archive en cours de traitement, ou {@code null}. L'unité portée par
   *     l'erreur, si elle existe, est prioritaire
   * @return l'exception
   */
  public static SipException failure(String message, Throwable cause, ArchiveUnit unit) {
    ArchiveUnitException located =
        ExceptionUtils.throwableOfType(cause, ArchiveUnitException.class);
    ArchiveUnit faultyUnit = located == null ? unit : located.getArchiveUnit();
    String detail = message + ": " + ExceptionUtils.getRootCauseMessage(cause);
    return faultyUnit == null
        ? new SipException(detail, cause)
        : new ArchiveUnitException(locate(detail, faultyUnit), cause, faultyUnit);
  }

  private static String locate(String message, ArchiveUnit unit) {
    return unit == null ? message : message + " " + describe(unit);
  }

  private static String describe(ArchiveUnit unit) {
    StringJoiner joiner = new StringJoiner(", ", "[archive unit: ", "]");
    joiner.setEmptyValue("[archive unit without id nor title]");
    if (StringUtils.isNotBlank(unit.getId())) {
      joiner.add("id=" + unit.getId());
    }
    if (!unit.getSystemIds().isEmpty()) {
      joiner.add("systemId=" + unit.getSystemIds().getFirst());
    }
    List<Text> titles = unit.getTitles();
    if (!titles.isEmpty()) {
      joiner.add(
          "title=" + StringUtils.abbreviate(titles.getFirst().getMessage(), MAX_TITLE_LENGTH));
    }
    return joiner.toString();
  }
}
