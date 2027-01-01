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
package fr.xelians.sipg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.xelians.sipg.utils.SipException;
import java.io.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import org.apache.commons.io.IOUtils;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessRead;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The type Test utils.
 *
 * @author Emmanuel Deviller
 */
public class TestUtils {

  /** The constant TEST. */
  public static final String TEST = "**************** Testing {}";

  /** The constant FAIL. */
  public static final String FAIL = "Fail to complete ";

  private static final Logger LOGGER = LoggerFactory.getLogger(TestUtils.class);

  private static final byte[] img100k = loadImage("100k.jpg");

  private TestUtils() {}

  /**
   * Create pdf.
   *
   * @param message the message
   * @param path the path
   */
  public static void createPdf(String message, Path path) {
    createPdf(message, path, false);
  }

  public static void createPdfWithImage(String message, Path path) {
    createPdf(message, path, true);
  }

  private static void createPdf(String message, Path path, boolean withImage) {

    PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

    try (PDDocument doc = new PDDocument()) {
      PDPage page = new PDPage();
      doc.addPage(page);

      try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
        content.beginText();
        content.setFont(font, 24);
        content.newLineAtOffset(100, 700);
        content.showText(message);
        content.endText();
        if (withImage) {
          PDImageXObject pdfImage = PDImageXObject.createFromByteArray(doc, img100k, "image");
          float w = page.getMediaBox().getWidth() - 40;
          float h = pdfImage.getHeight() * w / pdfImage.getWidth();
          content.drawImage(pdfImage, 20, 20, w, h);
        }
      }

      try (OutputStream os = Files.newOutputStream(path)) {
        doc.save(os);
      }
    } catch (IOException ex) {
      String msg = String.format("Unable to create PDF %s", path);
      LOGGER.warn(msg, ex);
      throw new SipException(msg, ex);
    }
  }

  /**
   * Extract text from pdf string.
   *
   * @param path the path
   * @return the string
   */
  public static String extractTextFromPDF(Path path) {

    try (InputStream is = Files.newInputStream(path);
        RandomAccessRead rar = new RandomAccessReadBuffer(is);
        PDDocument document = Loader.loadPDF(rar)) {
      return new PDFTextStripper().getText(document);
    } catch (IOException ex) {
      String msg = String.format("Unable to extract text from PDF %s", path);
      LOGGER.warn(msg, ex);
      throw new SipException(msg, ex);
    }
  }

  /**
   * Load image byte [ ].
   *
   * @param image the image
   * @return the byte [ ]
   */
  public static byte[] loadImage(String image) {
    try (InputStream is = ClassLoader.getSystemResourceAsStream(image)) {
      ByteArrayOutputStream baos = new ByteArrayOutputStream();
      IOUtils.copy(is, baos);
      return baos.toByteArray();
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }

  /**
   * Cleans and standardizes the content of a provided XML manifest by replacing specific patterns
   * such as timestamps, hash digests, UUIDs and binary object sizes with generic placeholders. The
   * method also compresses excessive whitespace and trims the final output.
   *
   * <p>Sizes are normalized because the test binaries are generated by PdfBox, whose exact output
   * length varies from one library version to the next. Use {@link #assertBinarySizes} to check the
   * sizes actually written in the manifest.
   *
   * @param xml the XML manifest string to be cleaned
   * @return the cleaned and standardized XML manifest string
   */
  public static String cleanManifest(String xml) {
    return xml.replaceAll("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?", "TIMESTAMP")
        .replaceAll(
            "<(MessageDigest|SignedObjectDigest) algorithm=\"SHA-512\">\\s*[a-f0-9]{128}\\s*</\\1>",
            "<$1 algorithm=\"SHA-512\">HASH</$1>")
        .replaceAll(
            "<Uri>Content/[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}_",
            "<Uri>Content/UUID_")
        .replaceAll("<Size>\\d+</Size>", "<Size>SIZE</Size>")
        .transform(TestUtils::sortXmlnsAttributes)
        .replaceAll("\\s+", " ")
        .replaceAll(">\\s+<", "><")
        .trim();
  }

  private static final Pattern XMLNS_PAIR =
      Pattern.compile("(xmlns(?::\\w+)?=\"[^\"]*\")\\s+(xmlns(?::\\w+)?=\"[^\"]*\")");

  private static String sortXmlnsAttributes(String xml) {
    Matcher m = XMLNS_PAIR.matcher(xml);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String a = m.group(1);
      String b = m.group(2);
      String replacement = a.compareTo(b) <= 0 ? a + " " + b : b + " " + a;
      m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
    }
    m.appendTail(sb);
    return sb.toString();
  }

  /**
   * Reads the content of the given InputStream and returns it as a String. The content is read
   * using UTF-8 encoding and then cleaned and standardized using the cleanManifest method.
   *
   * @param inputStream the InputStream to read the content from
   * @return the cleaned and standardized content of the InputStream as a String
   * @throws IOException if an I/O error occurs while reading the InputStream
   */
  public static String readAsString(final InputStream inputStream) throws IOException {
    return cleanManifest(readRaw(inputStream));
  }

  /**
   * Reads and closes the given InputStream, without cleaning its content.
   *
   * @param inputStream the InputStream to read the UTF-8 content from
   * @return the content of the InputStream
   * @throws IOException if an I/O error occurs while reading the InputStream
   */
  public static String readRaw(final InputStream inputStream) throws IOException {
    try (inputStream) {
      return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static final Pattern BINARY_DATA_OBJECT =
      Pattern.compile("<BinaryDataObject\\b.*?</BinaryDataObject>", Pattern.DOTALL);

  private static final Pattern URI_FILENAME =
      Pattern.compile(
          "<Uri>Content/[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}_([^<]+)</Uri>");

  private static final Pattern SIZE_VALUE = Pattern.compile("<Size>(\\d+)</Size>");

  /**
   * Asserts that every binary data object of the given raw manifest declares the size of the file
   * it refers to. This complements {@link #cleanManifest}, which replaces sizes with a placeholder
   * to stay independent of the PdfBox version used to generate the test binaries.
   *
   * @param xml the raw (uncleaned) XML manifest string
   * @param fs the file system holding the binary files referenced by the manifest
   * @param expectedCount the number of binary data objects the manifest is expected to declare
   * @throws IOException if the size of a referenced file cannot be read
   */
  public static void assertBinarySizes(String xml, FileSystem fs, int expectedCount)
      throws IOException {

    int count = 0;
    Matcher objects = BINARY_DATA_OBJECT.matcher(xml);
    while (objects.find()) {
      String object = objects.group();
      Matcher uri = URI_FILENAME.matcher(object);
      Matcher size = SIZE_VALUE.matcher(object);
      assertTrue(uri.find(), () -> "Missing binary object uri in " + object);
      assertTrue(size.find(), () -> "Missing binary object size in " + object);

      String filename = uri.group(1);
      assertEquals(
          Files.size(fs.getPath(filename)),
          Long.parseLong(size.group(1)),
          () -> "Wrong size declared for " + filename);
      count++;
    }
    assertEquals(expectedCount, count, "Wrong number of binary data objects");
  }

  /**
   * Count the binaries of a zip.
   *
   * @param zipPath the zip
   * @param contentDir the directory of the binaries
   * @return the number of binaries
   * @throws IOException if the zip cannot be read
   */
  public static long countBinaries(Path zipPath, String contentDir) throws IOException {
    try (ZipFile zipFile = new ZipFile(zipPath.toFile())) {
      return zipFile.stream()
          .filter(e -> !e.isDirectory() && e.getName().startsWith(contentDir))
          .count();
    }
  }
}
