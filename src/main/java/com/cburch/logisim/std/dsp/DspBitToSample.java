/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import static com.cburch.logisim.util.StringUtil.constantGetter;

import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;

/** Converts a digital bit to either of two configurable float32 levels. */
public final class DspBitToSample extends DspComponent {
  public static final String _ID = "DspBitToSample";
  static final Attribute<Double> ZERO = Attributes.forDouble("zeroLevel", constantGetter("0 电平"));
  static final Attribute<Double> ONE = Attributes.forDouble("oneLevel", constantGetter("1 电平"));

  public DspBitToSample() {
    super(_ID, "数字位转采样值", "MAP", 100, 50);
    setAttributes(new Attribute<?>[] {ZERO, ONE}, new Object[] {0.0, 1.0});
    setPorts(new Port[] {
        control(0, 20, "Digital bit"),
        output(100, 20, "Mapped level (float32)")
    });
  }

  @Override
  public void propagate(InstanceState state) {
    Value bit = state.getPortValue(0);
    Value out = bit == Value.FALSE ? encode(state.getAttributeValue(ZERO))
        : bit == Value.TRUE ? encode(state.getAttributeValue(ONE))
        : bit.isErrorValue() ? ERROR : UNKNOWN;
    state.setPort(1, out, 1);
  }

  private static String compactLevel(double value) {
    double abs = Math.abs(value);
    double scale = abs >= 1e9 ? 1e9 : abs >= 1e6 ? 1e6 : abs >= 1e3 ? 1e3 : 1;
    String suffix = scale == 1e9 ? "G" : scale == 1e6 ? "M" : scale == 1e3 ? "k" : "";
    return new java.text.DecimalFormat("0.###",
        java.text.DecimalFormatSymbols.getInstance(java.util.Locale.ROOT))
        .format(value / scale) + suffix;
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    block(painter, "BIT -> F32", compactLevel(painter.getAttributeValue(ZERO)) + " / "
        + compactLevel(painter.getAttributeValue(ONE)));
    labelPort(painter, 0, "BIT", Direction.EAST);
    labelPort(painter, 1, "OUT", Direction.WEST);
  }
}
