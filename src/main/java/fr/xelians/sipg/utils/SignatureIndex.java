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
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import uk.gov.nationalarchives.droid.core.signature.ByteReader;
import uk.gov.nationalarchives.droid.core.signature.droid6.InternalSignature;

/**
 * The DROID signatures by file extension, to identify a file without trying all of them.
 *
 * <p>The signatures of the extension are tried until one matches. Its format may be a generic one,
 * such as the raw JPEG of a photo that carries Exif metadata, so the signatures that PRONOM gives
 * priority over it are tried next, whatever their extension, until none matches.
 *
 * <p>An instance may be shared between threads.
 */
final class SignatureIndex {

  private final Map<String, List<InternalSignature>> byExtension = new HashMap<>();

  // For each signature, those of the formats that have priority over its own format
  private final Map<InternalSignature, List<InternalSignature>> superiors = new IdentityHashMap<>();

  // By extension, each built at its first use
  private final Map<String, SignaturePrefilter> prefilters = new ConcurrentHashMap<>();

  SignatureIndex(List<InternalSignature> signatures) {
    Map<Integer, List<InternalSignature>> byInferiorFormat = new HashMap<>();
    for (InternalSignature signature : signatures) {
      for (int i = 0; i < signature.getNumFileFormats(); i++) {
        for (String extension : signature.getFileFormat(i).getExtensions()) {
          add(byExtension, extension.toUpperCase(), signature);
        }
        for (Integer formatId : signature.getFileFormat(i).getFormatIdsHasPriorityOver()) {
          add(byInferiorFormat, formatId, signature);
        }
      }
    }
    for (InternalSignature signature : signatures) {
      for (int i = 0; i < signature.getNumFileFormats(); i++) {
        for (InternalSignature superior :
            byInferiorFormat.getOrDefault(signature.getFileFormat(i).getID(), List.of())) {
          add(superiors, signature, superior);
        }
      }
    }
  }

  private static <K> void add(
      Map<K, List<InternalSignature>> index, K key, InternalSignature signature) {
    index.computeIfAbsent(key, k -> new ArrayList<>()).add(signature);
  }

  boolean supports(String extension) {
    return byExtension.containsKey(extension.toUpperCase());
  }

  /**
   * The signatures that match the file, each one having priority over the one before. The list is
   * empty when the extension is unknown, or when none of its signatures matches.
   */
  List<InternalSignature> match(String extension, Path path, ByteReader<?> file)
      throws IOException {
    String ext = extension.toUpperCase();
    List<InternalSignature> candidates = byExtension.getOrDefault(ext, List.of());
    if (candidates.isEmpty() || file.getNumBytes() == 0) {
      return List.of();
    }
    SignaturePrefilter.Scan scan =
        prefilters
            .computeIfAbsent(
                ext, key -> new SignaturePrefilter(withSuperiors(byExtension.get(key))))
            .scan(path);
    List<InternalSignature> matches = new ArrayList<>();
    Set<InternalSignature> tried = Collections.newSetFromMap(new IdentityHashMap<>());
    InternalSignature match = firstMatch(candidates, tried, scan, file);
    while (match != null) {
      matches.add(match);
      match = firstMatch(superiors.getOrDefault(match, List.of()), tried, scan, file);
    }
    return matches;
  }

  private static @Nullable InternalSignature firstMatch(
      List<InternalSignature> candidates,
      Set<InternalSignature> tried,
      SignaturePrefilter.Scan scan,
      ByteReader<?> file)
      throws IOException {
    for (InternalSignature signature : candidates) {
      if (tried.add(signature)
          && !scan.excludes(signature, file)
          && signature.matches(file, DroidUtils.MAX_BYTES_TO_SCAN)) {
        return signature;
      }
    }
    return null;
  }

  /** The signatures and all those that may be tried after them. */
  private List<InternalSignature> withSuperiors(Collection<InternalSignature> signatures) {
    List<InternalSignature> all = new ArrayList<>();
    Set<InternalSignature> known = Collections.newSetFromMap(new IdentityHashMap<>());
    Deque<InternalSignature> remaining = new ArrayDeque<>(signatures);
    while (!remaining.isEmpty()) {
      InternalSignature signature = remaining.remove();
      if (known.add(signature)) {
        all.add(signature);
        remaining.addAll(superiors.getOrDefault(signature, List.of()));
      }
    }
    return all;
  }
}
