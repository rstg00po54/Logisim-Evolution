/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import static com.cburch.logisim.util.StringUtil.constantGetter;

import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;

/** Generic threshold comparator: output 1 when the input is at or above the threshold. */
public final class DspThreshold extends DspComponent {
  public static final String _ID = "DspThreshold";
  static final Attribute<Double> THRESHOLD =
      Attributes.forDouble("threshold", constantGetter("判决阈值"));

  public DspThreshold() {
    super(_ID, "信号阈值比较器", "CMP", 100, 50);
    setAttributes(new Attribute<?>[] {THRESHOLD}, new Object[] {0.0});
    setPorts(new Port[] {
        input(0, 20, "Input sample (float32)"),
        port(100, 10, Port.OUTPUT, BitWidth.ONE, "Digital output"),
        output(100, 30, "Output as float32 (0 or 1)")
    });
  }

  @Override
  public void propagate(InstanceState state) {
    Value input = state.getPortValue(0);
    double sample = number(input);
    double threshold = state.getAttributeValue(THRESHOLD);
    if (!Double.isFinite(threshold) || !Double.isFinite(sample)) {
      boolean error = !Double.isFinite(threshold) || invalid(input) == ERROR;
      state.setPort(1, error ? Value.createError(BitWidth.ONE) : Value.UNKNOWN, 1);
      state.setPort(2, error ? ERROR : UNKNOWN, 1);
    } else {
      boolean bit = sample >= threshold;
      state.setPort(1, bit ? Value.TRUE : Value.FALSE, 1);
      state.setPort(2, encode(bit ? 1 : 0), 1);
    }
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    block(painter, "CMP", String.format(java.util.Locale.ROOT, ">= %.3g", painter.getAttributeValue(THRESHOLD)));
    labelPort(painter, 0, "IN", Direction.EAST);
    labelPort(painter, 1, "BIT", Direction.WEST);
    labelPort(painter, 2, "MON", Direction.WEST);
  }
}
