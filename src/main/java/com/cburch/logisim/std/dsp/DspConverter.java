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
import java.util.Locale;

/** Bipolar, two's-complement converters. One LSB is peak / 2^(bits-1). */
abstract class DspConverter extends DspComponent implements TickAware {
  static final Attribute<BitWidth> BITS =
      Attributes.forBitWidth("bits", constantGetter("数字位宽"), 2, 24);
  static final Attribute<Double> PEAK =
      Attributes.forDouble("peak", constantGetter("满量程峰值 (±V)"));
  private static final int IN = 0, CLK = 1, RST = 2, OUT = 3;
  private final boolean adc;

  private static final class Data extends ClockedData {
    boolean pending;
    Value held;
  }

  DspConverter(String id, boolean adc) {
    super(id, adc ? "ADC 模数转换器" : "DAC 数模转换器", adc ? "ADC" : "DAC", 80, 60);
    this.adc = adc;
    setAttributes(new Attribute<?>[] {BITS, PEAK}, new Object[] {BitWidth.create(12), 1.0});
    var digital = new Port(adc ? 80 : 0, 20, adc ? Port.OUTPUT : Port.INPUT, BITS);
    digital.setToolTip(constantGetter("有符号二进制补码"));
    setPorts(new Port[] {
        adc ? input(0, 20, "输入电压 (float32)") : digital,
        control(0, 40, "外部上升沿采样，悬空使用内部采样节拍"),
        control(0, 50, "高电平复位，悬空无效"),
        adc ? digital : output(80, 20, "输出电压 (float32)")
    });
  }

  static long quantize(double volts, int bits, double peak) {
    long half = 1L << (bits - 1);
    long rounded = (long) Math.rint(volts / peak * half);
    return Math.max(-half, Math.min(half - 1, rounded));
  }

  static double reconstruct(long raw, int bits, double peak) {
    long half = 1L << (bits - 1);
    long signed = ((raw & (2 * half - 1)) ^ half) - half;
    return ((double) signed / half) * peak;
  }

  @Override
  public boolean tick(CircuitState circuit, int ticks, Component component) {
    if ((ticks & 1) == 0) return false;
    var state = circuit.getReusableInstanceState(component);
    if (state.isPortConnected(CLK)) return false;
    var data = (Data) state.getData();
    if (data == null) {
      data = new Data();
      state.setData(data);
    }
    data.pending = true;
    return true;
  }

  @Override
  public void propagate(InstanceState state) {
    var data = (Data) state.getData();
    if (data == null) {
      data = new Data();
      state.setData(data);
    }
    var width = state.getAttributeValue(BITS);
    int bits = width.getWidth();
    var outWidth = adc ? width : SAMPLE;
    double peak = state.getAttributeValue(PEAK);
    boolean external = state.isPortConnected(CLK);
    boolean risingEdge = data.rising(external ? state.getPortValue(CLK) : Value.UNKNOWN);
    boolean sample = external ? risingEdge : data.pending;
    data.pending = false;
    var rst = reset(state, RST);
    if (rst == Value.TRUE) {
      data.held = Value.createKnown(outWidth, 0L);
    } else if (rst != Value.FALSE) {
      data.held = rst.isErrorValue() ? Value.createError(outWidth) : Value.createUnknown(outWidth);
    } else if (!(peak > 0) || peak > Float.MAX_VALUE) {
      data.held = Value.createError(outWidth);
    } else if (sample) {
      var in = state.getPortValue(IN);
      if (in.isErrorValue() || in.getWidth() != (adc ? 32 : bits)) {
        data.held = Value.createError(outWidth);
      } else if (!in.isFullyDefined()) {
        data.held = Value.createUnknown(outWidth);
      } else if (adc) {
        double volts = number(in);
        data.held = Double.isFinite(volts)
            ? Value.createKnown(width, quantize(volts, bits, peak)) : Value.createError(width);
      } else {
        data.held = encode(reconstruct(in.toLongValue(), bits, peak));
      }
    } else if (data.held == null || data.held.getWidth() != outWidth.getWidth()) {
      data.held = Value.createKnown(outWidth, 0L);
    }
    state.setPort(OUT, data.held, 1);
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    int bits = painter.getAttributeValue(BITS).getWidth();
    block(painter, (adc ? "ADC " : "DAC ") + bits + "b", "");
    canvasIcon(painter, 40, 27, 20);
    parameter(painter, String.format(Locale.ROOT, "±%.3g V", painter.getAttributeValue(PEAK)), 40);
    parameter(painter, painter.getInstance() != null && painter.isPortConnected(CLK) ? "EXT ↑" : "AUTO", 52);
    labelPort(painter, IN, adc ? "VIN" : "DIN", Direction.EAST);
    labelPort(painter, CLK, "CLK", Direction.EAST);
    labelPort(painter, RST, "RST", Direction.EAST);
    labelPort(painter, OUT, adc ? "DOUT" : "VOUT", Direction.WEST);
  }
}
