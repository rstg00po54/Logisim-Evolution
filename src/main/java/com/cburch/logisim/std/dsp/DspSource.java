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

/** Quadrature waveform generator with an explicitly clocked phase accumulator. */
public final class DspSource extends DspComponent implements com.cburch.logisim.circuit.TickAware {
  public static final String _ID = "DspSource";
  static final Attribute<Double> FREQUENCY =
      Attributes.forDouble("frequency", constantGetter("频率 (Hz)"));
  static final Attribute<Double> PHASE =
      Attributes.forDouble("phase", constantGetter("初始相位 (°)"));
  static final Attribute<DspMath.Wave> WAVE = Attributes.forOption("wave",
      constantGetter("波形"), DspMath.Wave.values());

  private static final int RST = 0;
  private static final int I = 1;
  private static final int Q = 2;

  private static final class Data extends ClockedData {
    boolean pendingSample;
    double phase;
  }

  public DspSource() {
    super(_ID, "波形 / IQ 信号源", "IQ", 60, 40);
    setAttributes(new Attribute<?>[] {WAVE, FREQUENCY, AMPLITUDE, PHASE, OFFSET},
        new Object[] {DspMath.Wave.SINE, 8000.0, 1.0, 0.0, 0.0});
    setPorts(new Port[] {
        control(0, 30, "Active-high reset (optional)"),
        output(60, 10, "I / cosine sample (float32)"),
        output(60, 30, "Q / sine sample (float32)")
    });
  }

  @Override
  public boolean tick(com.cburch.logisim.circuit.CircuitState circuit, int ticks,
      com.cburch.logisim.comp.Component component) {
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
    if (data == null) {
      data = new Data();
      state.setData(data);
    }
    var rst = reset(state, RST);
    boolean edge = data.pendingSample;
    data.pendingSample = false;
    double step = DspMath.phaseStep(state.getAttributeValue(FREQUENCY),
        sampleRate(state));
    double phase = state.getAttributeValue(PHASE);
    double amp = state.getAttributeValue(AMPLITUDE);
    double offset = state.getAttributeValue(OFFSET);
    if (rst == Value.TRUE) data.phase = 0;
    else if (rst == Value.FALSE && edge && Double.isFinite(step)) {
      data.phase = DspMath.wrap(data.phase + step);
    }
    if (!Double.isFinite(step) || !Double.isFinite(phase)
        || !Double.isFinite(amp) || !Double.isFinite(offset)) {
      state.setPort(I, ERROR, 1);
      state.setPort(Q, ERROR, 1);
    } else if (rst != Value.FALSE && rst != Value.TRUE) {
      var unknown = rst.isErrorValue() ? ERROR : UNKNOWN;
      state.setPort(I, unknown, 1);
      state.setPort(Q, unknown, 1);
    } else {
      var wave = state.getAttributeValue(WAVE);
      double p = data.phase + DspMath.wrap(phase / 360);
      state.setPort(I, encode(offset + amp * DspMath.waveform(wave, p)), 1);
      state.setPort(Q, encode(offset + amp * DspMath.waveform(wave, p - 0.25)), 1);
    }
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    symbol(painter, "IQ");
    parameter(painter, compactHz(painter.getAttributeValue(FREQUENCY)) + " A=" + String.format(java.util.Locale.ROOT, "%.3g", painter.getAttributeValue(AMPLITUDE)), 35);
    labelPort(painter, 0, "RST", com.cburch.logisim.data.Direction.EAST);
    labelPort(painter, 1, "I", com.cburch.logisim.data.Direction.WEST);
    labelPort(painter, 2, "Q", com.cburch.logisim.data.Direction.WEST);
  }
}
