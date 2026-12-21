/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import static com.cburch.logisim.util.StringUtil.constantGetter;

import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;

/** First-order IIR, matched-pole RC response, updated once per rising clock edge. */
public final class DspLowPass extends DspComponent {
  public static final String _ID = "DspLowPass";
  public static final Attribute<Double> CUTOFF =
      Attributes.forDouble("cutoff", constantGetter("截止频率 (Hz)"));

  private static final class Data extends ClockedData {
    double y;
    Value out = encode(0);
  }

  public DspLowPass() {
    super(_ID, "低通滤波器", "LP", 60, 40);
    setAttributes(new Attribute<?>[] {SAMPLE_RATE, CUTOFF}, new Object[] {128000.0, 5000.0});
    setPorts(new Port[] {
        input(0, 10, "Input sample (float32)"),
        control(0, 20, "Sample clock (rising edge)"),
        control(0, 30, "Active-high reset (optional)"),
        output(60, 20, "Filtered sample (float32)")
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
    symbol(painter, "LP");
    parameter(painter, "fc " + compactHz(painter.getAttributeValue(CUTOFF)), 35);
    labelPort(painter, 0, "IN", com.cburch.logisim.data.Direction.EAST);
    labelPort(painter, 1, "CLK", com.cburch.logisim.data.Direction.EAST);
    labelPort(painter, 2, "RST", com.cburch.logisim.data.Direction.EAST);
    labelPort(painter, 3, "OUT", com.cburch.logisim.data.Direction.WEST);
  }
}
