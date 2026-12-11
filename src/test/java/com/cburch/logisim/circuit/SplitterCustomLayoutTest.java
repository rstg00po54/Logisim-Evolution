package com.cburch.logisim.circuit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.instance.StdAttr;
import org.junit.jupiter.api.Test;

class SplitterCustomLayoutTest {
  @Test
  void customWidthsBuildContiguousGroupsWithoutChangingOriginal() {
    final var attrs = new SplitterAttributes();
    final var copy = attrs.withBranchWidths(new int[]{8, 4, 4, 16});
    assertEquals(2, attrs.getValue(SplitterAttributes.ATTR_WIDTH).getWidth());
    assertEquals(4, copy.getValue(SplitterAttributes.ATTR_FANOUT).intValue());
    assertEquals(32, copy.getValue(SplitterAttributes.ATTR_WIDTH).getWidth());
    final byte[] expected = new byte[32];
    java.util.Arrays.fill(expected, 0, 8, (byte) 1);
    java.util.Arrays.fill(expected, 8, 12, (byte) 2);
    java.util.Arrays.fill(expected, 12, 16, (byte) 3);
    java.util.Arrays.fill(expected, 16, 32, (byte) 4);
    assertArrayEquals(expected, copy.bitEnd);
    assertThrows(IllegalArgumentException.class, () -> attrs.withBranchWidths(new int[]{0, 4}));
    assertThrows(IllegalArgumentException.class,
        () -> attrs.withBranchWidths(new int[]{BitWidth.MAXWIDTH, 1}));
  }

  @Test
  void transverseMirrorKeepsBitMappingAndMirrorsEndCoordinates() {
    for (final var direction : new Direction[]{Direction.EAST, Direction.WEST,
        Direction.NORTH, Direction.SOUTH}) {
      final var attrs = new SplitterAttributes().withBranchWidths(new int[]{8,4,4,16});
      attrs.setValue(StdAttr.FACING, direction);
      final var before = attrs.getParameters();
      final var bits = attrs.bitEnd.clone();
      attrs.setValue(SplitterAttributes.ATTR_REVERSE_BRANCHES, true);
      final var after = attrs.getParameters();
      final boolean horizontal = direction == Direction.EAST || direction == Direction.WEST;
      assertEquals(before.getEnd0X() * (horizontal ? 1 : -1), after.getEnd0X());
      assertEquals(before.getEnd0Y() * (horizontal ? -1 : 1), after.getEnd0Y());
      assertEquals(before.getEndToEndDeltaX() * (horizontal ? 1 : -1), after.getEndToEndDeltaX());
      assertEquals(before.getEndToEndDeltaY() * (horizontal ? -1 : 1), after.getEndToEndDeltaY());
      assertArrayEquals(bits, attrs.bitEnd);
    }
  }
}
