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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.xelians.sipg.SipFactory;
import fr.xelians.sipg.TestInit;
import fr.xelians.sipg.model.*;
import fr.xelians.sipg.service.common.OmittedElement;
import fr.xelians.sipg.service.json.JsonService;
import fr.xelians.sipg.service.sedajson.SedaJsonConfig;
import fr.xelians.sipg.service.sedajson.SedaJsonConfigBuilder;
import fr.xelians.sipg.service.sedajson.SedaJsonService;
import fr.xelians.sipg.service.sedav2.SedaConfig;
import fr.xelians.sipg.service.sedav2.SedaConfigBuilder;
import fr.xelians.sipg.service.sedav2.Sedav2Service;
import fr.xelians.sipg.utils.SipException;
import fr.xelians.sipg.utils.SipUtils;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * The Signature and SigningInformation test.
 *
 * @author Emmanuel Deviller
 */
@ExtendWith(TestInit.class)
class SigningTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Path DUMMY = Paths.get(TestInit.TEST_RESOURCES + "dummy.pdf");
  private static final LocalDateTime TIME = LocalDateTime.of(2024, 3, 1, 10, 20, 30);

  private static final Sedav2Service V21 = Sedav2Service.getInstance();
  private static final Sedav2Service V22 = Sedav2Service.getV22Instance();
  private static final Sedav2Service V23 = Sedav2Service.getV23Instance();
  private static final SedaJsonService SEDA_JSON = SedaJsonService.getInstance();

  // Sans effet en SEDA 2.3
  private static final SedaConfig SIGNING =
      SedaConfigBuilder.builder().seda22SigningInformation(true).build();
  private static final SedaConfig LENIENT = SedaConfigBuilder.builder().strict(false).build();

  private static ArchiveUnit newUnit(String title, boolean withBinary) {
    ArchiveUnit unit = new ArchiveUnit();
    unit.addTitle(title);
    if (withBinary) {
      unit.setBinaryPath(DUMMY);
    }
    return unit;
  }

  private static Signer newSigner() {
    return SignerBuilder.builder().withFullName("Jeanne Test").withSigningTime(TIME).build();
  }

  private static Validator newValidator() {
    return ValidatorBuilder.builder().withFullName("Paul Test").withValidationTime(TIME).build();
  }

  private static Signature newSignature() {
    Signature signature = new Signature();
    signature.addSigner(newSigner());
    signature.setValidator(newValidator());
    return signature;
  }

  private static SigningInformation newSigning() {
    SigningInformation signing = new SigningInformation();
    signing.getSigningRoles().add(SigningRole.SIGNED_DOCUMENT);
    return signing;
  }

  private static String between(String text, String start, String end) {
    String found = StringUtils.substringBetween(text, start, end);
    assertNotNull(found, () -> start + "..." + end + " is missing in " + text);
    return found;
  }

  private static JsonNode json(ArchiveTransfer transfer, SedaJsonConfig config) throws Exception {
    return MAPPER.readTree(readRaw(SEDA_JSON.marshal(transfer, config)));
  }

  private static JsonNode jsonContent(ArchiveTransfer transfer) throws Exception {
    return json(transfer, SedaJsonConfig.DEFAULT).at("/ArchiveUnits/0/Content");
  }

  /** SigningInformation is written and valid in SEDA 2.2 as in SEDA 2.3. */
  @Test
  void testSigningInformationIsWritten() throws Exception {
    for (Sedav2Service service : List.of(V22, V23)) {
      SigningInformation signing = newSigning();
      signing.getDetachedSigningRoles().add(DetachedSigningRole.SIGNATURE);
      signing.getTimestampingInformations().add(new TimestampingInformation(TIME, "RFC 3161"));
      signing.getAdditionalProofInformation().add("Proof");
      signing
          .getSignatureDescriptions()
          .add(new SignatureDescription(newSigner(), newValidator(), "Advanced"));
      ArchiveUnit unit = newUnit("Signed", true);
      unit.setSigningInformation(signing);

      ArchiveTransfer transfer = SipFactory.createSip(unit);
      service.validate(transfer, SIGNING);
      String xml =
          between(
              readRaw(service.marshal(transfer, SIGNING)), "<SigningInformation>", "</SigningInf");
      assertTrue(xml.contains("<SigningRole>SignedDocument</SigningRole>"), xml);
      assertTrue(xml.contains("<DetachedSigningRole>Signature</DetachedSigningRole>"), xml);
      assertTrue(xml.contains("<TimeStamp>2024-03-01T10:20:30</TimeStamp>"), xml);
      assertTrue(xml.contains("<SigningType>Advanced</SigningType>"), xml);
      assertTrue(xml.contains("Proof"), xml);
    }
  }

  /** By default, SEDA 2.2 refuses SigningInformation, or omits and reports it if not strict. */
  @Test
  void testSigningInformationIsNotWrittenByDefault() throws Exception {
    ArchiveUnit unit = newUnit("Signed", true);
    unit.addSignature(newSignature());
    unit.setSigningInformation(newSigning());
    ArchiveTransfer transfer = SipFactory.createSip(unit);

    SipException ex = assertThrows(SipException.class, () -> V22.validate(transfer));
    assertTrue(ex.getMessage().contains("seda22SigningInformation"), ex.getMessage());

    List<OmittedElement> omitted = new ArrayList<>();
    SedaConfig config =
        SedaConfigBuilder.builder().strict(false).omissionListener(omitted::add).build();
    V22.validate(transfer, config);
    assertEquals(
        List.of("SigningInformation"), omitted.stream().map(OmittedElement::element).toList());
    String xml = readRaw(V22.marshal(transfer, LENIENT));
    assertTrue(xml.contains("<Signature>"), xml);
    assertFalse(xml.contains("SigningInformation"), xml);
  }

  /** SEDA 2.3 always writes SigningInformation, and SEDA 2.1 never does. */
  @Test
  void testOptionOnlyAppliesToSeda22() {
    ArchiveUnit unit = newUnit("Signed", true);
    unit.setSigningInformation(newSigning());
    ArchiveTransfer transfer = SipFactory.createSip(unit);

    assertDoesNotThrow(() -> V23.validate(transfer));
    assertThrows(SipException.class, () -> V21.validate(transfer, SIGNING));
  }

  /** Only SEDA 2.2 carries a unit with both a Signature and a SigningInformation. */
  @Test
  void testSignatureAndSigningInformation() throws Exception {
    ArchiveUnit unit = newUnit("Signed", true);
    unit.addSignature(newSignature());
    unit.setSigningInformation(newSigning());
    ArchiveTransfer transfer = SipFactory.createSip(unit);

    V22.validate(transfer, SIGNING);
    String xml = readRaw(V22.marshal(transfer, SIGNING));
    assertTrue(xml.contains("<Signature>") && xml.contains("<SigningInformation>"), xml);
    assertThrows(SipException.class, () -> V21.validate(transfer, SIGNING));
    assertThrows(SipException.class, () -> V23.validate(transfer, SIGNING));
  }

  /** An empty SigningInformation is not written. */
  @Test
  void testEmptySigningInformationIsNotWritten() throws Exception {
    ArchiveUnit unit = newUnit("Signed", true);
    unit.setSigningInformation(new SigningInformation());
    ArchiveTransfer transfer = SipFactory.createSip(unit);

    for (Sedav2Service service : List.of(V22, V23)) {
      service.validate(transfer, SIGNING);
      assertFalse(readRaw(service.marshal(transfer, SIGNING)).contains("SigningInformation"));
    }
    SEDA_JSON.validate(transfer);
    assertFalse(jsonContent(transfer).has("SigningInformation"));
  }

  /** The free Extended block is written and valid in SEDA 2.2, 2.3 and SEDA JSON. */
  @Test
  void testExtended() throws Exception {
    SigningInformation signing = newSigning();
    Element element = new Element("Certificate");
    element.addElement("Issuer", "Test CA");
    signing.getExtendedElements().add(element);
    ArchiveUnit unit = newUnit("Signed", true);
    unit.setSigningInformation(signing);
    ArchiveTransfer transfer = SipFactory.createSip(unit);

    for (Sedav2Service service : List.of(V22, V23)) {
      service.validate(transfer, SIGNING);
      String xml =
          between(readRaw(service.marshal(transfer, SIGNING)), "<Extended>", "</Extended>");
      assertTrue(xml.contains("Certificate") && xml.contains("Test CA"), xml);
    }

    // SEDA JSON only writes the block on demand
    SipException ex = assertThrows(SipException.class, () -> SEDA_JSON.validate(transfer));
    assertTrue(ex.getMessage().contains("signingInformationExtended"), ex.getMessage());
    List<OmittedElement> omitted = new ArrayList<>();
    SedaJsonConfig lenient =
        SedaJsonConfigBuilder.builder().strict(false).omissionListener(omitted::add).build();
    SEDA_JSON.validate(transfer, lenient);
    assertEquals(
        List.of("Extended"),
        omitted.stream()
            .filter(e -> e.archiveUnit() == unit)
            .map(OmittedElement::element)
            .toList());
    assertFalse(readRaw(SEDA_JSON.marshal(transfer, lenient)).contains("Extended"));

    SedaJsonConfig config =
        SedaJsonConfigBuilder.builder().signingInformationExtended(true).build();
    SEDA_JSON.validate(transfer, config);
    JsonNode extended =
        json(transfer, config).at("/ArchiveUnits/0/Content/SigningInformation/Extended");
    assertEquals("Test CA", extended.at("/Certificate/Issuer").asText(), extended::toString);
  }

  /** The signed document is designated by the XML id of its unit, or by the unit itself. */
  @Test
  void testSignedDocumentReference() throws Exception {
    ArchiveUnit byId = newUnit("Document by id", true);
    byId.setId("DOC1");
    ArchiveUnit byRef = newUnit("Document by reference", true);
    SigningInformation signing = new SigningInformation();
    signing.getSigningRoles().add(SigningRole.SIGNATURE);
    signing.getSignedDocumentReferenceIds().add("DOC1");
    signing.getSignedDocumentReferences().add(new ArchiveUnitRef(byRef));
    ArchiveUnit signature = newUnit("Signature", true);
    signature.setSigningInformation(signing);
    // The referenced unit is converted after the unit that references it
    ArchiveTransfer transfer = SipFactory.createSip(byId, signature, byRef);

    for (Sedav2Service service : List.of(V22, V23)) {
      service.validate(transfer, SIGNING);
      String xml = readRaw(service.marshal(transfer, SIGNING));
      assertTrue(xml.contains("<SignedDocumentReferenceId>DOC1</SignedDocumentReferenceId>"), xml);
      String[] units = xml.split("<ArchiveUnit id=\"");
      String id = units[3].substring(0, units[3].indexOf('"'));
      assertTrue(units[3].contains("Document by reference"), units[3]);
      assertTrue(
          xml.contains("<SignedDocumentReferenceId>" + id + "</SignedDocumentReferenceId>"), xml);
    }

    JsonNode manifest = json(transfer, SedaJsonConfig.DEFAULT);
    JsonNode ids =
        manifest.at("/ArchiveUnits/1/Content/SigningInformation/SignedDocumentReferenceIds");
    assertEquals(2, ids.size());
    assertEquals(manifest.at("/ArchiveUnits/2/XmlId"), ids.get(1));

    signing.getSignedDocumentReferences().add(new ArchiveUnitRef(newUnit("Elsewhere", true)));
    SipException ex = assertThrows(SipException.class, () -> V23.validate(transfer, SIGNING));
    assertTrue(ex.getMessage().contains("title=Signature"), ex.getMessage());
  }

  /** A signature may designate the object of another unit. */
  @Test
  void testSignedObjectOfAnotherUnit() throws Exception {
    Signature signature = newSignature();
    ArchiveUnit signed = newUnit("Signed", true);
    signature.setSignedObject(new DataObjectRef(signed));
    ArchiveUnit unit = newUnit("Signature", false);
    unit.addSignature(signature);
    ArchiveTransfer transfer = SipFactory.createSip(unit, signed);

    for (Sedav2Service service : List.of(V21, V22)) {
      service.validate(transfer);
      String xml = readRaw(service.marshal(transfer));
      String groupId = between(xml, "<DataObjectGroup id=\"", "\"");
      assertEquals(groupId, between(xml, "<SignedObjectId>", "</SignedObjectId>"));
    }
    // SEDA JSON has no id to designate the object of another unit
    assertThrows(SipException.class, () -> SEDA_JSON.validate(transfer));

    // The reference survives the serialization of the model
    ArchiveTransfer copy =
        JsonService.getInstance().read(JsonService.getInstance().write(transfer));
    List<ArchiveUnit> units = copy.getArchiveUnits();
    assertSame(
        units.get(1), units.get(0).getSignatures().getFirst().getSignedObject().getReference());
  }

  /** A signature without signed object is refused in strict mode, omitted and reported if not. */
  @Test
  void testSignatureWithoutObject() throws Exception {
    ArchiveUnit unit = newUnit("Signature", false);
    unit.addSignature(newSignature());
    ArchiveTransfer transfer = SipFactory.createSip(unit);

    for (Sedav2Service service : List.of(V21, V22)) {
      SipException ex = assertThrows(SipException.class, () -> service.validate(transfer));
      assertTrue(ex.getMessage().contains("title=Signature"), ex.getMessage());

      List<OmittedElement> omitted = new ArrayList<>();
      SedaConfig config =
          SedaConfigBuilder.builder().strict(false).omissionListener(omitted::add).build();
      service.validate(transfer, config);
      assertEquals(1, omitted.size());
      assertEquals("Signature", omitted.getFirst().element());
      assertSame(unit, omitted.getFirst().archiveUnit());
      assertFalse(readRaw(service.marshal(transfer, LENIENT)).contains("<Signature>"));
    }

    assertThrows(SipException.class, () -> SEDA_JSON.validate(transfer));
    List<OmittedElement> omitted = new ArrayList<>();
    SEDA_JSON.validate(
        transfer,
        SedaJsonConfigBuilder.builder().strict(false).omissionListener(omitted::add).build());
    assertEquals(
        List.of("Signature"),
        omitted.stream()
            .filter(e -> e.archiveUnit() == unit)
            .map(OmittedElement::element)
            .toList());
  }

  /** Without digest, the signature declares the digest of the signed object. */
  @Test
  void testDefaultDigest() throws Exception {
    ArchiveUnit unit = newUnit("Signed", true);
    unit.setPhysicalId("PHY1");
    unit.setPhysicalVersion("PhysicalMaster_1");
    Signature signature = newSignature();
    signature.setDigestAlgorithm("MD5");
    unit.addSignature(signature);
    ArchiveTransfer transfer = SipFactory.createSip(unit);
    String digest = SipUtils.digestHex(DUMMY, "SHA-512");

    for (Sedav2Service service : List.of(V21, V22)) {
      service.validate(transfer);
      assertEquals(
          "algorithm=\"SHA-512\">" + digest,
          between(
              readRaw(service.marshal(transfer)), "<SignedObjectDigest ", "</SignedObjectDigest>"));
    }
    SEDA_JSON.validate(transfer);
    JsonNode node = jsonContent(transfer).at("/Signatures/0/ReferencedObject/SignedObjectDigest");
    assertEquals("SHA-512", node.get("Algorithm").asText());
    assertEquals(digest, node.get("MessageDigest").asText());

    // A digest supplied by the caller is kept
    signature.setDigestAlgorithm("SHA-256");
    signature.setDigestValue("abcd");
    assertEquals(
        "algorithm=\"SHA-256\">abcd",
        between(readRaw(V22.marshal(transfer)), "<SignedObjectDigest ", "</SignedObjectDigest>"));
  }

  /**
   * Without digest, the signature of an object that SipG cannot digest is refused in strict mode,
   * and written with an empty digest if not.
   */
  @Test
  void testUndeterminedDigest() throws Exception {
    ArchiveUnit unit = newUnit("Paper", false);
    unit.setPhysicalId("PHY1");
    unit.setPhysicalVersion("PhysicalMaster_1");
    unit.addSignature(newSignature());
    ArchiveTransfer transfer = SipFactory.createSip(unit);

    for (Sedav2Service service : List.of(V21, V22)) {
      SipException ex = assertThrows(SipException.class, () -> service.validate(transfer));
      assertTrue(ex.getMessage().contains("has no digest"), ex.getMessage());

      List<OmittedElement> omitted = new ArrayList<>();
      SedaConfig config =
          SedaConfigBuilder.builder().strict(false).omissionListener(omitted::add).build();
      service.validate(transfer, config);
      assertEquals(
          List.of("SignedObjectDigest"), omitted.stream().map(OmittedElement::element).toList());
      String xml = readRaw(service.marshal(transfer, LENIENT));
      assertTrue(xml.contains("<SignedObjectDigest algorithm=\"SHA-512\"/>"), xml);
      assertTrue(xml.contains("Jeanne Test") && xml.contains("Paul Test"), xml);
    }

    assertThrows(SipException.class, () -> SEDA_JSON.validate(transfer));
    SedaJsonConfig config = SedaJsonConfigBuilder.builder().strict(false).build();
    SEDA_JSON.validate(transfer, config);
    JsonNode signature = json(transfer, config).at("/ArchiveUnits/0/Content/Signatures/0");
    assertEquals(1, signature.get("Signers").size());
    JsonNode digest = signature.at("/ReferencedObject/SignedObjectDigest");
    assertEquals("SHA-512", digest.get("Algorithm").asText());
    assertFalse(digest.has("MessageDigest"));
  }
}
