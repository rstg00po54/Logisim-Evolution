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
import java.util.Locale;

/** First-order IIR, matched-pole RC response, updated once per rising clock edge. */
public final class DspLowPass extends DspComponent {
  public static final String _ID = "DspLowPass";
  public static final Attribute<Double> CUTOFF =
      Attributes.forDouble("cutoff", constantGetter("Pole frequency (Hz)"));

  private static final class Data extends ClockedData {
    double y;
    Value out = encode(0);
  }

  public DspLowPass() {
    super(_ID, "Low-pass (RC / IIR)", "LP", 130, 70);
    setAttributes(new Attribute<?>[] {SAMPLE_RATE, CUTOFF}, new Object[] {128000.0, 5000.0});
    setPorts(new Port[] {
        input(0, 20, "Input sample (float32)"),
        control(0, 40, "Sample clock (rising edge)"),
        control(0, 60, "Active-high reset (optional)"),
        output(130, 30, "Filtered sample (float32)")
    });
  }

  @Override
  public void propagate(InstanceState state) {
    var data = (Data) state.getData();
    if (data == null) {
      data = new Data();
      state.setData(data);
    }
    boolean edge = data.rising(state.getPortValue(1));
    var rst = reset(state, 2);
    double alpha = DspMath.lowPassAlpha(state.getAttributeValue(CUTOFF),
        state.getAttributeValue(SAMPLE_RATE));
    if (rst == Value.TRUE) {
      data.y = 0;
      data.out = encode(0);
    } else if (rst != Value.FALSE) {
      data.out = rst.isErrorValue() ? ERROR : UNKNOWN;
    } else if (!Double.isFinite(alpha)) {
      data.out = ERROR;
    } else if (edge) {
      var input = state.getPortValue(0);
      double x = number(input);
      if (Double.isFinite(x)) {
        data.y = DspMath.lowPass(data.y, x, alpha);
        data.out = encode(data.y);
      } else {
        data.y = 0;
        data.out = invalid(input);
      }
    }
    state.setPort(3, data.out, 1);
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    block(painter, "LOW PASS", String.format(Locale.ROOT, "fc %.5g Hz",
        painter.getAttributeValue(CUTOFF)));
    labelPort(painter, 0, "IN", Direction.EAST);
    labelPort(painter, 1, "CLK", Direction.EAST);
    labelPort(painter, 2, "RST", Direction.EAST);
    labelPort(painter, 3, "OUT", Direction.WEST);
  }
}
