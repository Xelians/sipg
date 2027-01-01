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

import fr.xelians.sipg.utils.SipUtils;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.commons.lang3.function.FailableFunction;
import org.jspecify.annotations.Nullable;

/**
 * La classe ParallelTasks exécute des tâches en parallèle et fournit leurs résultats dans l'ordre.
 * Note. Il est fortement déconseillé d'utiliser cette classe en dehors de la librairie.
 *
 * <p>Le thread appelant exécute lui-même des tâches au lieu d'attendre. Le traitement aboutit donc
 * toujours, même si l'exécuteur de l'application est saturé ou si l'appelant est lui-même l'un de
 * ses threads.
 *
 * @param <T> le type du résultat des tâches
 * @author Emmanuel Deviller
 */
public final class ParallelTasks<T> implements AutoCloseable {

  private final List<FutureTask<T>> tasks;
  private final AtomicInteger next = new AtomicInteger();
  private final @Nullable ExecutorService ownExecutor;
  private volatile boolean cancelled;

  private ParallelTasks(List<Callable<T>> callables, @Nullable Executor executor, int thread) {
    tasks = callables.stream().map(FutureTask::new).toList();

    // The calling thread is one of the threads
    int helpers = Math.min(SipUtils.getPoolSize(thread), tasks.size()) - 1;
    ownExecutor = executor == null && helpers > 0 ? Executors.newFixedThreadPool(helpers) : null;
    Executor helperExecutor = executor == null ? ownExecutor : executor;
    try {
      for (int i = 0; i < helpers; i++) {
        helperExecutor.execute(this::runTasks);
      }
    } catch (RejectedExecutionException ex) {
      // The calling thread, and the helpers accepted so far, run all the tasks
    } catch (RuntimeException | Error ex) {
      // No thread can be created, for instance: nobody else can stop the ones already started
      close();
      throw ex;
    }
  }

  /**
   * Démarre les tâches.
   *
   * @param <T> le type du résultat des tâches
   * @param tasks les tâches
   * @param executor l'exécuteur de l'application, ou null pour créer les threads nécessaires
   * @param thread le nombre maximum de tâches simultanées, ou 0 pour le nombre de processeurs
   * @return les tâches démarrées, à fermer
   */
  public static <T> ParallelTasks<T> start(
      List<Callable<T>> tasks, @Nullable Executor executor, int thread) {
    return new ParallelTasks<>(tasks, executor, thread);
  }

  /**
   * Démarre le calcul d'un résultat par élément.
   *
   * @param <S> le type des éléments
   * @param <T> le type des résultats
   * @param sources les éléments
   * @param function le calcul
   * @param executor l'exécuteur de l'application, ou null pour créer les threads nécessaires
   * @param thread le nombre maximum de calculs simultanés, ou 0 pour le nombre de processeurs
   * @return les calculs démarrés, dans l'ordre des éléments, à fermer
   */
  public static <S, T> ParallelTasks<T> map(
      List<S> sources,
      FailableFunction<S, T, IOException> function,
      @Nullable Executor executor,
      int thread) {
    return start(
        sources.stream().<Callable<T>>map(source -> () -> function.apply(source)).toList(),
        executor,
        thread);
  }

  /**
   * Exécute toutes les tâches et attend la fin de celles qui ont démarré. Dès que l'une d'elles a
   * échoué, celles qui n'ont pas encore démarré sont ignorées.
   *
   * @param <T> le type du résultat des tâches
   * @param tasks les tâches
   * @param executor l'exécuteur de l'application, ou null pour créer les threads nécessaires
   * @param thread le nombre maximum de tâches simultanées, ou 0 pour le nombre de processeurs
   * @throws ExecutionException si une tâche a échoué
   * @throws InterruptedException si le thread appelant est interrompu
   */
  public static <T> void runAll(List<Callable<T>> tasks, @Nullable Executor executor, int thread)
      throws ExecutionException, InterruptedException {
    try (ParallelTasks<T> parallel = start(SipUtils.skipAfterFailure(tasks), executor, thread)) {
      parallel.runTasks();
      ExecutionException failure = null;
      for (FutureTask<T> task : parallel.tasks) {
        try {
          task.get();
        } catch (ExecutionException ex) {
          failure = failure == null ? ex : failure;
        }
      }
      if (failure != null) {
        throw failure;
      }
    }
  }

  private void runTasks() {
    while (!cancelled && runNext()) {
      // One more task is done
    }
  }

  /** Runs the next task, unless it is already started. Returns false if there is none left. */
  private boolean runNext() {
    int i = next.getAndIncrement();
    if (i >= tasks.size()) {
      return false;
    }
    tasks.get(i).run();
    return true;
  }

  /**
   * Fournit le résultat d'une tâche, ou génère l'exception avec laquelle elle a échoué.
   *
   * @param index le rang de la tâche
   * @return le résultat
   * @throws IOException si la tâche a échoué avec cette exception, ou si l'attente est interrompue
   */
  public T get(int index) throws IOException {
    FutureTask<T> task = tasks.get(index);
    // Does nothing if the task is already started, in which case the next ones are run meanwhile
    task.run();
    while (!task.isDone() && runNext()) {
      // One more task is done
    }
    try {
      return task.get();
    } catch (ExecutionException ex) {
      switch (ex.getCause()) {
        case IOException cause -> throw cause;
        case RuntimeException cause -> throw cause;
        case Error cause -> throw cause;
        default -> throw new IOException(ex.getCause());
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new InterruptedIOException("Interrupted while waiting for a task");
    }
  }

  /** Abandonne les tâches qui n'ont pas démarré. */
  @Override
  public void close() {
    cancelled = true;
    if (ownExecutor != null) {
      ownExecutor.shutdownNow();
    }
  }
}
