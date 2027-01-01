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

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import fr.xelians.sipg.TestInit;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import net.byteseek.io.reader.ReaderInputStream;
import net.byteseek.io.reader.windows.Window;
import org.apache.commons.io.FilenameUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import uk.gov.nationalarchives.droid.core.interfaces.IdentificationResult;
import uk.gov.nationalarchives.droid.core.interfaces.RequestIdentifier;
import uk.gov.nationalarchives.droid.core.interfaces.resource.RequestMetaData;

/**
 * The format of a path does not depend on its file system.
 *
 * @author Emmanuel Deviller
 */
@ExtendWith(TestInit.class)
class PathIdentificationTest {

  @TempDir private Path tmpDir;

  /** Test the formats of an in-memory file system, containers included. */
  @Test
  void testInMemoryPath() throws IOException {
    try (FileSystem fs = Jimfs.newFileSystem(Configuration.unix())) {
      copyFiles(fs.getPath("/"));
      assertSameFormats(fs.getPath("/"));
    }
  }

  /** Test the formats of the entries of a zip file. */
  @Test
  void testZipEntryPath() throws IOException {
    Path zip = tmpDir.resolve("files.zip");
    try (FileSystem fs = FileSystems.newFileSystem(zip, Map.of("create", "true"))) {
      copyFiles(fs.getPath("/"));
    }
    try (FileSystem fs = FileSystems.newFileSystem(zip)) {
      assertSameFormats(fs.getPath("/"));
    }
  }

  /** Test an OLE2 container is read from a file, deleted with the request. */
  @Test
  void testTemporaryCopy() throws IOException {
    Path doc = Path.of(TestInit.TEST_RESOURCES, "droid", "text.doc");
    try (FileSystem fs = Jimfs.newFileSystem(Configuration.unix())) {
      Path path = Files.copy(doc, fs.getPath("/text.doc"));
      Path copy;
      try (PathIdentificationRequest request = request(path)) {
        request.open(path);
        copy = request.getFile();
        assertEquals(FileSystems.getDefault(), copy.getFileSystem());
        assertEquals(copy, request.getFile());
        assertEquals(-1, Files.mismatch(doc, copy));
        if (copy.getFileSystem().supportedFileAttributeViews().contains("posix")) {
          assertEquals(
              "rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(copy)));
        }
      }
      assertFalse(Files.exists(copy));
      assertTrue(Files.exists(path));
    }
    try (PathIdentificationRequest request = request(doc)) {
      request.open(doc);
      assertEquals(doc, request.getFile());
    }
    assertTrue(Files.exists(doc));
  }

  /** Test a large zip entry, which is not loaded in memory. */
  @Test
  void testLargeZipEntry() throws IOException {
    Path zip = tmpDir.resolve("large.zip");
    try (FileSystem fs = FileSystems.newFileSystem(zip, Map.of("create", "true"))) {
      Path path = fs.getPath("/large.pdf");
      try (OutputStream os = Files.newOutputStream(path)) {
        os.write("%PDF-1.4\n".getBytes(ISO_8859_1));
        os.write(new byte[(int) PathIdentificationRequest.MAX_IN_MEMORY]);
        os.write("\n%%EOF\n".getBytes(ISO_8859_1));
      }
    }
    try (FileSystem fs = FileSystems.newFileSystem(zip)) {
      assertEquals(List.of("fmt/18"), formats(fs.getPath("/large.pdf"), "pdf"));
    }
  }

  /** Test a path that cannot be read is an error, not an unknown format. */
  @Test
  void testUnreadablePath() {
    assertThrows(SipException.class, () -> DroidUtils.matchBinarySignatures(tmpDir, "pdf", true));
  }

  /** Test a read that fails after the start is an error too, though DROID ignores it. */
  @Test
  void testReadFailure() throws IOException {
    Path path = Files.write(tmpDir.resolve("bytes.bin"), new byte[3 * PathReader.WINDOW_SIZE]);
    PathIdentificationRequest request = request(path);
    request.open(path);
    try {
      Thread.currentThread().interrupt();
      assertThrows(IOException.class, () -> request.getByte(2L * PathReader.WINDOW_SIZE));
    } finally {
      assertTrue(Thread.interrupted());
    }
    assertThrows(IOException.class, request::close);
  }

  /** Test a container that cannot be copied is an error, not a generic format. */
  @Test
  void testCopyFailure() throws IOException {
    Path doc = Path.of(TestInit.TEST_RESOURCES, "droid", "text.doc");
    try (FileSystem fs = Jimfs.newFileSystem(Configuration.unix())) {
      Path path = Files.copy(doc, fs.getPath("/text.doc"));
      PathIdentificationRequest request = request(path);
      request.open(path);
      Files.delete(path);
      assertThrows(UncheckedIOException.class, request::getFile);
      assertThrows(IOException.class, request::close);
    }
  }

  /** Test a truncated container is not an error, though DROID closes its reader and goes on. */
  @Test
  void testTruncatedContainers() throws IOException {
    for (String name : List.of("enveloppe.docx", "droid/text.doc", "droid/sheet.xls")) {
      byte[] bytes = Files.readAllBytes(Path.of(TestInit.TEST_RESOURCES, name));
      for (int length = bytes.length; length > 0; length = length * 3 / 4) {
        Path path = Files.write(tmpDir.resolve("truncated"), Arrays.copyOf(bytes, length));
        assertDoesNotThrow(() -> formats(path, FilenameUtils.getExtension(name)));
        assertDoesNotThrow(() -> formats(path, null));
      }
    }
  }

  /** Test a zip whose index leads before the start of the file, on which DROID looped forever. */
  @Test
  void testDamagedZipIndex() throws IOException {
    byte[] bytes = Files.readAllBytes(Path.of(TestInit.TEST_RESOURCES, "enveloppe.docx"));
    // The high byte of the offset of the central directory, in the last record of the file
    bytes[bytes.length - 3] = 0x75;
    Path path = Files.write(tmpDir.resolve("index.docx"), bytes);

    List<String> formats =
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> formats(path, "docx"));
    assertEquals(List.of("fmt/189", "x-fmt/263"), formats);
  }

