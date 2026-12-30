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
package fr.xelians.sipg.service.sedav2.seda22;

import static fr.xelians.sipg.utils.SipUtils.ifNotBlank;
import static fr.xelians.sipg.utils.SipUtils.ifNotNull;

import fr.gouv.culture.archivesdefrance.seda.v22.*;
import fr.xelians.sipg.model.*;
import fr.xelians.sipg.service.common.ConversionContext;
import fr.xelians.sipg.service.sedav2.SedaConfig;
import fr.xelians.sipg.service.sedav2.SedaOmissions;
import fr.xelians.sipg.service.sedav2.SedaRequirements;
import fr.xelians.sipg.utils.DroidUtils;
import fr.xelians.sipg.utils.SipException;
import fr.xelians.sipg.utils.SipUtils;
import fr.xelians.sipg.utils.XmlSecurity;
import jakarta.xml.bind.JAXBElement;
import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.math.BigInteger;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import javax.xml.datatype.XMLGregorianCalendar;
import javax.xml.namespace.QName;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.RandomStringUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.Validate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import uk.gov.nationalarchives.droid.core.interfaces.IdentificationResult;

/**
 * La classe Sedav2Converter contient les informations et fonctions nécessaires à la conversion
 * d'une archive au format SEDA v2.2. Cette classe ne peut être instanciée qu'à travers les méthodes
 * statiques convert(...). Note. La classe n'est pas thread safe et un nouvel objet est
 * systématiquement créé à chaque conversion.
 *
 * @author Emmanuel Deviller
 * @see ArchiveTransfer
 * @see SedaConfig
 */

/*  Note. Annotate id in DataObjectGroupType class with :
   class DataObjectGroupType {
        ...
       @XmlJavaTypeAdapter(CollapsedStringAdapter.class)
       @XmlID
       @XmlAttribute(name = "id", required = true)
       protected String id;
*/
// TODO Generate id annotation in XML Bindings

class Sedav22Converter {

  private static final Logger LOGGER = LoggerFactory.getLogger(Sedav22Converter.class);
  private static final String EXT_NS = "fr:gouv:culture:archivesdefrance:seda:v2.2";
  private final List<Callable<Void>> tasks = new ArrayList<>();
  private final AtomicInteger idCounter = new AtomicInteger();
  private final ObjectFactory sedav2Factory = new ObjectFactory();
  private final DocumentBuilder documentBuilder;
  private final FileSystem zipArchive;
  private final ConversionContext context;
  private final SedaRequirements requirements;
  private final boolean identifyFileFormat;
  private final boolean writeSigningInformation;

  private final HashMap<ArchiveUnit, ArchiveUnitType> archiveMap = new HashMap<>();
  private final HashMap<ArchiveUnit, DataObjectGroupType> objectGroupMap = new HashMap<>();

  private Sedav22Converter(
      FileSystem zipArchive,
      SedaConfig config,
      ConversionContext context,
      SedaRequirements requirements) {
    this.zipArchive = zipArchive;
    this.context = context;
    this.requirements = requirements;
    this.identifyFileFormat = config.identifyFileFormat();
    this.writeSigningInformation = config.seda22SigningInformation();

    try {
      documentBuilder =
          XmlSecurity.harden(DocumentBuilderFactory.newInstance()).newDocumentBuilder();
    } catch (ParserConfigurationException ex) {
      throw new SipException("Unable to create DOM document builder", ex);
    }
  }

  /**
   * Convertit une archive en transfert SEDA v2.2. Les objets binaires sont copiés dans le paquet
   * zip spécifié par le paramètre zipArchive. En l'absence de paquet zip, leurs empreintes et leurs
   * tailles sont calculées, mais aucun objet binaire n'est copié.
   *
   * @param archiveTransfer l'archive à convertir
   * @param zipArchive le paquet zip de destination, ou null
   * @param config la configuration utilisée lors de la conversion
   * @param context le contexte de la conversion
   * @param requirements les contrôles des champs obligatoires
   * @return l 'archive au format SEDA v2.2
   * @throws ExecutionException the execution exception
   * @throws InterruptedException the interrupted exception
   */
  static ArchiveTransferType convertToArchiveTransferType(
      ArchiveTransfer archiveTransfer,
      FileSystem zipArchive,
      SedaConfig config,
      ConversionContext context,
      SedaRequirements requirements)
      throws ExecutionException, InterruptedException {
    Validate.notNull(archiveTransfer, SipUtils.NOT_NULL, "archiveTransfer");
    Validate.notNull(config, SipUtils.NOT_NULL, "config");

    Sedav22Converter converter = new Sedav22Converter(zipArchive, config, context, requirements);
    ArchiveTransferType att = converter.toArchiveTransferType(archiveTransfer);
    executeAndWait(converter, config);
    return att;
  }

  /**
   * Convertit une archive en delivery SEDA v2.2. L'archive convertie est créée dans le paquet zip
   * spécifié par le paramètre zipArchive.
   *
   * @param archiveDeliveryRequestReply l'archive à convertir
   * @param zipArchive le paquet zip de destination
   * @param config la configuration utilisée lors de la conversion
   * @param context le contexte de la conversion
   * @param requirements les contrôles des champs obligatoires
   * @return l 'archive au format SEDA v2.2
   * @throws ExecutionException the execution exception
   * @throws InterruptedException the interrupted exception
   */
  static ArchiveDeliveryRequestReplyType convertToArchiveDeliveryRequestReplyType(
      ArchiveDeliveryRequestReply archiveDeliveryRequestReply,
      FileSystem zipArchive,
      SedaConfig config,
      ConversionContext context,
      SedaRequirements requirements)
      throws ExecutionException, InterruptedException {
    Validate.notNull(archiveDeliveryRequestReply, SipUtils.NOT_NULL, "archiveTransfer");
    Validate.notNull(config, SipUtils.NOT_NULL, "config");

    Sedav22Converter converter = new Sedav22Converter(zipArchive, config, context, requirements);
    ArchiveDeliveryRequestReplyType del =
        converter.toArchiveDeliveryRequestReplyType(archiveDeliveryRequestReply);
    executeAndWait(converter, config);
    return del;
  }

  private static void executeAndWait(Sedav22Converter converter, SedaConfig config)
      throws ExecutionException, InterruptedException {
    if (!converter.tasks.isEmpty()) {
      ExecutorService executor =
          Executors.newFixedThreadPool(SipUtils.getPoolSize(config.thread()));
      try {
        // The conversion fails with its first task: the ones not started yet then ask for no binary
        List<Future<Void>> futures = executor.invokeAll(SipUtils.skipAfterFailure(converter.tasks));
        // Join all threads and throw an exception if one task has failed
        for (Future<Void> future : futures) {
          future.get();
        }
      } finally {
        executor.shutdownNow();
      }
    }
  }

  private ArchiveTransferType toArchiveTransferType(ArchiveTransfer transfer) {
    ArchiveTransferType att = sedav2Factory.createArchiveTransferType();

    String mi =
        SipUtils.getIfBlank(
            transfer.getMessageIdentifier(),
            RandomStringUtils.secure().nextAlphabetic(32).toLowerCase());
    att.setMessageIdentifier(mi);

    att.setDate(SipUtils.toXmlDateTimeOrNow(transfer.getDate(), transfer.getOffsetDate()));

    CodeListVersions clv =
        SipUtils.getIfNull(transfer.getCodeListVersions(), new CodeListVersions());
    att.setCodeListVersions(toCodeListVersionsType(clv));

    ifNotNull(transfer.getComment(), e -> att.getComment().add(toTextType(e)));
    ifNotNull(transfer.getArchivalAgreement(), e -> att.setArchivalAgreement(toIdentifierType(e)));
    ifNotNull(
        transfer.getArchivalAgency(), e -> att.setArchivalAgency(toOrganizationWithIdType(e)));
    ifNotNull(
        transfer.getTransferringAgency(),
        e -> att.setTransferringAgency(toOrganizationWithIdType(e)));

    if (StringUtils.isNotBlank(transfer.getSignature())
        || !transfer.getSignatureElements().isEmpty()) {
      att.setSignature(toSignatureMessageType(transfer));
    }

    DataObjectPackageType dopt = sedav2Factory.createDataObjectPackageType();

    DescriptiveMetadataType dmt = sedav2Factory.createDescriptiveMetadataType();
    transfer
        .getArchiveUnits()
        .forEach(unit -> dmt.getArchiveUnit().add(toArchiveUnitType(unit, dopt)));
    dopt.setDescriptiveMetadata(dmt);

    ManagementMetadataType mmt = sedav2Factory.createManagementMetadataType();
    ifNotNull(transfer.getArchivalProfile(), e -> mmt.setArchivalProfile(toIdentifierType(e)));
    ifNotNull(transfer.getServiceLevel(), e -> mmt.setServiceLevel(toIdentifierType(e)));
    ifNotNull(transfer.getAcquisitionInformation(), mmt::setAcquisitionInformation);
    ifNotNull(transfer.getLegalStatus(), e -> mmt.setLegalStatus(toLegalStatus(e)));
    ifNotNull(
        transfer.getOriginatingAgencyIdentifier(),
        e -> mmt.setOriginatingAgencyIdentifier(toIdentifierType(e)));
    ifNotNull(
        transfer.getSubmissionAgencyIdentifier(),
        e -> mmt.setSubmissionAgencyIdentifier(toIdentifierType(e)));
    dopt.setManagementMetadata(mmt);

    att.setDataObjectPackage(dopt);

    // 2nd pass
    context.runDeferredActions();

    return att;
  }

