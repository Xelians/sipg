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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import fr.xelians.sipg.TestInit;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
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
      PathIdentificationRequest request = request(path);
      try (request) {
        request.open(path);
        Path copy = request.getFile();
        assertEquals(FileSystems.getDefault(), copy.getFileSystem());
        assertEquals(copy, request.getFile());
        assertEquals(-1, Files.mismatch(doc, copy));
      }
      assertFalse(Files.exists(request.getFile()));
      assertTrue(Files.exists(path));
    }
    try (PathIdentificationRequest request = request(doc)) {
      request.open(doc);
      assertEquals(doc, request.getFile());
    }
    assertTrue(Files.exists(doc));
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
      try (PathReader reader = new PathReader(path)) {
        assertEquals(size, reader.length());
        assertEquals(-1, reader.readByte(size));
        for (int i = 0; i < size; i++) {
          assertEquals(bytes[i] & 0xFF, reader.readByte(i));
        }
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

  private static Path target(Path dir, int index, Path file) {
    return dir.resolve(index + "_" + file.getFileName());
  }

  private static void copyFiles(Path dir) throws IOException {
    List<Path> files = files();
    for (int i = 0; i < files.size(); i++) {
      Files.copy(files.get(i), target(dir, i, files.get(i)));
    }
  }

  private static void assertSameFormats(Path dir) throws IOException {
    List<Path> files = files();
    for (int i = 0; i < files.size(); i++) {
      Path file = files.get(i);
      Path copy = target(dir, i, file);
      assertNotEquals(file.getFileSystem(), copy.getFileSystem());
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
