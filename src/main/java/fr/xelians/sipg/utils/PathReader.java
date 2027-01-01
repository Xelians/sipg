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

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.byteseek.io.reader.AbstractReader;
import net.byteseek.io.reader.cache.TopAndTailFixedLengthCache;
import net.byteseek.io.reader.windows.SoftWindow;
import net.byteseek.io.reader.windows.SoftWindowRecovery;
import net.byteseek.io.reader.windows.Window;
import org.apache.commons.io.IOUtils;
import org.jspecify.annotations.Nullable;

/**
 * Gives byteseek, hence DROID, the content of a path of any file system, where the reader of
 * byteseek only opens a {@link java.io.File}.
 *
 * <p>As that reader, it is not thread-safe.
 */
final class PathReader extends AbstractReader implements SoftWindowRecovery {

  // Four times that of DROID, which is faster on large files. Above, the gain is negligible
  static final int WINDOW_SIZE = 16 * 1024;

  // Same as DROID: the start and the end of the file, which most signatures look at, are kept
  static final long KEPT_LENGTH = 8L * 1024 * 1024;

  private final SeekableByteChannel channel;
  private final long length;
  private boolean closed;
  private boolean strict;

  // DROID ignores the error of a read, and goes on as if nothing matched
  private @Nullable IOException failure;

  PathReader(Path path, long length) throws IOException {
    super(WINDOW_SIZE, new TopAndTailFixedLengthCache(length, KEPT_LENGTH));
    this.length = length;
    this.channel = Files.newByteChannel(path);
  }

  @Override
  public long length() {
    return length;
  }

  /**
   * Makes the lack of bytes before the end of the file an error. A signature may look at a position
   * out of the file, but the zip library of DROID asks for it again forever.
   */
  void setStrict() {
    strict = true;
  }

  @Override
  public @Nullable Window getWindow(long position) throws IOException {
    Window window = super.getWindow(position);
    if (window == null && strict && position < length) {
      throw new EOFException("No bytes at position " + position);
    }
    return window;
  }

  @Override
  protected @Nullable Window createWindow(long start) throws IOException {
    byte[] bytes = read(start);
    // The memory of a soft window may be reclaimed: byteseek then asks for its bytes again
    return bytes.length == 0 ? null : new SoftWindow(bytes, start, bytes.length, this);
  }

  @Override
  public byte[] reloadWindowBytes(Window window) throws IOException {
    return read(window.getWindowPosition());
  }

  private byte[] read(long start) throws IOException {
    ByteBuffer buffer = ByteBuffer.allocate(Math.clamp(length - start, 0, WINDOW_SIZE));
    try {
      channel.position(start);
      IOUtils.read(channel, buffer);
    } catch (IOException ex) {
      // DROID may close the reader of a damaged container, then read it again
      if (!closed) {
        failure = ex;
      }
      throw ex;
    }
    return buffer.hasRemaining()
        ? Arrays.copyOf(buffer.array(), buffer.position())
        : buffer.array();
  }

  /**
   * Closes the reader.
   *
   * @throws IOException also if a read failed, in which case what was found is not reliable
   */
  @Override
  public void close() throws IOException {
    closed = true;
    try (channel) {
      super.close();
    }
    if (failure != null) {
      throw new IOException("A read failed", failure);
    }
  }
}
