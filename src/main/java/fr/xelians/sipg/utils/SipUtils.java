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
package fr.xelians.sipg.utils;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.Duration;
import javax.xml.datatype.XMLGregorianCalendar;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.sax.SAXTransformerFactory;
import javax.xml.transform.stream.StreamResult;
import org.apache.commons.codec.binary.Hex;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Validate;

/**
 * La classe SipUtils offre des méthodes statiques utilitaires. Note. Il est fortement déconseillé
 * d'utiliser cette classe en dehors de la librairie.
 *
 * @author Emmanuel Deviller
 */
public final class SipUtils {

  private static final int MAX_XML_OFFSET_SECONDS = 14 * 60 * 60;

  public static final String NOT_NULL = "the %s argument must be not null";
  private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.ofPattern("yyyy-MM-dd");

  private static final int BUFFER_SIZE = 64 * 1024;

  // Looking for the implementation takes much longer than converting a date. That of Xerces, as
  // that of the JDK, has no state and may be shared between threads
  private static final DatatypeFactory DATATYPE_FACTORY = newDatatypeFactory();

  private SipUtils() {}

  private static DatatypeFactory newDatatypeFactory() {
    try {
      return DatatypeFactory.newInstance();
    } catch (DatatypeConfigurationException ex) {
      throw new SipException("Unable to initialize DatatypeFactory", ex);
    }
  }

  /**
   * Crée un URI à partir du path.
   *
   * @param zipPath le path du zip
   * @return l 'URI
   */
  public static URI createZipURI(Path zipPath) {
    Validate.notNull(zipPath, NOT_NULL, "zipPath");

    try {
      return new URI("jar:file", zipPath.toAbsolutePath().toUri().getPath(), null);
    } catch (URISyntaxException ex) {
      throw new SipException("Unable to create Zip Archive", ex);
    }
  }

  /**
   * Crée un système de fichier de type Zip à partir du path.
   *
   * @param zipPath le path du zip
   * @return le système de fichier de type Zip
   */
  public static FileSystem newZipFileSystem(Path zipPath, boolean useMemory) {
    Validate.notNull(zipPath, NOT_NULL, "zipPath");

    URI zipURI = SipUtils.createZipURI(zipPath);
    Map<String, Object> env = Map.of("create", "true", "useTempFile", !useMemory);

    try {
      return FileSystems.newFileSystem(zipURI, env);
    } catch (IOException ex) {
      throw new SipException("Unable to create  ZipFilesystem " + zipPath, ex);
    }
  }

  /**
   * Formate le flux de données XML avec l'indentation spécifiée. Si le flux d'entrée est le
   * résultat d'un marshalling JAXB, il est nécessaire de positionner l'option
   * Marshaller.JAXB_FORMATTED_OUTPUT à false pour que cette méthode fonctionne correctement.
   *
   * @param is le flux d'entrée
   * @param os le flux de sortie
   * @param indentation la valeur de l'indentation
   */
  public static void formatXml(InputStream is, OutputStream os, int indentation) {
    Validate.notNull(is, NOT_NULL, "is");
    Validate.notNull(os, NOT_NULL, "os");

    try {
      Transformer transformer = SAXTransformerFactory.newInstance().newTransformer();
      transformer.setOutputProperty(OutputKeys.INDENT, "yes");
      transformer.setOutputProperty(
          "{http://xml.apache.org/xslt}indent-amount", String.valueOf(Math.abs(indentation)));
      transformer.transform(XmlSecurity.newSource(is), new StreamResult(os));
    } catch (IllegalArgumentException | TransformerException ex) {
      throw new SipException("Unable to create transformer", ex);
    }
  }

  /**
   * Formate l'arbre DOM avec l'indentation spécifiée. Si l'arbre DOM en entrée est le résultat d'un
   * marshalling JAXB, il est nécessaire de positionner l'option Marshaller.JAXB_FORMATTED_OUTPUT à
   * false pour que cette méthode fonctionne correctement.
   *
   * @param domResult l'arbre DOM
   * @param os le flux de sortie
   * @param indentation la valeur de l'indentation
   */
  public static void formatXml(DOMResult domResult, OutputStream os, int indentation) {
    Validate.notNull(domResult, NOT_NULL, "domResult");
    Validate.notNull(os, NOT_NULL, "os");

    try {
      Transformer transformer = TransformerFactory.newInstance().newTransformer();
      transformer.setOutputProperty(OutputKeys.INDENT, "yes");
      transformer.setOutputProperty(
          "{http://xml.apache.org/xslt}indent-amount", String.valueOf(Math.abs(indentation)));
      transformer.transform(new DOMSource(domResult.getNode()), new StreamResult(os));
    } catch (IllegalArgumentException | TransformerException ex) {
      throw new SipException("Unable to create transformer", ex);
    }
  }

