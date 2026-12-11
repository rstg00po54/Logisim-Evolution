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
}
