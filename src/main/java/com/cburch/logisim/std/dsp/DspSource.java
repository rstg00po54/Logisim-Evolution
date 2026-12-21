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

/** Quadrature waveform generator with an explicitly clocked phase accumulator. */
public final class DspSource extends DspComponent {
  public static final String _ID = "DspSource";
  static final Attribute<Double> FREQUENCY =
      Attributes.forDouble("frequency", constantGetter("Frequency (Hz)"));
  static final Attribute<Double> PHASE =
      Attributes.forDouble("phase", constantGetter("Initial phase (degrees)"));
  static final Attribute<DspMath.Wave> WAVE = Attributes.forOption("wave",
      constantGetter("Waveform"), DspMath.Wave.values());

  private static final int CLK = 0;
  private static final int RST = 1;
  private static final int I = 2;
  private static final int Q = 3;

  private static final class Data extends ClockedData {
    double phase;
  }

  public DspSource() {
    super(_ID, "Waveform / IQ Source", "IQ", 130, 70);
    setAttributes(new Attribute<?>[] {WAVE, SAMPLE_RATE, FREQUENCY, AMPLITUDE, PHASE, OFFSET},
        new Object[] {DspMath.Wave.SINE, 128000.0, 8000.0, 1.0, 0.0, 0.0});
    setPorts(new Port[] {
        control(0, 30, "Sample clock (rising edge)"),
        control(0, 50, "Active-high reset (optional)"),
        output(130, 30, "I / cosine sample (float32)"),
        output(130, 50, "Q / sine sample (float32)")
    });
  }

  @Override
  public void propagate(InstanceState state) {
    var data = (Data) state.getData();
    if (data == null) {
      data = new Data();
      state.setData(data);
    }
    var clk = state.getPortValue(CLK);
    var rst = reset(state, RST);
    boolean edge = data.rising(clk);
    double step = DspMath.phaseStep(state.getAttributeValue(FREQUENCY),
        state.getAttributeValue(SAMPLE_RATE));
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
    block(painter, "RF / IQ SOURCE", String.format(Locale.ROOT, "%s %.5g Hz",
        painter.getAttributeValue(WAVE), painter.getAttributeValue(FREQUENCY)));
    labelPort(painter, CLK, "CLK", Direction.EAST);
    labelPort(painter, RST, "RST", Direction.EAST);
    labelPort(painter, I, "I", Direction.WEST);
    labelPort(painter, Q, "Q", Direction.WEST);
  }
}
