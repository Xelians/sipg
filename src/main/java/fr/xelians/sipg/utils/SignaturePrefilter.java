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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.byteseek.matcher.sequence.SequenceMatcher;
import uk.gov.nationalarchives.droid.core.signature.ByteReader;
import uk.gov.nationalarchives.droid.core.signature.droid6.ByteSequence;
import uk.gov.nationalarchives.droid.core.signature.droid6.InternalSignature;
import uk.gov.nationalarchives.droid.core.signature.droid6.SubSequence;

/**
 * Rules out the DROID signatures that cannot match a file, so that DROID does not read the whole
 * file for each of them.
 *
 * <p>Some signatures look for bytes that may be anywhere in the file, such as the metadata that
 * tell a PDF/A from a PDF. DROID tries the signatures one after the other, each one reading the
 * file again. The prefilter reads it once and looks for the anchors of all these signatures
 * together: the anchor is the literal part of a sequence, without which it does not match. A
 * signature whose anchor is missing is ruled out, and DROID alone decides for the others: the
 * format found is the same.
 *
 * <p>A short anchor is looked for alone, which costs the same as DROID, but once for all the
 * signatures that need it: about twenty for the "bext" of a broadcast wave. It is only worth it
 * when all the signatures are tried, since those of an extension seldom share one.
 *
 * <p>An instance is immutable and may be shared between threads. A {@link Scan} is not.
 */
final class SignaturePrefilter {

  // A short anchor, such as the "moov" of a MP4, makes the search slower than that of DROID
  private static final int MIN_ANCHOR_LENGTH = 8;

  // Below, an anchor is found in nearly any file
  private static final int MIN_SHORT_ANCHOR_LENGTH = 4;

  // Reading the file once for a single signature is what DROID does already
  private static final int MIN_SIGNATURES = 2;

  private static final int BLOCK_SIZE = 1024 * 1024;

  private static final int PAIRS = 1 << 16;

  private static final String START_OF_FILE = "BOFoffset";

  private final List<InternalSignature> signatures;

  // The distinct anchors, and the indexes of those each signature needs
  private final List<byte[]> anchors = new ArrayList<>();
  private final Map<InternalSignature, BitSet> required = new IdentityHashMap<>();

  // The short anchors shared by several signatures, and those each signature needs
  private final List<byte[]> shortAnchors = new ArrayList<>();
  private final Map<InternalSignature, BitSet> requiredShort = new IdentityHashMap<>();

  // Wu-Manber search on pairs of bytes: how far to move when the window of the length of the
  // shortest anchor ends with a pair, and the anchors to compare when it does not move
  private int shortest;
  private int longest;
  private byte[] shifts = {};
  private final Map<Integer, List<Integer>> candidates = new HashMap<>();

  SignaturePrefilter(List<InternalSignature> signatures) {
    this.signatures = signatures;
    Map<ByteBuffer, Integer> indexes = new HashMap<>();
    for (InternalSignature signature : signatures) {
      BitSet needed = new BitSet();
      for (SubSequence sequence : wholeFileSequences(signature)) {
        byte[] anchor = anchor(sequence);
        if (anchor.length >= MIN_ANCHOR_LENGTH) {
          Integer known = indexes.putIfAbsent(ByteBuffer.wrap(anchor), anchors.size());
          if (known == null) {
            needed.set(anchors.size());
            anchors.add(anchor);
          } else {
            needed.set(known);
          }
        }
      }
      if (!needed.isEmpty()) {
        required.put(signature, needed);
      }
    }
    if (required.size() < MIN_SIGNATURES) {
      required.clear();
    } else {
      prepareSearch();
    }
  }

  /** A prefilter that also looks for the short anchors, for when all the signatures are tried. */
  static SignaturePrefilter withShortAnchors(List<InternalSignature> signatures) {
    SignaturePrefilter prefilter = new SignaturePrefilter(signatures);
    prefilter.indexShortAnchors();
    return prefilter;
  }

  private void indexShortAnchors() {
    Map<ByteBuffer, List<InternalSignature>> users = new LinkedHashMap<>();
    for (InternalSignature signature : signatures) {
      wholeFileSequences(signature).stream()
          .map(SignaturePrefilter::anchor)
          .filter(anchor -> anchor.length >= MIN_SHORT_ANCHOR_LENGTH)
          .filter(anchor -> anchor.length < MIN_ANCHOR_LENGTH)
          .map(ByteBuffer::wrap)
          .distinct()
          .forEach(anchor -> users.computeIfAbsent(anchor, k -> new ArrayList<>()).add(signature));
    }
    users.forEach(
        (anchor, sharing) -> {
          if (sharing.size() >= MIN_SIGNATURES) {
            for (InternalSignature signature : sharing) {
              requiredShort.computeIfAbsent(signature, k -> new BitSet()).set(shortAnchors.size());
            }
            shortAnchors.add(anchor.array());
          }
        });
  }

  /** The sequences of the signature that DROID looks for up to the other end of the file. */
  private static List<SubSequence> wholeFileSequences(InternalSignature signature) {
    List<SubSequence> sequences = new ArrayList<>();
    for (ByteSequence sequence : signature.getByteSequences()) {
      List<SubSequence> parts = sequence.getSubSequences();
      // Only the part next to the start, or to the end, of the file has a bounded position
      int from = sequence.isAnchoredToBOF() ? 1 : 0;
      int to = parts.size() - (sequence.isAnchoredToEOF() ? 1 : 0);
      if (from < to) {
        sequences.addAll(parts.subList(from, to));
      }
    }
    return sequences;
  }

