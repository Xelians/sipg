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

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.xelians.sipg.TestInit;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import org.apache.commons.io.FilenameUtils;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import uk.gov.nationalarchives.droid.core.BinarySignatureIdentifier;
import uk.gov.nationalarchives.droid.core.IdentificationRequestByteReaderAdapter;
import uk.gov.nationalarchives.droid.core.interfaces.IdentificationResult;
import uk.gov.nationalarchives.droid.core.interfaces.RequestIdentifier;
import uk.gov.nationalarchives.droid.core.interfaces.resource.FileSystemIdentificationRequest;
import uk.gov.nationalarchives.droid.core.interfaces.resource.RequestMetaData;
import uk.gov.nationalarchives.droid.core.signature.ByteReader;
import uk.gov.nationalarchives.droid.core.signature.droid6.InternalSignature;

/**
 * The prefilter must never rule out a signature that DROID alone matches.
 *
 * @author Emmanuel Deviller
 */
@ExtendWith(TestInit.class)
class SignaturePrefilterTest {

  private static final String PDF_END = "\n%%EOF\n";
  private static final String PDFX4_MARKER =
      "<pdfxid:GTS_PDFXVersion>PDF/X-4</pdfxid:GTS_PDFXVersion>";

  // Large enough for a read of the file to take several blocks
  private static final int PADDING = 1_500_000;

  private static List<InternalSignature> signatures;
  private static SignaturePrefilter prefilter;

  @TempDir private Path tmpDir;

  @BeforeAll
  static void loadSignatures(@TempDir Path dir) throws IOException {
    Path path = dir.resolve("signatures.xml");
    try (InputStream is = SipUtils.resourceAsStream(DroidUtils.DEFAULT_SIGNATURE_FILE)) {
      Files.copy(is, path);
    }
    signatures = DroidUtils.initDroidSignatures(path).getSigFile().getSignatures();
    prefilter = new SignaturePrefilter(signatures);
  }

  /** Test the signatures ruled out never match, for every signature and every test file. */
  @Test
  void testExcludedSignaturesDoNotMatch() throws IOException {
    List<Path> paths = new ArrayList<>(generateFiles());
    try (Stream<Path> files = Files.walk(Path.of(TestInit.TEST_RESOURCES))) {
      files.filter(Files::isRegularFile).forEach(paths::add);
    }
    int excluded = 0;
    for (Path path : paths) {
      excluded += checkExcluded(path).size();
    }
    assertTrue(paths.size() > 30, "Files: " + paths.size());
    assertTrue(excluded > 1000, "Excluded: " + excluded);
  }

  /** Test the format found on real files, most of which need bytes from anywhere in the file. */
  @Test
  void testRealFiles() {
    Map<String, String> formats =
        Map.of(
            "pdfa1b.pdf", "fmt/354",
            "pdfa2b.pdf", "fmt/477",
            "pdfa3b.pdf", "fmt/480",
            "text.doc", "fmt/40",
            "sheet.xls", "fmt/61",
            "text.rtf", "fmt/45");
    formats.forEach(
        (name, puid) -> assertFormat(puid, Path.of(TestInit.TEST_RESOURCES, "droid", name)));
  }

  /** Test a marker is found wherever it is in the file. */
  @Test
  void testMarkerPosition() throws IOException {
    for (int position : new int[] {0, 1_000_000, 1_048_500, 1_048_576, PADDING}) {
      assertFormat("fmt/488", write("x4.pdf", "%PDF-1.6\n", position, PDFX4_MARKER, PDF_END));
      assertFormat("fmt/199", write("video.mp4", "\0\0\0\040ftypisom", position, "moov", ""));
    }
  }

