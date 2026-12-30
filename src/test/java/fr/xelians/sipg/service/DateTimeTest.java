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

import static fr.xelians.sipg.TestUtils.readRaw;
import static org.junit.jupiter.api.Assertions.*;

import fr.xelians.sipg.SipFactory;
import fr.xelians.sipg.TestInit;
import fr.xelians.sipg.model.*;
import fr.xelians.sipg.service.fntcv4.Fntcv4Service;
import fr.xelians.sipg.service.json.JsonService;
import fr.xelians.sipg.service.sedajson.SedaJsonService;
import fr.xelians.sipg.service.sedav2.SedaConfig;
import fr.xelians.sipg.service.sedav2.SedaConfigBuilder;
import fr.xelians.sipg.service.sedav2.Sedav2Service;
import fr.xelians.sipg.utils.SipUtils;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * The date time test: the offset and the fraction of a second are kept.
 *
 * @author Emmanuel Deviller
 */
@ExtendWith(TestInit.class)
class DateTimeTest {

  // One distinct second for each date, so that every one of them can be looked for
  private static OffsetDateTime time(int second) {
    return OffsetDateTime.of(2024, 3, 1, 10, 20, second, 123_000_000, ZoneOffset.ofHours(2));
  }

  private static String text(int second) {
    return "2024-03-01T10:20:" + second + ".123+02:00";
  }

  private static ArchiveTransfer newTransfer() {
    ArchiveUnit unit = new ArchiveUnit();
    unit.addTitle("Dates");
    unit.setBinaryPath(Paths.get(TestInit.TEST_RESOURCES + "dummy.pdf"));
    unit.setFileInfo(
        FileInfoBuilder.builder()
            .withFilename("dummy.pdf")
            .withOffsetDateCreatedByApplication(time(11))
            .withOffsetLastModified(time(12))
            .build());
    unit.addOffsetCustodialItem("Custody", time(13));
    unit.addEvent(EventBuilder.builder().withType("Type").withOffsetDateTime(time(14)).build());

    Signature signature = new Signature();
    signature.addSigner(
        SignerBuilder.builder()
            .withFullName("Jeanne Test")
            .withOffsetSigningTime(time(15))
            .build());
    signature.setValidator(
        ValidatorBuilder.builder()
            .withFullName("Paul Test")
            .withOffsetValidationTime(time(16))
            .build());
    unit.addSignature(signature);

    TimestampingInformation timestamping = new TimestampingInformation();
    timestamping.setOffsetTimeStamp(time(17));
    SigningInformation signing = new SigningInformation();
    signing.getSigningRoles().add(SigningRole.TIMESTAMP);
    signing.getTimestampingInformations().add(timestamping);
    unit.setSigningInformation(signing);

    ArchiveTransfer transfer = SipFactory.createSip(unit);
    transfer.setOffsetDate(time(18));
    return transfer;
  }

  private static void assertTimes(String manifest, int first, int last) {
    for (int second = first; second <= last; second++) {
      String expected = text(second);
      assertTrue(manifest.contains(expected), () -> expected + " is missing in " + manifest);
    }
  }

  @Test
  void testManifests() throws Exception {
    ArchiveTransfer transfer = newTransfer();
    SedaConfig signing = SedaConfigBuilder.builder().seda22SigningInformation(true).build();
    Sedav2Service.getV22Instance().validate(transfer, signing);
    assertTimes(readRaw(Sedav2Service.getV22Instance().marshal(transfer, signing)), 11, 18);

    SedaJsonService.getInstance().validate(transfer);
    // SEDA JSON has no message date
    assertTimes(readRaw(SedaJsonService.getInstance().marshal(transfer)), 11, 17);

    ArchiveUnit unit = transfer.getArchiveUnits().getFirst();
    Signature signature = unit.getSignatures().getFirst();
    unit.removeSignature(signature);
    Sedav2Service.getV23Instance().validate(transfer);
    assertTimes(readRaw(Sedav2Service.getV23Instance().marshal(transfer)), 11, 14);
    assertTimes(readRaw(Sedav2Service.getV23Instance().marshal(transfer)), 17, 18);

    unit.addSignature(signature);
    unit.setSigningInformation(null);
    Sedav2Service.getInstance().validate(transfer);
    assertTimes(readRaw(Sedav2Service.getInstance().marshal(transfer)), 11, 16);
  }

  @Test
  void testFntc() {
    ArchiveTransfer transfer = newTransfer();
    transfer.getArchiveUnits().getFirst().setSigningInformation(null);
    assertDoesNotThrow(
        () ->
            Fntcv4Service.getInstance()
                .write(transfer, Paths.get(TestInit.TEST_RESULTS + "datetime_fntc.zip")));
  }

  /** The json form of the model keeps the offset, and still reads the former form. */
  @Test
  void testModelJson() {
    JsonService service = JsonService.getInstance();
    String json = service.write(newTransfer());
    assertTimes(json, 11, 18);
    assertFalse(json.contains("Offset"), json);

    ArchiveTransfer copy = service.read(json);
    assertEquals(json, service.write(copy));
    assertEquals(time(18).toLocalDateTime(), copy.getDate());
    assertEquals(time(18), copy.getOffsetDate());
    Signer signer =
        copy.getArchiveUnits().getFirst().getSignatures().getFirst().getSigners().getFirst();
    assertEquals(time(15), signer.getOffsetSigningTime());

    ArchiveTransfer local = service.read(json.replace(".123+02:00", ""));
    assertEquals(LocalDateTime.of(2024, 3, 1, 10, 20, 18), local.getDate());
    assertNull(local.getOffsetDate());
    // The array form of Jackson
    assertEquals(
        LocalDateTime.of(2024, 3, 1, 10, 20, 18),
        service.read(json.replace('"' + text(18) + '"', "[2024,3,1,10,20,18]")).getDate());
  }

