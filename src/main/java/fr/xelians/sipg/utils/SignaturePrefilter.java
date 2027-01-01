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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.byteseek.matcher.sequence.SequenceMatcher;
import org.jspecify.annotations.Nullable;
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
 * <p>An instance is immutable and may be shared between threads. A {@link Scan} is not.
 */
final class SignaturePrefilter {

  // The longer the shortest anchor, the faster the search: the short ones, such as the "bext" of a
  // Broadcast WAVE, have their own. Below, the search is slower than that of DROID
  private static final int LONG_ANCHOR = 8;
  private static final int SHORT_ANCHOR = 4;

  private static final int BLOCK_SIZE = 1024 * 1024;

  private final AnchorSearch longAnchors;
  private final AnchorSearch shortAnchors;

  SignaturePrefilter(List<InternalSignature> signatures) {
    Map<InternalSignature, List<byte[]>> longOnes = new IdentityHashMap<>();
    Map<InternalSignature, List<byte[]>> shortOnes = new IdentityHashMap<>();
    for (InternalSignature signature : signatures) {
      for (SubSequence sequence : wholeFileSequences(signature)) {
        byte[] anchor = anchor(sequence);
        if (anchor.length >= SHORT_ANCHOR) {
          Map<InternalSignature, List<byte[]>> target =
              anchor.length >= LONG_ANCHOR ? longOnes : shortOnes;
          target.computeIfAbsent(signature, key -> new ArrayList<>()).add(anchor);
        }
      }
    }
    longAnchors = new AnchorSearch(longOnes);
    shortAnchors = new AnchorSearch(shortOnes);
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

  /** The prefilter applied to a file. */
  Scan scan(Path path) {
    return new Scan(path, BLOCK_SIZE);
  }

  /** Same as above, reading blocks of that size. */
  Scan scan(Path path, int blockSize) {
    return new Scan(path, blockSize);
  }

  /** The signatures ruled out for a file, which is read at the first signature that needs it. */
  final class Scan {

    private final Path path;
    private final int blockSize;
    private @Nullable BitSet longFound;
    private @Nullable BitSet shortFound;
    private boolean shortSkipped;

    private Scan(Path path, int blockSize) {
      this.path = path;
      this.blockSize = blockSize;
    }

    /** Whether the signature cannot match the file. When false, it is up to DROID. */
    boolean excludes(InternalSignature signature, ByteReader<?> file) throws IOException {
      boolean needsLong = longAnchors.concerns(signature);
      boolean needsShort = shortAnchors.concerns(signature);
      if (!needsLong && !needsShort) {
        return false;
      }
      // Most signatures already fail on the start or the end of the file, which costs nothing
      if (!matchesEnds(signature, file)) {
        return true;
      }
      if (needsLong) {
        if (longFound == null) {
          longFound = longAnchors.find(path, blockSize);
        }
        if (!longAnchors.isSatisfied(signature, longFound)) {
          return true;
        }
      }
      return needsShort && !holdsShortAnchors(signature);
    }

    private boolean holdsShortAnchors(InternalSignature signature) throws IOException {
      if (shortFound == null) {
        // This search costs as much as a read by DROID, and the first signature often matches, such
        // as that of a MP4: it is left to DROID
        if (!shortSkipped) {
          shortSkipped = true;
          return true;
        }
        shortFound = shortAnchors.find(path, blockSize);
      }
      return shortAnchors.isSatisfied(signature, shortFound);
    }

    private boolean matchesEnds(InternalSignature signature, ByteReader<?> file) {
      for (ByteSequence sequence : signature.getByteSequences()) {
        boolean bounded =
            (sequence.isAnchoredToBOF() || sequence.isAnchoredToEOF())
                && sequence.getNumberOfSubSequences() == 1;
        if (bounded && !sequence.matches(file, DroidUtils.MAX_BYTES_TO_SCAN)) {
          return false;
        }
      }
      return true;
    }
  }
}