  /** Test formats whose signature starts at the beginning of the file and goes on anywhere. */
  @Test
  void testMarkerAfterStart() throws IOException {
    String gap = "\0".repeat(40);
    String makerNote = "|\u0092" + gap + "Nikon\0\2\0\0\0II*\0\10\0\0\0" + gap;
    String thumbnail =
        "\0\u00fe\0\4\0\1\0\0\0\0\0\0" + "\0".repeat(36) + "\0\3\1\3\0\1\0\0\0\1\0\0";
    assertFormat("fmt/202", write("photo.nef", "II*\0", 9, makerNote + thumbnail, ""));

    String header = "  0\nSECTION\n  2\nHEADER\n";
    String version = "\n  9\n$ACADVER\n  1\nAC1027\n  0\nENDSEC\n";
    assertFormat("fmt/532", write("drawing.dxf", header, PADDING, version, "\n  0\nEOF\n"));
  }

  /** Test a pdf without any marker: the signatures of its profiles are ruled out. */
  @Test
  void testPlainPdfExcludesProfiles() throws IOException {
    Path path = write("plain.pdf", "%PDF-1.4\n", 0, "", PDF_END);
    assertFormat("fmt/18", path);
    List<String> excluded = new ArrayList<>();
    for (InternalSignature signature : checkExcluded(path)) {
      if (signature.getNumFileFormats() > 0) {
        excluded.add(signature.getFileFormat(0).getPUID());
      }
    }
    assertTrue(excluded.containsAll(List.of("fmt/95", "fmt/354", "fmt/477", "fmt/488")));
    assertFalse(excluded.contains("fmt/18"));
  }

  /** Test an anchor is found across two blocks, whatever the size of the blocks. */
  @Test
  void testAnchorAcrossBlocks() throws IOException {
    byte[] pdf = ("%PDF-1.6\n" + " ".repeat(100) + PDFX4_MARKER + PDF_END).getBytes(ISO_8859_1);
    Path path = Files.write(tmpDir.resolve("blocks.pdf"), pdf);
    InternalSignature x4 = signature("fmt/488");
    try (FileSystemIdentificationRequest request = open(path)) {
      ByteReader<?> reader = new IdentificationRequestByteReaderAdapter<>(request);
      assertTrue(x4.matches(reader, -1));
      for (int blockSize = 1; blockSize <= pdf.length + 1; blockSize++) {
        assertFalse(prefilter.scan(path, blockSize).excludes(x4, reader), "Block " + blockSize);
      }
    }
  }

  /** Test a single signature is left to DROID, which reads the file once. */
  @Test
  void testSingleSignatureIsNotFiltered() throws IOException {
    Path path = write("plain.pdf", "%PDF-1.4\n", 0, "", PDF_END);
    InternalSignature x4 = signature("fmt/488");
    assertFalse(new SignaturePrefilter(List.of(x4)).scan(path).excludes(x4, null));
  }

  /** Test the search resumed for other anchors finds those left, and only reads what it needs. */
  @Test
  void testResumedSearch() throws IOException {
    String pdfa = "http://www.aiim.org/pdfa/ns/id/ pdfaid:conformance='B'";
    byte[] pdf =
        ("%PDF-1.6\n" + pdfa + " ".repeat(100) + PDFX4_MARKER + PDF_END).getBytes(ISO_8859_1);
    Path path = Files.write(tmpDir.resolve("resumed.pdf"), pdf);
    InternalSignature a1 = signature("fmt/95");
    InternalSignature x4 = signature("fmt/488");
    try (FileSystemIdentificationRequest request = open(path)) {
      ByteReader<?> reader = new IdentificationRequestByteReaderAdapter<>(request);
      for (int blockSize = 1; blockSize <= pdf.length + 1; blockSize++) {
        SignaturePrefilter.Scan scan = prefilter.scan(path, blockSize);
        assertFalse(scan.excludes(a1, reader), "Block " + blockSize);
        assertFalse(scan.excludes(x4, reader), "Block " + blockSize);
      }
      SignaturePrefilter.Scan scan = prefilter.scan(path, 1);
      assertFalse(scan.excludes(a1, reader));
      Files.delete(path);
      assertFalse(scan.excludes(a1, reader));
    }
  }