  /** An offset that XML cannot represent is replaced by UTC, without changing the instant. */
  @Test
  void testNonXmlOffset() throws Exception {
    // Local time in Paris before 1911: +00:09:21
    OffsetDateTime paris =
        ZonedDateTime.of(1900, 1, 1, 12, 0, 0, 0, ZoneId.of("Europe/Paris")).toOffsetDateTime();
    assertEquals("1900-01-01T11:50:39Z", SipUtils.toIsoDateTime(paris.toLocalDateTime(), paris));
    LocalDateTime noon = LocalDateTime.of(2024, 3, 1, 12, 0);
    assertEquals(
        "2024-02-29T21:59:00Z",
        SipUtils.toIsoDateTime(noon, noon.atOffset(ZoneOffset.ofHoursMinutes(14, 1))));
    assertEquals(
        "2024-03-01T12:00:00-14:00",
        SipUtils.toXmlDateTime(noon, noon.atOffset(ZoneOffset.ofHours(-14))).toString());

    ArchiveTransfer transfer = newTransfer();
    ArchiveUnit unit = transfer.getArchiveUnits().getFirst();
    unit.setSigningInformation(null);
    unit.addOffsetCustodialItem("Old custody", paris);
    Sedav2Service.getV22Instance().validate(transfer);
    String xml = readRaw(Sedav2Service.getV22Instance().marshal(transfer));
    assertTrue(xml.contains("1900-01-01T11:50:39Z"), xml);
    SedaJsonService.getInstance().validate(transfer);
    String json = readRaw(SedaJsonService.getInstance().marshal(transfer));
    assertTrue(json.contains("1900-01-01T11:50:39Z"), json);

    // The model itself keeps the original offset
    ArchiveTransfer copy =
        JsonService.getInstance().read(JsonService.getInstance().write(transfer));
    assertEquals(unit.getCustodialItems(), copy.getArchiveUnits().getFirst().getCustodialItems());
  }

  /** Each date is read back with its offset, which is unknown once a local date is set. */
  @Test
  void testOffsetGetters() {
    ArchiveTransfer transfer = newTransfer();
    ArchiveUnit unit = transfer.getArchiveUnits().getFirst();
    Signature signature = unit.getSignatures().getFirst();
    TimestampingInformation timestamping =
        unit.getSigningInformation().getTimestampingInformations().getFirst();
    assertEquals(time(11), unit.getFileInfo().getOffsetDateCreatedByApplication());
    assertEquals(time(12), unit.getFileInfo().getOffsetLastModified());
    assertEquals(time(13), unit.getCustodialItems().getFirst().getOffsetWhen());
    assertEquals(time(14), unit.getEvents().getFirst().getOffsetDateTime());
    assertEquals(time(15), signature.getSigners().getFirst().getOffsetSigningTime());
    assertEquals(time(16), signature.getValidator().getOffsetValidationTime());
    assertEquals(time(17), timestamping.getOffsetTimeStamp());
    assertEquals(time(18), transfer.getOffsetDate());

    LocalDateTime local = time(15).toLocalDateTime();
    Signer signer = signature.getSigners().getFirst();
    assertEquals(local, signer.getSigningTime());
    signer.setSigningTime(local);
    assertEquals(local, signer.getSigningTime());
    assertNull(signer.getOffsetSigningTime());
  }

  /** The calls with a literal null date, valid before the offsets, still compile. */
  @Test
  void testNullDates() {
    ArchiveTransfer transfer = newTransfer();
    transfer.setDate(null);
    assertNull(transfer.getDate());
    assertNull(transfer.getOffsetDate());

    ArchiveUnit unit = new ArchiveUnit();
    unit.addCustodialItem("Custody", null);
    assertEquals(new CustodialItem("Custody", null), unit.getCustodialItems().getFirst());

    TimestampingInformation timestamping = new TimestampingInformation();
    timestamping.setTimeStamp(null);
    assertNull(timestamping.getOffsetTimeStamp());

    Signer signer = SignerBuilder.builder().withSigningTime(null).build();
    signer.setSigningTime(null);
    Validator validator = ValidatorBuilder.builder().withValidationTime(null).build();
    validator.setValidationTime(null);
    assertNull(EventBuilder.builder().withDateTime(null).build().getDateTime());
    assertNull(
        FileInfoBuilder.builder()
            .withLastModified(null)
            .withDateCreatedByApplication(null)
            .build()
            .getLastModified());
  }

  /** A date without offset nor fraction is written as before. */
  @Test
  void testLocalDateTime() throws Exception {
    ArchiveTransfer transfer = newTransfer();
    transfer.setDate(LocalDateTime.of(2024, 3, 1, 10, 0));
    assertNull(transfer.getOffsetDate());
    transfer.getArchiveUnits().getFirst().setSigningInformation(null);
    for (Sedav2Service service :
        List.of(Sedav2Service.getInstance(), Sedav2Service.getV22Instance())) {
      assertTrue(readRaw(service.marshal(transfer)).contains("<Date>2024-03-01T10:00:00</Date>"));
    }
  }
}