  /**
   * Fournit la ressource système spécifiée par le path.
   *
   * @param name le path
   * @return la ressource système
   */
  public static InputStream resourceAsStream(String name) {
    // Load the resources from the current package
    return SipUtils.class.getClassLoader().getResourceAsStream(name);
  }

  /**
   * Retourne la taille du pool de thread. S'il est égal ou inférieur à zéro, la taille correspond
   * au nombre de processeurs disponibles.
   *
   * @param n le nombre de thread souhaité
   * @return la taille du pool de thread
   */
  public static int getPoolSize(int n) {
    return n <= 0 ? Runtime.getRuntime().availableProcessors() : n;
  }

  /**
   * Enveloppe les tâches de sorte que, dès que l'une d'elles a échoué, celles qui n'ont pas encore
   * démarré se terminent sans rien faire. Les tâches en cours ne sont pas interrompues.
   *
   * @param <T> le type du résultat des tâches
   * @param tasks les tâches à envelopper
   * @return les tâches enveloppées
   */
  public static <T> List<Callable<T>> skipAfterFailure(List<Callable<T>> tasks) {
    AtomicBoolean failed = new AtomicBoolean();
    return tasks.stream()
        .<Callable<T>>map(
            task ->
                () -> {
                  if (failed.get()) {
                    return null;
                  }
                  try {
                    return task.call();
                  } catch (Throwable t) {
                    failed.set(true);
                    throw t;
                  }
                })
        .toList();
  }

  /**
   * Convertit la date en XML au format "yyyy-MM-dd".
   *
   * @param date la date
   * @return la date formatée
   */
  public static XMLGregorianCalendar toXmlDate(LocalDate date) {
    Validate.notNull(date, NOT_NULL, "date");
    return DATATYPE_FACTORY.newXMLGregorianCalendar(date.format(YYYYMMDD));
  }

  /**
   * Convertit la date en XML au format "yyyy-MM-dd'T'HH:mm:ss", suivi des fractions de seconde si
   * la date en comporte.
   *
   * @param date la date
   * @return la date formatée
   */
  public static XMLGregorianCalendar toXmlDateTime(LocalDateTime date) {
    return toXmlDateTime(date, null);
  }

  /**
   * Convertit la date en XML au format "yyyy-MM-dd'T'HH:mm:ss", suivi des fractions de seconde si
   * la date en comporte, puis du décalage horaire s'il est connu.
   *
   * @param date la date
   * @param offsetDate la même date avec son décalage horaire, ou null s'il n'est pas connu
   * @return la date formatée
   */
  public static XMLGregorianCalendar toXmlDateTime(LocalDateTime date, OffsetDateTime offsetDate) {
    String dateTime = toIsoDateTime(date, offsetDate);

    try {
      return DATATYPE_FACTORY.newXMLGregorianCalendar(dateTime);
    } catch (IllegalArgumentException ex) {
      throw new SipException(
          String.format("Unable to convert Date %s to XMLGregorianCalendar", dateTime), ex);
    }
  }

