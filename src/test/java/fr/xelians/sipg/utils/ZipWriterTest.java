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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ZipWriterTest {

  // Around what is kept in memory, the limit being 1 MB or 10 MB
  private static final List<Integer> SIZES =
      List.of(0, 1, 40_000, 1_048_575, 1_048_576, 1_048_577, 3_000_000, 11_000_000);

  @TempDir private Path tmpDir;

  /** Test the contents are those of the files, whatever reads the zip, and nothing is left. */
  @Test
  void testContents() throws IOException {
    checkContents(false);
    Files.delete(tmpDir.resolve("sip.zip"));
    checkContents(true);
  }

  private void checkContents(boolean useMemory) throws IOException {
    Map<String, byte[]> contents = new LinkedHashMap<>();
    for (int size : SIZES) {
      contents.put("Content/random" + size, random(size));
      contents.put("Content/text" + size, text(size));
    }
    Path zipPath = tmpDir.resolve("sip.zip");
    Path source = tmpDir.resolve("source");
    try (ZipWriter zip = ZipWriter.create(zipPath, useMemory, true)) {
      for (Map.Entry<String, byte[]> entry : contents.entrySet()) {
        Files.write(source, entry.getValue());
        try (ZipWriter.Content content = zip.prepare(source, "SHA-512")) {
          assertEquals(entry.getValue().length, content.size());
          assertArrayEquals(DigestUtils.sha512(entry.getValue()), content.digest());
          assertTrue(zip.add(entry.getKey(), content));
        }
      }
      try (OutputStream os = zip.newEntry("manifest.xml")) {
        os.write("<a/>".getBytes(StandardCharsets.UTF_8));
      }
      assertFalse(Files.exists(zipPath));
      zip.finish();
    }
    contents.put("manifest.xml", "<a/>".getBytes(StandardCharsets.UTF_8));

    try (ZipFile zipFile = new ZipFile(zipPath.toFile())) {
      assertEquals(contents.size() + 1, zipFile.size());
      for (Map.Entry<String, byte[]> entry : contents.entrySet()) {
        ZipEntry zipEntry = zipFile.getEntry(entry.getKey());
        try (InputStream is = zipFile.getInputStream(zipEntry)) {
          assertArrayEquals(entry.getValue(), is.readAllBytes(), entry.getKey());
        }
        boolean stored = entry.getKey().contains("random") && entry.getValue().length >= 40_000;
        assertEquals(stored ? ZipEntry.STORED : ZipEntry.DEFLATED, zipEntry.getMethod());
      }
    }
    // The readers of a stream refuse a stored entry whose size comes after its content
    try (ZipInputStream is = new ZipInputStream(Files.newInputStream(zipPath))) {
      assertTrue(is.getNextEntry().isDirectory());
      for (Map.Entry<String, byte[]> entry : contents.entrySet()) {
        assertEquals(entry.getKey(), is.getNextEntry().getName());
        assertArrayEquals(entry.getValue(), is.readAllBytes(), entry.getKey());
      }
    }
    try (ZipArchiveInputStream is = new ZipArchiveInputStream(Files.newInputStream(zipPath))) {
      assertTrue(is.getNextEntry().isDirectory());
      for (Map.Entry<String, byte[]> entry : contents.entrySet()) {
        assertEquals(entry.getKey(), is.getNextEntry().getName());
        assertArrayEquals(entry.getValue(), is.readAllBytes(), entry.getKey());
      }
    }
    Files.delete(source);
    assertEquals(List.of(zipPath), files());
  }

  /** Test all the files are compressed when the option is off. */
  @Test
  void testCompressAll() throws IOException {
    Path source = Files.write(tmpDir.resolve("source"), random(50_000));
    Path zipPath = tmpDir.resolve("sip.zip");
    try (ZipWriter zip = ZipWriter.create(zipPath, false, false)) {
      try (ZipWriter.Content content = zip.prepare(source, "SHA-256")) {
        zip.add("a", content);
      }
      zip.finish();
    }
    try (ZipFile zipFile = new ZipFile(zipPath.toFile())) {
      assertEquals(ZipEntry.DEFLATED, zipFile.getEntry("a").getMethod());
    }
  }

  /** Test a name is only added once. */
  @Test
  void testSameName() throws IOException {
    Path source = Files.write(tmpDir.resolve("source"), text(100));
    Path zipPath = tmpDir.resolve("sip.zip");
    try (ZipWriter zip = ZipWriter.create(zipPath, false, true)) {
      try (ZipWriter.Content content = zip.prepare(source, "SHA-256")) {
        assertTrue(zip.add("a", content));
        assertFalse(zip.add("a", content));
      }
      zip.finish();
    }
    try (ZipFile zipFile = new ZipFile(zipPath.toFile())) {
      assertEquals(1, zipFile.size());
    }
  }

  /** Test an unfinished zip leaves nothing, neither itself nor what was prepared for it. */
  @Test
  void testUnfinished() throws IOException {
    Path source = Files.write(tmpDir.resolve("source"), text(20_000_000));
    try (ZipWriter zip = ZipWriter.create(tmpDir.resolve("sip.zip"), false, true)) {
      try (ZipWriter.Content content = zip.prepare(source, "SHA-256")) {
        assertEquals(3, files().size());
        zip.add("a", content);
      }
    }
    assertEquals(List.of(source), files());
  }

  /** Test a file that changes once its digest is computed is refused. */
  @Test
  void testChangedFile() throws IOException {
    byte[] bytes = random(3_000_000);
    Path source = Files.write(tmpDir.resolve("source"), bytes);
    try (ZipWriter zip = ZipWriter.create(tmpDir.resolve("sip.zip"), false, true);
        ZipWriter.Content content = zip.prepare(source, "SHA-256")) {
      bytes[2_000_000]++;
      Files.write(source, bytes);
      assertThrows(ZipException.class, () -> zip.add("a", content));

      // The next failures are told apart from that one
      Path other = Files.write(tmpDir.resolve("other"), text(100));
      try (ZipWriter.Content intact = zip.prepare(other, "SHA-256")) {
        assertThrows(ZipWriter.BrokenZipException.class, () -> zip.add("b", intact));
      }
      assertThrows(ZipWriter.BrokenZipException.class, zip::finish);
      Files.delete(other);
    }
    assertEquals(List.of(source), files());
  }

  /** Test files prepared by several threads. */
  @Test
  void testParallel() throws IOException {
    Path zipPath = tmpDir.resolve("sip.zip");
    byte[][] contents = new byte[60][];
    for (int i = 0; i < contents.length; i++) {
      contents[i] = i % 2 == 0 ? random(20_000 * i) : text(20_000 * i);
      Files.write(tmpDir.resolve("source" + i), contents[i]);
    }
    try (ZipWriter zip = ZipWriter.create(zipPath, false, true)) {
      IntStream.range(0, contents.length)
          .parallel()
          .forEach(
              i -> {
                try (ZipWriter.Content content =
                    zip.prepare(tmpDir.resolve("source" + i), "SHA-256")) {
                  zip.add("Content/" + i, content);
                } catch (IOException ex) {
                  throw new IllegalStateException(ex);
                }
              });
      zip.finish();
    }
    try (ZipFile zipFile = new ZipFile(zipPath.toFile())) {
      for (int i = 0; i < contents.length; i++) {
        try (InputStream is = zipFile.getInputStream(zipFile.getEntry("Content/" + i))) {
          assertArrayEquals(contents[i], is.readAllBytes());
        }
      }
    }
  }

  /** Test a zip, and its files, of another file system. */
  @Test
  void testOtherFileSystem() throws IOException {
    try (FileSystem fs = Jimfs.newFileSystem(Configuration.unix())) {
      Path source = Files.write(fs.getPath("source"), text(20_000_000));
      Path zipPath = fs.getPath("sip.zip");
      try (ZipWriter zip = ZipWriter.create(zipPath, false, true)) {
        try (ZipWriter.Content content = zip.prepare(source, "SHA-256")) {
          zip.add("a", content);
        }
        zip.finish();
      }
      try (ZipInputStream is = new ZipInputStream(Files.newInputStream(zipPath))) {
        assertEquals("a", is.getNextEntry().getName());
        assertArrayEquals(Files.readAllBytes(source), is.readAllBytes());
      }
    }
  }

  private List<Path> files() throws IOException {
    try (Stream<Path> files = Files.list(tmpDir)) {
      return files.toList();
    }
  }

  private static byte[] random(int size) {
    byte[] bytes = new byte[size];
    new Random(size).nextBytes(bytes);
    return bytes;
  }

  // Numbers compress by half, so that a large text needs a temporary file
  private static byte[] text(int size) {
    byte[] bytes = new byte[size];
    Random random = new Random(size);
    for (int i = 0; i < size; i++) {
      bytes[i] = (byte) ('0' + random.nextInt(10));
    }
    return bytes;
  }
}
