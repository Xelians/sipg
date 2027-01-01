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
package fr.xelians.sipg.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.xelians.sipg.SipFactory;
import fr.xelians.sipg.TestInit;
import fr.xelians.sipg.TestUtils;
import fr.xelians.sipg.model.ArchiveTransfer;
import fr.xelians.sipg.model.ArchiveUnit;
import fr.xelians.sipg.service.common.ProgressEvent;
import fr.xelians.sipg.service.common.ProgressState;
import fr.xelians.sipg.service.fntcv4.Fntcv4Config;
import fr.xelians.sipg.service.fntcv4.Fntcv4ConfigBuilder;
import fr.xelians.sipg.service.fntcv4.Fntcv4Service;
import fr.xelians.sipg.service.sedajson.SedaJsonConfig;
import fr.xelians.sipg.service.sedajson.SedaJsonConfigBuilder;
import fr.xelians.sipg.service.sedajson.SedaJsonService;
import fr.xelians.sipg.service.sedav2.SedaConfig;
import fr.xelians.sipg.service.sedav2.SedaConfigBuilder;
import fr.xelians.sipg.service.sedav2.SedaStep;
import fr.xelians.sipg.service.sedav2.Sedav2Service;
import fr.xelians.sipg.utils.SipException;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

/** Les binaires sont zippés, puis contrôlés, par plusieurs threads. */
@ExtendWith(TestInit.class)
class ParallelBinariesTest {

  private static final Path PDF = Path.of(TestInit.TEST_RESOURCES, "dummy.pdf");
  private static final int UNITS = 30;

  @TempDir private Path outputDir;

  /** Aucun thread ne survit à l'écriture ni à la validation. */
  @Test
  void testNoThreadLeft() throws InterruptedException {
    Path zipPath = outputDir.resolve("sip.zip");
    Set<Thread> before = liveThreads();

    Fntcv4Service.getInstance().write(createSip(), zipPath);
    Fntcv4Service.getInstance().validate(zipPath);
    Fntcv4Service.getInstance().validate(createSip());
    Sedav2Service.getV22Instance().write(createSip(), zipPath);
    Sedav2Service.getV22Instance().validate(zipPath);
    SedaJsonService.getInstance().write(createSip(), zipPath);
    SedaJsonService.getInstance().validate(zipPath);

    Set<Thread> created = liveThreads();
    created.removeAll(before);
    created.removeIf(thread -> !thread.getName().startsWith("pool-"));
    for (Thread thread : created) {
      thread.join(5_000);
      assertFalse(thread.isAlive(), "Thread left: " + thread.getName());
    }
  }