  private ArchiveDeliveryRequestReplyType toArchiveDeliveryRequestReplyType(
      ArchiveDeliveryRequestReply delivery) {
    ArchiveDeliveryRequestReplyType del = sedav2Factory.createArchiveDeliveryRequestReplyType();

    String mi =
        SipUtils.getIfBlank(
            delivery.getMessageIdentifier(),
            RandomStringUtils.secure().nextAlphabetic(32).toLowerCase());
    del.setMessageIdentifier(mi);

    del.setDate(SipUtils.toXmlDateTimeOrNow(delivery.getDate(), delivery.getOffsetDate()));

    CodeListVersions clv =
        SipUtils.getIfNull(delivery.getCodeListVersions(), new CodeListVersions());
    del.setCodeListVersions(toCodeListVersionsType(clv));

    ifNotNull(delivery.getComment(), e -> del.getComment().add(toTextType(e)));
    ifNotNull(delivery.getArchivalAgreement(), e -> del.setArchivalAgreement(toIdentifierType(e)));
    ifNotNull(
        delivery.getArchivalAgency(), e -> del.setArchivalAgency(toOrganizationWithIdType(e)));

    ifNotNull(delivery.getReplyCode(), del::setReplyCode);
    ifNotNull(
        delivery.getMessageRequestIdentifier(),
        e -> del.setMessageRequestIdentifier(toIdentifierType(e)));
    ifNotNull(delivery.getUnitIdentifier(), e -> del.getUnitIdentifier().add(toIdentifierType(e)));
    ifNotNull(delivery.getRequester(), e -> del.setRequester(toOrganizationWithIdType(e)));

    if (StringUtils.isNotBlank(delivery.getSignature())
        || !delivery.getSignatureElements().isEmpty()) {
      context.omitted(
          "Signature", "SipG does not write the Signature of an ArchiveDeliveryRequestReply");
    }

    DataObjectPackageType dopt = sedav2Factory.createDataObjectPackageType();

    DescriptiveMetadataType dmt = sedav2Factory.createDescriptiveMetadataType();
    delivery
        .getArchiveUnits()
        .forEach(unit -> dmt.getArchiveUnit().add(toArchiveUnitType(unit, dopt)));
    dopt.setDescriptiveMetadata(dmt);

    ManagementMetadataType mmt = sedav2Factory.createManagementMetadataType();
    ifNotNull(
        delivery.getOriginatingAgencyIdentifier(),
        e -> mmt.setOriginatingAgencyIdentifier(toIdentifierType(e)));
    dopt.setManagementMetadata(mmt);

    del.setDataObjectPackage(dopt);

    // 2nd pass
    context.runDeferredActions();

    return del;
  }

  private void addPhysicalDataObjectType(
      DataObjectGroupType dogt, DataObjectRefType dor, ArchiveUnit unit) {
    PhysicalDataObjectType pdot = sedav2Factory.createPhysicalDataObjectType();
    pdot.setId(incAndGetCounter());
    pdot.setPhysicalId(toIdentifierType(unit.getPhysicalId()));
    pdot.setDataObjectVersion(unit.getPhysicalVersion());

    //        dor.setDataObjectReferenceId(dogt);
    dor.setDataObjectGroupReferenceId(dogt);
    dogt.getBinaryDataObjectOrPhysicalDataObject().add(pdot);
  }

  private void addBinaryDataObjectTypes(
      DataObjectGroupType dogt, DataObjectRefType dor, ArchiveUnit unit) {
    int size = dogt.getBinaryDataObjectOrPhysicalDataObject().size();

    if (unit.getBinaryMasterDataObject() != null) {
      addBinaryDataObjectType(dogt, unit, unit.getBinaryMasterDataObject());
    }
    if (unit.getDisseminationDataObject() != null) {
      addBinaryDataObjectType(dogt, unit, unit.getDisseminationDataObject());
    }
    if (unit.getThumbnailDataObject() != null) {
      addBinaryDataObjectType(dogt, unit, unit.getThumbnailDataObject());
    }
    if (unit.getTextContentDataObject() != null) {
      addBinaryDataObjectType(dogt, unit, unit.getTextContentDataObject());
    }

    if (dogt.getBinaryDataObjectOrPhysicalDataObject().size() != size) {
      //            dor.setDataObjectReferenceId(dogt);
      dor.setDataObjectGroupReferenceId(dogt);
    }
  }

  private void addBinaryDataObjectType(
      DataObjectGroupType dogt, ArchiveUnit unit, BinaryDataObject bdo) {
    // A supplied path is asked for by the zip task, not here: a supplier usually creates the file
    // it returns, and every file would otherwise exist before the first one is zipped
    Path binaryPath = bdo.getBinaryPath();
    Supplier<Path> pathSupplier =
        binaryPath == null ? bdo.getBinaryPathSupplier() : () -> binaryPath;
    if (pathSupplier == null) {
      return;
    }
    boolean removePath = binaryPath == null;

    MessageDigestBinaryObjectType mdbot = sedav2Factory.createMessageDigestBinaryObjectType();
    mdbot.setAlgorithm(bdo.getDigestAlgorithm());

    BinaryDataObjectType bdot = sedav2Factory.createBinaryDataObjectType();
    bdot.setId(incAndGetCounter());
    bdot.setDataObjectVersion(bdo.getBinaryVersion());
    bdot.setMessageDigest(mdbot);

    FormatIdentification fmtId = bdo.getFormatIdentification();
    if (StringUtils.isNotBlank(fmtId.getFormatId())) {
      bdot.setFormatIdentification(
          toFormatIdentificationType(
              fmtId.getFormatId(), fmtId.getFormatName(), fmtId.getMimeType()));
    }

    FileInfo fileInfo = bdo.getFileInfo();
    if (fileInfo != null) {
      bdot.setFileInfo(toFileInfoType(fileInfo));
    }

    dogt.getBinaryDataObjectOrPhysicalDataObject().add(bdot);
    tasks.add(new ZipTask(unit, pathSupplier, removePath, this.identifyFileFormat, bdot));
  }

  private ArchiveUnitType toArchiveUnitType(ArchiveUnit unit, DataObjectPackageType dopt) {
    return context.inUnit(unit, () -> convertArchiveUnit(unit, dopt));
  }

  // Rapporte les éléments de l'unité que SipG n'écrit pas en SEDA 2.2
  private void reportOmissions(ArchiveUnit unit) {
    SedaOmissions.report(unit, context, "2.2");
    if (unit.getSigningInformation() != null && !writeSigningInformation) {
      context.unsupported(
          "SigningInformation",
          "SEDA 2.2 does not support SigningInformation. Use SEDA 2.3 or more, or enable the"
              + " seda22SigningInformation option if the recipient uses the Vitam schema.");
    }
  }

