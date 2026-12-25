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
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;

/** Quadrature NCO. Only frequency advances the accumulator, in cycles per sample. */
public final class DspNco extends DspComponent implements TickAware {
  public static final String _ID = "DspNco";
  private static final int FREQ = 0, AMP = 1, PHASE = 2, RST = 3, I = 4, Q = 5;
  private static final Attribute<Double> FREQUENCY =
      Attributes.forDouble("frequency", constantGetter("默认频率 (Hz)"));
  private static final Attribute<Double> PHASE_OFFSET =
      Attributes.forDouble("phase", constantGetter("默认附加相位 (°)"));

  private static final class Data extends ClockedData {
    boolean pending;
    double cycles;
  }

  public DspNco() {
    super(_ID, "NCO 可控振荡器", "IQ", 110, 80);
    setAttributes(new Attribute<?>[] {FREQUENCY, AMPLITUDE, PHASE_OFFSET},
        new Object[] {40000.0, 1.0, 0.0});
    setPorts(new Port[] {
        input(0, 10, "频率 (Hz, float32)，未连接时使用默认频率"),
        input(0, 30, "振幅 (float32)，未连接时使用振幅属性"),
        input(0, 50, "附加相位 (°, float32)，未连接时使用默认附加相位"),
        control(0, 70, "高电平清零相位累加器"),
        output(110, 20, "I = A cos(θ + φ)"),
        output(110, 60, "Q = A sin(θ + φ)")
    });
  }

  private static Data dataFor(InstanceState state) {
    if (state.getData() instanceof Data data) return data;
    var data = new Data();
    state.setData(data);
    return data;
  }

  @Override
  public boolean tick(CircuitState circuit, int ticks, Component component) {
    if ((ticks & 1) == 0) return false;
    dataFor(circuit.getReusableInstanceState(component)).pending = true;
    return true;
  }

  private static double controlValue(InstanceState state, int port, Attribute<Double> fallback) {
    return state.isPortConnected(port)
        ? number(state.getPortValue(port)) : state.getAttributeValue(fallback);
  }

  private static boolean badInput(InstanceState state, int port, double value) {
    return !Double.isFinite(value)
        && (!state.isPortConnected(port) || invalid(state.getPortValue(port)) == ERROR);
  }

  @Override
  public void propagate(InstanceState state) {
    var data = dataFor(state);
    boolean edge = data.pending;
    data.pending = false;
    var rst = reset(state, RST);
    double rate = sampleRate(state);
    double frequency = controlValue(state, FREQ, FREQUENCY);
    double amplitude = controlValue(state, AMP, AMPLITUDE);
    double phase = controlValue(state, PHASE, PHASE_OFFSET);
    double step = DspMath.phaseStep(frequency, rate);
    if (rst == Value.TRUE) {
      data.cycles = 0;
    } else if (edge && rst == Value.FALSE && Double.isFinite(step)) {
      data.cycles = DspMath.wrap(data.cycles + step);
    }

    if (!Double.isFinite(step) || !Double.isFinite(phase) || !Double.isFinite(amplitude)
        || (rst != Value.TRUE && rst != Value.FALSE)) {
      boolean error = rst.isErrorValue() || !DspMath.validRate(rate)
          || badInput(state, FREQ, frequency) || badInput(state, AMP, amplitude)
          || badInput(state, PHASE, phase);
      state.setPort(I, error ? ERROR : UNKNOWN, 1);
      state.setPort(Q, error ? ERROR : UNKNOWN, 1);
      return;
    }
    double angle = 2 * Math.PI * (data.cycles + DspMath.wrap(phase / 360.0));
    state.setPort(I, encode(amplitude * Math.cos(angle)), 1);
    state.setPort(Q, encode(amplitude * Math.sin(angle)), 1);
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    block(painter, "NCO", "");
    canvasIcon(painter, 58, 44, 30);
    labelPort(painter, FREQ, "FREQ", Direction.EAST);
    labelPort(painter, AMP, "AMP", Direction.EAST);
    labelPort(painter, PHASE, "PHASE", Direction.EAST);
    labelPort(painter, RST, "RST", Direction.EAST);
    labelPort(painter, I, "I", Direction.WEST);
    labelPort(painter, Q, "Q", Direction.WEST);
  }
}
