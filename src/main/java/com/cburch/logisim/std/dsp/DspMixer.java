/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import com.cburch.logisim.data.Direction;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;

/** An ideal real multiplier: the sum and difference products are observable with FFT. */
public final class DspMixer extends DspComponent {
  public static final String _ID = "DspMixer";

  public DspMixer() {
    super(_ID, "RF Mixer (multiply)", "×", 100, 60);
    setPorts(new Port[] {
        input(0, 20, "RF sample (float32)"),
        input(0, 40, "LO sample (float32)"),
        output(100, 30, "RF × LO (float32)")
    });
  }

  @Override
  public void propagate(InstanceState state) {
    var a = state.getPortValue(0);
    var b = state.getPortValue(1);
    double x = number(a);
    double y = number(b);
    var out = Double.isFinite(x) && Double.isFinite(y) ? encode(x * y)
        : (!Double.isFinite(x) && invalid(a) == ERROR)
            || (!Double.isFinite(y) && invalid(b) == ERROR) ? ERROR : UNKNOWN;
    state.setPort(2, out, 1);
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    block(painter, "MIXER", "RF × LO");
    labelPort(painter, 0, "RF", Direction.EAST);
    labelPort(painter, 1, "LO", Direction.EAST);
    labelPort(painter, 2, "OUT", Direction.WEST);
  }
}