  private ArchiveUnitType convertArchiveUnit(ArchiveUnit unit, DataObjectPackageType dopt) {

    reportOmissions(unit);

    ArchiveUnitType aut = sedav2Factory.createArchiveUnitType();
    // if no archive unit id set we use auto inc ids
    String id = StringUtils.isNotEmpty(unit.getId()) ? unit.getId() : incAndGetCounter();
    aut.setId(id);
    archiveMap.put(unit, aut);
    context.register(aut, unit);

    DataObjectGroupType dogt = sedav2Factory.createDataObjectGroupType();
    dogt.setId(incAndGetCounter());

    DataObjectRefType dor = sedav2Factory.createDataObjectRefType();

    // Process Physical
    String physicalId = unit.getPhysicalId();
    if (physicalId != null) {
      addPhysicalDataObjectType(dogt, dor, unit);
    }

    // Process Binary
    addBinaryDataObjectTypes(dogt, dor, unit);

    if (dor.getDataObjectGroupReferenceId() != null) {
      aut.getArchiveUnitOrDataObjectReferenceOrDataObjectGroup().add(dor);
    }

    if (!dogt.getBinaryDataObjectOrPhysicalDataObject().isEmpty()) {
      List<Event> groupEvents = unit.getObjectGroupLogbookEvents();
      if (!groupEvents.isEmpty()) {
        LogBookOgType lbt = sedav2Factory.createLogBookOgType();
        groupEvents.forEach(event -> lbt.getEvent().add(toEventLogBookOgType(event)));
        dogt.setLogBook(lbt);
      }
      dopt.getDataObjectGroupOrBinaryDataObjectOrPhysicalDataObject().add(dogt);
      objectGroupMap.put(unit, dogt);
    } else if (!unit.getObjectGroupLogbookEvents().isEmpty()) {
      context.omitted(
          "ObjectGroupLogbookEvents", "The logbook of an object group requires a data object");
    }

    // ArchiveUnitProfile
    ifNotNull(
        unit.getArchiveUnitProfile(),
        e -> aut.setArchiveUnitProfile(toIdentifierType(unit.getArchiveUnitProfile())));

    // Process Management
    if (unit.getUpdateOperation() != null) {
      managementOf(aut).setUpdateOperation(toUpdateOperationType(unit.getUpdateOperation()));
    }

    if (unit.getAccessRules() != null) {
      managementOf(aut).setAccessRule(toAccessRuleType(unit.getAccessRules()));
    }

    if (unit.getDisseminationRules() != null) {
      managementOf(aut).setDisseminationRule(toDisseminationRuleType(unit.getDisseminationRules()));
    }

    if (unit.getReuseRules() != null) {
      managementOf(aut).setReuseRule(toReuseRuleType(unit.getReuseRules()));
    }

    if (unit.getAppraisalRules() != null) {
      managementOf(aut).setAppraisalRule(toAppraisalRuleType(unit.getAppraisalRules()));
    }

    if (unit.getStorageRules() != null) {
      managementOf(aut).setStorageRule(toStorageRuleType(unit.getStorageRules()));
    }

    if (unit.getClassificationRules() != null) {
      managementOf(aut)
          .setClassificationRule(toClassificationRuleType(unit.getClassificationRules()));
    }

    if (unit.getHoldRules() != null) {
      managementOf(aut).setHoldRule(toHoldRuleType(unit.getHoldRules()));
    }

    // Logbook Event
    if (!unit.getLogbookEvents().isEmpty()) {
      LogBookType lbt = sedav2Factory.createLogBookType();
      unit.getLogbookEvents().forEach(event -> lbt.getEvent().add(toEventType(event)));
      managementOf(aut).setLogBook(lbt);
    }

    // Content
    DescriptiveMetadataContentType dmct = sedav2Factory.createDescriptiveMetadataContentType();

    // LevelGroup
    ifNotNull(unit.getDescriptionLevel(), e -> dmct.setDescriptionLevel(toLevelType(e)));

    // Title Group
    unit.getTitles().forEach(t -> dmct.getTitle().add(toTextType(t)));

    // Identifier Group
    unit.getFilePlanPositions().forEach(e -> dmct.getFilePlanPosition().add(e));
    unit.getSystemIds().forEach(e -> dmct.getSystemId().add(e));
    unit.getOriginatingSystemIds().forEach(e -> dmct.getOriginatingSystemId().add(e));
    unit.getOriginatingAgencyArchiveUnitIdentifiers()
        .forEach(e -> dmct.getOriginatingAgencyArchiveUnitIdentifier().add(e));
    unit.getArchivalAgencyArchiveUnitIdentifiers()
        .forEach(e -> dmct.getArchivalAgencyArchiveUnitIdentifier().add(e));
    unit.getTransferringAgencyArchiveUnitIdentifiers()
        .forEach(e -> dmct.getTransferringAgencyArchiveUnitIdentifier().add(e));

    // Description Group
    unit.getDescriptions().forEach(d -> dmct.getDescription().add(toTextType(d)));

    // CustodialHistory Group
    if (!unit.getCustodialItems().isEmpty()) {
      CustodialHistoryType cht = sedav2Factory.createCustodialHistoryType();
      unit.getCustodialItems()
          .forEach(e -> cht.getCustodialHistoryItem().add(toCustodialHistoryItemType(e)));
      dmct.setCustodialHistory(cht);
    }

    // Type Group
    ifNotNull(unit.getType(), e -> dmct.setType(toTextType(e)));
    ifNotNull(unit.getDocumentType(), e -> dmct.setDocumentType(toTextType(e)));

    // Language Group
    unit.getLanguages().forEach(e -> dmct.getLanguage().add(e));
    ifNotNull(unit.getDescriptionLanguage(), dmct::setDescriptionLanguage);

    // Status Group
    ifNotNull(unit.getStatus(), dmct::setStatus);

    // Version Group
    ifNotNull(unit.getVersion(), dmct::setVersion);

    // Keyword Group
    unit.getTags()
        .forEach(
            tag -> {
              if (StringUtils.isBlank(tag.key())) {
                dmct.getTag().add(tag.value());
              } else {
                dmct.getKeyword().add(toKeywordType(tag));
              }
            });

    // Coverage Group
    ifNotNull(toCoverageType(unit), dmct::setCoverage);

    // Originating & Submission Agency Group
    ifNotNull(unit.getOriginatingAgency(), e -> dmct.setOriginatingAgency(toOrganizationType(e)));
    ifNotNull(unit.getSubmissionAgency(), e -> dmct.setSubmissionAgency(toOrganizationType(e)));

    // Authorized Agent & Writing  Group
    unit.getAgents().forEach(agent -> dmct.getAgent().add(toAgentType(agent)));
    unit.getAuthorizedAgents().forEach(agent -> dmct.getAuthorizedAgent().add(toAgentType(agent)));
    unit.getWriters().forEach(writer -> dmct.getWriter().add(toAgentType(writer)));

    // Audience Group
    unit.getAddressees().forEach(addressee -> dmct.getAddressee().add(toAgentType(addressee)));
    unit.getRecipients().forEach(recipient -> dmct.getRecipient().add(toAgentType(recipient)));
    unit.getTransmitters()
        .forEach(transmitter -> dmct.getTransmitter().add(toAgentType(transmitter)));
    unit.getSenders().forEach(sender -> dmct.getSender().add(toAgentType(sender)));

    // Source Group
    ifNotNull(unit.getSource(), dmct::setSource);

    // Relation Group
    ifNotNull(
        unit.getRelation(), ror -> dmct.setRelatedObjectReference(toRelatedObjectReference(ror)));

    // Date Group
    ifNotNull(unit.getCreatedDate(), d -> dmct.setCreatedDate(SipUtils.toXmlDate(d).toString()));
    ifNotNull(
        unit.getTransactedDate(), d -> dmct.setTransactedDate(SipUtils.toXmlDate(d).toString()));
    ifNotNull(unit.getAcquiredDate(), d -> dmct.setAcquiredDate(SipUtils.toXmlDate(d).toString()));
    ifNotNull(unit.getSentDate(), d -> dmct.setSentDate(SipUtils.toXmlDate(d).toString()));
    ifNotNull(unit.getReceivedDate(), d -> dmct.setReceivedDate(SipUtils.toXmlDate(d).toString()));
    ifNotNull(
        unit.getRegisteredDate(), d -> dmct.setRegisteredDate(SipUtils.toXmlDate(d).toString()));
    ifNotNull(unit.getStartDate(), d -> dmct.setStartDate(SipUtils.toXmlDate(d).toString()));
    ifNotNull(unit.getEndDate(), d -> dmct.setEndDate(SipUtils.toXmlDate(d).toString()));

    // Event Group
    unit.getEvents().forEach(event -> dmct.getEvent().add(toEventType(event)));

    // Signature Group
    setSignatures(unit, dmct);

    // SigningInformation Group
    if (writeSigningInformation) {
      setSigningMetadata(unit, dmct);
    }

    // GPS Group
    if (unit.getGpsVersionID() != null
        || unit.getGpsDateStamp() != null
        || unit.getGpsAltitude() != null
        || unit.getGpsAltitudeRef() != null
        || unit.getGpsLatitude() != null
        || unit.getGpsLatitudeRef() != null
        || unit.getGpsLongitude() != null
        || unit.getGpsLongitudeRef() != null) {

      final GpsType gps = new GpsType();
      ifNotNull(unit.getGpsVersionID(), gps::setGpsVersionID);
      ifNotNull(unit.getGpsAltitude(), s -> gps.setGpsAltitude(new BigInteger(s)));
      ifNotNull(unit.getGpsAltitudeRef(), gps::setGpsAltitudeRef);
      ifNotNull(unit.getGpsDateStamp(), gps::setGpsDateStamp);
      ifNotNull(unit.getGpsLatitude(), gps::setGpsLatitude);
      ifNotNull(unit.getGpsLatitudeRef(), gps::setGpsLatitudeRef);
      ifNotNull(unit.getGpsLongitude(), gps::setGpsLongitude);
      ifNotNull(unit.getGpsLongitudeRef(), gps::setGpsLongitudeRef);
      dmct.setGps(gps);
    }

    // Any Metadata
    for (Object e : unit.getElements()) {
      if (e instanceof String str) {
        dmct.getAny().add(toNode(str));
      } else if (e instanceof Element elt) {
        dmct.getAny().add(toNode(elt));
      }
    }

    aut.setContent(dmct);
    unit.getArchiveUnits()
        .forEach(
            u ->
                aut.getArchiveUnitOrDataObjectReferenceOrDataObjectGroup()
                    .add(toArchiveUnitType(u, dopt)));

    setArchiveUnitReferences(unit, aut);
    return aut;
  }

