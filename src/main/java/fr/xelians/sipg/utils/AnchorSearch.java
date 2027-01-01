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
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import uk.gov.nationalarchives.droid.core.signature.droid6.InternalSignature;

/**
 * Looks for the anchors of several signatures in one read of a file. An anchor is a literal
 * sequence of bytes without which the signature does not match.
 *
 * <p>The search is that of Wu and Manber, on pairs of bytes: the end of a window of the length of
 * the shortest anchor tells how far to move, or which anchors to compare.
 */
final class AnchorSearch {

  // Reading the file once for a single signature is what DROID does already
  private static final int MIN_SIGNATURES = 2;

  private static final int PAIRS = 1 << 16;

  // The distinct anchors, and the indexes of those each signature needs
  private final List<byte[]> anchors = new ArrayList<>();
  private final Map<InternalSignature, int[]> required = new IdentityHashMap<>();

  private int shortest;
  private int longest;
  private byte[] shifts = {};
  private final Map<Integer, int[]> candidates = new HashMap<>();

  AnchorSearch(Map<InternalSignature, List<byte[]>> anchorsBySignature) {
    if (anchorsBySignature.size() >= MIN_SIGNATURES) {
      Map<String, Integer> indexes = new HashMap<>();
      anchorsBySignature.forEach(
          (signature, needed) ->
              required.put(
                  signature,
                  needed.stream().mapToInt(anchor -> index(anchor, indexes)).distinct().toArray()));
      prepare();
    }
  }

  private int index(byte[] anchor, Map<String, Integer> indexes) {
    return indexes.computeIfAbsent(
        Arrays.toString(anchor),
        key -> {
          anchors.add(anchor);
          return anchors.size() - 1;
        });
  }

  private void prepare() {
    shortest = anchors.stream().mapToInt(anchor -> anchor.length).min().orElseThrow();
    longest = anchors.stream().mapToInt(anchor -> anchor.length).max().orElseThrow();
    shifts = new byte[PAIRS];
    Arrays.fill(shifts, (byte) Math.min(shortest - 1, Byte.MAX_VALUE));
    for (int index = 0; index < anchors.size(); index++) {
      byte[] anchor = anchors.get(index);
      for (int i = 1; i < shortest; i++) {
        int pair = pair(anchor, i);
        shifts[pair] = (byte) Math.min(shifts[pair], shortest - 1 - i);
      }
      int added = index;
      candidates.merge(
          pair(anchor, shortest - 1),
          new int[] {added},
          (known, more) -> {
            int[] all = Arrays.copyOf(known, known.length + 1);
            all[known.length] = added;
            return all;
          });
    }
  }

  private static int pair(byte[] bytes, int end) {
    return (bytes[end - 1] & 0xFF) << 8 | bytes[end] & 0xFF;
  }

  /** Whether the signature needs anchors that this search looks for. */
  boolean concerns(InternalSignature signature) {
    return required.containsKey(signature);
  }

  /** Whether all the anchors that the signature needs are among those found in a file. */
  boolean isSatisfied(InternalSignature signature, BitSet found) {
    return Arrays.stream(required.get(signature)).allMatch(found::get);
  }

  /** The indexes of the anchors that the file holds. */
  BitSet find(Path path, int blockSize) throws IOException {
    BitSet found = new BitSet(anchors.size());
    // What is left of a block is searched again with the next one: an anchor may span both
    int overlap = longest - 1;
    byte[] buffer = new byte[(int) Math.min(blockSize, Files.size(path)) + overlap];
    int kept = 0;
    try (InputStream is = Files.newInputStream(path)) {
      int read;
      while ((read = is.readNBytes(buffer, kept, buffer.length - kept)) > 0) {
        int end = kept + read;
        search(buffer, end, found);
        if (found.cardinality() == anchors.size()) {
          break;
        }
        kept = Math.min(overlap, end);
        System.arraycopy(buffer, end - kept, buffer, 0, kept);
      }
    }
    return found;
  }

  private void search(byte[] buffer, int end, BitSet found) {
    int last = shortest - 1;
    while (last < end) {
      int pair = pair(buffer, last);
      int shift = shifts[pair];
      if (shift == 0) {
        int start = last - shortest + 1;
        for (int index : candidates.get(pair)) {
          byte[] anchor = anchors.get(index);
          int stop = start + anchor.length;
          if (stop <= end && Arrays.equals(buffer, start, stop, anchor, 0, anchor.length)) {
            found.set(index);
          }
        }
        shift = 1;
      }
      last += shift;
    }
  }
}
