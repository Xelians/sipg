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

package fr.xelians.sipg.service.sedav2.seda23;

import fr.gouv.culture.archivesdefrance.seda.v23.ArchiveDeliveryRequestReplyType;
import fr.gouv.culture.archivesdefrance.seda.v23.ArchiveTransferType;
import fr.xelians.sipg.model.ArchiveDeliveryRequestReply;
import fr.xelians.sipg.model.ArchiveTransfer;
import fr.xelians.sipg.service.common.ConversionContext;
import fr.xelians.sipg.service.sedav2.*;
import fr.xelians.sipg.utils.ByteArrayInOutStream;
import fr.xelians.sipg.utils.SipException;
import fr.xelians.sipg.utils.SipUtils;
import fr.xelians.sipg.utils.XmlSecurity;
import jakarta.xml.bind.*;
import jakarta.xml.bind.util.JAXBSource;
import java.io.*;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import javax.xml.transform.Source;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;
import org.glassfish.jaxb.runtime.marshaller.NamespacePrefixMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xml.sax.SAXException;

public class Sedav23Adapter implements SedaAdapter {

  private static final String HTTP_WWW_W3_ORG_XML_XML_SCHEMA_V1_1 =
      "http://www.w3.org/XML/XMLSchema/v1.1";

  /**
   * @deprecated utiliser {@link XmlSecurity#harden} pour durcir les parseurs XML.
   */
  @Deprecated
  public static final String HTTP_APACHE_ORG_XML_FEATURES_DISALLOW_DOCTYPE_DECL =
      XmlSecurity.DISALLOW_DOCTYPE;

  private static final Logger LOGGER = LoggerFactory.getLogger(Sedav23Adapter.class);

  public static final Sedav23Adapter INSTANCE = new Sedav23Adapter();

  private static final JAXBContext sedaContext;
  private static final Schema sedaSchema;

  private static final NamespacePrefixMapper namespaceMapper =
      new NamespacePrefixMapper() {
        public String getPreferredPrefix(
            String namespaceUri, String suggestion, boolean requirePrefix) {
          return !requirePrefix && "fr:gouv:culture:archivesdefrance:seda:v2.3".equals(namespaceUri)
              ? ""
              : "ns";
        }
      };

  static {
    // Provide flattened schema in resource
    try (InputStream is1 = SipUtils.resourceAsStream("seda-vitam-2.3-full.xsd");
        InputStream is2 = SipUtils.resourceAsStream("xml.xsd");
        InputStream is3 = SipUtils.resourceAsStream("xlink.xsd")) {
      SchemaFactory sf =
          XmlSecurity.harden(SchemaFactory.newInstance(HTTP_WWW_W3_ORG_XML_XML_SCHEMA_V1_1));
      sf.setResourceResolver(new SedaResolver(is2, is3));
      sedaSchema = sf.newSchema(new StreamSource(is1));
      sedaContext =
          JAXBContext.newInstance(fr.gouv.culture.archivesdefrance.seda.v23.ObjectFactory.class);
    } catch (IOException | JAXBException | SAXException ex) {
      throw new SipException("Unable to initialize XSD Schemas, JAXBContext and Marshaller", ex);
    }
  }

  private Sedav23Adapter() {}

  private static ConversionContext newContext(SedaConfig config) {
    return new ConversionContext(config.strict(), config.omissionListener());
  }

  @Override
  public void write(
      ArchiveTransfer transfer, Validator validator, Path zipPath, SedaConfig config) {

    ConversionContext context = newContext(config);
    SedaUnitLocator locator = new SedaUnitLocator(context, LOGGER.isDebugEnabled());
    try (FileSystem zipArchive = SipUtils.newZipFileSystem(zipPath, config.useMemory())) {
      ArchiveTransferType transferType =
          Sedav23Converter.convertToArchiveTransferType(
              transfer, zipArchive, config, context, new SedaRequirements(config.validate()));
      doWrite(validator, config, zipArchive, transferType, locator);
    } catch (IOException | JAXBException | SAXException | ExecutionException ex) {
      throw ConversionContext.failure(
          "Failed to write archive to " + zipPath, ex, locator.getArchiveUnit());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new SipException("Failed to write archive to " + zipPath, ex);
    }
  }