  // Le bloc Management n'est créé que si l'unité possède au moins un de ses éléments
  private ManagementType managementOf(ArchiveUnitType aut) {
    if (aut.getManagement() == null) {
      aut.setManagement(sedav2Factory.createManagementType());
    }
    return aut.getManagement();
  }

  private void setArchiveUnitReferences(ArchiveUnit unit, ArchiveUnitType aut) {
    for (ArchiveUnitRef ref : unit.getReferences()) {
      context.defer(
          () -> {
            ArchiveUnit au = ref.getReference();
            ArchiveUnitType reference = archiveMap.get(au);
            if (reference == null) {
              throw new SipException(
                  "The related referenced archive unit does not exist in the sip");
            }
            ArchiveUnitType referenceArchiveUnitType = new ArchiveUnitType();

            referenceArchiveUnitType.setId(incAndGetCounter());
            referenceArchiveUnitType.setArchiveUnitRefId(reference);
            aut.getArchiveUnitOrDataObjectReferenceOrDataObjectGroup()
                .add(referenceArchiveUnitType);
          });
    }
  }

  private Node toNode(String fragment) {
    return toNode(fragment, documentBuilder);
  }

  private Node toNode(String fragment, DocumentBuilder docBuilder) {
    try {
      Document doc = docBuilder.newDocument();
      org.w3c.dom.Element element =
          docBuilder.parse(new InputSource(new StringReader(fragment))).getDocumentElement();
      element.setAttribute("xmlns", EXT_NS);
      return doc.importNode(element, true);
    } catch (SAXException | IOException ex) {
      throw new SipException("Unable to create Node from document builder", ex);
    }
  }

  private Node toNode(Element element) {
    return toNode(element, documentBuilder.newDocument());
  }

  private Node toNode(Element element, Document doc) {
    org.w3c.dom.Element node = doc.createElementNS(EXT_NS, element.getName());
    node.setTextContent(element.getValue());
    element.getAttributes().forEach(node::setAttribute);
    element.getElements().forEach(e -> node.appendChild(toNode(e, doc)));
    return node;
  }

  private RelatedObjectReferenceType toRelatedObjectReference(RelatedObjectRef relation) {
    RelatedObjectReferenceType rort = sedav2Factory.createRelatedObjectReferenceType();
    relation
        .getPartOfs()
        .forEach(r -> rort.getIsPartOf().add(toDataObjectOrArchiveUnitReferenceType(r)));
    relation
        .getReferences()
        .forEach(r -> rort.getReferences().add(toDataObjectOrArchiveUnitReferenceType(r)));
    relation
        .getReplaces()
        .forEach(r -> rort.getReplaces().add(toDataObjectOrArchiveUnitReferenceType(r)));
    relation
        .getRequires()
        .forEach(r -> rort.getRequires().add(toDataObjectOrArchiveUnitReferenceType(r)));
    relation
        .getVersionOfs()
        .forEach(r -> rort.getIsVersionOf().add(toDataObjectOrArchiveUnitReferenceType(r)));
    return rort;
  }

  private DataObjectOrArchiveUnitReferenceType toDataObjectOrArchiveUnitReferenceType(
      RelationRef relationRef) {
    DataObjectOrArchiveUnitReferenceType dooaurt =
        sedav2Factory.createDataObjectOrArchiveUnitReferenceType();

    if (relationRef instanceof ArchiveUnitRef) {
      context.defer(
          () -> {
            ArchiveUnit au = (ArchiveUnit) relationRef.getReference();
            ArchiveUnitType aut = archiveMap.get(au);
            if (aut == null) {
              throw new SipException(
                  "The related referenced archive unit does not exist in the sip");
            }
            dooaurt.setArchiveUnitRefId(aut);
          });
    } else if (relationRef instanceof DataObjectRef) {
      context.defer(
          () -> {
            ArchiveUnit au = (ArchiveUnit) relationRef.getReference();
            ArchiveUnitType aut = archiveMap.get(au);
            if (aut == null) {
              throw new SipException(
                  "The related referenced archive unit does not exist in the sip");
            }
            List<Object> objs = aut.getArchiveUnitOrDataObjectReferenceOrDataObjectGroup();
            Optional<DataObjectRefType> opt =
                objs.stream()
                    .filter(DataObjectRefType.class::isInstance)
                    .map(e -> (DataObjectRefType) e)
                    .findFirst();
            dooaurt.setDataObjectReference(
                opt.orElseThrow(
                    () ->
                        new SipException(
                            "The related referenced data object does not exist in this archive")));
          });
    } else if (relationRef instanceof RepositoryArchiveUnitPID) {
      dooaurt.setRepositoryArchiveUnitPID((String) relationRef.getReference());
    } else if (relationRef instanceof RepositoryObjectPID) {
      dooaurt.setRepositoryObjectPID((String) relationRef.getReference());
    } else if (relationRef instanceof ExternalReference) {
      dooaurt.setExternalReference((String) relationRef.getReference());
    }

    return dooaurt;
  }

  private CustodialHistoryItemType toCustodialHistoryItemType(CustodialItem custodialItem) {
    CustodialHistoryItemType chit = sedav2Factory.createCustodialHistoryItemType();
    ifNotNull(custodialItem.getValue(), chit::setValue);
    ifNotNull(
        custodialItem.getWhen(),
        e -> chit.setWhen(SipUtils.toXmlDateTime(e, custodialItem.getOffsetWhen()).toString()));
    return chit;
  }

  private FormatIdentificationType toFormatIdentificationType(
      String formatId, String formatLitteral, String mimeType) {
    FormatIdentificationType fit = sedav2Factory.createFormatIdentificationType();
    ifNotNull(formatId, fit::setFormatId);
    ifNotNull(formatLitteral, fit::setFormatLitteral);
    ifNotNull(mimeType, fit::setMimeType);
    return fit;
  }

