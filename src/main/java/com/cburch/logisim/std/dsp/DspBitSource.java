/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import static com.cburch.logisim.util.StringUtil.constantGetter;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.circuit.TickAware;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;

/** Repeating binary pattern with a configurable number of DSP samples per symbol. */
public final class DspBitSource extends DspComponent implements TickAware {
  public static final String _ID = "DspBitSource";
  static final Attribute<String> PATTERN =
      Attributes.forString("pattern", constantGetter("位序列 (0/1)"));
  static final Attribute<Integer> SAMPLES =
      Attributes.forIntegerRange("samplesPerBit", constantGetter("每位采样点"), 1, 65536);

  private static final class Data extends ClockedData {
    boolean pendingSample;
    int index;
    int sample;
    String pattern = "";
    int samples;
    boolean valid;
  }

  public DspBitSource() {
    super(_ID, "数字数据源", "BITS", 100, 80);
    setAttributes(new Attribute<?>[] {PATTERN, SAMPLES}, new Object[] {"10110010", 512});
    setPorts(new Port[] {
        control(0, 40, "Reset (optional)"),
        port(100, 10, Port.OUTPUT, BitWidth.ONE, "Digital bit"),
        output(100, 30, "Bit as float32 (0 or 1)")
    });
  }

  @Override
  public boolean tick(CircuitState circuit, int ticks, Component component) {
    if ((ticks & 1) == 0) return false;
    var state = circuit.getReusableInstanceState(component);
    var data = (Data) state.getData();
    if (data == null) { data = new Data(); state.setData(data); }
    data.pendingSample = true;
    return true;
  }

  @Override
  public void propagate(InstanceState state) {
    var data = (Data) state.getData();
    if (data == null) { data = new Data(); state.setData(data); }
    String pattern = state.getAttributeValue(PATTERN).strip();
    int samples = state.getAttributeValue(SAMPLES);
    boolean edge = data.pendingSample;
    data.pendingSample = false;
    var rst = reset(state, 0);
    boolean changed = !pattern.equals(data.pattern) || samples != data.samples;
    if (changed) {
      data.index = 0;
      data.sample = 0;
      data.pattern = pattern;
      data.samples = samples;
      data.valid = !pattern.isEmpty() && pattern.chars().allMatch(c -> c == '0' || c == '1');
    }
    if (!data.valid) {
      state.setPort(1, Value.createError(BitWidth.ONE), 1);
      state.setPort(2, ERROR, 1);
      return;
    }
    if (rst != Value.TRUE && rst != Value.FALSE) {
      state.setPort(1, rst.isErrorValue() ? Value.createError(BitWidth.ONE) : Value.UNKNOWN, 1);
      state.setPort(2, rst.isErrorValue() ? ERROR : UNKNOWN, 1);
      return;
    }
    if (rst == Value.TRUE) {
      data.index = 0;
      data.sample = 0;
    } else if (edge && !changed) {
      if (++data.sample >= samples) {
        data.sample = 0;
        data.index = (data.index + 1) % pattern.length();
      }
    }
    boolean bit = pattern.charAt(data.index) == '1';
    state.setPort(1, bit ? Value.TRUE : Value.FALSE, 1);
    state.setPort(2, encode(bit ? 1 : 0), 1);
    // Simulator tick repaint handles the display; do not invalidate from propagation.
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    block(painter, "BITS", "N=" + painter.getAttributeValue(SAMPLES));
    String pattern = painter.getAttributeValue(PATTERN).strip();
    int index = -1;
    if (painter.getShowState() && painter.getCircuitState() != null
        && painter.getData() instanceof Data d && d.valid && pattern.equals(d.pattern)) index = d.index;
    int start = Math.max(0, Math.min(Math.max(0,pattern.length()-12),index-5));
    int end = Math.min(pattern.length(),start+12);
    parameter(painter, (start>0?"…":"")+pattern.substring(start,end)+(end<pattern.length()?"…":""), 63);
    if (index>=0) parameter(painter, "BIT "+(index+1)+"/"+pattern.length()+" = "+pattern.charAt(index), 73);
    labelPort(painter, 0, "RST", Direction.EAST);
    labelPort(painter, 1, "BIT", Direction.WEST);
    labelPort(painter, 2, "MON", Direction.WEST);
  }
}