  /** Test the formats found without the help of the extension are those of DROID alone. */
  @Test
  void testUnknownExtensionFindsSameFormats(@TempDir Path dir) throws IOException {
    Path signaturePath = dir.resolve("signatures.xml");
    try (InputStream is = SipUtils.resourceAsStream(DroidUtils.DEFAULT_SIGNATURE_FILE)) {
      Files.copy(is, signaturePath);
    }
    BinarySignatureIdentifier droid = DroidUtils.initDroidSignatures(signaturePath);

    List<Path> paths = new ArrayList<>(generateFiles());
    paths.add(broadcastWave("bext.wav", "bext" + "\0".repeat(350) + "\0\0"));
    paths.add(broadcastWave("nobext.wav", ""));
    try (Stream<Path> files = Files.walk(Path.of(TestInit.TEST_RESOURCES))) {
      files.filter(Files::isRegularFile).forEach(paths::add);
    }
    int identified = 0;
    for (Path path : paths) {
      List<String> expected =
          toStrings(DroidUtils.matchBinarySignatures(path, "unknown", droid, false));
      assertEquals(
          expected, toStrings(DroidUtils.matchBinarySignatures(path, "unknown", false)), "" + path);
      identified += expected.isEmpty() ? 0 : 1;
    }
    assertTrue(identified > 20, "Identified: " + identified);
  }

  /** Test a short anchor is found across two blocks, and looked for once. */
  @Test
  void testShortAnchor() throws IOException {
    SignaturePrefilter all = SignaturePrefilter.withShortAnchors(signatures);
    Path with = broadcastWave("bext.wav", "bext" + "\0".repeat(350) + "\0\0");
    Path without = broadcastWave("nobext.wav", "");
    InternalSignature wave = signature("fmt/1");
    try (FileSystemIdentificationRequest request = open(with)) {
      ByteReader<?> reader = new IdentificationRequestByteReaderAdapter<>(request);
      assertTrue(wave.matches(reader, -1));
      for (int blockSize : new int[] {1, 2, 3, 5, 1000, PADDING}) {
        assertFalse(all.scan(with, blockSize).excludes(wave, reader), "Block " + blockSize);
      }
    }
    try (FileSystemIdentificationRequest request = open(without)) {
      ByteReader<?> reader = new IdentificationRequestByteReaderAdapter<>(request);
      SignaturePrefilter.Scan scan = all.scan(without);
      assertTrue(scan.excludes(wave, reader));
      Files.delete(without);
      assertTrue(scan.excludes(wave, reader));
    }
  }

  private Path broadcastWave(String name, String chunk) throws IOException {
    byte[] bytes = new byte[PADDING];
    Path path = tmpDir.resolve(name);
    try (OutputStream os = Files.newOutputStream(path)) {
      os.write("RIFF\0\0\0\0WAVE".getBytes(ISO_8859_1));
      os.write(bytes, 0, 4_000);
      os.write(chunk.getBytes(ISO_8859_1));
      os.write(bytes);
    }
    return path;
  }

  private static List<String> toStrings(List<IdentificationResult> results) {
    return results.stream()
        .map(r -> String.join("|", r.getPuid(), r.getName(), r.getVersion(), r.getMimeType()))
        .toList();
  }

  /** The signatures ruled out for the file, once checked that DROID does not match them. */
  private List<InternalSignature> checkExcluded(Path path) throws IOException {
    List<InternalSignature> excluded = new ArrayList<>();
    try (FileSystemIdentificationRequest request = open(path)) {
      ByteReader<?> reader = new IdentificationRequestByteReaderAdapter<>(request);
      SignaturePrefilter.Scan scan = prefilter.scan(path);
      for (InternalSignature signature : signatures) {
        if (scan.excludes(signature, reader)) {
          assertFalse(signature.matches(reader, -1), path + " " + signature.getID());
          excluded.add(signature);
        }
      }
    }
    return excluded;
  }

