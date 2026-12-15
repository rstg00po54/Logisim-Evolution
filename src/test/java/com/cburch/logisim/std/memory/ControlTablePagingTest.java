/*
 * Logisim-evolution - digital logic design tool and simulator
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.std.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Value;
import org.junit.jupiter.api.Test;

class ControlTablePagingTest {
  private static AttributeSet attrs(int opcodeBits) {
    final var attrs = new ControlTable().createAttributeSet();
    attrs.setValue(ControlTable.CTRL_WIDTH, BitWidth.create(32));
    attrs.setValue(ControlTable.OPCODE_WIDTH, BitWidth.create(opcodeBits));
    attrs.setValue(ControlTable.COLUMNS, ControlTable.Columns.parse("RA:4@12,RB:4@16,WA:4@8,ALU:3,WE:1"));
    return attrs;
  }

  @Test
  void followsAllOpcodesAndMapsVisibleCellsToAbsoluteRows() {
    final var attrs = attrs(8);
    assertEquals(16, ControlTable.pageCount(attrs));
    assertEquals(16, ControlTable.visibleRows(attrs));
    for (int op = 0; op < 256; op++) {
      assertEquals(op & 0xf0, ControlTable.firstVisibleRow(attrs, op));
      assertEquals(op, ControlTable.rowAt(attrs, op, 30 + (op & 15) * 10));
    }
    assertEquals(0, ControlTable.firstVisibleRow(attrs, -1));
    assertEquals(-1, ControlTable.rowAt(attrs, 0xff, 29));
    assertEquals(-1, ControlTable.rowAt(attrs, 0xff, 190));
  }

  @Test
  void manualPageDoesNotChangeDecodedOutputs() {
    final var attrs = attrs(8);
    attrs.setValue(ControlTable.CONTENTS, new ControlTable.Contents(java.util.Map.of())
        .with(0x10, 4, 1).with(0x20, 4, 0));
    final var instruction = Value.createKnown(BitWidth.create(32), 0x00032110);
    attrs.setValue(ControlTable.DISPLAY_PAGE, 2);
    assertEquals(0x20, ControlTable.firstVisibleRow(attrs, 0x10));
    assertEquals(0x2f, ControlTable.rowAt(attrs, 0x10, 180));
    assertEquals(1L, ControlTable.output(attrs, instruction, 4).toLongValue());
    assertEquals(2L, ControlTable.output(attrs, instruction, 0).toLongValue());
    attrs.setValue(ControlTable.DISPLAY_PAGE, -1);
    assertEquals(0x10, ControlTable.firstVisibleRow(attrs, 0x10));
  }

  @Test
  void keepsHeightStableAndClampsPagesForNarrowOpcodes() {
    final var table = new ControlTable();
    final var attrs = attrs(4);
    final int height = table.getOffsetBounds(attrs).getHeight();
    attrs.setValue(ControlTable.OPCODE_WIDTH, BitWidth.create(8));
    assertEquals(height, table.getOffsetBounds(attrs).getHeight());
    attrs.setValue(ControlTable.DISPLAY_PAGE, 15);
    assertEquals(height, table.getOffsetBounds(attrs).getHeight());
    attrs.setValue(ControlTable.OPCODE_WIDTH, BitWidth.create(5));
    assertEquals(1, ControlTable.displayPage(attrs, 0));
    attrs.setValue(ControlTable.OPCODE_WIDTH, BitWidth.create(3));
    assertEquals(8, ControlTable.visibleRows(attrs));
    assertEquals(0, ControlTable.firstVisibleRow(attrs, 7));
  }

  @Test
  void isaFormatsMatchInstructionFieldsAndCoverAllBits() {
    final var attrs = attrs(8);
    assertEquals(true, ControlTable.isaView(attrs));
    assertEquals("ADD", ControlTable.isaName(0x10));
    assertEquals("ADDI", ControlTable.isaName(0x11));
    assertEquals("IMM16", ControlTable.isaFields(0x11).get(0).name());
    assertEquals("OFFSET24", ControlTable.isaFields(0x80).get(0).name());
    assertEquals("SYS", ControlTable.isaFields(0xd0).get(1).name());
    assertEquals("UNDEF", ControlTable.isaFields(0x20).get(0).name());
    int defined = 0;
    for (int op = 0; op < 256; op++) {
      if (!ControlTable.isaName(op).isEmpty()) defined++;
      int high = 31;
      for (final var field : ControlTable.isaFields(op)) {
        assertEquals(high, field.high());
        high = field.low() - 1;
      }
      assertEquals(-1, high);
    }
    assertEquals(73, defined);
    attrs.setValue(ControlTable.ISA_VIEW, false);
    assertEquals(false, ControlTable.isaView(attrs));
  }

  @Test
  void marksOnlyConfiguredKnownOpcodesAsImplemented() {
    final var attrs = new ControlTable().createAttributeSet();
    assertEquals(true, ControlTable.isImplemented(attrs, 0x80));
    assertEquals(false, ControlTable.isImplemented(attrs, 0x81));
    assertEquals(false, ControlTable.isImplemented(attrs, 0x8e));

    attrs.setValue(ControlTable.IMPLEMENTED_OPCODES, "80, 81, 0x8D, A0, invalid");
    assertEquals(true, ControlTable.isImplemented(attrs, 0x80));
    assertEquals(true, ControlTable.isImplemented(attrs, 0x81));
    assertEquals(true, ControlTable.isImplemented(attrs, 0x8d));
    assertEquals(false, ControlTable.isImplemented(attrs, 0x8e));
    assertEquals(false, ControlTable.isImplemented(attrs, 0xa0));

    attrs.setValue(ControlTable.ISA_VIEW, false);
    assertEquals(false, ControlTable.isImplemented(attrs, 0x80));
  }

  @Test
  void implementationMarkerTogglesAndLocksOnlyItsInstructionRow() {
    final var attrs = new ControlTable().createAttributeSet();
    assertEquals(true, ControlTable.isRowLocked(attrs, 0x80));
    assertEquals(false, ControlTable.isRowLocked(attrs, 0x81));

    final String withoutJmp = ControlTable.toggleImplementedOpcode(
        attrs.getValue(ControlTable.IMPLEMENTED_OPCODES), 0x80);
    assertEquals("", withoutJmp);
    attrs.setValue(ControlTable.IMPLEMENTED_OPCODES, withoutJmp);
    assertEquals(false, ControlTable.isRowLocked(attrs, 0x80));

    final String withJmpr = ControlTable.toggleImplementedOpcode(withoutJmp, 0x81);
    assertEquals("81", withJmpr);
    attrs.setValue(ControlTable.IMPLEMENTED_OPCODES, withJmpr);
    assertEquals(false, ControlTable.isRowLocked(attrs, 0x80));
    assertEquals(true, ControlTable.isRowLocked(attrs, 0x81));

    final String both = ControlTable.toggleImplementedOpcode(withJmpr, 0x80);
    assertEquals("80,81", both);
    assertEquals("80,81", ControlTable.toggleImplementedOpcode(both, 0x8e));
  }

  @Test
  void controlCellRequiresSelectionBeforeClickToIncrement() {
    assertEquals(false, ControlTable.shouldIncrementOnClick(-1, -1, 2, 3));
    assertEquals(false, ControlTable.shouldIncrementOnClick(2, 3, 2, 4));
    assertEquals(false, ControlTable.shouldIncrementOnClick(2, 3, 3, 3));
    assertEquals(true, ControlTable.shouldIncrementOnClick(2, 3, 2, 3));

    assertEquals(1L, ControlTable.incrementCellValue(0, 1));
    assertEquals(0L, ControlTable.incrementCellValue(1, 1));
    assertEquals(3L, ControlTable.incrementCellValue(2, 2));
    assertEquals(0L, ControlTable.incrementCellValue(3, 2));
    assertEquals(16L, ControlTable.incrementCellValue(15, 4));
  }

  @Test
  void manualPreviewIsIndependentOfLiveOpcode() {
    final var attrs = attrs(8);
    attrs.setValue(ControlTable.DISPLAY_PAGE, 8);
    assertEquals(0x80, ControlTable.previewOpcode(attrs, 0x10));
    attrs.setValue(ControlTable.PREVIEW_OPCODE, 0x81);
    assertEquals(0x81, ControlTable.previewOpcode(attrs, 0x10));
    assertEquals("RA", ControlTable.isaFields(0x81).get(1).name());
    attrs.setValue(ControlTable.DISPLAY_PAGE, -1);
    assertEquals(0x11, ControlTable.previewOpcode(attrs, 0x11));
  }
  @Test
  void separatesFieldsByLiveFormatWithoutChangingControlCodes() {
    final var attrs = attrs(8);
    attrs.setValue(ControlTable.COLUMNS,
        ControlTable.Columns.parse("RA:4@12,RB:4@16,WA:4@8,IMM:16@16,ALU:3,WE:1"));
    attrs.setValue(ControlTable.CONTENTS, new ControlTable.Contents(java.util.Map.of())
        .with(0x10, 4, 5).with(0x11, 4, 5));
    final var add = Value.createKnown(BitWidth.create(32), 0x00032110);
    final var addi = Value.createKnown(BitWidth.create(32), 0xffff2111);
    assertEquals(3L, ControlTable.output(attrs, add, 1).toLongValue());
    assertEquals(0L, ControlTable.output(attrs, add, 3).toLongValue());
    assertEquals(0L, ControlTable.output(attrs, addi, 1).toLongValue());
    assertEquals(65535L, ControlTable.output(attrs, addi, 3).toLongValue());
    assertEquals(5L, ControlTable.output(attrs, addi, 4).toLongValue());
    attrs.setValue(ControlTable.ISA_VIEW, false);
    assertEquals(15L, ControlTable.output(attrs, addi, 1).toLongValue());
  }

  @Test
  void distinguishesStoreAndLoadFieldsAndKeepsSystemRegisterWidth() {
    assertEquals(true, ControlTable.fieldActive(0x60, new ControlTable.Column("WA", 4, 8)));
    assertEquals(false, ControlTable.fieldActive(0x70, new ControlTable.Column("WA", 4, 8)));
    assertEquals(true, ControlTable.fieldActive(0x70, new ControlTable.Column("REG", 4, 8)));
    assertEquals(true, ControlTable.fieldActive(0xd0, new ControlTable.Column("SYS", 8, 12)));
    assertEquals(false, ControlTable.fieldActive(0xd0, new ControlTable.Column("RA", 4, 12)));
    assertEquals("D=A-B-(1-C)", ControlTable.semantics(0x16));
  }
  @Test
  void cpuV1InterfaceFreezesWidthsAndKeepsTheLegacySixOutputSlots() {
    final var attrs = new ControlTable().createAttributeSet();
    assertEquals(true, ControlTable.isCpuV1Interface(attrs));
    assertEquals(32, attrs.getValue(ControlTable.CTRL_WIDTH).getWidth());
    assertEquals(8, attrs.getValue(ControlTable.OPCODE_WIDTH).getWidth());
    assertEquals(22, attrs.getValue(ControlTable.COLUMNS).items().size());
    final var configuredColumns = attrs.getValue(ControlTable.COLUMNS).items();
    final long controlCount = ControlTable.displayOrder(attrs).stream()
        .filter(i -> !configuredColumns.get(i).direct()).count();
    assertEquals(18L, controlCount);
    assertEquals(42, ControlTable.controlWordWidth(attrs));

    final var names = ControlTable.displayOrder(attrs).stream()
        .map(i -> attrs.getValue(ControlTable.COLUMNS).items().get(i).name()).toList();
    assertEquals(java.util.List.of("ALU_OP", "REG_WE", "IR_31_16", "IR_19_16",
        "IR_15_12", "IR_11_8"), names.subList(0, 6));
  }

  @Test
  void cpuLayoutKeepsRawInstructionFieldsBeforeExtraControlSignals() {
    final var attrs = new ControlTable().createAttributeSet();
    final var columns = new java.util.ArrayList<>(attrs.getValue(ControlTable.COLUMNS).items());
    columns.add(10, new ControlTable.Column("C_IN_EN", 1, -1));
    attrs.setValue(ControlTable.COLUMNS, new ControlTable.Columns(columns));

    assertEquals(true, ControlTable.isCpuV1Interface(attrs));
    final var names = ControlTable.displayOrder(attrs).stream()
        .map(i -> attrs.getValue(ControlTable.COLUMNS).items().get(i).name()).toList();
    assertEquals(java.util.List.of("ALU_OP", "REG_WE", "IR_31_16", "IR_19_16",
        "IR_15_12", "IR_11_8"), names.subList(0, 6));
    assertEquals("C_IN_EN", names.get(10));
    assertEquals(43, ControlTable.controlWordWidth(attrs));
  }

  @Test
  void rawInstructionFieldsSortByHighestBitThenWidth() {
    final var attrs = new ControlTable().createAttributeSet();
    attrs.setValue(ControlTable.COLUMNS, ControlTable.Columns.parse(
        "OFFSET24:24@8,IR_31_16:16@16,IR_15_12:4@12,IR_19_16:4@16,IR_11_8:4@8,"
            + "ALU_OP:5,REG_WE:1,RF_A_ADDR_SEL:2,RF_B_ADDR_SEL:2,ALU_A_SEL:2,"
            + "ALU_B_SEL:2,C_IN_EN:1,IMM_MODE:2,REG_DST:1,WB_SEL:3,FLAGS_WE:1,"
            + "MEM_CMD:2,MEM_SIZE:2,LOAD_UNSIGNED:1,BRANCH_COND:4,PC_SEL:2,"
            + "SYS_CMD:3,SPECIAL:3,VALID:1"));

    final var columns = attrs.getValue(ControlTable.COLUMNS).items();
    assertEquals(true, ControlTable.isCpuV1Interface(attrs));
    final var names = ControlTable.displayOrder(attrs).stream()
        .map(i -> columns.get(i).name()).toList();
    assertEquals(java.util.List.of("ALU_OP", "REG_WE", "OFFSET24", "IR_31_16",
        "IR_19_16", "IR_15_12", "IR_11_8"), names.subList(0, 7));
    assertEquals("C_IN_EN", names.get(11));

    final int offset24 = java.util.stream.IntStream.range(0, columns.size())
        .filter(i -> columns.get(i).name().equals("OFFSET24")).findFirst().orElseThrow();
    final var jmp = Value.createKnown(BitWidth.create(32), 0x00000380L);
    assertEquals(3L, ControlTable.output(attrs, jmp, offset24).toLongValue());
  }

  @Test
  void offset24RemainsAVisibleRawSliceForNonJumpInstructions() {
    final var attrs = new ControlTable().createAttributeSet();
    attrs.setValue(ControlTable.COLUMNS, ControlTable.Columns.parse(
        "OFFSET24:24@8,IR_31_16:16@16,IR_19_16:4@16,IR_15_12:4@12,IR_11_8:4@8,"
            + "ALU_OP:5,REG_WE:1,RF_A_ADDR_SEL:2,RF_B_ADDR_SEL:2,ALU_A_SEL:2,"
            + "ALU_B_SEL:2,C_IN_EN:1,IMM_MODE:2,REG_DST:1,WB_SEL:3,FLAGS_WE:1,"
            + "MEM_CMD:2,MEM_SIZE:2,LOAD_UNSIGNED:1,BRANCH_COND:4,PC_SEL:2,"
            + "SYS_CMD:3,SPECIAL:3,VALID:1"));
    final var columns = attrs.getValue(ControlTable.COLUMNS).items();
    final int offset24 = java.util.stream.IntStream.range(0, columns.size())
        .filter(i -> columns.get(i).name().equals("OFFSET24")).findFirst().orElseThrow();
    final var instruction = Value.createKnown(BitWidth.create(32), 0x00051501L);

    assertEquals(0x000515L, ControlTable.output(attrs, instruction, offset24).toLongValue());
    assertEquals(true, ControlTable.fieldActive(0x01, columns.get(offset24)));
  }

  @Test
  void legacyCpuColumnsUpgradeWithoutChangingExistingPortOrder() {
    final var legacy = ControlTable.Columns.parse(
        "ALU:3,WE:1,IMM:16@16,RB:4@16,RA:4@12,WA:4@8");
    final var upgraded = ControlTable.upgradeLegacyCpuColumns(legacy);
    assertEquals(22, upgraded.items().size());
    assertEquals("ALU_OP", upgraded.items().get(0).name());
    assertEquals("REG_WE", upgraded.items().get(1).name());
    assertEquals("IR_31_16", upgraded.items().get(2).name());
    assertEquals("IR_19_16", upgraded.items().get(3).name());
    assertEquals("IR_15_12", upgraded.items().get(4).name());
    assertEquals("IR_11_8", upgraded.items().get(5).name());

    final var attrs = new ControlTable().createAttributeSet();
    attrs.setValue(ControlTable.COLUMNS, upgraded);
    final var order = ControlTable.displayOrder(attrs);
    assertEquals(java.util.List.of(0, 1, 2, 3, 4, 5), order.subList(0, 6));
    assertEquals(42, ControlTable.controlWordWidth(attrs));
  }

  @Test
  void rawInstructionSlicesAreAvailableForEveryInstructionFormat() {
    final var attrs = new ControlTable().createAttributeSet();
    final var columns = attrs.getValue(ControlTable.COLUMNS).items();
    final var instruction = Value.createKnown(BitWidth.create(32), 0x00032111L);
    final var expected = java.util.Map.of(
        "IR_31_16", 0x0003L, "IR_19_16", 0x3L,
        "IR_15_12", 0x2L, "IR_11_8", 0x1L);
    for (final var entry : expected.entrySet()) {
      final int index = java.util.stream.IntStream.range(0, columns.size())
          .filter(i -> columns.get(i).name().equals(entry.getKey())).findFirst().orElseThrow();
      assertEquals(entry.getValue(), ControlTable.output(attrs, instruction, index).toLongValue());
    }
  }

  @Test
  void validOutputMarksKnownImplementedOpcodesAndRejectsReservedOnes() {
    final var attrs = new ControlTable().createAttributeSet();
    final int valid = java.util.stream.IntStream.range(0, attrs.getValue(ControlTable.COLUMNS).items().size())
        .filter(i -> attrs.getValue(ControlTable.COLUMNS).items().get(i).name().equals("VALID"))
        .findFirst().orElseThrow();
    final var add = Value.createKnown(BitWidth.create(32), 0x00032110L);
    final var reservedRotate = Value.createKnown(BitWidth.create(32), 0x00032146L);
    assertEquals(1L, ControlTable.output(attrs, add, valid).toLongValue());
    assertEquals(0L, ControlTable.output(attrs, reservedRotate, valid).toLongValue());
  }

  @Test
  void outputLabelsAndValuesUseTheExactPhysicalPortCenters() {
    for (int slot = 0; slot < 64; slot++) {
      assertEquals(slot * 40 + 20, ControlTable.outputCenterX(slot));
    }
  }

  @Test
  void selectingOpcodeAndEditingFieldsBuildsTheExpectedInstruction() {
    long word = ControlTable.instructionForOpcode(0x11, 8, 0);
    word = ControlTable.replaceField(word, 31, 16, 0x0003);
    word = ControlTable.replaceField(word, 15, 12, 0x2);
    word = ControlTable.replaceField(word, 11, 8, 0x1);
    assertEquals(0x00032111L, word);

    // Editing RA must not disturb IMM16, RD, or OP.
    word = ControlTable.replaceField(word, 15, 12, 0x4);
    assertEquals(0x00034111L, word);

    // A different selected instruction starts with its opcode and zeroed operands.
    assertEquals(0x10L, ControlTable.instructionForOpcode(0x10, 8, 0));
  }

  @Test
  void debugOverrideReplacesLiveInstructionOnlyWhileEnabled() {
    final var attrs = attrs(8);
    final var live = Value.createKnown(BitWidth.create(32), 0x00032110L);
    attrs.setValue(ControlTable.DEBUG_WORD, 0x00642111L);
    assertEquals(0x00032110L, ControlTable.effectiveInput(attrs, live).toLongValue());
    attrs.setValue(ControlTable.DEBUG_ENABLED, true);
    assertEquals(0x00642111L, ControlTable.effectiveInput(attrs, live).toLongValue());
    assertEquals("0x0064_2111", ControlTable.formatInstruction(0x00642111L, 32));
    attrs.setValue(ControlTable.DEBUG_ENABLED, false);
    assertEquals(0x00032110L, ControlTable.effectiveInput(attrs, live).toLongValue());
  }

  @Test
  void redesignedRowHitboxesFollowDrawnRows() {
    final var attrs = attrs(8);
    // 210 bottom - 62 output area - 16*14 = -76.
    for (int i = 0; i < 16; i++) {
      assertEquals(0x30 + i, ControlTable.uiRowAt(attrs, 0x31, -76 + i * 14 + 7));
    }
    assertEquals(-1, ControlTable.uiRowAt(attrs, 0x31, -77));
    assertEquals(-1, ControlTable.uiRowAt(attrs, 0x31, 148));
  }
}
