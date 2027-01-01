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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class ParallelTasksTest {

  private static final int COUNT = 200;

  @Test
  void testResultsAreOrdered() throws IOException {
    for (int thread : new int[] {0, 1, 2, 7}) {
      try (ParallelTasks<Integer> tasks = ParallelTasks.start(squares(), null, thread)) {
        for (int i = 0; i < COUNT; i++) {
          assertEquals(i * i, tasks.get(i));
        }
      }
    }
  }

  /** Test the number of threads is that asked for, the calling thread included. */
  @Test
  void testThreadLimit() throws Exception {
    AtomicInteger running = new AtomicInteger();
    AtomicInteger highest = new AtomicInteger();
    List<Callable<Void>> tasks = new ArrayList<>();
    for (int i = 0; i < 50; i++) {
      tasks.add(
          () -> {
            highest.accumulateAndGet(running.incrementAndGet(), Math::max);
            Thread.sleep(1);
            running.decrementAndGet();
            return null;
          });
    }
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      ParallelTasks.runAll(tasks, executor, 3);
    }
    assertTrue(highest.get() <= 3, "Threads: " + highest.get());
  }

  /** Test an executor whose only thread is the caller, which waits for the tasks. */
  @Test
  void testSaturatedExecutor() throws Exception {
    try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
      AtomicInteger calls = new AtomicInteger();
      executor
          .submit(
              () -> {
                ParallelTasks.runAll(counting(calls), executor, 4);
                return null;
              })
          .get(10, TimeUnit.SECONDS);
      assertEquals(COUNT, calls.get());
      // The executor is still that of the application
      assertEquals(1, executor.submit(() -> 1).get());
    }
  }

  @Test
  void testRejectingExecutor() throws Exception {
    Executor executor =
        command -> {
          throw new RejectedExecutionException();
        };
    AtomicInteger calls = new AtomicInteger();
    ParallelTasks.runAll(counting(calls), executor, 4);
    assertEquals(COUNT, calls.get());
  }

  /** Test a failure is only thrown once the started tasks are over, and skips the others. */
  @Test
  void testFailureWaitsForStartedTasks() {
    CountDownLatch started = new CountDownLatch(1);
    AtomicInteger ended = new AtomicInteger();
    IOException failure = new IOException("failure");
    List<Callable<Void>> tasks = new ArrayList<>();
    tasks.add(
        () -> {
          started.await();
          throw failure;
        });
    tasks.add(
        () -> {
          started.countDown();
          Thread.sleep(200);
          ended.incrementAndGet();
          return null;
        });
    for (int i = 0; i < 10; i++) {
      tasks.add(
          () -> {
            ended.addAndGet(100);
            return null;
          });
    }
    ExecutionException ex =
        assertThrows(ExecutionException.class, () -> ParallelTasks.runAll(tasks, null, 2));
    assertSame(failure, ex.getCause());
    assertEquals(1, ended.get());
  }

  /** Test the thread that waits for a result runs the next tasks meanwhile. */
  @Test
  void testWaitingThreadRunsNextTasks() throws IOException {
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch next = new CountDownLatch(1);
    List<Callable<Integer>> tasks =
        List.of(
            () -> {
              started.countDown();
              next.await();
              return 0;
            },
            () -> {
              next.countDown();
              return 1;
            });
    try (ParallelTasks<Integer> parallel = ParallelTasks.start(tasks, null, 2)) {
      assertDoesNotThrow(() -> started.await());
      assertEquals(0, parallel.get(0));
      assertEquals(1, parallel.get(1));
    }
  }

  /** Test no task runs once a thread could not be created. */
  @Test
  void testExecutorFailure() {
    List<Runnable> accepted = new ArrayList<>();
    OutOfMemoryError error = new OutOfMemoryError("unable to create native thread");
    Executor executor =
        command -> {
          if (accepted.size() == 2) {
            throw error;
          }
          accepted.add(command);
        };
    AtomicInteger calls = new AtomicInteger();
    List<Callable<Void>> tasks = counting(calls);
    assertSame(
        error, assertThrows(OutOfMemoryError.class, () -> ParallelTasks.start(tasks, executor, 4)));
    accepted.forEach(Runnable::run);
    assertEquals(0, calls.get());
  }

  @Test
  void testGetThrowsTheExceptionOfTheTask() {
    IOException io = new IOException();
    IllegalArgumentException illegal = new IllegalArgumentException();
    List<Callable<Integer>> tasks =
        List.of(
            () -> {
              throw io;
            },
            () -> {
              throw illegal;
            },
            () -> 3);
    try (ParallelTasks<Integer> parallel = ParallelTasks.start(tasks, null, 2)) {
      assertSame(io, assertThrows(IOException.class, () -> parallel.get(0)));
      assertSame(illegal, assertThrows(IllegalArgumentException.class, () -> parallel.get(1)));
    }
  }

  private static List<Callable<Integer>> squares() {
    List<Callable<Integer>> tasks = new ArrayList<>();
    for (int i = 0; i < COUNT; i++) {
      int n = i;
      tasks.add(() -> n * n);
    }
    return tasks;
  }

  private static List<Callable<Void>> counting(AtomicInteger calls) {
    List<Callable<Void>> tasks = new ArrayList<>();
    for (int i = 0; i < COUNT; i++) {
      tasks.add(
          () -> {
            calls.incrementAndGet();
            return null;
          });
    }
    return tasks;
  }
}