  private FileInfoType toFileInfoType(FileInfo fileInfo) {
    FileInfoType fit = sedav2Factory.createFileInfoType();

    // Left null when blank: the zip task then sets the name of the binary file
    ifNotBlank(fileInfo.getFilename(), fit::setFilename);
    ifNotNull(fileInfo.getCreatingApplicationName(), fit::setCreatingApplicationName);
    ifNotNull(fileInfo.getCreatingApplicationVersion(), fit::setCreatingApplicationVersion);
    ifNotNull(fileInfo.getCreatingOs(), fit::setCreatingOs);
    ifNotNull(fileInfo.getCreatingOsVersion(), fit::setCreatingOsVersion);
    ifNotNull(
        fileInfo.getDateCreatedByApplication(),
        e ->
            fit.setDateCreatedByApplication(
                SipUtils.toXmlDateTime(e, fileInfo.getOffsetDateCreatedByApplication())));
    ifNotNull(
        fileInfo.getLastModified(),
        e -> fit.setLastModified(SipUtils.toXmlDateTime(e, fileInfo.getOffsetLastModified())));
    return fit;
  }

  private UpdateOperationType toUpdateOperationType(UpdateOperation updateOperation) {
    UpdateOperationType uopt = sedav2Factory.createUpdateOperationType();
    if (StringUtils.isNotBlank(updateOperation.getSystemId())) {
      uopt.setSystemId(updateOperation.getSystemId());
    } else if (StringUtils.isNotBlank(updateOperation.getMetadataName())
        && StringUtils.isNotBlank(updateOperation.getMetadataValue())) {
      ArchiveUnitIdentifierKeyType auikt = sedav2Factory.createArchiveUnitIdentifierKeyType();
      auikt.setMetadataName(updateOperation.getMetadataName());
      auikt.setMetadataValue(updateOperation.getMetadataValue());
      uopt.setArchiveUnitIdentifierKey(auikt);
    } else {
      throw new SipException("UpdateOperation mandates non blank values");
    }
    return uopt;
  }

  private AccessRuleType toAccessRuleType(AccessRules accessRule) {
    AccessRuleType art = sedav2Factory.createAccessRuleType();

    for (Rule rule : accessRule.getRules()) {
      art.getRuleAndStartDate().add(toRuleIdType(rule.getName()));
      if (rule.getStartDate() != null) {
        art.getRuleAndStartDate().add(SipUtils.toXmlDate(rule.getStartDate()));
      }
    }

    // xsd:choice : you cannot set PreventInheritance and PreventRuleNames
    ifNotNull(accessRule.isPreventInheritance(), art::setPreventInheritance);
    accessRule.getPreventRuleNames().forEach(e -> art.getRefNonRuleId().add(toRuleIdType(e)));
    return art;
  }

  private ClassificationRuleType toClassificationRuleType(ClassificationRules classificationRule) {
    ClassificationRuleType art = sedav2Factory.createClassificationRuleType();

    for (Rule rule : classificationRule.getRules()) {
      art.getRuleAndStartDate().add(toRuleIdType(rule.getName()));
      if (rule.getStartDate() != null) {
        art.getRuleAndStartDate().add(SipUtils.toXmlDate(rule.getStartDate()));
      }
    }

    // xsd:choice : you cannot set PreventInheritance and PreventRuleNames
    ifNotNull(classificationRule.isPreventInheritance(), art::setPreventInheritance);
    classificationRule
        .getPreventRuleNames()
        .forEach(e -> art.getRefNonRuleId().add(toRuleIdType(e)));

    ifNotNull(classificationRule.getClassificationLevel(), art::setClassificationLevel);
    ifNotNull(classificationRule.getClassificationOwner(), art::setClassificationOwner);
    ifNotNull(classificationRule.getClassificationAudience(), art::setClassificationAudience);
    ifNotNull(
        classificationRule.getClassificationReassessingDate(),
        s -> art.setClassificationReassessingDate(SipUtils.toXmlDate(s)));
    return art;
  }

  // Note the HoldRuleGroup was "unwrapped" in the HoldRuleType in the xsd
  private HoldRuleType toHoldRuleType(HoldRules holdRule) {
    HoldRuleType art = sedav2Factory.createHoldRuleType();

    for (HoldRule rule : holdRule.getRules()) {
      List<JAXBElement<?>> elts = art.getRuleAndStartDateAndHoldEndDate();

      QName qrule = new QName(EXT_NS, "Rule");
      String name = rule.getName();
      elts.add(new JAXBElement<>(qrule, String.class, name));
      if (rule.getStartDate() != null) {
        QName qstartdate = new QName(EXT_NS, "StartDate");
        XMLGregorianCalendar startDate = SipUtils.toXmlDate(rule.getStartDate());
        elts.add(new JAXBElement<>(qstartdate, XMLGregorianCalendar.class, startDate));
      }
      if (rule.getHoldEndDate() != null) {
        QName qholdenddate = new QName(EXT_NS, "HoldEndDate");
        XMLGregorianCalendar startDate = SipUtils.toXmlDate(rule.getHoldEndDate());
        elts.add(new JAXBElement<>(qholdenddate, XMLGregorianCalendar.class, startDate));
      }
      if (rule.getHoldOwner() != null) {
        QName qowner = new QName(EXT_NS, "HoldOwner");
        String owner = rule.getHoldOwner();
        elts.add(new JAXBElement<>(qowner, String.class, owner));
      }
      if (rule.getHoldReassessingDate() != null) {
        QName qreassessingDate = new QName(EXT_NS, "HoldReassessingDate");
        XMLGregorianCalendar reassessingDate = SipUtils.toXmlDate(rule.getHoldReassessingDate());
        elts.add(new JAXBElement<>(qreassessingDate, XMLGregorianCalendar.class, reassessingDate));
      }
      if (rule.getHoldReason() != null) {
        QName qreason = new QName(EXT_NS, "HoldReason");
        String reason = rule.getHoldReason();
        elts.add(new JAXBElement<>(qreason, String.class, reason));
      }
      if (rule.getPreventRearrangement() != null) {
        QName qp = new QName(EXT_NS, "PreventRearrangement");
        Boolean p = rule.getPreventRearrangement();
        elts.add(new JAXBElement<>(qp, Boolean.class, p));
      }
    }

    // xsd:choice : you cannot set PreventInheritance and PreventRuleNames
    ifNotNull(holdRule.isPreventInheritance(), art::setPreventInheritance);
    holdRule.getPreventRuleNames().forEach(e -> art.getRefNonRuleId().add(toRuleIdType(e)));

    return art;
  }

  private DisseminationRuleType toDisseminationRuleType(DisseminationRules disseminationRule) {
    DisseminationRuleType art = sedav2Factory.createDisseminationRuleType();

    for (Rule rule : disseminationRule.getRules()) {
      art.getRuleAndStartDate().add(toRuleIdType(rule.getName()));
      if (rule.getStartDate() != null) {
        art.getRuleAndStartDate().add(SipUtils.toXmlDate(rule.getStartDate()));
      }
    }

    // xsd:choice : you cannot set PreventInheritance and PreventRuleNames
    ifNotNull(disseminationRule.isPreventInheritance(), art::setPreventInheritance);
    disseminationRule
        .getPreventRuleNames()
        .forEach(e -> art.getRefNonRuleId().add(toRuleIdType(e)));
    return art;
  }

  private ReuseRuleType toReuseRuleType(ReuseRules reuseRule) {
    ReuseRuleType art = sedav2Factory.createReuseRuleType();

    for (Rule rule : reuseRule.getRules()) {
      art.getRuleAndStartDate().add(toRuleIdType(rule.getName()));
      if (rule.getStartDate() != null) {
        art.getRuleAndStartDate().add(SipUtils.toXmlDate(rule.getStartDate()));
      }
    }

    // xsd:choice : you cannot set PreventInheritance and PreventRuleNames
    ifNotNull(reuseRule.isPreventInheritance(), art::setPreventInheritance);
    reuseRule.getPreventRuleNames().forEach(e -> art.getRefNonRuleId().add(toRuleIdType(e)));
    return art;
  }

  private AppraisalRuleType toAppraisalRuleType(AppraisalRules appraisalRule) {
    AppraisalRuleType art = sedav2Factory.createAppraisalRuleType();
    for (Rule rule : appraisalRule.getRules()) {
      art.getRuleAndStartDate().add(toRuleIdType(rule.getName()));
      if (rule.getStartDate() != null) {
        art.getRuleAndStartDate().add(SipUtils.toXmlDate(rule.getStartDate()));
      }
    }

    // xsd:choice : you cannot set PreventInheritance and PreventRuleNames
    ifNotNull(appraisalRule.isPreventInheritance(), art::setPreventInheritance);
    appraisalRule.getPreventRuleNames().forEach(e -> art.getRefNonRuleId().add(toRuleIdType(e)));

    String action = appraisalRule.getFinalAction();
    if ("Keep".equals(action)) {
      art.setFinalAction(FinalActionAppraisalCodeType.KEEP);
    } else if ("Destroy".equals(action)) {
      art.setFinalAction(FinalActionAppraisalCodeType.DESTROY);
    }

    if (appraisalRule.getDuration() != null) {
      context.unsupported("Duration", "SEDA 2.2 does not support Duration");
    }
    return art;
  }

