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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.xelians.sipg.TestInit;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import uk.gov.nationalarchives.droid.core.BinarySignatureIdentifier;
import uk.gov.nationalarchives.droid.core.interfaces.IdentificationResult;
import uk.gov.nationalarchives.droid.core.interfaces.IdentificationResultCollection;
import uk.gov.nationalarchives.droid.core.interfaces.RequestIdentifier;
import uk.gov.nationalarchives.droid.core.interfaces.resource.FileSystemIdentificationRequest;
import uk.gov.nationalarchives.droid.core.interfaces.resource.RequestMetaData;

/**
 * A file matches its own format and the generic ones: the format found must be the one that PRONOM
 * gives priority to, with or without the extension of the file.
 *
 * @author Emmanuel Deviller
 */
@ExtendWith(TestInit.class)
class FormatPriorityTest {

  // The generic formats whose specific one comes from the container signatures
  private static final List<String> CONTAINERS = List.of("fmt/111", "fmt/189", "x-fmt/263");

  private static BinarySignatureIdentifier droid;

  @TempDir private Path tmpDir;

  @BeforeAll
  static void loadSignatures(@TempDir Path dir) throws IOException {
    Path path = dir.resolve("signatures.xml");
    try (InputStream is = SipUtils.resourceAsStream(DroidUtils.DEFAULT_SIGNATURE_FILE)) {
      Files.copy(is, path);
    }
    droid = DroidUtils.initDroidSignatures(path);
  }

  /** Test a photo with Exif metadata is not a raw JPEG (fmt/41). */
  @Test
  void testExifJpeg() throws IOException {
    assertFormat("x-fmt/391", exifJpeg(), "jpg");
  }

  /** Test a PCM sound is not a generic WAV (fmt/6). */
  @Test
  void testPcmWav() throws IOException {
    assertFormat("fmt/141", pcmWav(), "wav");
  }

  /** Test an image with geographic keys is not a generic TIFF (fmt/353). */
  @Test
  void testGeoTiff() throws IOException {
    assertFormat("fmt/155", geoTiff(), "tif");
  }

  /** Test the priority applies to a format of another extension: a schema is not a mere xml. */
  @Test
  void testFormatOfAnotherExtension() throws IOException {
    String schema =
        "<?xml version=\"1.0\"?>"
            + "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"></xs:schema>";
    Path path = Files.writeString(tmpDir.resolve("schema.xml"), schema);
    assertFormat("x-fmt/280", path, "xml");
  }

  /** Test a file without a more specific format keeps its generic one. */
  @Test
  void testGenericFormatIsKept() throws IOException {
    Path path = Files.writeString(tmpDir.resolve("doc.xml"), "<?xml version=\"1.0\"?><doc/>");
    assertFormat("fmt/101", path, "xml");
  }

  /** Test a docx gets its specific format when it is named as a zip. */
  @Test
  void testContainerNamedAsZip() throws IOException {
    Path docx = Path.of(TestInit.TEST_RESOURCES, "enveloppe.docx");
    assertFormat("fmt/412", Files.copy(docx, tmpDir.resolve("enveloppe.zip")), "zip");
  }

  /** Test the format found with the extension is one of those DROID finds with its own rules. */
  @Test
  void testSameFormatAsDroid() throws IOException {
    List<Path> paths = new ArrayList<>(List.of(exifJpeg(), pcmWav(), geoTiff()));
    try (Stream<Path> files = Files.walk(Path.of(TestInit.TEST_RESOURCES))) {
      files.filter(Files::isRegularFile).forEach(paths::add);
    }
    int compared = 0;
    for (Path path : paths) {
      List<String> expected = droidFormats(path);
      if (!expected.isEmpty() && expected.stream().noneMatch(CONTAINERS::contains)) {
        String name = path.getFileName().toString();
        String extension = name.substring(name.lastIndexOf('.') + 1);
        List<String> found = formats(path, extension);
        assertTrue(expected.containsAll(found), path + " " + found + " " + expected);
        assertEquals(expected, formats(path, null), path.toString());
        compared++;
      }
    }
    assertTrue(compared > 20, "Files: " + compared);
  }

  private static void assertFormat(String puid, Path path, String extension) {
    assertEquals(List.of(puid), formats(path, extension));
    assertEquals(List.of(puid), formats(path, null));
  }

  private static List<String> formats(Path path, String extension) {
    return DroidUtils.matchBinarySignatures(path, extension, false).stream()
        .map(IdentificationResult::getPuid)
        .toList();
  }

  /** What DROID alone finds: every signature, then its own removal of the generic formats. */
  private static List<String> droidFormats(Path path) throws IOException {
    try (FileSystemIdentificationRequest request =
        new FileSystemIdentificationRequest(
            new RequestMetaData(Files.size(path), 0L, path.getFileName().toString()),
            new RequestIdentifier(path.toUri()))) {
      request.open(path);
      IdentificationResultCollection results = droid.matchBinarySignatures(request);
      droid.removeLowerPriorityHits(results);
      return results.getResults().stream().map(IdentificationResult::getPuid).toList();
    }
  }

  /** The JPEG of the test resources with an Exif 2.2 block in place of its JFIF one. */
  private Path exifJpeg() throws IOException {
    byte[] jpeg = Files.readAllBytes(Path.of(TestInit.TEST_RESOURCES, "100k.jpg"));
    ByteBuffer exif = ByteBuffer.allocate(256);
    exif.put("Exif\0\0MM\0*".getBytes());
    exif.putInt(8).putShort((short) 1); // The first directory only points to the Exif one
    exif.putShort((short) 0x8769).putShort((short) 4).putInt(1).putInt(26).putInt(0);
    exif.putShort((short) 1); // ExifVersion
    exif.putShort((short) 0x9000).putShort((short) 7).putInt(4).put("0220".getBytes()).putInt(0);
    byte[] block = Arrays.copyOf(exif.array(), exif.position());

    int jfifEnd = 4 + ByteBuffer.wrap(jpeg).getShort(4);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1});
    out.write(ByteBuffer.allocate(2).putShort((short) (block.length + 2)).array());
    out.write(block);
    out.write(jpeg, jfifEnd, jpeg.length - jfifEnd);
    return Files.write(tmpDir.resolve("photo.jpg"), out.toByteArray());
  }

  private Path pcmWav() throws IOException {
    AudioFormat format = new AudioFormat(8000, 16, 1, true, false);
    Path path = tmpDir.resolve("sound.wav");
    AudioSystem.write(
        new AudioInputStream(new ByteArrayInputStream(new byte[16_000]), format, 8000),
        AudioFileFormat.Type.WAVE,
        path.toFile());
    return path;
  }

  /** The header of a TIFF whose directory holds the GeoKeyDirectory tag. */
  private Path geoTiff() throws IOException {
    ByteBuffer tiff = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
    tiff.put("II*\0".getBytes()).putInt(16).putLong(0).putShort((short) 2);
    tiff.putShort((short) 0x0100).putShort((short) 3).putInt(1).putInt(1); // ImageWidth
    tiff.putShort((short) 34735).putShort((short) 3).putInt(4).putInt(46); // GeoKeyDirectory
    return Files.write(tmpDir.resolve("map.tif"), tiff.array());
  }
}
