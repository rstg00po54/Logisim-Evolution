/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import static com.cburch.logisim.util.StringUtil.constantGetter;

import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.InstanceData;
import com.cburch.logisim.instance.InstanceFactory;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.util.GraphicsUtil;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;

/** Shared conventions for explicitly clocked IEEE-754 single precision sample buses. */
abstract class DspComponent extends InstanceFactory {
  static final BitWidth SAMPLE = BitWidth.create(32);
  static final Attribute<Double> SAMPLE_RATE =
      Attributes.forDouble("sampleRate", constantGetter("采样率 (Hz)"));
  static final Attribute<Double> AMPLITUDE =
      Attributes.forDouble("amplitude", constantGetter("振幅"));
  static final Attribute<Double> OFFSET =
      Attributes.forDouble("offset", constantGetter("直流偏置"));
  static final Value UNKNOWN = Value.createUnknown(SAMPLE);
  static final Value ERROR = Value.createError(SAMPLE);
  static final Font FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 11);

  DspComponent(String id, String name, String icon, int width, int height) {
    super(id, constantGetter(name));
    setOffsetBounds(Bounds.create(0, 0, width, height));
    setIcon(new DspToolIcon(id));
  }

  private static void drawSymbol(Graphics g, String kind, int x, int y, int w, int h) {
    g.drawRect(x, y, w, h);
    int left = x + w / 5, right = x + w * 4 / 5;
    int top = y + h / 5, bottom = y + h / 2, mid = (top + bottom) / 2;
    switch (kind) {
      case "×" -> {
        g.drawLine(left, top, right, bottom);
        g.drawLine(left, bottom, right, top);
      }
      case "LP" -> {
        g.drawLine(left, top, x + w / 2, top);
        g.drawLine(x + w / 2, top, right, bottom);
      }
      default -> {
        for (int i = left; i < right; i++) {
          int a = mid - (int) Math.round(h * .15 * Math.sin(2 * Math.PI * (i-left)/(right-left)));
          int b = mid - (int) Math.round(h * .15 * Math.sin(2 * Math.PI * (i+1-left)/(right-left)));
          g.drawLine(i, a, i+1, b);
        }
      }
    }
  }

  void canvasIcon(InstancePainter painter, int cx, int cy, int size) {
    var b = painter.getBounds();
    var g = (Graphics2D) painter.getGraphics().create();
    try {
      var icon = new DspToolIcon(getName());
      g.setColor(textColor(painter));
      g.translate(b.getX() + cx - size / 2.0, b.getY() + cy - size / 2.0);
      g.scale((double) size / icon.getIconWidth(), (double) size / icon.getIconHeight());
      icon.paintIcon(null, g, 0, 0);
    } finally {
      g.dispose();
    }
  }

  void symbol(InstancePainter painter, String kind) {
    var b = painter.getBounds();
    var g = painter.getGraphics().create();
    try {
      g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
      drawSymbol(g, kind, b.getX(), b.getY(), b.getWidth(), b.getHeight());
    } finally { g.dispose(); }
  }

  static String compactHz(double f) {
    double a = Math.abs(f);
    return String.format(java.util.Locale.ROOT, "%.4g%s",
        a >= 1e6 ? f/1e6 : a >= 1e3 ? f/1e3 : f,
        a >= 1e6 ? "M" : a >= 1e3 ? "k" : "Hz");
  }

  static Color textColor(InstancePainter painter) {
    if (painter.shouldDrawColor()) {
      int rgb = AppPreferences.GRID_BG_COLOR.get();
      int brightness = 299 * ((rgb >>> 16) & 255) + 587 * ((rgb >>> 8) & 255) + 114 * (rgb & 255);
      if (brightness < 128000) return new Color(0xF2F7FF);
    }
    return new Color(AppPreferences.COMPONENT_COLOR.get());
  }

  private static String sourceNumber(double value, int digits) {
    if (!Double.isFinite(value)) return "—";
    var rounded = java.math.BigDecimal.valueOf(value)
        .round(new java.math.MathContext(digits)).stripTrailingZeros();
    String plain = rounded.toPlainString();
    return plain.length() <= 8 ? plain : rounded.toString();
  }

  private static void sourceLabel(Graphics2D g, String label, int cx, int cy, int width) {
    var font = FONT.deriveFont(6.5f);
    double length = font.getStringBounds(label, g.getFontRenderContext()).getWidth();
    if (length > width) font = font.deriveFont((float) (6.5 * width / length));
    g.setFont(font);
    GraphicsUtil.drawVisualCenteredText(g, label, cx, cy);
  }

  // Same two cubic segments as the palette icons, in the existing 60 x 40 bounds.
  static void paintSource(InstancePainter painter, double hz, double amplitude,
      double degrees, boolean iq) {
    var bounds = painter.getBounds();
    var g = (Graphics2D) painter.getGraphics().create();
    try {
      g.translate(bounds.getX(), bounds.getY());
      g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
      g.drawRect(0, 0, bounds.getWidth(), bounds.getHeight());
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      var ink = textColor(painter);
      boolean dark = ink.getRed() + ink.getGreen() + ink.getBlue() > 382;
      g.setColor(ink);
      double abs = Math.abs(hz);
      double scale = abs >= 1e6 ? 1e6 : abs >= 1e3 ? 1e3 : 1;
      String unit = abs >= 1e6 ? " MHz" : abs >= 1e3 ? " kHz" : " Hz";
      String label = sourceNumber(hz / scale, 4) + unit + "  A=" + sourceNumber(amplitude, 3);
      sourceLabel(g, label, iq ? 27 : 30, 6, iq ? 46 : 54);
      if (!iq) sourceLabel(g, "φ=" + sourceNumber(degrees, 5) + "°", 38, 33, 34);

      g.setStroke(new BasicStroke(1.45f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      var curve = new Path2D.Double();
      if (painter.shouldDrawColor()) g.setColor(new Color(dark ? 0x68E6CE : 0x007D70));
      if (iq) {
        curve.moveTo(17, 16);
        curve.curveTo(23, 10, 27, 10, 33, 16);
        curve.curveTo(39, 22, 43, 22, 49, 16);
        g.draw(curve);
        curve.reset();
        if (painter.shouldDrawColor()) g.setColor(new Color(dark ? 0xC7AEFF : 0x6841BB));
        curve.moveTo(17, 24);
        curve.curveTo(25, 24, 25, 34, 33, 34);
        curve.curveTo(41, 34, 41, 24, 49, 24);
      } else {
        curve.moveTo(5, 19);
        curve.curveTo(11, 10, 16, 10, 22, 19);
        curve.curveTo(28, 28, 33, 28, 39, 19);
      }
      g.draw(curve);
    } finally {
      g.dispose();
    }
  }

  void parameter(InstancePainter painter, String value, int y) {
    var b = painter.getBounds();
    var g = painter.getGraphics().create();
    try {
      g.setColor(textColor(painter));
      g.setFont(FONT.deriveFont(8f));
      GraphicsUtil.drawCenteredText(g, value, b.getX()+b.getWidth()/2, b.getY()+y);
    } finally { g.dispose(); }
  }

  static Port port(int x, int y, String type, BitWidth width, String tip) {
    var port = new Port(x, y, type, width);
    port.setToolTip(constantGetter(tip));
    return port;
  }

  static Port input(int x, int y, String tip) {
    return port(x, y, Port.INPUT, SAMPLE, tip);
  }

  static Port output(int x, int y, String tip) {
    return port(x, y, Port.OUTPUT, SAMPLE, tip);
  }

  static Port control(int x, int y, String tip) {
    return port(x, y, Port.INPUT, BitWidth.ONE, tip);
  }

  static double sampleRate(InstanceState state) {
    com.cburch.logisim.circuit.Circuit circuit = null;
    if (state instanceof com.cburch.logisim.instance.InstanceStateImpl impl) {
      circuit = impl.getCircuitState().getCircuit();
    } else if (state instanceof InstancePainter painter) {
      circuit = painter.getCircuit();
    }
    return circuit == null ? 1000000.0 : circuit.getStaticAttributes().getValue(
        com.cburch.logisim.circuit.CircuitAttributes.DSP_SAMPLE_RATE);
  }

  static double number(Value value) {
    return value.getWidth() == 32 && value.isFullyDefined()
        ? value.toFloatValue() : Double.NaN;
  }

  static Value encode(double value) {
    float single = (float) value;
    return Float.isFinite(single) ? Value.createKnown(single) : ERROR;
  }

  static Value invalid(Value value) {
    return value.isErrorValue() || value.isFullyDefined() ? ERROR : UNKNOWN;
  }

  static Value reset(InstanceState state, int port) {
    return state.isPortConnected(port) ? state.getPortValue(port) : Value.FALSE;
  }

  /** An uncertain clock cannot manufacture an edge. Each component owns its own tracker. */
  static class ClockedData implements InstanceData, Cloneable {
    private Value last = Value.UNKNOWN;

    boolean rising(Value current) {
      boolean edge = last == Value.FALSE && current == Value.TRUE;
      last = current;
      return edge;
    }

    @Override
    public ClockedData clone() {
      try {
        return (ClockedData) super.clone();
      } catch (CloneNotSupportedException e) {
        throw new AssertionError(e);
      }
    }
  }

  @Override
  protected void configureNewInstance(Instance instance) {
    instance.addAttributeListener();
  }

  @Override
  protected void instanceAttributeChanged(Instance instance, Attribute<?> attribute) {
    instance.fireInvalidated();
  }

  @Override
  public void paintGhost(InstancePainter painter) {
    var bounds = painter.getOffsetBounds();
    var g = painter.getGraphics().create();
    try {
      g.drawRect(bounds.getX(), bounds.getY(), bounds.getWidth(), bounds.getHeight());
      g.setFont(FONT);
      GraphicsUtil.drawCenteredText(g, getDisplayName(),
          bounds.getX() + bounds.getWidth() / 2, bounds.getY() + bounds.getHeight() / 2);
    } finally {
      g.dispose();
    }
  }

  static void labelPort(InstancePainter painter, int index, String label, Direction direction) {
    var g = painter.getGraphics();
    var old = g.getColor();
    try {
      g.setColor(textColor(painter));
      painter.drawPort(index, label, direction);
    } finally {
      g.setColor(old);
    }
  }

  void block(InstancePainter painter, String title, String subtitle) {
    var b = painter.getBounds();
    var g = painter.getGraphics().create();
    try {
      g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
      g.drawRect(b.getX(), b.getY(), b.getWidth(), b.getHeight());
      g.setColor(textColor(painter));
      // Leave the lower two rows of the data source free for its live bit pattern.
      final int iconSize = switch (getName()) {
        case DspBitSource._ID -> 26;
        case DspSampleMux._ID -> 24;
        case DspBitToSample._ID, DspThreshold._ID -> 18;
        default -> 0;
      };
      if (iconSize > 0) {
        final int center = b.getWidth() / 2;
        final int detailY = Math.min(b.getHeight() - 9, 47);
        canvasIcon(painter, center, (9 + detailY) / 2, iconSize);
        g.setFont(FONT.deriveFont(Font.BOLD, 10f));
        GraphicsUtil.drawVisualCenteredText(g, title, b.getX() + center, b.getY() + 9);
        g.setFont(FONT.deriveFont(9f));
        final double width = g.getFontMetrics().stringWidth(subtitle);
        final int available = b.getWidth() - 12;
        if (width > available) g.setFont(FONT.deriveFont((float) (9 * available / width)));
        GraphicsUtil.drawVisualCenteredText(g, subtitle, b.getX() + center, b.getY() + detailY);
        return;
      }
      g.setFont(FONT.deriveFont(Font.BOLD));
      GraphicsUtil.drawCenteredText(g, title, b.getX() + b.getWidth() / 2, b.getY() + 13);
      g.setFont(FONT.deriveFont(10f));
      GraphicsUtil.drawCenteredText(g, subtitle, b.getX() + b.getWidth() / 2,
          b.getY() + b.getHeight() / 2 + 7);
    } finally {
      g.dispose();
    }
  }
}
