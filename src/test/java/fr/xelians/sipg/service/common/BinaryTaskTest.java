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

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.xelians.sipg.model.ArchiveUnit;
import fr.xelians.sipg.utils.ZipWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class BinaryTaskTest {

  @TempDir private Path tmpDir;

  /** Test the unit reported is that of the file that broke the zip, not one of the next ones. */
  @Test
  @Timeout(30)
  void testFaultyUnit() throws IOException {
    byte[] bytes = new byte[3_000_000];
    new Random(1).nextBytes(bytes);
    Path changed = Files.write(tmpDir.resolve("changed"), bytes);
    Path intact = Files.write(tmpDir.resolve("intact"), new byte[100]);
    ArchiveUnit faultyUnit = new ArchiveUnit();
    CountDownLatch prepared = new CountDownLatch(1);
    CountDownLatch broken = new CountDownLatch(1);

    try (ZipWriter zip = ZipWriter.create(tmpDir.resolve("sip.zip"), false, true)) {
      BinaryTask next =
          task(
              zip,
              intact,
              new ArchiveUnit(),
              () -> {
                prepared.countDown();
                broken.await();
                return "intact";
              });
      BinaryTask faulty =
          task(
              zip,
              changed,
              faultyUnit,
              () -> {
                prepared.await();
                bytes[2_000_000]++;
                Files.write(changed, bytes);
                return "changed";
              });
      Callable<Void> faultyThenSignal =
          () -> {
            try {
              return faulty.call();
            } finally {
              broken.countDown();
            }
          };

      ExecutionException ex =
          assertThrows(
              ExecutionException.class,
              () -> ParallelTasks.runAll(List.of(next, faultyThenSignal), null, 2));
      ArchiveUnitException cause = (ArchiveUnitException) ex.getCause();
      assertSame(faultyUnit, cause.getArchiveUnit());
    }
  }

  // The name is asked for between the reading of the file and its addition to the zip
  private static BinaryTask task(
      ZipWriter zip, Path path, ArchiveUnit unit, Callable<String> naming) {
    return new BinaryTask(
        zip,
        new BinaryTask.Source(unit, () -> path, false),
        "SHA-256",
        false,
        (p, digest) -> {
          try {
            return naming.call();
          } catch (Exception ex) {
            throw new IOException(ex);
          }
        },
        binary -> {});
  }
}
