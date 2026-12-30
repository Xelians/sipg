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
import fr.xelians.sipg.service.common.ArchiveUnitException;
import fr.xelians.sipg.service.common.OmittedElement;
import fr.xelians.sipg.service.sedajson.SedaJsonConfig;
import fr.xelians.sipg.service.sedajson.SedaJsonConfigBuilder;
import fr.xelians.sipg.service.sedajson.SedaJsonService;
import fr.xelians.sipg.service.sedav2.SedaConfig;
import fr.xelians.sipg.service.sedav2.SedaConfigBuilder;
import fr.xelians.sipg.service.sedav2.Sedav2Service;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;

/**
 * The diagnostic test: errors and omissions designate the faulty archive unit.
 *
 * @author Emmanuel Deviller
 */
@ExtendWith(TestInit.class)
class DiagnosticTest {

  private static final Path OUTPUT = Paths.get(TestInit.TEST_RESULTS + "diagnostic.zip");
  private static final List<Sedav2Service> SERVICES =
      List.of(
          Sedav2Service.getInstance(),
          Sedav2Service.getV22Instance(),
          Sedav2Service.getV23Instance());

  private final ArchiveUnit faulty = newUnit("Faulty");
  private final ArchiveTransfer transfer = newTransfer();

  private static ArchiveUnit newUnit(String title) {
    ArchiveUnit unit = new ArchiveUnit();
    unit.addTitle(title);
    return unit;
  }

  // The faulty unit is nested between two valid units
  private ArchiveTransfer newTransfer() {
    ArchiveUnit parent = newUnit("Parent");
    parent.addArchiveUnit(newUnit("Before"));
    parent.addArchiveUnit(faulty);
    parent.addArchiveUnit(newUnit("After"));
    faulty.setId("FAULTY1");

    return SipFactory.createSip(parent);
  }

  private void assertFaulty(String detail, Executable executable) {
    ArchiveUnitException ex = assertThrows(ArchiveUnitException.class, executable);
    assertSame(faulty, ex.getArchiveUnit(), ex.getMessage());
    assertTrue(
        ex.getMessage().contains("[archive unit: id=FAULTY1, title=Faulty]"), ex.getMessage());
    assertTrue(ex.getMessage().contains(detail), ex.getMessage());
    // The unit is named only once
    assertEquals(
        ex.getMessage().indexOf("[archive unit"),
        ex.getMessage().lastIndexOf("[archive unit"),
        ex.getMessage());
  }

  @Test
  void testXsdError() {
    faulty.addElement(new Element("Coverage", "Paris"));
    for (Sedav2Service service : SERVICES) {
      assertFaulty("Coverage", () -> service.write(transfer, OUTPUT));
      assertFaulty(
          "Coverage",
          () -> service.write(transfer, OUTPUT, SedaConfigBuilder.builder().format(true).build()));
      assertFaulty("Coverage", () -> service.validate(transfer));
    }
  }

  @Test
  void testMissingBinary() {
    faulty.setBinaryPath(Paths.get("does_not_exist.pdf"));
    for (Sedav2Service service : SERVICES) {
      assertFaulty("does_not_exist.pdf", () -> service.write(transfer, OUTPUT));
    }
    assertFaulty("does_not_exist.pdf", () -> SedaJsonService.getInstance().write(transfer, OUTPUT));
  }

  @Test
  void testUnsupportedElement() {
    faulty.addDataObjectSystemId("SYS1");
    for (Sedav2Service service : SERVICES) {
      assertFaulty("DataObjectSystemId", () -> service.write(transfer, OUTPUT));
    }
    assertFaulty("DataObjectSystemId", () -> SedaJsonService.getInstance().write(transfer, OUTPUT));
  }

  /** Mandatory fields are checked if, and only if, the document is validated. */
  @Test
  void testMandatoryFields() throws Exception {
    faulty.addEvent(EventBuilder.builder().withType("Type").build());
    SedaConfig noValidation = SedaConfigBuilder.builder().validate(false).build();
    for (Sedav2Service service : SERVICES) {
      assertFaulty("EventDateTime", () -> service.write(transfer, OUTPUT));
      assertFaulty("EventDateTime", () -> service.validate(transfer, noValidation));
      service.write(transfer, OUTPUT, noValidation);
      service.marshal(transfer).close();
    }
  }