  private StorageRuleType toStorageRuleType(StorageRules storageRule) {
    StorageRuleType art = sedav2Factory.createStorageRuleType();
    for (Rule rule : storageRule.getRules()) {
      art.getRuleAndStartDate().add(toRuleIdType(rule.getName()));
      if (rule.getStartDate() != null) {
        art.getRuleAndStartDate().add(SipUtils.toXmlDate(rule.getStartDate()));
      }
    }

    // xsd:choice : you cannot set PreventInheritance and PreventRuleNames
    ifNotNull(storageRule.isPreventInheritance(), art::setPreventInheritance);
    storageRule.getPreventRuleNames().forEach(e -> art.getRefNonRuleId().add(toRuleIdType(e)));

    String action = storageRule.getFinalAction();
    if (action != null) {
      switch (action) {
        case "Copy" -> art.setFinalAction(FinalActionStorageCodeType.COPY);
        case "RestrictAccess" -> art.setFinalAction(FinalActionStorageCodeType.RESTRICT_ACCESS);
        case "Transfer" -> art.setFinalAction(FinalActionStorageCodeType.TRANSFER);
        default -> throw new SipException(String.format("Unknown final action %s", action));
      }
    }

    return art;
  }

  private RuleIdType toRuleIdType(String value) {
    RuleIdType rit = sedav2Factory.createRuleIdType();
    rit.setValue(value);
    return rit;
  }

  private EventLogBookOgType toEventLogBookOgType(Event event) {
    return fillEventType(sedav2Factory.createEventLogBookOgType(), event);
  }

  private EventType toEventType(Event event) {
    return fillEventType(sedav2Factory.createEventType(), event);
  }

  private <T extends EventType> T fillEventType(T et, Event event) {
    requirements.check(event);
    ifNotNull(event.getIdentifier(), et::setEventIdentifier);
    ifNotNull(
        event.getDateTime(),
        e -> et.setEventDateTime(SipUtils.toXmlDateTime(e, event.getOffsetDateTime()).toString()));
    ifNotNull(event.getDetail(), e -> et.setEventDetail(toTextType(e)));
    ifNotNull(event.getDetailData(), et::setEventDetailData);
    ifNotNull(event.getOutcome(), et::setOutcome);
    ifNotNull(event.getOutcomeDetail(), et::setOutcomeDetail);
    ifNotNull(event.getOutcomeDetailMessage(), et::setOutcomeDetailMessage);
    ifNotNull(event.getType(), et::setEventType);
    ifNotNull(event.getTypeCode(), et::setEventTypeCode);
    return et;
  }

  private AgentType toAgentType(Agent agent) {
    requirements.check(agent);
    AgentType at = sedav2Factory.createAgentType();
    ifNotBlank(agent.getFirstName(), at::setFirstName);
    ifNotBlank(agent.getBirthName(), at::setBirthName);
    ifNotBlank(agent.getFullName(), at::setFullName);
    ifNotBlank(agent.getGivenName(), at::setGivenName);
    ifNotBlank(agent.getGender(), at::setGender);
    ifNotBlank(agent.getCorpName(), at::setCorpname);
    ifNotNull(agent.getBirthDate(), e -> at.setBirthDate(SipUtils.toXmlDate(e)));
    ifNotNull(agent.getDeathDate(), e -> at.setDeathDate(SipUtils.toXmlDate(e)));
    ifNotNull(agent.getBirthPlace(), e -> at.setBirthPlace(toPlaceType(e)));
    ifNotNull(agent.getDeathPlace(), e -> at.setDeathPlace(toPlaceType(e)));
    at.getNationality().addAll(agent.getNationalities());
    at.getIdentifier().addAll(agent.getIdentifiers());
    agent.getFunctions().forEach(e -> at.getFunction().add(toTextType(e)));
    agent.getActivities().forEach(e -> at.getActivity().add(toTextType(e)));
    agent.getPositions().forEach(e -> at.getPosition().add(toTextType(e)));
    agent.getRoles().forEach(e -> at.getRole().add(toTextType(e)));
    agent.getMandates().forEach(e -> at.getMandate().add(toTextType(e)));
    return at;
  }

  // L'objet signé peut être porté par une unité qui n'est pas encore convertie
  private void setSignatures(ArchiveUnit unit, DescriptiveMetadataContentType dmct) {
    for (Signature signature : unit.getSignatures()) {
      context.defer(
          () -> ifNotNull(toSignatureType(signature, unit), st -> dmct.getSignature().add(st)));
    }
  }

  private SignatureType toSignatureType(Signature signature, ArchiveUnit unit) {
    requirements.check(signature);

    DataObjectRef signedObject = signature.getSignedObject();
    DataObjectGroupType dogt =
        objectGroupMap.get(signedObject == null ? unit : signedObject.getReference());
    if (dogt == null) {
      context.unsupported(
          "Signature", "The signed referenced object does not exist in this archive");
      return null;
    }

    ReferencedObjectType rot = sedav2Factory.createReferencedObjectType();
    rot.setSignedObjectId(dogt);
    rot.setSignedObjectDigest(toSignedObjectDigest(signature, dogt));

    SignatureType st = sedav2Factory.createSignatureType();
    signature.getSigners().forEach(e -> st.getSigner().add(toSignerType(e)));
    ifNotNull(signature.getValidator(), e -> st.setValidator(toValidatorType(e)));
    st.setReferencedObject(rot);

    return st;
  }

  private MessageDigestBinaryObjectType toSignedObjectDigest(
      Signature signature, DataObjectGroupType dogt) {
    MessageDigestBinaryObjectType mdbot = sedav2Factory.createMessageDigestBinaryObjectType();
    mdbot.setAlgorithm(signature.getDigestAlgorithm());
    if (StringUtils.isNotBlank(signature.getDigestValue())) {
      mdbot.setValue(signature.getDigestValue());
      return mdbot;
    }

    // L'original est toujours le premier objet binaire du groupe. A défaut d'original, on ne sait
    // quel objet est signé que si le groupe n'en contient qu'un
    List<BinaryDataObjectType> binaries =
        dogt.getBinaryDataObjectOrPhysicalDataObject().stream()
            .filter(BinaryDataObjectType.class::isInstance)
            .map(BinaryDataObjectType.class::cast)
            .toList();
    if (binaries.size() == 1
        || !binaries.isEmpty()
            && Strings.CS.startsWith(
                binaries.getFirst().getDataObjectVersion(), BinaryDataObject.BINARY_MASTER)) {
      // L'empreinte est partagée et non copiée : sa valeur n'est calculée que par la tâche de zip
      return binaries.getFirst().getMessageDigest();
    }

    context.unsupported(
        "SignedObjectDigest",
        "The Signature has no digest, and the digest of the signed object cannot be determined");
    // La signature vaut mieux que son empreinte : le schéma n'impose que l'algorithme
    return mdbot;
  }