  @Override
  public void write(
      ArchiveDeliveryRequestReply deliveryRequestReply,
      Validator validator,
      Path zipPath,
      SedaConfig config) {

    ConversionContext context = newContext(config);
    SedaUnitLocator locator = new SedaUnitLocator(context, LOGGER.isDebugEnabled());
    try (FileSystem zipArchive = SipUtils.newZipFileSystem(zipPath, config.useMemory())) {
      ArchiveDeliveryRequestReplyType deliveryRequestReplyType =
          Sedav23Converter.convertToArchiveDeliveryRequestReplyType(
              deliveryRequestReply,
              zipArchive,
              config,
              context,
              new SedaRequirements(config.validate()));
      doWrite(validator, config, zipArchive, deliveryRequestReplyType, locator);
    } catch (IOException | JAXBException | SAXException | ExecutionException ex) {
      throw ConversionContext.failure(
          "Failed to write archive to " + zipPath, ex, locator.getArchiveUnit());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new SipException("Failed to write archive to " + zipPath, ex);
    }
  }

  private static void doWrite(
      Validator validator,
      SedaConfig config,
      FileSystem zipArchive,
      Object content,
      SedaUnitLocator locator)
      throws IOException, SAXException, JAXBException {
    final Path zipEntryPath = zipArchive.getPath("manifest.xml");
    try (OutputStream os = Files.newOutputStream(zipEntryPath)) {

      // Set External Validator
      if (validator != null) {
        validator.validate(newSource(content, locator));
      }

      Marshaller sedaMarshaller = sedaContext.createMarshaller();
      sedaMarshaller.setSchema(config.validate() ? sedaSchema : null);
      sedaMarshaller.setProperty("org.glassfish.jaxb.namespacePrefixMapper", namespaceMapper);
      sedaMarshaller.setProperty(Marshaller.JAXB_FORMATTED_OUTPUT, false);
      sedaMarshaller.setListener(locator);

      if (LOGGER.isDebugEnabled()) {
        sedaMarshaller.setEventHandler(new SedaEventHandler());
      }

      // Marshall & prettyPrint
      if (config.format()) {
        // JAXB_FORMATTED_OUTPUT is buggy and does not format XML with DOM nodes. Hence, this ugly
        // hack...
        ByteArrayInOutStream baios = new ByteArrayInOutStream(1024);
        sedaMarshaller.marshal(content, baios);
        SipUtils.formatXml(baios.getInputStream(), os, config.indent());
      } else {
        sedaMarshaller.marshal(content, os);
      }
    }
  }

  private static JAXBSource newSource(Object content, SedaUnitLocator locator)
      throws JAXBException {
    Marshaller marshaller = sedaContext.createMarshaller();
    marshaller.setListener(locator);
    return new JAXBSource(marshaller, content);
  }

  @Override
  public void validate(ArchiveTransfer archive, Validator validator, SedaConfig config) {
    ConversionContext context = newContext(config);
    SedaUnitLocator locator = new SedaUnitLocator(context, LOGGER.isDebugEnabled());

    try {
      ArchiveTransferType att =
          Sedav23Converter.convertToArchiveTransferType(
              archive, null, config, context, new SedaRequirements(true));
      JAXBSource source = newSource(att, locator);

      Validator sedaValidator = XmlSecurity.harden(sedaSchema.newValidator());
      sedaValidator.validate(source);

      if (validator != null) {
        validator.validate(source);
      }
    } catch (SAXException | IOException | ExecutionException | JAXBException ex) {
      throw ConversionContext.failure("Unable to validate archive", ex, locator.getArchiveUnit());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new SipException("Unable to validate archive", ex);
    }
  }

  @Override
  public void validate(Source source, SedaConfig config) {
    try {
      Validator sedaValidator = XmlSecurity.harden(sedaSchema.newValidator());
      sedaValidator.validate(source);
    } catch (SAXException | IOException ex) {
      throw new SipException("Unable to validate archive", ex);
    }
  }

  @Override
  public InputStream marshal(ArchiveTransfer archiveTransfer, SedaConfig config) {
    try {
      final var archiveTransferType =
          Sedav23Converter.convertToArchiveTransferType(
              archiveTransfer, null, config, newContext(config), new SedaRequirements(false));
      final Marshaller marshaller = sedaContext.createMarshaller();
      marshaller.setProperty("org.glassfish.jaxb.namespacePrefixMapper", namespaceMapper);
      final ByteArrayInOutStream outputStream = new ByteArrayInOutStream();

      marshaller.marshal(archiveTransferType, outputStream);
      return outputStream.getInputStream();

    } catch (ExecutionException | JAXBException exception) {
      throw ConversionContext.failure("Unable to marshal ArchiveTransfer", exception, null);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new SipException("Unable to marshal ArchiveTransfer", exception);
    }
  }

  @Override
  public <T> T unmarshal(InputStream inputStream, Class<T> clazz, SedaConfig config)
      throws JAXBException {
    final Unmarshaller unmarshaller = sedaContext.createUnmarshaller();
    final JAXBElement<T> element =
        unmarshaller.unmarshal(XmlSecurity.newSource(inputStream), clazz);
    return element.getValue();
  }
}
