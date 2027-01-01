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
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import uk.gov.nationalarchives.droid.core.interfaces.RequestIdentifier;
import uk.gov.nationalarchives.droid.core.interfaces.resource.FileSystemIdentificationRequest;
import uk.gov.nationalarchives.droid.core.interfaces.resource.RequestMetaData;

/**
 * The identification of a path of any file system, where that of DROID only accepts a file.
 *
 * <p>A large file that is not on the disk is read from a temporary copy, since the channel of a
 * file system may hold the whole content in memory, as that of a zip does.
 */
final class PathIdentificationRequest extends FileSystemIdentificationRequest {

  // What the cache of the reader may hold for any file
  static final long MAX_IN_MEMORY = 2 * PathReader.KEPT_LENGTH;

  private Path path;
  private Path source;
  private @Nullable Path copy;
  private @Nullable IOException copyFailure;

  PathIdentificationRequest(RequestMetaData metaData, RequestIdentifier identifier) {
    super(metaData, identifier);
  }

  @Override
  public void open(Path path) throws IOException {
    this.path = path;
    source = size() <= MAX_IN_MEMORY ? path : fileOf(path);
    setFileReader(new PathReader(source, size()));
    // Fails now if the file cannot be read
    getWindowReader().getWindow(0);
  }

  /** To be called once the signatures are matched, before the file is read as a container. */
  void prepareContainer() {
    ((PathReader) getWindowReader()).setStrict();
  }

  /** What is read: the path, or its copy. */
  Path getSource() {
    return source;
  }

  /** The file of the path, that DROID asks for an OLE2 container only. */
  @Override
  public Path getFile() {
    try {
      return fileOf(path);
    } catch (IOException ex) {
      // DROID would only keep the generic format of the container
      copyFailure = ex;
      throw new UncheckedIOException(ex);
    }
  }

  /** The path if it is on the disk, or else a copy deleted when the request is closed. */
  private Path fileOf(Path path) throws IOException {
    if (path.getFileSystem() == FileSystems.getDefault()) {
      return path;
    }
    if (copy == null) {
      copy = Files.createTempFile("sipg", ".tmp");
      // Files.copy to a path would create the file again, readable by the other users
      try (OutputStream os = Files.newOutputStream(copy)) {
        Files.copy(path, os);
      }
    }
    return copy;
  }

  /**
   * Closes the request.
   *
   * @throws IOException also if the file was not fully read, in which case the formats found are
   *     not reliable
   */
  @Override
  public void close() throws IOException {
    try {
      if (getWindowReader() != null) {
        super.close();
      }
      if (copyFailure != null) {
        throw new IOException("Unable to copy the file", copyFailure);
      }
    } finally {
      if (copy != null) {
        Files.deleteIfExists(copy);
      }
    }
  }
}