  /** Test the lack of bytes is an error for a container only, and not at the end of the file. */
  @Test
  void testStrictReader() throws IOException {
    Path path = Files.write(tmpDir.resolve("strict"), new byte[10]);
    try (PathReader reader = new PathReader(path, 10)) {
      assertNull(reader.getWindow(-1));
      reader.setStrict();
      assertThrows(EOFException.class, () -> reader.getWindow(-1));
      assertNull(reader.getWindow(10));
      assertNotNull(reader.getWindow(9));
    }
  }

  /** Test the error of a missing file is that of the file system. */
  @Test
  void testMissingFile() {
    Path path = tmpDir.resolve("missing.pdf");
    assertThrows(SipException.class, () -> DroidUtils.matchBinarySignatures(path, "pdf", false));
  }

  /** Test every byte is read, whatever the size of the file compared to that of a window. */
  @Test
  void testReader() throws IOException {
    int window = PathReader.WINDOW_SIZE;
    for (int size : new int[] {0, 1, window - 1, window, window + 1, 3 * window + 7}) {
      byte[] bytes = new byte[size];
      new Random(size).nextBytes(bytes);
      Path path = Files.write(tmpDir.resolve("bytes.bin"), bytes);
      try (PathReader reader = new PathReader(path, size)) {
        assertEquals(-1, reader.readByte(size));
        for (long start = 0; start < size; start += window) {
          Window read = reader.getWindow(start);
          assertArrayEquals(read.getArray(), reader.reloadWindowBytes(read));
        }
        try (InputStream is = new ReaderInputStream(reader, false)) {
          assertArrayEquals(bytes, is.readAllBytes());
        }
      }
    }
  }

  private static List<Path> files() throws IOException {
    try (Stream<Path> files = Files.walk(Path.of(TestInit.TEST_RESOURCES))) {
      return files.filter(Files::isRegularFile).toList();
    }
  }

  private static Path target(Path dir, Path file) {
    return dir.resolve(file.toString().replace(File.separatorChar, '_'));
  }

  private static void copyFiles(Path dir) throws IOException {
    for (Path file : files()) {
      Files.copy(file, target(dir, file));
    }
  }

  private static void assertSameFormats(Path dir) throws IOException {
    for (Path file : files()) {
      Path copy = target(dir, file);
      String extension = FilenameUtils.getExtension(file.toString());
      assertEquals(formats(file, extension), formats(copy, extension), file.toString());
      assertEquals(formats(file, null), formats(copy, null), file.toString());
    }
  }

  private static List<String> formats(Path path, String extension) {
    return DroidUtils.matchBinarySignatures(path, extension, false).stream()
        .map(IdentificationResult::getPuid)
        .toList();
  }

  private static PathIdentificationRequest request(Path path) throws IOException {
    return new PathIdentificationRequest(
        new RequestMetaData(Files.size(path), 0L, path.getFileName().toString()),
        new RequestIdentifier(path.toUri()));
  }
}