  /** The longest run of plain bytes of the anchor, which may also hold sets of bytes. */
  private static byte[] anchor(SubSequence sequence) {
    SequenceMatcher matcher = sequence.getAnchorMatcher();
    byte[] best = {};
    if (matcher != null) {
      ByteArrayOutputStream run = new ByteArrayOutputStream();
      for (int i = 0; i < matcher.length(); i++) {
        byte[] accepted = matcher.getMatcherForPosition(i).getMatchingBytes();
        if (accepted.length == 1) {
          run.write(accepted[0]);
        } else {
          run.reset();
        }
        if (run.size() > best.length) {
          best = run.toByteArray();
        }
      }
    }
    return best;
  }

  private void prepareSearch() {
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
      candidates.computeIfAbsent(pair(anchor, shortest - 1), key -> new ArrayList<>()).add(index);
    }
  }

  private static int pair(byte[] bytes, int end) {
    return (bytes[end - 1] & 0xFF) << 8 | bytes[end] & 0xFF;
  }

  /** The prefilter applied to a file. */
  Scan scan(Path path) {
    return scan(path, BLOCK_SIZE);
  }

  /** Visible for tests: small blocks exercise the anchors that span two of them. */
  Scan scan(Path path, int blockSize) {
    return new Scan(path, blockSize);
  }

  /**
   * The signatures ruled out for a file. The file is read at the first signature that needs it, and
   * only until its anchors are found: a signature that needs others resumes the search.
   */
  final class Scan {

    private final Path path;
    private final int blockSize;
    private final BitSet found = new BitSet();
    private final BitSet searchedShort = new BitSet();
    private final BitSet foundShort = new BitSet();
    private long position;
    private boolean finished;

    private Scan(Path path, int blockSize) {
      this.path = path;
      this.blockSize = blockSize;
    }

    /** The signatures to try on the file, in the order of DROID. */
    List<InternalSignature> signatures() {
      return signatures;
    }

    /** Whether the signature cannot match the file. When false, it is up to DROID. */
    boolean excludes(InternalSignature signature, ByteReader<?> file) throws IOException {
      BitSet needed = required.get(signature);
      BitSet neededShort = requiredShort.get(signature);
      if (needed == null && neededShort == null) {
        return false;
      }
      // Most signatures already fail on the start or the end of the file, which costs nothing
      if (!matchesEnds(signature, file)) {
        return true;
      }
      if (needed != null) {
        if (!finished && !holds(needed)) {
          findAnchors(needed);
        }
        if (!holds(needed)) {
          return true;
        }
      }
      return neededShort != null && !holdsShort(neededShort);
    }

    private boolean holdsShort(BitSet needed) throws IOException {
      for (int i = needed.nextSetBit(0); i >= 0; i = needed.nextSetBit(i + 1)) {
        if (!searchedShort.get(i)) {
          searchedShort.set(i);
          foundShort.set(i, contains(shortAnchors.get(i)));
        }
        if (!foundShort.get(i)) {
          return false;
        }
      }
      return true;
    }

    /** Horspool search of an anchor in the file. */
    private boolean contains(byte[] anchor) throws IOException {
      int last = anchor.length - 1;
      int[] moves = new int[256];
      Arrays.fill(moves, anchor.length);
      for (int i = 0; i < last; i++) {
        moves[anchor[i] & 0xFF] = last - i;
      }
      byte[] buffer = new byte[(int) Math.min(blockSize, Files.size(path)) + last];
      int kept = 0;
      try (InputStream is = Files.newInputStream(path)) {
        for (int read = is.readNBytes(buffer, kept, buffer.length - kept);
            read > 0;
            read = is.readNBytes(buffer, kept, buffer.length - kept)) {
          int end = kept + read;
          for (int i = last; i < end; i += moves[buffer[i] & 0xFF]) {
            if (buffer[i] == anchor[last] && Arrays.equals(buffer, i - last, i, anchor, 0, last)) {
              return true;
            }
          }
          // An anchor may span two blocks
          kept = Math.min(last, end);
          System.arraycopy(buffer, end - kept, buffer, 0, kept);
        }
      }
      return false;
    }

    private boolean holds(BitSet needed) {
      return needed.stream().allMatch(found::get);
    }

    private boolean matchesEnds(InternalSignature signature, ByteReader<?> file) {
      for (ByteSequence sequence : signature.getByteSequences()) {
        if (!matchesEnd(sequence, file)) {
          return false;
        }
      }
      return true;
    }

    private boolean matchesEnd(ByteSequence sequence, ByteReader<?> file) {
      if (!sequence.isAnchoredToBOF() && !sequence.isAnchoredToEOF()) {
        return true;
      }
      if (sequence.getNumberOfSubSequences() == 1) {
        return sequence.matches(file, DroidUtils.MAX_BYTES_TO_SCAN);
      }
      // The first part is at the start of the file, unless the file itself tells where to look
      return !START_OF_FILE.equals(sequence.getReference())
          || sequence
              .getSubSequences()
              .getFirst()
              .findSequenceFromPosition(0, file, DroidUtils.MAX_BYTES_TO_SCAN, true, false);
    }

    private void findAnchors(BitSet needed) throws IOException {
      // What is left of a block is searched again with the next one: an anchor may span both
      int overlap = longest - 1;
      byte[] buffer = new byte[(int) Math.min(blockSize, Files.size(path)) + overlap];
      int kept = 0;
      try (InputStream is = Files.newInputStream(path)) {
        is.skipNBytes(position);
        while (!holds(needed)) {
          int read = is.readNBytes(buffer, kept, buffer.length - kept);
          if (read == 0) {
            finished = true;
            return;
          }
          int end = kept + read;
          search(buffer, end);
          kept = Math.min(overlap, end);
          System.arraycopy(buffer, end - kept, buffer, 0, kept);
          position += end - kept;
        }
      }
    }

    private void search(byte[] buffer, int end) {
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
}
