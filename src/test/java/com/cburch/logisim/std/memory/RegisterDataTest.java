/*
 * Logisim-evolution - digital logic design tool and simulator
 * This is free software released under the GNU GPLv3 license.
 */
package com.cburch.logisim.std.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Value;
import org.junit.jupiter.api.Test;

class RegisterDataTest {
  @Test
  void resizeExpandsWithZeroAndPreservesExistingFourStateBits() {
    final var data = new RegisterData(BitWidth.create(4));
    data.setValue(Value.create(new Value[] {
        Value.TRUE, Value.UNKNOWN, Value.ERROR, Value.FALSE
    }));

    data.resize(BitWidth.create(8));

    assertEquals(8, data.getValue().getWidth());
    assertEquals(Value.TRUE, data.getValue().get(0));
    assertEquals(Value.UNKNOWN, data.getValue().get(1));
    assertEquals(Value.ERROR, data.getValue().get(2));
    assertEquals(Value.FALSE, data.getValue().get(3));
    for (int bit = 4; bit < 8; bit++) {
      assertEquals(Value.FALSE, data.getValue().get(bit));
    }
  }

  @Test
  void resizeShrinksByDiscardingOnlyHighBits() {
    final var data = new RegisterData(BitWidth.create(8));
    data.setValue(Value.createKnown(BitWidth.create(8), 0xa5));

    data.resize(BitWidth.create(4));

    assertEquals(4, data.getValue().getWidth());
    assertEquals(0x5L, data.getValue().toLongValue());
  }

  @Test
  void snapshotDecodeZeroExtendsValuesSavedAtAnOlderWidth() throws Exception {
    final var restored = MemorySnapshot.decodeRegister("1011", 8);
    assertEquals(8, restored.getWidth());
    assertEquals(0x0bL, restored.toLongValue());
  }

  @Test
  void snapshotDecodeTruncatesValuesSavedAtAWiderWidth() throws Exception {
    final var restored = MemorySnapshot.decodeRegister("10100101", 4);
    assertEquals(4, restored.getWidth());
    assertEquals(0x5L, restored.toLongValue());
  }

  @Test
  void resizedRegisterValueRoundTripsThroughSnapshotEncoding() throws Exception {
    final var data = new RegisterData(BitWidth.create(4));
    data.setValue(Value.createKnown(BitWidth.create(4), 0xb));
    data.resize(BitWidth.create(8));

    final var encoded = MemorySnapshot.encodeRegister(data.getValue());
    assertEquals(8, encoded.length());
    assertEquals(data.getValue(), MemorySnapshot.decodeRegister(encoded, 8));
  }
}
