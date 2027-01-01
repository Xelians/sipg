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
import java.io.UncheckedIOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.jspecify.annotations.Nullable;
import uk.gov.nationalarchives.droid.core.interfaces.RequestIdentifier;
import uk.gov.nationalarchives.droid.core.interfaces.resource.FileSystemIdentificationRequest;
import uk.gov.nationalarchives.droid.core.interfaces.resource.RequestMetaData;

/** The identification of a path of any file system, where that of DROID only accepts a file. */
final class PathIdentificationRequest extends FileSystemIdentificationRequest {

  private @Nullable Path path;
  private @Nullable Path copy;

  PathIdentificationRequest(RequestMetaData metaData, RequestIdentifier identifier) {
    super(metaData, identifier);
  }

  @Override
  public void open(Path path) throws IOException {
    this.path = path;
    setFileReader(new PathReader(path));
  }

  /**
   * The file of the path, that DROID asks for an OLE2 container only. When the path is not that of
   * a file, it is a temporary copy, deleted when the request is closed: from a stream, the whole
   * container would be loaded in memory.
   */
  @Override
  public @Nullable Path getFile() {
    if (path == null || path.getFileSystem() == FileSystems.getDefault()) {
      return path;
    }
    try {
      if (copy == null) {
        copy = Files.createTempFile("sipg", ".ole2");
        Files.copy(path, copy, StandardCopyOption.REPLACE_EXISTING);
      }
      return copy;
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  @Override
  public void close() throws IOException {
    try {
      if (getWindowReader() != null) {
        super.close();
      }
    } finally {
      if (copy != null) {
        Files.deleteIfExists(copy);
      }
    }
  }
}