  private static InternalSignature signature(String puid) {
    return signatures.stream()
        .filter(s -> s.getNumFileFormats() > 0 && puid.equals(s.getFileFormat(0).getPUID()))
        .findFirst()
        .orElseThrow();
  }

  private static void assertFormat(String puid, Path path) {
    String extension = FilenameUtils.getExtension(path.toString());
    List<IdentificationResult> results = DroidUtils.matchBinarySignatures(path, extension, false);
    assertEquals(puid, results.getFirst().getPuid());
  }

  private static FileSystemIdentificationRequest open(Path path) throws IOException {
    FileSystemIdentificationRequest request =
        new FileSystemIdentificationRequest(
            new RequestMetaData(Files.size(path), 0L, path.getFileName().toString()),
            new RequestIdentifier(path.toUri()));
    request.open(path);
    return request;
  }

  // One file for each family of formats told by bytes that may be anywhere
  private List<Path> generateFiles() throws IOException {
    String pdfa = "http://www.aiim.org/pdfa/ns/id/ pdfaid:part='1' pdfaid:conformance='A'";
    return List.of(
        write("a.pdf", "%PDF-1.4\n", PADDING, pdfa, PDF_END),
        write("x.pdf", "%PDF-1.3\n", 700_000, "(GTS_PDFX)(PDF/X-1:2001)", PDF_END),
        write("plain17.pdf", "%PDF-1.7\n", 0, "", PDF_END),
        write("end.mp4", "\0\0\0\040ftypisom", PADDING, "moov", ""),
        write("image.eps", "%!PS-Adobe-3.0 EPSF-3.0\n", 100, "%%BoundingBox: 0 0 1 1", "%%EOF"),
        write("video.wmv", "0&\u00b2u\u008ef\u00cf\u0011\u00a6\u00d9\0\u00aa\0b\u00cel", 9, "", ""),
        write(
            "drawing.dxf",
            "0\r\nSECTION\r\n2\r\nHEADER\r\n9\r\n$ACADVER\r\n1\r\nAC1015",
            0,
            "",
            ""),
        wav(),
        ole2("old.doc", "WordDocument", "Microsoft Word 97"),
        ole2("old.ppt", "PowerPoint Document", "Microsoft PowerPoint"),
        ole2("old.msg", "__properties_version1.0", "IPM.Note recipient"));
  }

  /** Random bytes with a start, a marker at a position and an end. */
  private Path write(String name, String start, int position, String marker, String end)
      throws IOException {
    byte[] bytes = new byte[PADDING];
    new Random(7).nextBytes(bytes);
    Path path = tmpDir.resolve(name);
    try (OutputStream os = Files.newOutputStream(path)) {
      os.write(start.getBytes(ISO_8859_1));
      os.write(bytes, 0, position);
      os.write(marker.getBytes(ISO_8859_1));
      os.write(bytes, position, bytes.length - position);
      os.write(end.getBytes(ISO_8859_1));
    }
    return path;
  }

  private Path wav() throws IOException {
    AudioFormat format = new AudioFormat(8000, 16, 1, true, false);
    byte[] silence = new byte[PADDING];
    Path path = tmpDir.resolve("sound.wav");
    AudioSystem.write(
        new AudioInputStream(new ByteArrayInputStream(silence), format, PADDING / 2),
        AudioFileFormat.Type.WAVE,
        path.toFile());
    return path;
  }

  private Path ole2(String name, String entry, String text) throws IOException {
    ByteArrayOutputStream content = new ByteArrayOutputStream();
    content.write(new byte[PADDING]);
    content.write(text.getBytes(ISO_8859_1));
    content.write(text.getBytes(UTF_16LE));
    Path path = tmpDir.resolve(name);
    try (POIFSFileSystem fs = new POIFSFileSystem();
        OutputStream os = Files.newOutputStream(path)) {
      fs.createDocument(new ByteArrayInputStream(content.toByteArray()), entry);
      fs.writeFilesystem(os);
    }
    return path;
  }
}
