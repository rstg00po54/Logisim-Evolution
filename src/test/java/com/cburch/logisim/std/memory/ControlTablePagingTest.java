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
  void outputRoutingUsesOrthogonalLanesWithoutChangingPinSpacing() {
    assertEquals(62, ControlTable.outputHeight(6));
    assertEquals(174, ControlTable.outputHeight(64));

    // Typical wide component: every display source routes left to its pin.
    for (int slot = 0; slot < 6; slot++) {
      assertEquals(slot, ControlTable.outputRouteLane(slot, 6, 150));
    }

    // Narrow spacing can reverse route direction; lanes remain unique and ordered.
    int[] lanes = new int[6];
    for (int slot = 0; slot < 6; slot++) {
      lanes[slot] = ControlTable.outputRouteLane(slot, 6, 30);
    }
    assertEquals(6, java.util.Arrays.stream(lanes).distinct().count());
    assertEquals(0, lanes[0]);
    assertEquals(5, lanes[1]);
    assertEquals(1, lanes[5]);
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
