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
import fr.xelians.sipg.utils.DroidUtils;
import fr.xelians.sipg.utils.SipUtils;
import fr.xelians.sipg.utils.ZipWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.apache.commons.codec.binary.Hex;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import uk.gov.nationalarchives.droid.core.interfaces.IdentificationResult;

/**
 * La classe BinaryTask ajoute un fichier binaire au paquet zip, calcule son empreinte et identifie
 * son format. En l'absence de paquet zip, le fichier n'est pas copié. Note. Il est fortement
 * déconseillé d'utiliser cette classe en dehors de la librairie.
 *
 * @author Emmanuel Deviller
 */
public final class BinaryTask implements Callable<Void> {

  private final @Nullable ZipWriter zip;
  private final Source source;
  private final String algorithm;
  private final boolean identifyFormat;
  private final EntryNaming naming;
  private final Consumer<Binary> consumer;

  /**
   * Instancie la tâche.
   *
   * @param zip le paquet zip, ou null si le fichier n'est pas copié
   * @param source l'origine du fichier
   * @param algorithm l'algorithme de l'empreinte
   * @param identifyFormat si le format du fichier est identifié
   * @param naming le nommage de l'entrée
   * @param consumer reçoit les informations du fichier, avant la suppression de celui-ci
   */
  public BinaryTask(
      @Nullable ZipWriter zip,
      Source source,
      String algorithm,
      boolean identifyFormat,
      EntryNaming naming,
      Consumer<Binary> consumer) {
    this.zip = zip;
    this.source = source;
    this.algorithm = algorithm;
    this.identifyFormat = identifyFormat;
    this.naming = naming;
    this.consumer = consumer;
  }

  /**
   * L'origine d'un fichier binaire.
   *
   * @param unit l'unité d'archive, à laquelle les erreurs sont rapportées, ou null
   * @param pathSupplier le fournisseur du path, appelé quand la tâche s'exécute
   * @param temporary si le fichier est supprimé une fois traité
   */
  public record Source(
      @Nullable ArchiveUnit unit, Supplier<Path> pathSupplier, boolean temporary) {}

  /** Le nommage de l'entrée d'un fichier binaire. */
  @FunctionalInterface
  public interface EntryNaming {

    /**
     * Fournit le nom de l'entrée. Deux fichiers ne peuvent porter le même nom que si leurs contenus
     * sont identiques : un seul est alors ajouté au paquet.
     *
     * @param path le path du fichier
     * @param digest l'empreinte du fichier
     * @return le nom, avec son répertoire
     * @throws IOException génère une exception d'entrée-sortie
     */
    String nameOf(Path path, byte[] digest) throws IOException;
  }

  /**
   * Compose le nom d'une entrée à partir de celui du fichier.
   *
   * @param directory le répertoire
   * @param id l'identifiant qui rend le nom unique
   * @param path le path du fichier
   * @return le nom de l'entrée
   */
  public static String entryName(String directory, Object id, Path path) {
    return directory + "/" + id + "_" + SipUtils.sanitizeFileName(path.getFileName().toString());
  }

  /**
   * Les informations d'un fichier binaire.
   *
   * @param filename le nom du fichier
   * @param uri le nom de l'entrée
   * @param size la taille
   * @param digest l'empreinte
   * @param format le format, ou null s'il est inconnu ou n'est pas identifié
   */
  public record Binary(
      String filename, String uri, long size, byte[] digest, @Nullable Format format) {

    /**
     * Fournit l'empreinte en hexadécimal.
     *
     * @return l'empreinte
     */
    public String hexDigest() {
      return Hex.encodeHexString(digest);
    }
  }

  /**
   * Un format identifié.
   *
   * @param puid l'identifiant PRONOM
   * @param name le nom et la version, ou null
   * @param mimeType le type MIME, ou null
   */
  public record Format(String puid, @Nullable String name, @Nullable String mimeType) {

    private static Format of(IdentificationResult result) {
      String name =
          StringUtils.isAllBlank(result.getName(), result.getVersion())
              ? null
              : StringUtils.trim(result.getName() + " " + result.getVersion());
      return new Format(
          result.getPuid(), name, StringUtils.defaultIfBlank(result.getMimeType(), null));
    }
  }

  @Override
  public Void call() {
    Path path = null;
    try {
      path = source.pathSupplier().get();
      consumer.accept(process(path));
      if (source.temporary()) {
        Files.delete(path);
      }
    } catch (ZipWriter.BrokenZipException ex) {
      // Reported by the task that broke the zip, whose unit is the faulty one
      deleteTemporary(path);
    } catch (Exception ex) {
      deleteTemporary(path);
      throw ConversionContext.failure("Fail to complete ZipTask for " + path, ex, source.unit());
    }
    return null;
  }

  private Binary process(Path path) throws IOException {
    String uri;
    long size;
    byte[] digest;
    if (zip == null) {
      digest = SipUtils.digest(path, algorithm);
      size = Files.size(path);
      uri = naming.nameOf(path, digest);
    } else {
      try (ZipWriter.Content content = zip.prepare(path, algorithm)) {
        digest = content.digest();
        size = content.size();
        uri = naming.nameOf(path, digest);
        zip.add(uri, content);
      }
    }
    return new Binary(path.getFileName().toString(), uri, size, digest, identify(path));
  }

  private @Nullable Format identify(Path path) {
    if (!identifyFormat) {
      return null;
    }
    String extension = FilenameUtils.getExtension(path.getFileName().toString());
    List<IdentificationResult> results = DroidUtils.matchBinarySignatures(path, extension, true);
    return results.isEmpty() ? null : Format.of(results.getFirst());
  }

  private void deleteTemporary(@Nullable Path path) {
    if (source.temporary() && path != null) {
      try {
        Files.deleteIfExists(path);
      } catch (IOException ex) {
        // The failure of the task matters more
      }
    }
  }
}
