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

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.ZipEntry;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.io.IOUtils;
import org.apache.commons.io.function.IOSupplier;
import org.apache.commons.io.output.DeferredFileOutputStream;
import org.apache.commons.lang3.Validate;
import org.jspecify.annotations.Nullable;

/**
 * La classe ZipWriter écrit un paquet zip. Note. Il est fortement déconseillé d'utiliser cette
 * classe en dehors de la librairie.
 *
 * <p>Plusieurs threads préparent leurs fichiers en parallèle (lecture, empreinte, compression) avec
 * {@link #prepare(Path, String)}, puis les ajoutent l'un après l'autre avec {@link #add(String,
 * Content)}. Un fichier déjà compressé (jpeg, pdf, mp4...) est stocké tel quel : le compresser à
 * nouveau prend du temps et ne réduit presque pas sa taille.
 *
 * <p>La taille et le CRC de chaque entrée précèdent son contenu. Les lecteurs de zip en flux, qui
 * refusent une entrée stockée dont la taille n'est donnée qu'après le contenu, lisent donc le
 * paquet.
 *
 * <p>Le paquet n'apparaît sous son nom qu'à l'appel de {@link #finish()}. Sans cet appel, la
 * fermeture supprime ce qui a été écrit.
 *
 * @author Emmanuel Deviller
 */
public final class ZipWriter implements Closeable {

  private static final int BUFFER_SIZE = 64 * 1024;

  // What a thread may hold in memory: above, the content is read again, or compressed on the disk
  private static final int MAX_ON_DISK_MODE = 1024 * 1024;
  private static final int MAX_IN_MEMORY_MODE = 10 * 1024 * 1024;

  // The samples compressed to tell whether the whole content is worth compressing
  private static final int SAMPLES = 8;
  private static final int SAMPLE_SIZE = 2048;
  private static final int MIN_SIZE_TO_SAMPLE = 2 * SAMPLES * SAMPLE_SIZE;
  private static final double MIN_RATIO_TO_STORE = 0.9;

  private final Path zipPath;
  private final Path partPath;
  private final int maxInMemory;
  private final boolean storeCompressed;
  private final OutputStream out;
  private final ZipArchiveOutputStream zip;
  private final Set<String> names = new HashSet<>();
  private boolean closed;
  private boolean broken;