  private void setSigningMetadata(ArchiveUnit unit, DescriptiveMetadataContentType dmct) {

    SigningInformation signing = unit.getSigningInformation();

    if (signing == null || signing.isEmpty()) {
      return;
    }

    SigningInformationType sit = sedav2Factory.createSigningInformationType();

    List<SigningRole> roles = signing.getSigningRoles();
    roles.forEach(e -> sit.getSigningRole().add(SigningRoleType.valueOf(e.toString())));

    List<DetachedSigningRole> droles = signing.getDetachedSigningRoles();
    droles.forEach(
        e -> sit.getDetachedSigningRole().add(DetachedSigningRoleType.valueOf(e.toString())));

    signing.getSignedDocumentReferenceIds().forEach(e -> sit.getSignedDocumentReferenceId().add(e));

    // L'identifiant de l'unité référencée n'est connu qu'une fois toutes les unités converties
    for (ArchiveUnitRef ref : signing.getSignedDocumentReferences()) {
      context.defer(
          () -> {
            ArchiveUnitType reference = archiveMap.get(ref.getReference());
            if (reference == null) {
              throw new SipException(
                  "The archive unit of the signed document does not exist in the sip");
            }
            sit.getSignedDocumentReferenceId().add(reference.getId());
          });
    }

    signing
        .getTimestampingInformations()
        .forEach(
            e -> {
              TimestampingInformationType tit = sedav2Factory.createTimestampingInformationType();
              ifNotNull(
                  e.getTimeStamp(),
                  f -> tit.setTimeStamp(SipUtils.toXmlDateTime(f, e.getOffsetTimeStamp())));
              ifNotNull(
                  e.getAdditionalTimestampingInformation(),
                  tit::setAdditionalTimestampingInformation);
              sit.getTimestampingInformation().add(tit);
            });

    if (!signing.getAdditionalProofInformation().isEmpty()) {
      AdditionalProofType apt = sedav2Factory.createAdditionalProofType();
      signing
          .getAdditionalProofInformation()
          .forEach(e -> apt.getAdditionalProofInformation().add(e));
      sit.getAdditionalProof().add(apt);
    }

    signing
        .getSignatureDescriptions()
        .forEach(
            e -> {
              SignatureDescriptionType sdt = sedav2Factory.createSignatureDescriptionType();
              ifNotNull(e.getSigningType(), sdt::setSigningType);
              ifNotNull(e.getSigner(), f -> sdt.setSigner(toSignerType(f)));
              ifNotNull(e.getValidator(), f -> sdt.setValidator(toValidatorType(f)));
              sit.getSignatureDescription().add(sdt);
            });

    if (!signing.getExtendedElements().isEmpty()) {
      ExtendedType et = sedav2Factory.createExtendedType();
      signing.getExtendedElements().forEach(e -> et.getAny().add(toNode(e)));
      sit.setExtended(et);
    }

    requirements.check(signing);
    dmct.setSigningInformation(sit);
  }

  private SignerType toSignerType(Signer signer) {
    requirements.check(signer);
    SignerType st = sedav2Factory.createSignerType();
    ifNotBlank(signer.getFirstName(), st::setFirstName);
    ifNotBlank(signer.getBirthName(), st::setBirthName);
    ifNotBlank(signer.getFullName(), st::setFullName);
    ifNotBlank(signer.getGivenName(), st::setGivenName);
    ifNotBlank(signer.getGender(), st::setGender);
    ifNotBlank(signer.getCorpName(), st::setCorpname);
    ifNotNull(signer.getBirthDate(), e -> st.setBirthDate(SipUtils.toXmlDate(e)));
    ifNotNull(signer.getDeathDate(), e -> st.setDeathDate(SipUtils.toXmlDate(e)));
    ifNotNull(signer.getBirthPlace(), e -> st.setBirthPlace(toPlaceType(e)));
    ifNotNull(signer.getDeathPlace(), e -> st.setDeathPlace(toPlaceType(e)));
    ifNotNull(
        signer.getSigningTime(),
        e -> st.setSigningTime(SipUtils.toXmlDateTime(e, signer.getOffsetSigningTime())));

    st.getNationality().addAll(signer.getNationalities());
    st.getIdentifier().addAll(signer.getIdentifiers());
    signer.getFunctions().forEach(e -> st.getFunction().add(toTextType(e)));
    signer.getActivities().forEach(e -> st.getActivity().add(toTextType(e)));
    signer.getPositions().forEach(e -> st.getPosition().add(toTextType(e)));
    signer.getRoles().forEach(e -> st.getRole().add(toTextType(e)));
    signer.getMandates().forEach(e -> st.getMandate().add(toTextType(e)));
    return st;
  }

  private ValidatorType toValidatorType(Validator validator) {
    requirements.check(validator);
    ValidatorType vt = sedav2Factory.createValidatorType();
    ifNotBlank(validator.getFirstName(), vt::setFirstName);
    ifNotBlank(validator.getBirthName(), vt::setBirthName);
    ifNotBlank(validator.getFullName(), vt::setFullName);
    ifNotBlank(validator.getGivenName(), vt::setGivenName);
    ifNotBlank(validator.getGender(), vt::setGender);
    ifNotBlank(validator.getCorpName(), vt::setCorpname);
    ifNotNull(validator.getBirthDate(), e -> vt.setBirthDate(SipUtils.toXmlDate(e)));
    ifNotNull(validator.getDeathDate(), e -> vt.setDeathDate(SipUtils.toXmlDate(e)));
    ifNotNull(validator.getBirthPlace(), e -> vt.setBirthPlace(toPlaceType(e)));
    ifNotNull(validator.getDeathPlace(), e -> vt.setDeathPlace(toPlaceType(e)));
    ifNotNull(
        validator.getValidationTime(),
        e -> vt.setValidationTime(SipUtils.toXmlDateTime(e, validator.getOffsetValidationTime())));

    vt.getNationality().addAll(validator.getNationalities());
    vt.getIdentifier().addAll(validator.getIdentifiers());
    validator.getFunctions().forEach(e -> vt.getFunction().add(toTextType(e)));
    validator.getActivities().forEach(e -> vt.getActivity().add(toTextType(e)));
    validator.getPositions().forEach(e -> vt.getPosition().add(toTextType(e)));
    validator.getRoles().forEach(e -> vt.getRole().add(toTextType(e)));
    validator.getMandates().forEach(e -> vt.getMandate().add(toTextType(e)));
    return vt;
  }

  private BirthOrDeathPlaceType toPlaceType(Place place) {
    BirthOrDeathPlaceType bodpt = sedav2Factory.createBirthOrDeathPlaceType();
    ifNotBlank(place.getAddress(), bodpt::setAddress);
    ifNotBlank(place.getCity(), bodpt::setCity);
    ifNotBlank(place.getCountry(), bodpt::setCountry);
    ifNotBlank(place.getGeogName(), bodpt::setGeogname);
    ifNotBlank(place.getPostalCode(), bodpt::setPostalCode);
    ifNotBlank(place.getRegion(), bodpt::setRegion);
    return bodpt;
  }

  private CodeListVersionsType toCodeListVersionsType(CodeListVersions code) {
    CodeListVersionsType clvt = sedav2Factory.createCodeListVersionsType();
    clvt.setId(code.getId());

    if (code.getSignatureStatusCodeListVersion() != null) {
      context.unsupported(
          "SignatureStatusCodeListVersion",
          "SEDA 2.2 does not support SignatureStatusCodeListVersion");
    }
    if (code.getFileEncodingCodeListVersion() != null) {
      context.unsupported(
          "FileEncodingCodeListVersion", "SEDA 2.2 does not support FileEncodingCodeListVersion");
    }

    ifNotBlank(
        code.getAuthorizationReasonCodeListVersion(),
        e -> clvt.setAuthorizationReasonCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getFileFormatCodeListVersion(), e -> clvt.setFileFormatCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getMessageDigestAlgorithmCodeListVersion(),
        e -> clvt.setMessageDigestAlgorithmCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getRelationshipCodeListVersion(),
        e -> clvt.setRelationshipCodeListVersion(toCodeType(e)));
    ifNotBlank(code.getReplyCodeListVersion(), e -> clvt.setReplyCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getMimeTypeCodeListVersion(), e -> clvt.setMimeTypeCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getEncodingCodeListVersion(), e -> clvt.setEncodingCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getCompressionAlgorithmCodeListVersion(),
        e -> clvt.setCompressionAlgorithmCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getDataObjectVersionCodeListVersion(),
        e -> clvt.setDataObjectVersionCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getStorageRuleCodeListVersion(),
        e -> clvt.setStorageRuleCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getAppraisalRuleCodeListVersion(),
        e -> clvt.setAppraisalRuleCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getAccessRuleCodeListVersion(), e -> clvt.setAccessRuleCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getDisseminationRuleCodeListVersion(),
        e -> clvt.setDisseminationRuleCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getReuseRuleCodeListVersion(), e -> clvt.setReuseRuleCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getClassificationRuleCodeListVersion(),
        e -> clvt.setClassificationRuleCodeListVersion(toCodeType(e)));
    ifNotBlank(
        code.getAcquisitionInformationCodeListVersion(),
        e -> clvt.setAcquisitionInformationCodeListVersion(toCodeType(e)));

    return clvt;
  }