  /**
   * Convertit la date en XML ou, si elle n'est pas spécifiée, la date courante à la seconde près.
   *
   * @param date la date, ou null
   * @param offsetDate la même date avec son décalage horaire, ou null s'il n'est pas connu
   * @return la date formatée
   * @see #toXmlDateTime(LocalDateTime, OffsetDateTime)
   */
  public static XMLGregorianCalendar toXmlDateTimeOrNow(
      LocalDateTime date, OffsetDateTime offsetDate) {
    return date == null
        ? toXmlDateTime(LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS))
        : toXmlDateTime(date, offsetDate);
  }

  /**
   * Formate la date selon la norme ISO 8601, avec les fractions de seconde si la date en comporte
   * et le décalage horaire s'il est connu.
   *
   * <p>Un décalage horaire que XML ne sait pas représenter (avec des secondes, ou de plus de 14
   * heures) est remplacé par UTC, sans changer l'instant désigné.
   *
   * @param date la date
   * @param offsetDate la même date avec son décalage horaire, ou null s'il n'est pas connu
   * @return la date formatée
   */
  public static String toIsoDateTime(LocalDateTime date, OffsetDateTime offsetDate) {
    Validate.notNull(date, NOT_NULL, "date");

    if (offsetDate == null) {
      return date.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }
    OffsetDateTime dateTime =
        isXmlOffset(offsetDate.getOffset())
            ? offsetDate
            : offsetDate.withOffsetSameInstant(ZoneOffset.UTC);
    return dateTime.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
  }

  // XML n'accepte que les décalages en heures et minutes, jusqu'à 14 heures. Les heures locales
  // antérieures aux fuseaux horaires ont un décalage en secondes (+00:09:21 à Paris avant 1911)
  private static boolean isXmlOffset(ZoneOffset offset) {
    int seconds = offset.getTotalSeconds();
    return seconds % 60 == 0 && Math.abs(seconds) <= MAX_XML_OFFSET_SECONDS;
  }

  /**
   * Convertit la durée la chaîne de caractères en type Duration.
   *
   * @param duration la durée de type chaîne de caractères
   * @return la durée de type Duration
   */
  public static Duration toDuration(String duration) {
    Validate.notNull(duration, NOT_NULL, "duration");
    return DATATYPE_FACTORY.newDuration(duration);
  }

  /**
   * Calcule le condensat en hexadécimal du fichier indiqué par le path selon l'algorithm spécifié.
   *
   * @param binaryPath le path
   * @param algorithm l'algorithme
   * @return le condensat
   * @throws IOException génère une exception d'entrée-sortie
   */
  public static String digestHex(Path binaryPath, String algorithm) throws IOException {
    return Hex.encodeHexString(digest(binaryPath, algorithm));
  }

  /**
   * Calcule le condensat du fichier indiqué par le path selon l'algorithm spécifié.
   *
   * @param binaryPath le path
   * @param algorithm l'algorithme
   * @return le condensat
   * @throws IOException génère une exception d'entrée-sortie
   */
  public static byte[] digest(Path binaryPath, String algorithm) throws IOException {
    Validate.notNull(binaryPath, NOT_NULL, "binaryPath");
    Validate.notNull(algorithm, NOT_NULL, "algorithm");

    MessageDigest digest = DigestUtils.getDigest(algorithm);
    try (InputStream is = Files.newInputStream(binaryPath)) {
      byte[] buffer = new byte[BUFFER_SIZE];
      for (int read = is.read(buffer); read >= 0; read = is.read(buffer)) {
        digest.update(buffer, 0, read);
      }
    }
    return digest.digest();
  }

  /**
   * Retourne true si l'objet est nul sinon la valeur par défaut.
   *
   * @param <T> le type de l'objet
   * @param obj l'objet à tester
   * @param def la valeur par défaut
   * @return true si l'objet est nul sinon la valeur par défaut
   */
  public static <T> T getIfNull(T obj, T def) {
    return obj == null ? def : obj;
  }

  /**
   * Retourne true si l'objet est vide sinon la valeur par défaut.
   *
   * @param obj l'objet à tester
   * @param def la valeur par défaut
   * @return Retourne true si l'objet est vide sinon la valeur par défaut
   */
  public static String getIfBlank(String obj, String def) {
    return StringUtils.isBlank(obj) ? def : obj;
  }

  /**
   * Applique le consommateur si l'objet n'est pas nul.
   *
   * @param <T> le type de l'objet
   * @param obj l'objet à tester
   * @param func le consommateur
   */
  public static <T> void ifNotNull(T obj, Consumer<T> func) {
    if (obj != null) {
      func.accept(obj);
    }
  }

  /**
   * Applique le consommateur si l'objet n'est pas vide.
   *
   * @param obj l'objet à tester
   * @param func le consommateur
   */
  public static void ifNotBlank(String obj, Consumer<String> func) {
    if (StringUtils.isNotBlank(obj)) {
      func.accept(obj);
    }
  }

  /**
   * Sanitize un nom de fichier en retirant les accents et caractères spéciaux. Les caractères sont
   * normalisés puis seuls les caractères alphanumériques, points, tirets et underscores sont
   * conservés. Les points consécutifs sont fusionnés en un seul, car Vitam refuse une entrée de zip
   * contenant "..".
   *
   * @param fileName le nom du fichier à sanitizer
   * @return le nom de fichier sanitizé
   */
  public static String sanitizeFileName(String fileName) {
    Validate.notNull(fileName, NOT_NULL, "fileName");

    String normalized = Normalizer.normalize(fileName, Normalizer.Form.NFD);
    return normalized
        .replaceAll("[^\\p{ASCII}]", "")
        .replaceAll("[^a-zA-Z0-9._-]", "_")
        .replaceAll("\\.{2,}", ".");
  }
}
