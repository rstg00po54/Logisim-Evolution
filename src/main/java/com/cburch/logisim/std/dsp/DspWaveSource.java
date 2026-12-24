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

/** Single-channel waveform generator with an explicitly clocked phase accumulator. */
public final class DspWaveSource extends DspComponent implements com.cburch.logisim.circuit.TickAware {
  public static final String _ID = "DspWaveSource";
  static final Attribute<Double> FREQUENCY =
      Attributes.forDouble("frequency", constantGetter("频率 (Hz)"));
  static final Attribute<Double> PHASE =
      Attributes.forDouble("phase", constantGetter("初始相位 (°)"));
  static final Attribute<DspMath.Wave> WAVE = Attributes.forOption("wave",
      constantGetter("波形"), DspMath.Wave.values());

  private static final int RST = 0;
  private static final int I = 1;

  private static final class Data extends ClockedData {
    boolean pendingSample;
    double phase;
  }

  public DspWaveSource() {
    super(_ID, "波形发生器", "WAVE", 60, 40);
    setAttributes(new Attribute<?>[] {WAVE, FREQUENCY, AMPLITUDE, PHASE, OFFSET},
        new Object[] {DspMath.Wave.SINE, 8000.0, 1.0, 0.0, 0.0});
    setPorts(new Port[] {
        control(0, 30, "Active-high reset (optional)"),
        output(60, 20, "输出 (float32)")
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
    } else if (rst != Value.FALSE && rst != Value.TRUE) {
      var unknown = rst.isErrorValue() ? ERROR : UNKNOWN;
      state.setPort(I, unknown, 1);
    } else {
      var wave = state.getAttributeValue(WAVE);
      double p = data.phase + DspMath.wrap(phase / 360);
      state.setPort(I, encode(offset + amp * DspMath.waveform(wave, p - 0.25)), 1);
    }
  }

  private static void drawSetting(java.awt.Graphics2D g, String text, int x, int y, int width) {
    var font = FONT.deriveFont(7f);
    double length = font.getStringBounds(text, g.getFontRenderContext()).getWidth();
    if (length > width) font = font.deriveFont((float) (7 * width / length));
    g.setFont(font);
    com.cburch.logisim.util.GraphicsUtil.drawCenteredText(g, text, x, y);
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    var b = painter.getBounds();
    var g = (java.awt.Graphics2D) painter.getGraphics().create();
    try {
      g.translate(b.getX(), b.getY());
      g.setColor(new java.awt.Color(com.cburch.logisim.prefs.AppPreferences.COMPONENT_COLOR.get()));
      g.drawRect(0, 0, b.getWidth(), b.getHeight());
      g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
          java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
      var curve = new java.awt.geom.Path2D.Double();
      curve.moveTo(6, 18);
      curve.curveTo(12, 10, 17, 10, 23, 18);
      curve.curveTo(29, 26, 34, 26, 40, 18);
      g.draw(curve);
      var locale = java.util.Locale.ROOT;
      String top = compactHz(painter.getAttributeValue(FREQUENCY))
          + String.format(locale, " A=%.3g", painter.getAttributeValue(AMPLITUDE));
      double degrees = painter.getAttributeValue(PHASE);
      String phase = "φ=" + (Double.isFinite(degrees)
          ? java.math.BigDecimal.valueOf(degrees).stripTrailingZeros().toPlainString() : "—") + "°";
      if (phase.length() > 10) phase = String.format(locale, "φ=%.3g°", degrees);
      g.setColor(textColor(painter));
      drawSetting(g, top, 30, 7, 54);
      drawSetting(g, phase, 38, 31, 36);
    } finally {
      g.dispose();
    }
    labelPort(painter, 0, "RST", com.cburch.logisim.data.Direction.EAST);
    labelPort(painter, 1, "OUT", com.cburch.logisim.data.Direction.WEST);
  }
}
