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
package fr.xelians.sipg.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.xelians.sipg.service.json.JsonService;
import java.util.List;
import org.junit.jupiter.api.Test;

class ArchiveUnitTest {

  /** Test the empty lists that units share are not modified by one of them. */
  @Test
  void testUnitsDoNotShareElements() {
    ArchiveUnit unit = new ArchiveUnit();
    unit.addTag("tag");
    unit.addSystemId("system");
    unit.addTitle("first");
    unit.addTitle("second");

    ArchiveUnit other = new ArchiveUnit();
    assertTrue(other.getTags().isEmpty());
    assertTrue(other.getSystemIds().isEmpty());
    assertTrue(other.getTitles().isEmpty());
    assertTrue(unit.getLanguages().isEmpty());
    assertEquals(
        List.of("first", "second"), unit.getTitles().stream().map(Text::getMessage).toList());
  }

  @Test
  void testRemove() {
    ArchiveUnit unit = new ArchiveUnit();
    assertFalse(unit.removeSystemId("system"));
    unit.addSystemId("system");
    assertTrue(unit.removeSystemId("system"));
    assertTrue(unit.getSystemIds().isEmpty());
  }

  /** Test elements are added to the lists of a unit read from json. */
  @Test
  void testAddAfterJson() {
    ArchiveUnit unit = new ArchiveUnit();
    unit.addTitle("first");
    ArchiveTransfer transfer = new ArchiveTransfer();
    transfer.addArchiveUnit(unit);

    JsonService service = JsonService.getInstance();
    ArchiveUnit read = service.read(service.write(transfer)).getArchiveUnits().getFirst();
    read.addTitle("second");
    read.addSystemId("system");
    assertEquals(
        List.of("first", "second"), read.getTitles().stream().map(Text::getMessage).toList());
    assertEquals(List.of("system"), read.getSystemIds());
  }
}
