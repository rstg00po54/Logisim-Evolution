/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;

/** Generic 2:1 selector for float32 samples with a digital select input. */
public final class DspSampleMux extends DspComponent {
  public static final String _ID = "DspSampleMux";

  public DspSampleMux() {
    super(_ID, "两路信号选择器", "MUX", 100, 60);
    setPorts(new Port[] {
        input(0, 10, "Signal selected when SEL=0 (float32)"),
        input(0, 30, "Signal selected when SEL=1 (float32)"),
        control(0, 50, "Select (digital 0/1)"),
        output(100, 30, "Selected signal (float32)")
    });
  }

  @Override
  public void propagate(InstanceState state) {
    var select = state.getPortValue(2);
    Value out;
    if (select.isErrorValue()) out = ERROR;
    else if (select != Value.TRUE && select != Value.FALSE) out = UNKNOWN;
    else {
      var selected = state.getPortValue(select == Value.TRUE ? 1 : 0);
      out = Double.isFinite(number(selected)) ? selected : invalid(selected);
    }
    state.setPort(3, out, 1);
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    block(painter, "MUX", "0 / 1");
    labelPort(painter, 0, "IN0", Direction.EAST);
    labelPort(painter, 1, "IN1", Direction.EAST);
    labelPort(painter, 2, "SEL", Direction.EAST);
    labelPort(painter, 3, "OUT", Direction.WEST);
  }
}