  /** L'exécuteur de l'application est utilisé, et n'est pas arrêté. */
  @Test
  void testSharedExecutor() throws IOException {
    Path zipPath = outputDir.resolve("sip.zip");
    AtomicInteger calls = new AtomicInteger();
    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      Executor executor =
          command -> {
            calls.incrementAndGet();
            pool.execute(command);
          };
      SedaConfig seda = SedaConfigBuilder.builder().executor(executor).thread(3).build();
      for (Sedav2Service service :
          List.of(
              Sedav2Service.getInstance(),
              Sedav2Service.getV22Instance(),
              Sedav2Service.getV23Instance())) {
        service.write(createSip(), zipPath, seda);
        service.validate(zipPath, seda);
        assertEquals(UNITS, TestUtils.countBinaries(zipPath, "Content/"));
      }
      assertEquals(12, calls.getAndSet(0));

      Fntcv4Config fntc = Fntcv4ConfigBuilder.builder().executor(executor).thread(3).build();
      Fntcv4Service.getInstance().write(createSip(), zipPath, fntc);
      Fntcv4Service.getInstance().validate(zipPath, fntc);
      assertEquals(4, calls.getAndSet(0));

      SedaJsonConfig json = SedaJsonConfigBuilder.builder().executor(executor).thread(3).build();
      SedaJsonService.getInstance().write(createSip(), zipPath, json);
      SedaJsonService.getInstance().validate(zipPath, json);
      assertEquals(UNITS, TestUtils.countBinaries(zipPath, "content/"));
      assertEquals(4, calls.get());
      assertFalse(pool.isShutdown());
    }
  }

  /** En FNTC, un fichier rattaché à plusieurs unités n'est présent qu'une fois dans le paquet. */
  @Test
  void testFntcSharesSameFile() throws IOException {
    Path zipPath = outputDir.resolve("sip.zip");
    Fntcv4Service.getInstance().write(createSip(), zipPath);
    Fntcv4Service.getInstance().validate(zipPath);
    assertEquals(1, TestUtils.countBinaries(zipPath, "Content/"));
  }

  /** Les évènements sont les mêmes, et dans le même ordre, quel que soit le nombre de threads. */
  @Test
  void testValidationEventsAreOrdered() {
    Path zipPath = outputDir.resolve("sip.zip");
    Sedav2Service.getV22Instance().write(createSip(), zipPath);

    List<String> expected = validate(zipPath, 1);
    assertEquals(4L * UNITS, expected.stream().filter(e -> e.contains("BINARY")).count());
    for (int i = 0; i < 5; i++) {
      assertEquals(expected, validate(zipPath, 0));
    }
  }

  /** L'erreur rapportée est celle du premier binaire en défaut dans l'ordre du manifeste. */
  @Test
  void testFirstInvalidBinaryIsReported() throws IOException {
    Path zipPath = outputDir.resolve("sip.zip");
    Sedav2Service.getV22Instance().write(createSip(), zipPath);
    List<String> valid = validate(zipPath, 1);

    // Même taille mais contenu différent pour tous les binaires, sauf les deux premiers
    List<String> binaries =
        valid.stream()
            .filter(event -> event.contains("Binary object exists: "))
            .map(event -> event.substring(event.indexOf("Content/")))
            .toList();
    try (FileSystem zip = FileSystems.newFileSystem(zipPath)) {
      for (String binary : binaries.subList(2, UNITS)) {
        byte[] bytes = Files.readAllBytes(zip.getPath(binary));
        bytes[100]++;
        Files.write(zip.getPath(binary), bytes);
      }
    }
    for (int thread : new int[] {1, 0, 0, 0}) {
      List<String> events = validate(zipPath, thread);
      assertTrue(events.getLast().startsWith(ProgressState.FAIL + " " + SedaStep.BINARY_DIGEST));
      assertTrue(events.getLast().contains(binaries.get(2)), events.getLast());
      assertEquals(valid.subList(0, events.size() - 1), events.subList(0, events.size() - 1));
    }
  }

  /** Une écriture en échec ne laisse aucun fichier. */
  @Test
  void testFailedWriteLeavesNothing() throws IOException {
    Path zipPath = outputDir.resolve("sip.zip");
    ArchiveTransfer sip = createSip();
    ArchiveUnit unit = new ArchiveUnit();
    unit.addTitle("Missing");
    unit.setBinaryPath(outputDir.resolve("missing.pdf"));
    sip.addArchiveUnit(unit);

    // Une archive du même nom est supprimée avant l'écriture
    Files.writeString(zipPath, "previous");
    Sedav2Service seda = Sedav2Service.getV22Instance();
    assertThrows(SipException.class, () -> seda.write(sip, zipPath));
    assertThrows(SipException.class, () -> Fntcv4Service.getInstance().write(sip, zipPath));
    assertThrows(SipException.class, () -> SedaJsonService.getInstance().write(sip, zipPath));
    try (Stream<Path> files = Files.list(outputDir)) {
      assertEquals(List.of(), files.toList());
    }
  }

  private static List<String> validate(Path zipPath, int thread) {
    List<String> events = new ArrayList<>();
    SedaConfig config = SedaConfigBuilder.builder().thread(thread).build();
    try {
      Sedav2Service.getV22Instance()
          .validate(zipPath, null, config, event -> events.add(toString(event)));
    } catch (SipException ex) {
      // The last event tells the failure
    }
    return events;
  }

  private static String toString(ProgressEvent<SedaStep> event) {
    return event.status() + " " + event.step() + " " + event.message();
  }

  private static Set<Thread> liveThreads() {
    return Thread.getAllStackTraces().keySet().stream().collect(Collectors.toSet());
  }

  private static ArchiveTransfer createSip() {
    ArchiveUnit[] units = new ArchiveUnit[UNITS];
    for (int i = 0; i < UNITS; i++) {
      units[i] = new ArchiveUnit();
      units[i].setBinaryPath(PDF);
      units[i].addTitle("My_Title_" + i);
    }
    return SipFactory.createSip(units);
  }
}
