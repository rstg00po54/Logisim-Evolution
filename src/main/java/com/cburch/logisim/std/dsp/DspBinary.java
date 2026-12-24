package com.cburch.logisim.std.dsp;

import com.cburch.logisim.data.Direction;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;

abstract class DspBinary extends DspComponent {
  private final String sign;
  DspBinary(String id, String name, String sign) {
    super(id, name, sign, 40, 40);
    this.sign = sign;
    setPorts(new Port[] {input(0,10,"A"), input(0,30,"B"), output(40,20,"OUT")});
  }
  @Override public void propagate(InstanceState state) {
    var a = state.getPortValue(0);
    var b = state.getPortValue(1);
    double x = number(a), y = number(b);
    state.setPort(2, !Double.isFinite(x) ? invalid(a) : !Double.isFinite(y) ? invalid(b) :
        encode(sign.equals("+") ? x+y : x-y), 1);
  }
  @Override public void paintInstance(InstancePainter p) {
    block(p, "", "");
    canvasIcon(p, 20, 20, 18);
    labelPort(p,0,"A",Direction.EAST);
    labelPort(p,1,"B",Direction.EAST);
    labelPort(p,2,"Y",Direction.WEST);
  }
}
