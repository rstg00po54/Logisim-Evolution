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
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Component;
import javax.swing.Icon;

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
    setIcon(new Icon() {
      public int getIconWidth() { return AppPreferences.getScaled(20); }
      public int getIconHeight() { return AppPreferences.getScaled(20); }
      public void paintIcon(Component component, Graphics graphics, int x, int y) {
        var g = graphics.create();
        try {
          g.setColor(component == null ? Color.BLACK : component.getForeground());
          drawSymbol(g, icon, x, y, getIconWidth() - 1, getIconHeight() - 1);
        } finally { g.dispose(); }
      }
    });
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