  private ZipWriter(Path zipPath, boolean useMemory, boolean storeCompressed) throws IOException {
    this.zipPath = zipPath.toAbsolutePath();
    this.partPath = this.zipPath.resolveSibling("sipg-" + UUID.randomUUID() + ".tmp");
    this.maxInMemory = useMemory ? MAX_IN_MEMORY_MODE : MAX_ON_DISK_MODE;
    this.storeCompressed = storeCompressed;
    this.out =
        new BufferedOutputStream(
            Files.newOutputStream(
                partPath, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
            BUFFER_SIZE);
    this.zip = new ZipArchiveOutputStream(out);
  }

  /**
   * Crée un paquet zip.
   *
   * @param zipPath le path du paquet, remplacé s'il existe
   * @param useMemory si davantage de mémoire est utilisée pour éviter les fichiers temporaires
   * @param storeCompressed si les fichiers déjà compressés sont stockés tels quels
   * @return le paquet zip
   */
  public static ZipWriter create(Path zipPath, boolean useMemory, boolean storeCompressed) {
    Validate.notNull(zipPath, SipUtils.NOT_NULL, "zipPath");

    try {
      return new ZipWriter(zipPath, useMemory, storeCompressed);
    } catch (IOException ex) {
      throw new SipException("Unable to create zip " + zipPath, ex);
    }
  }

  /**
   * Lit un fichier, calcule son empreinte et, si c'est utile, le compresse. Plusieurs threads
   * peuvent préparer leurs fichiers en même temps.
   *
   * @param path le path du fichier
   * @param algorithm l'algorithme de l'empreinte
   * @return le contenu à ajouter au paquet, puis à fermer
   * @throws IOException génère une exception d'entrée-sortie
   */
  public Content prepare(Path path, String algorithm) throws IOException {
    Validate.notNull(path, SipUtils.NOT_NULL, "path");
    Validate.notNull(algorithm, SipUtils.NOT_NULL, "algorithm");

    MessageDigest digest = DigestUtils.getDigest(algorithm);
    try (InputStream is = Files.newInputStream(path)) {
      // One more byte tells whether the file ends there
      int limit = (int) Math.min(Files.size(path), maxInMemory) + 1;
      byte[] start = new byte[limit];
      int length = is.readNBytes(start, 0, limit);

      if (storeCompressed && isCompressed(start, length)) {
        return length < limit
            ? Content.stored(start, length, digest)
            : Content.stored(path, start, is, digest);
      }
      return compress(start, length, is, digest);
    }
  }

  private Content compress(byte[] start, int length, InputStream rest, MessageDigest digest)
      throws IOException {
    try (EntryOutputStream os = new EntryOutputStream(digest)) {
      os.write(start, 0, length);
      IOUtils.copy(rest, os, BUFFER_SIZE);
      return os.toContent();
    }
  }

  /**
   * Whether compressing samples of these bytes hardly reduces their size. Only the start of a large
   * file is sampled: at worst, a zip larger than it could be, whereas samples up to the end of the
   * file would slow down every large file.
   */
  private static boolean isCompressed(byte[] bytes, int length) {
    if (length < MIN_SIZE_TO_SAMPLE) {
      return false;
    }
    byte[] samples = new byte[SAMPLES * SAMPLE_SIZE];
    int step = (length - SAMPLE_SIZE) / (SAMPLES - 1);
    for (int i = 0; i < SAMPLES; i++) {
      System.arraycopy(bytes, i * step, samples, i * SAMPLE_SIZE, SAMPLE_SIZE);
    }
    Deflater deflater = new Deflater(Deflater.BEST_SPEED, true);
    try {
      deflater.setInput(samples);
      deflater.finish();
      int size = 0;
      byte[] buffer = new byte[samples.length];
      while (!deflater.finished()) {
        size += deflater.deflate(buffer);
      }
      return size >= MIN_RATIO_TO_STORE * samples.length;
    } finally {
      deflater.end();
    }
  }

  /**
   * Ajoute un contenu au paquet. Un seul contenu est écrit à la fois.
   *
   * @param name le nom de l'entrée
   * @param content le contenu préparé par ce paquet
   * @return false si le paquet contient déjà une entrée de ce nom, auquel cas rien n'est ajouté
   * @throws BrokenZipException si l'ajout d'un autre contenu a échoué auparavant
   * @throws IOException génère une exception d'entrée-sortie
   */
  public synchronized boolean add(String name, Content content) throws IOException {
    Validate.notNull(name, SipUtils.NOT_NULL, "name");
    Validate.notNull(content, SipUtils.NOT_NULL, "content");
    ensureOpen();

    if (names.contains(name)) {
      return false;
    }
    // Until the entry is complete: a failure leaves the zip with a partial entry
    broken = true;
    addDirectories(name);
    names.add(name);

    ZipArchiveEntry entry = new ZipArchiveEntry(name);
    entry.setMethod(content.method);
    entry.setSize(content.size);
    entry.setCompressedSize(content.compressedSize);
    entry.setCrc(content.crc);
    try (InputStream is = content.source.get()) {
      if (content.method == ZipEntry.STORED) {
        // Fails if the content is no longer that of the digest: size and crc are checked
        zip.putArchiveEntry(entry);
        is.transferTo(zip);
        zip.closeArchiveEntry();
      } else {
        zip.addRawArchiveEntry(entry, is);
      }
    }
    broken = false;
    return true;
  }

  private void addDirectories(String name) throws IOException {
    for (int i = name.indexOf('/'); i >= 0; i = name.indexOf('/', i + 1)) {
      String directory = name.substring(0, i + 1);
      if (names.add(directory)) {
        zip.putArchiveEntry(new ZipArchiveEntry(directory));
        zip.closeArchiveEntry();
      }
    }
  }

  /**
   * Crée une entrée compressée dont le contenu est écrit par l'appelant. L'entrée est ajoutée au
   * paquet à la fermeture du flux.
   *
   * @param name le nom de l'entrée
   * @return le flux de sortie de l'entrée
   */
  public OutputStream newEntry(String name) {
    Validate.notNull(name, SipUtils.NOT_NULL, "name");

    EntryOutputStream entry = new EntryOutputStream(null);
    // The compressor is called once for many small writes
    return new BufferedOutputStream(entry, BUFFER_SIZE) {
      private boolean added;

      @Override
      public void close() throws IOException {
        if (added) {
          return;
        }
        added = true;
        try (entry) {
          flush();
          try (Content content = entry.toContent()) {
            if (!add(name, content)) {
              throw new FileAlreadyExistsException(name);
            }
          }
        }
      }
    };
  }

  /**
   * Termine le paquet et lui donne son nom.
   *
   * @throws IOException génère une exception d'entrée-sortie
   */
  public synchronized void finish() throws IOException {
    ensureOpen();
    zip.finish();
    closed = true;
    out.close();
    Files.move(partPath, zipPath, StandardCopyOption.REPLACE_EXISTING);
  }

  /** Next to the zip, whose disk has to be large enough anyway, or null for that of the system. */
  private @Nullable File temporaryDirectory() {
    Path directory = partPath.getParent();
    return directory.getFileSystem() == FileSystems.getDefault() ? directory.toFile() : null;
  }

  private void ensureOpen() throws IOException {
    if (closed) {
      throw new IOException("The zip is closed: " + zipPath);
    }
    if (broken) {
      throw new BrokenZipException("A previous entry could not be added to the zip: " + zipPath);
    }
  }

  /**
   * Ferme le paquet, et le supprime s'il n'est pas terminé.
   *
   * @throws IOException génère une exception d'entrée-sortie
   */
  @Override
  public synchronized void close() throws IOException {
    try {
      if (!closed) {
        closed = true;
        out.close();
      }
    } finally {
      Files.deleteIfExists(partPath);
    }
  }

  /**
   * Le paquet est inutilisable, car l'ajout d'un autre contenu a échoué. Cet échec est la cause à
   * rapporter.
   */
  public static final class BrokenZipException extends IOException {

    /**
     * Instancie l'exception.
     *
     * @param message le message
     */
    public BrokenZipException(String message) {
      super(message);
    }
  }

  /**
   * Le contenu d'une entrée, prêt à être ajouté au paquet. La fermeture libère le fichier
   * temporaire qu'il peut occuper.
   */
  public static final class Content implements Closeable {

    private final int method;
    private final long size;
    private final long compressedSize;
    private final long crc;
    private final byte[] digest;

    // The bytes of the entry, as they are in the zip
    private final IOSupplier<InputStream> source;
    private final @Nullable Path temporaryFile;

    private Content(
        int method,
        long size,
        long compressedSize,
        long crc,
        byte[] digest,
        IOSupplier<InputStream> source,
        @Nullable Path temporaryFile) {
      this.method = method;
      this.size = size;
      this.compressedSize = compressedSize;
      this.crc = crc;
      this.digest = digest;
      this.source = source;
      this.temporaryFile = temporaryFile;
    }

    private static Content stored(byte[] bytes, int length, MessageDigest digest) {
      CRC32 crc = new CRC32();
      crc.update(bytes, 0, length);
      digest.update(bytes, 0, length);
      return new Content(
          ZipEntry.STORED,
          length,
          length,
          crc.getValue(),
          digest.digest(),
          () -> new ByteArrayInputStream(bytes, 0, length),
          null);
    }

    private static Content stored(Path path, byte[] start, InputStream rest, MessageDigest digest)
        throws IOException {
      CRC32 crc = new CRC32();
      crc.update(start);
      digest.update(start);
      long size = start.length;
      byte[] buffer = new byte[BUFFER_SIZE];
      for (int read = rest.read(buffer); read >= 0; read = rest.read(buffer)) {
        crc.update(buffer, 0, read);
        digest.update(buffer, 0, read);
        size += read;
      }
      return new Content(
          ZipEntry.STORED,
          size,
          size,
          crc.getValue(),
          digest.digest(),
          () -> Files.newInputStream(path),
          null);
    }

    /**
     * Fournit la taille du contenu avant compression.
     *
     * @return la taille en octets
     */
    public long size() {
      return size;
    }

    /**
     * Fournit l'empreinte du contenu avant compression.
     *
     * @return l'empreinte
     */
    public byte[] digest() {
      return digest.clone();
    }

    @Override
    public void close() throws IOException {
      if (temporaryFile != null) {
        Files.deleteIfExists(temporaryFile);
      }
    }
  }

  /** Compresses what it is given, in memory as long as it is small enough. */
  private final class EntryOutputStream extends FilterOutputStream {

    private final @Nullable MessageDigest digest;
    private final Deflater deflater;
    private final DeferredFileOutputStream compressed;
    private final CRC32 crc = new CRC32();
    private long size;
    private boolean handedOver;

    private EntryOutputStream(@Nullable MessageDigest digest) {
      super(null);
      this.digest = digest;
      this.deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
      this.compressed =
          new DeferredFileOutputStream(maxInMemory, "sipg-", ".tmp", temporaryDirectory());
      this.out = new DeflaterOutputStream(compressed, deflater, BUFFER_SIZE);
    }

    @Override
    public void write(int b) throws IOException {
      write(new byte[] {(byte) b});
    }

    @Override
    public void write(byte[] bytes, int offset, int length) throws IOException {
      crc.update(bytes, offset, length);
      if (digest != null) {
        digest.update(bytes, offset, length);
      }
      size += length;
      out.write(bytes, offset, length);
    }

    private Content toContent() throws IOException {
      out.close();
      handedOver = true;
      return new Content(
          ZipEntry.DEFLATED,
          size,
          compressed.getByteCount(),
          crc.getValue(),
          digest == null ? new byte[0] : digest.digest(),
          compressed::toInputStream,
          compressed.isInMemory() ? null : compressed.getFile().toPath());
    }

    @Override
    public void close() throws IOException {
      deflater.end();
      if (!handedOver) {
        compressed.close();
        if (!compressed.isInMemory()) {
          Files.deleteIfExists(compressed.getFile().toPath());
        }
      }
    }
  }
}