  private LevelType toLevelType(String levelType) {
    try {
      return LevelType.fromValue(levelType);
    } catch (IllegalArgumentException iae) {
      throw new SipException("SEDA 2.2 does not support the level type: " + levelType, iae);
    }
  }

  private LegalStatusType toLegalStatus(String legalStatusType) {
    try {
      return LegalStatusType.fromValue(legalStatusType);
    } catch (IllegalArgumentException iae) {
      throw new SipException(
          "SEDA 2.2 does not support the legal status : " + legalStatusType, iae);
    }
  }

  private CodeType toCodeType(String codeType) {
    CodeType ct = sedav2Factory.createCodeType();
    ct.setValue(codeType);
    return ct;
  }

  private OrganizationDescriptiveMetadataType toOrganizationDescriptiveMetadata(Agency agency) {
    if (StringUtils.isBlank(agency.getName())) {
      if (!agency.getElements().isEmpty()) {
        context.omitted(
            "OrganizationDescriptiveMetadata",
            "The elements of an agency are only written if the agency has a name");
      }
      return null;
    }

    OrganizationDescriptiveMetadataType odmt =
        sedav2Factory.createOrganizationDescriptiveMetadataType();
    odmt.getAny().add(toNode(new Element("Name", agency.getName())));
    agency.getElements().forEach(e -> odmt.getAny().add(toNode(e)));
    return odmt;
  }

  private OrganizationType toOrganizationType(Agency agency) {
    OrganizationType ot = sedav2Factory.createOrganizationType();
    ot.setIdentifier(toIdentifierType(agency.getIdentifier()));
    ot.setOrganizationDescriptiveMetadata(toOrganizationDescriptiveMetadata(agency));
    return ot;
  }

  private OrganizationWithIdType toOrganizationWithIdType(Agency agency) {
    OrganizationWithIdType ot = sedav2Factory.createOrganizationWithIdType();
    ot.setIdentifier(toIdentifierType(agency.getIdentifier()));
    ot.setOrganizationDescriptiveMetadata(toOrganizationDescriptiveMetadata(agency));
    return ot;
  }

  private IdentifierType toIdentifierType(String identifier) {
    IdentifierType it = sedav2Factory.createIdentifierType();
    it.setValue(identifier);
    return it;
  }

  private SignatureMessageType toSignatureMessageType(ArchiveTransfer transfer) {
    SignatureMessageType st = sedav2Factory.createSignatureMessageType();
    ifNotNull(transfer.getSignature(), e -> st.getAny().add(toNode(new Element("Format", e))));
    transfer.getSignatureElements().forEach(e -> st.getAny().add(toNode(e)));
    return st;
  }

  private TextType toTextType(String text) {
    TextType tt = sedav2Factory.createTextType();
    tt.setValue(text);
    return tt;
  }

  private CoverageType toCoverageType(ArchiveUnit unit) {
    List<String> spatials = unit.getSpatialCoverages();
    List<String> temporals = unit.getTemporalCoverages();
    List<String> juridictionals = unit.getJuridictionalCoverages();

    if (spatials.isEmpty() && temporals.isEmpty() && juridictionals.isEmpty()) {
      return null;
    }

    CoverageType ct = sedav2Factory.createCoverageType();
    spatials.forEach(e -> ct.getSpatial().add(toTextType(e)));
    temporals.forEach(e -> ct.getTemporal().add(toTextType(e)));
    juridictionals.forEach(e -> ct.getJuridictional().add(toTextType(e)));
    return ct;
  }

  private TextType toTextType(Text text) {
    TextType tt = sedav2Factory.createTextType();
    tt.setValue(text.getMessage());
    tt.setLang(text.getLang());
    return tt;
  }

  private KeywordsType toKeywordType(Tag tag) {
    KeywordsType kt = sedav2Factory.createKeywordsType();
    kt.setKeywordReference(toIdentifierType(tag.key()));
    kt.setKeywordContent(toTextType(tag.value()));
    return kt;
  }

  private String incAndGetCounter() {
    return "ID" + idCounter.incrementAndGet();
  }

  private class ZipTask implements Callable<Void> {

    private final ArchiveUnit unit;
    private final Supplier<Path> pathSupplier;
    private final boolean removePath;
    private final BinaryDataObjectType bdot;
    private final boolean identifyFileFormat;

    /**
     * Instantiates a new Zip task.
     *
     * @param unit the archive unit of the binary, used to report errors
     * @param pathSupplier the supplier of the binary path, called when the task runs
     * @param removePath whether the binary file is deleted once zipped
     * @param identifyFileFormat whether the format of the binary file is identified
     * @param bdot the bdot
     */
    public ZipTask(
        ArchiveUnit unit,
        Supplier<Path> pathSupplier,
        boolean removePath,
        boolean identifyFileFormat,
        BinaryDataObjectType bdot) {
      this.unit = unit;
      this.pathSupplier = pathSupplier;
      this.removePath = removePath;
      this.identifyFileFormat = identifyFileFormat;
      this.bdot = bdot;
    }

    private Path zip(Path binaryPath, String entryName) throws IOException {

      Path docEntry = zipArchive.getPath("Content");
      if (Files.notExists(docEntry)) {
        try {
          Files.createDirectories(docEntry);
        } catch (FileAlreadyExistsException ex) {
          LOGGER.warn("zip: ", ex);
        }
      }

      Path zipEntry = docEntry.resolve(entryName);
      try (OutputStream out = Files.newOutputStream(zipEntry, StandardOpenOption.CREATE_NEW)) {
        Files.copy(binaryPath, out);
      }

      return zipEntry;
    }

    @Override
    public Void call() {
      MessageDigestBinaryObjectType mdbot = bdot.getMessageDigest();
      Path binaryPath = null;

      try {
        binaryPath = pathSupplier.get();
        String filename = binaryPath.getFileName().toString();

        FileInfoType fileInfoType = bdot.getFileInfo();
        if (fileInfoType != null && fileInfoType.getFilename() == null) {
          fileInfoType.setFilename(filename);
        }

        // Compute Digest
        String digest = SipUtils.digestHex(binaryPath, mdbot.getAlgorithm());
        mdbot.setValue(digest);

        final var sanitizedFileName = SipUtils.sanitizeFileName(filename);
        final var binaryFileName = UUID.randomUUID() + "_" + sanitizedFileName;

        // Add binary file to zip
        if (zipArchive != null) {
          Path zipEntry = zip(binaryPath, binaryFileName);
          long size = (long) Files.getAttribute(zipEntry, "zip:size");
          bdot.setSize(BigInteger.valueOf(size));
          bdot.setUri(zipEntry.toString());
        } else {
          bdot.setSize(BigInteger.valueOf(Files.size(binaryPath)));
          bdot.setUri("Content/" + binaryFileName);
        }

        FormatIdentificationType fit = bdot.getFormatIdentification();
        if (fit == null || StringUtils.isBlank(fit.getFormatId())) {
          processFileFormatIdentification(binaryPath);
        }

        if (removePath) Files.delete(binaryPath);
      } catch (Exception ex) {
        try {
          if (removePath && binaryPath != null) Files.deleteIfExists(binaryPath);
        } catch (IOException ioex) {
          // Ignore
        }
        throw ConversionContext.failure("Fail to complete ZipTask for " + binaryPath, ex, unit);
      }

      // Void
      return null;
    }

    private void processFileFormatIdentification(Path binaryPath) {
      if (identifyFileFormat) {
        // Note. The Signature Identifier does not fully support NIO2 (i.e. does not work with
        // jimfs)
        String ext = FilenameUtils.getExtension(binaryPath.getFileName().toString());
        List<IdentificationResult> results =
            DroidUtils.matchBinarySignatures(binaryPath, ext, true);
        if (results.isEmpty()) {
          bdot.setFormatIdentification(toFormatIdentificationType("Unknown", null, null));
        } else {
          IdentificationResult r = results.getFirst();
          String name =
              StringUtils.isAllBlank(r.getName(), r.getVersion())
                  ? null
                  : StringUtils.trim(r.getName() + " " + r.getVersion());
          String mimeType = StringUtils.isBlank(r.getMimeType()) ? null : r.getMimeType();
          bdot.setFormatIdentification(toFormatIdentificationType(r.getPuid(), name, mimeType));
        }

      } else {
        bdot.setFormatIdentification(new FormatIdentificationType());
      }
    }
  }
}