  @Test
  void testMandatorySignatureFields() {
    faulty.setBinaryPath(Paths.get(TestInit.TEST_RESOURCES + "dummy.pdf"));
    Signature signature = new Signature();
    faulty.addSignature(signature);
    Sedav2Service service = Sedav2Service.getV22Instance();
    assertFaulty("at least one Signer", () -> service.validate(transfer));

    signature.addSigner(SignerBuilder.builder().withFullName("Jeanne Test").build());
    assertFaulty("requires a Validator", () -> service.validate(transfer));

    signature.setValidator(ValidatorBuilder.builder().withFullName("Paul Test").build());
    assertFaulty("requires a SigningTime", () -> service.validate(transfer));

    signature.getSigners().getFirst().setSigningTime(LocalDateTime.of(2024, 3, 1, 10, 0));
    assertFaulty("requires a ValidationTime", () -> service.validate(transfer));

    signature.getValidator().setValidationTime(LocalDateTime.of(2024, 3, 1, 10, 0));
    assertDoesNotThrow(() -> service.validate(transfer));

    signature.getValidator().setCorpName("Test Company");
    assertFaulty("cannot be both", () -> service.validate(transfer));

    faulty.removeSignature(signature);
    SigningInformation signing = new SigningInformation();
    signing.getAdditionalProofInformation().add("Proof");
    faulty.setSigningInformation(signing);
    SedaConfig config = SedaConfigBuilder.builder().seda22SigningInformation(true).build();
    assertFaulty("at least one SigningRole", () -> service.validate(transfer, config));
  }

  @Test
  void testOmissionListener() {
    faulty.addDataObjectSystemId("SYS1");
    faulty.setNeedAuthorization(true);
    for (Sedav2Service service : SERVICES) {
      List<OmittedElement> omitted = new ArrayList<>();
      service.validate(
          transfer,
          SedaConfigBuilder.builder().strict(false).omissionListener(omitted::add).build());
      assertEquals(
          List.of("DataObjectSystemId", "NeedAuthorization"),
          omitted.stream().map(OmittedElement::element).toList());
      omitted.forEach(e -> assertSame(faulty, e.archiveUnit()));
    }

    List<OmittedElement> omitted = new ArrayList<>();
    SedaJsonConfig config =
        SedaJsonConfigBuilder.builder().strict(false).omissionListener(omitted::add).build();
    SedaJsonService.getInstance().validate(transfer, config);
    assertTrue(
        omitted.stream()
            .anyMatch(e -> e.element().equals("DataObjectSystemId") && e.archiveUnit() == faulty));
  }

  /** The elements that the strict mode tolerates are reported without failing. */
  @Test
  void testOmissionInStrictMode() {
    faulty.setNeedAuthorization(true);
    List<OmittedElement> omitted = new ArrayList<>();
    Sedav2Service.getV22Instance()
        .validate(transfer, SedaConfigBuilder.builder().omissionListener(omitted::add).build());
    assertEquals(1, omitted.size());
  }

  /** Nothing is reported for a unit that is entirely written. */
  @Test
  void testNoOmission() {
    for (Sedav2Service service : SERVICES) {
      service.validate(
          transfer, SedaConfigBuilder.builder().omissionListener(e -> fail(e.toString())).build());
    }
  }

  /** The Management block is written even if it only holds a logbook or hold rules. */
  @Test
  void testManagementIsNotLost() throws Exception {
    faulty.addLogbookEvent(
        EventBuilder.builder()
            .withIdentifier("LOG1")
            .withDateTime(LocalDateTime.of(2024, 3, 1, 10, 0))
            .build());
    for (Sedav2Service service : SERVICES) {
      service.validate(transfer);
      assertTrue(readRaw(service.marshal(transfer)).contains("LOG1"));
    }

    faulty.getLogbookEvents().forEach(faulty::removeLogbookEvent);
    HoldRules rules = new HoldRules();
    rules.addRule(
        new HoldRule("HOL-00001", LocalDate.of(2024, 3, 1), null, null, null, null, null));
    faulty.setHoldRules(rules);
    for (Sedav2Service service : SERVICES.subList(1, 3)) {
      service.validate(transfer);
      assertTrue(readRaw(service.marshal(transfer)).contains("HOL-00001"));
    }
    List<OmittedElement> omitted = new ArrayList<>();
    Sedav2Service.getInstance()
        .validate(transfer, SedaConfigBuilder.builder().omissionListener(omitted::add).build());
    assertEquals("HoldRule", omitted.getFirst().element());
  }

  /** The owner and the reason of a hold rule are written in their own element. */
  @Test
  void testHoldOwnerAndReason() throws Exception {
    HoldRules rules = new HoldRules();
    rules.addRule(
        new HoldRule(
            "HOL-00001", LocalDate.of(2024, 3, 1), null, "My Owner", "My Reason", null, null));
    faulty.setHoldRules(rules);
    for (Sedav2Service service : SERVICES.subList(1, 3)) {
      service.validate(transfer);
      String xml = readRaw(service.marshal(transfer));
      assertTrue(xml.contains("<HoldOwner>My Owner</HoldOwner>"), xml);
      assertTrue(xml.contains("<HoldReason>My Reason</HoldReason>"), xml);
    }
  }
}
