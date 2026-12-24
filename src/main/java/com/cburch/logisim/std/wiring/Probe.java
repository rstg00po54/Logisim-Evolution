/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.std.wiring;

import static com.cburch.logisim.std.Strings.S;

import com.cburch.logisim.LogisimVersion;
import com.cburch.logisim.circuit.RadixOption;
import com.cburch.logisim.circuit.appear.DynamicElement;
import com.cburch.logisim.circuit.appear.DynamicElementProvider;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.InstanceData;
import com.cburch.logisim.instance.InstanceFactory;
import com.cburch.logisim.instance.InstanceLogger;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.prefs.PrefMonitorBooleanConvert;
import com.cburch.logisim.tools.key.DirectionConfigurator;
import com.cburch.logisim.util.GraphicsUtil;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.util.Objects;

public class Probe extends InstanceFactory implements DynamicElementProvider {
  /**
   * Unique identifier of the tool, used as reference in project files. Do NOT change as it will
   * prevent project files from loading.
   *
   * <p>Identifier value must MUST be unique string among all tools.
   */
  public static final String _ID = "Probe";

  public static class ProbeLogger extends InstanceLogger {
    public ProbeLogger() {}

    @Override
    public String getLogName(InstanceState state, Object option) {
      String ret = state.getAttributeValue(StdAttr.LABEL);
      return ret != null && !ret.equals("") ? ret : null;
    }

    @Override
    public BitWidth getBitWidth(InstanceState state, Object option) {
      ProbeAttributes attrs = (ProbeAttributes) state.getAttributeSet();
      return attrs.width;
    }

    @Override
    public Value getLogValue(InstanceState state, Object option) {
      return getValue(state);
    }
  }

  private static class StateData implements InstanceData, Cloneable {
    Value curValue = Value.NIL;

    @Override
    public Object clone() {
      try {
        return super.clone();
      } catch (CloneNotSupportedException e) {
        return null;
      }
    }
  }

  public static Bounds getOffsetBounds(
      Direction dir, BitWidth width, RadixOption radix, boolean NewLayout, boolean IsPin) {
    int len =
        radix == null || radix == RadixOption.RADIX_2
            ? width.getWidth()
            : radix.getMaxLength(width);
    int bwidth, bheight, x, y;
    if (radix == RadixOption.RADIX_2) {
      int maxBitsPerRow = 8;
      int maxRows = 8;
      int rows = len / maxBitsPerRow;
      if (len > rows * maxBitsPerRow) rows++;
      bwidth = (len < 2) ? 20 : (len >= maxBitsPerRow) ? maxBitsPerRow * 10 : len * 10;
      bheight = (rows < 2) ? 20 : (rows >= maxRows) ? maxRows * 20 : rows * 20;
    } else {
      if (len < 2) bwidth = 20;
      else bwidth = len * Pin.DIGIT_WIDTH;
      bheight = 20;
    }
    if (NewLayout) bwidth += (len == 1) ? 20 : 25;
    bwidth = ((bwidth + 9) / 10) * 10;
    if (dir == Direction.EAST) {
      x = -bwidth;
      y = -(bheight / 2);
    } else if (dir == Direction.WEST) {
      x = 0;
      y = -(bheight / 2);
    } else if (dir == Direction.SOUTH) {
      if (NewLayout && IsPin) {
        x = bwidth;
        bwidth = bheight;
        bheight = x;
      }
      x = -(bwidth / 2);
      y = -bheight;
    } else {
      if (NewLayout && IsPin) {
        x = bwidth;
        bwidth = bheight;
        bheight = x;
      }
      x = -(bwidth / 2);
      y = 0;
    }
    return Bounds.create(x, y, bwidth, bheight);
  }

  // Compact schematic symbols use whole ten-unit cells. The port remains at
  // the original anchor, centered on the appropriate edge of the body.
  static final int COMPACT_CELL = 10;
  static final int COMPACT_BINARY_COLS = 8;
  private static final int DIGIT_GROUP = 4;
  // The 8-unit monospaced font advances about five units per digit.
  static final int GROUPED_DIGIT_WIDTH = 5;
  private static final int GROUP_GAP = 3;
  private static final int GROUPED_SUFFIX_WIDTH = 5;
  private static final int GROUPED_PADDING = 1;

  static boolean isGroupedRadix(RadixOption radix) {
    return radix == RadixOption.RADIX_16 || radix == RadixOption.RADIX_8;
  }

  private static int groupedWidth(int digits) {
    return digits * GROUPED_DIGIT_WIDTH + Math.max(0, (digits - 1) / DIGIT_GROUP) * GROUP_GAP;
  }

  static int groupedDigitLeft(int right, int digit) {
    return right - (digit + 1) * GROUPED_DIGIT_WIDTH - digit / DIGIT_GROUP * GROUP_GAP;
  }

  static int groupedDigitAt(int right, int x) {
    final int offset = right - 1 - x;
    if (offset < 0) return -1;
    final int span = DIGIT_GROUP * GROUPED_DIGIT_WIDTH + GROUP_GAP;
    final int within = offset % span;
    if (within >= DIGIT_GROUP * GROUPED_DIGIT_WIDTH) return -1;
    return offset / span * DIGIT_GROUP + within / GROUPED_DIGIT_WIDTH;
  }

  static Bounds getCompactBounds(Direction dir, BitWidth width, RadixOption radix) {
    final int bits = Math.max(1, width.getWidth());
    final boolean binary = radix == null || radix == RadixOption.RADIX_2;
    final int digits = binary ? bits : Math.max(1, radix.getMaxLength(BitWidth.create(bits)));
    final int contentWidth = binary ? Math.min(COMPACT_BINARY_COLS, bits) * COMPACT_CELL
        : isGroupedRadix(radix)
            ? groupedWidth(digits) + GROUPED_SUFFIX_WIDTH + 2 * GROUPED_PADDING
            : (digits + 1) * COMPACT_CELL;
    final int w = ((contentWidth + COMPACT_CELL - 1) / COMPACT_CELL) * COMPACT_CELL;
    final int h = (binary ? (bits + COMPACT_BINARY_COLS - 1) / COMPACT_BINARY_COLS : 1)
        * COMPACT_CELL;
    if (dir == Direction.EAST) return Bounds.create(-w, -h / 2, w, h);
    if (dir == Direction.WEST) return Bounds.create(0, -h / 2, w, h);
    if (dir == Direction.SOUTH) return Bounds.create(-w / 2, -h, w, h);
    return Bounds.create(-w / 2, 0, w, h);
  }

  static void paintCompactFrame(Graphics g, Bounds b, Color color) {
    g.setColor(color);
    GraphicsUtil.switchToWidth(g, 1);
    g.drawRect(b.getX(), b.getY(), b.getWidth(), b.getHeight());
  }

  static int compactDigitRight(Bounds b, RadixOption radix, int bits) {
    if (!isGroupedRadix(radix)) {
      return b.getX() + b.getWidth()
          - (radix == null || radix == RadixOption.RADIX_2 ? 0 : COMPACT_CELL);
    }
    final int digits = Math.max(1, radix.getMaxLength(BitWidth.create(Math.max(1, bits))));
    final int digitWidth = groupedWidth(digits);
    // Center the digits and suffix as a single run. The suffix directly
    // follows the least significant digit instead of occupying a grid cell.
    return b.getX() + Math.max(0, (b.getWidth() - digitWidth - GROUPED_SUFFIX_WIDTH) / 2)
        + digitWidth;
  }

  static void paintCompactValue(InstancePainter painter, Value value, Bounds b, int bits) {
    final var g = painter.getGraphics().create();
    try {
      final boolean dark = painter.shouldDrawColor() && AppPreferences.isDarkTheme(AppPreferences.LookAndFeel.get());
      final var base = dark ? new Color(painter.getFactory() instanceof Probe ? 0x62DFCF : 0xEDF3FC)
          : new Color(AppPreferences.COMPONENT_COLOR.get());
      g.setFont(Pin.CANVAS_VALUE_FONT.deriveFont(8f));
      g.setColor(base);
      final var radix = painter.getAttributeValue(RadixOption.ATTRIBUTE);
      final int right = compactDigitRight(b, radix, bits);
      final int bottom = b.getY() + b.getHeight();
      if (!painter.getShowState()) {
        GraphicsUtil.drawVisualCenteredText(g, bits <= 1 ? "1" : "x" + bits,
            b.getX() + b.getWidth() / 2, b.getY() + b.getHeight() / 2);
        return;
      }
      if (value.getWidth() == 0) {
        GraphicsUtil.drawVisualCenteredText(g, "-", b.getX() + b.getWidth() / 2,
            b.getY() + b.getHeight() / 2);
        return;
      }
      if (radix == null || radix == RadixOption.RADIX_2) {
        for (int k = 0; k < value.getWidth(); k++) {
          final int x = right - COMPACT_CELL / 2 - COMPACT_CELL * (k % COMPACT_BINARY_COLS);
          final int y = bottom - COMPACT_CELL / 2 - COMPACT_CELL * (k / COMPACT_BINARY_COLS);
          if (x < b.getX() || y < b.getY()) continue;
          final var bit = value.get(k);
          g.setColor(bit.isFullyDefined() ? base : bit.getColor());
          GraphicsUtil.drawVisualCenteredText(g, bit.toDisplayString(), x, y);
        }
      } else {
        final String digits = radix.toString(value);
        g.setColor(value.isFullyDefined() ? base : value.getColor());
        if (isGroupedRadix(radix)) {
          for (int k = 0; k < digits.length(); k++) {
            final double x = groupedDigitLeft(right, k) + GROUPED_DIGIT_WIDTH / 2.0;
            if (x < b.getX()) break;
            GraphicsUtil.drawVisualCenteredText(g, digits.substring(digits.length() - 1 - k,
                digits.length() - k), x, bottom - COMPACT_CELL / 2);
          }
        } else {
          GraphicsUtil.drawVisualCenteredText(g, digits, (b.getX() + right) / 2, bottom - 5);
        }
        g.setColor(new Color(0x8298a8));
        g.setFont(Pin.CANVAS_VALUE_FONT.deriveFont(6f));
        final double suffixX = isGroupedRadix(radix) ? right + GROUPED_SUFFIX_WIDTH / 2.0
            : b.getX() + b.getWidth() - COMPACT_CELL / 2.0;
        GraphicsUtil.drawVisualCenteredText(g, radix.getIndexChar(), suffixX, bottom - COMPACT_CELL / 2);
      }
    } finally {
      g.dispose();
    }
  }

  public static Value getValue(InstanceState state) {
    StateData data = (StateData) state.getData();
    return data == null ? Value.NIL : data.curValue;
  }

  static void paintValue(InstancePainter painter, Value value) {
    if (painter.getAttributeValue(ProbeAttributes.PROBEAPPEARANCE)
        == ProbeAttributes.APPEAR_EVOLUTION_NEW) paintValue(painter, value, false);
    else paintOldStyleValue(painter, value);
  }

  static void paintOldStyleValue(InstancePainter painter, Value value) {
    Graphics g = painter.getGraphics();
    g.setFont(Pin.CANVAS_VALUE_FONT);
    Bounds bds = painter.getBounds(); // intentionally with no graphics
    // object - we don't want label
    // included

    RadixOption radix = painter.getAttributeValue(RadixOption.ATTRIBUTE);
    if (radix == null || radix == RadixOption.RADIX_2) {
      int x = bds.getX();
      int y = bds.getY();
      int wid = value.getWidth();
      if (wid == 0) {
        x += bds.getWidth() / 2;
        y += bds.getHeight() / 2;
        GraphicsUtil.switchToWidth(g, 2);
        g.drawLine(x - 4, y, x + 4, y);
        return;
      }
      int x0 = bds.getX() + bds.getWidth() - 5;
      int compWidth = wid * 10;
      if (compWidth < bds.getWidth() - 3) {
        x0 = bds.getX() + (bds.getWidth() + compWidth) / 2 - 5;
      }
      int cx = x0;
      int cy = bds.getY() + bds.getHeight() - 10;
      int cur = 0;
      for (int k = 0; k < wid; k++) {
        GraphicsUtil.drawCenteredText(g, value.get(k).toDisplayString(), cx, cy);
        ++cur;
        if (cur == 8) {
          cur = 0;
          cx = x0;
          cy -= 14;
        } else {
          cx -= 10;
        }
      }
    } else {
      String text = radix.toString(value);
      GraphicsUtil.drawCenteredText(
          g, text, bds.getX() + bds.getWidth() / 2, bds.getY() + bds.getHeight() / 2 - 2);
    }
  }

  @Override
  public Object getDefaultAttributeValue(Attribute<?> attr, LogisimVersion ver) {
    // Keep the historical XML default: old probes without a radix attribute
    // are binary, and new hexadecimal probes are saved with an explicit radix.
    if (attr == RadixOption.ATTRIBUTE) return RadixOption.RADIX_2;
    return attr.equals(ProbeAttributes.PROBEAPPEARANCE)
        ? ProbeAttributes.getDefaultProbeAppearance()
        : super.getDefaultAttributeValue(attr, ver);
  }

  static void paintValue(InstancePainter painter, Value value, boolean colored) {
    Graphics g = painter.getGraphics();
    Graphics2D g2 = (Graphics2D) g;
    Bounds bds = painter.getBounds(); // intentionally with no graphics
    // object - we don't want label
    // included
    g.setFont(Pin.CANVAS_VALUE_FONT);
    boolean IsOutput =
        (painter.getAttributeSet().containsAttribute(Pin.ATTR_TYPE))
            ? painter.getAttributeValue(Pin.ATTR_TYPE) == Pin.OUTPUT
            : false;
    if (painter.getAttributeValue(ProbeAttributes.PROBEAPPEARANCE)
        != ProbeAttributes.APPEAR_EVOLUTION_NEW) {
      if (colored) {
        int x = bds.getX();
        int y = bds.getY();
        if (!IsOutput) {
          g.setColor(value.get(0).getColor());
          g.fillOval(x + 5, y + 4, 11, 13);
        }
        if (!IsOutput) g.setColor(Color.WHITE);
        GraphicsUtil.drawCenteredText(g, value.get(0).toDisplayString(), x + 10, y + 9);
      } else paintOldStyleValue(painter, value);
      return;
    }
    RadixOption radix = painter.getAttributeValue(RadixOption.ATTRIBUTE);
    int LabelValueXOffset = 15;
    if (radix != null && radix != RadixOption.RADIX_2) LabelValueXOffset += 3;
    g.setColor(Color.BLUE);
    g2.scale(0.7, 0.7);
    g2.drawString(
        radix.getIndexChar(),
        (int) ((bds.getX() + bds.getWidth() - LabelValueXOffset) / 0.7),
        (int) ((bds.getY() + bds.getHeight() - 2) / 0.7));
    g2.scale(1.0 / 0.7, 1.0 / 0.7);
    g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
    if (radix == null || radix == RadixOption.RADIX_2) {
      int x = bds.getX();
      int y = bds.getY();
      int wid = value.getWidth();
      if (wid == 0) {
        x += bds.getWidth() / 2;
        y += bds.getHeight() / 2;
        GraphicsUtil.switchToWidth(g, 2);
        g.drawLine(x - 4, y, x + 4, y);
        return;
      }
      int yoffset = 12;
      int x0 = bds.getX() + bds.getWidth() - 20;
      int cx = x0;
      int cy = bds.getY() + bds.getHeight() - yoffset;
      int cur = 0;
      for (int k = 0; k < wid; k++) {
        GraphicsUtil.drawCenteredText(g, value.get(k).toDisplayString(), cx, cy);
        ++cur;
        if (cur == 8) {
          cur = 0;
          cx = x0;
          cy -= 20;
        } else {
          cx -= 10;
        }
      }
    } else {
      String text = radix.toString(value);
      int cx = bds.getX() + bds.getWidth() - LabelValueXOffset - 2;
      for (int k = text.length() - 1; k >= 0; k--) {
        GraphicsUtil.drawText(
            g,
            text.substring(k, k + 1),
            cx,
            bds.getY() + bds.getHeight() / 2 - 1,
            GraphicsUtil.H_RIGHT,
            GraphicsUtil.H_CENTER);
        cx -= Pin.DIGIT_WIDTH;
      }
    }
  }

  public static final Probe FACTORY = new Probe();

  public Probe() {
    super(_ID, S.getter("probeComponent"));
    setIconName("probe.gif");
    setKeyConfigurator(new DirectionConfigurator(StdAttr.LABEL_LOC, KeyEvent.ALT_DOWN_MASK));
    setFacingAttribute(StdAttr.FACING);
    setInstanceLogger(ProbeLogger.class);
  }

  //
  // methods for instances
  //
  @Override
  protected void configureNewInstance(Instance instance) {
    instance.setPorts(new Port[] {new Port(0, 0, Port.INPUT, BitWidth.UNKNOWN)});
    instance.addAttributeListener();
    ((PrefMonitorBooleanConvert) AppPreferences.NEW_INPUT_OUTPUT_SHAPES)
        .addConvertListener((ProbeAttributes) instance.getAttributeSet());
    instance.computeLabelTextField(Instance.AVOID_LEFT);
  }

  @Override
  public AttributeSet createAttributeSet() {
    AttributeSet attrs = new ProbeAttributes();
    attrs.setValue(RadixOption.ATTRIBUTE, RadixOption.RADIX_16);
    attrs.setValue(ProbeAttributes.PROBEAPPEARANCE, ProbeAttributes.getDefaultProbeAppearance());
    return attrs;
  }

  @Override
  public Bounds getOffsetBounds(AttributeSet attrsBase) {
    ProbeAttributes attrs = (ProbeAttributes) attrsBase;
    // An inline probe observes the net at its center. The electrical anchor
    // remains (0, 0) so existing project connections do not move.
    // Keep text horizontal for both horizontal and vertical wires.
    final var size = getCompactBounds(Direction.EAST, attrs.width, attrs.radix);
    final int w = size.getWidth();
    final int h = size.getHeight();
    return Bounds.create(-w / 2, -h / 2, w, h);
  }

  @Override
  public boolean isHDLSupportedComponent(AttributeSet attrs) {
    return true;
  }

  @Override
  protected void instanceAttributeChanged(Instance instance, Attribute<?> attr) {
    if (attr == StdAttr.LABEL_LOC) {
      instance.computeLabelTextField(Instance.AVOID_LEFT);
    } else if (attr == StdAttr.FACING
        || attr == RadixOption.ATTRIBUTE
        || attr == ProbeAttributes.PROBEAPPEARANCE) {
      instance.recomputeBounds();
      instance.computeLabelTextField(Instance.AVOID_LEFT);
      instance.fireInvalidated();
    }
  }

  //
  // graphics methods
  //
  private static void paintInlineFrame(Graphics g, Bounds b, Color outline, boolean ghost, boolean dark) {
    final var copy = g.create();
    try {
      final int x = b.getX(), y = b.getY(), w = b.getWidth(), h = b.getHeight();
      final int arc = Math.min(10, Math.min(w, h));
      if (!ghost) {
        // Circuit.draw renders the wires first. Mask only the part underneath
        // the label; the underlying net is still electrically continuous.
        copy.setColor(dark ? new Color(0x12272B) : new Color(AppPreferences.GRID_BG_COLOR.get()));
        copy.fillRoundRect(x, y, w, h, arc, arc);
      }
      copy.setColor(outline);
      GraphicsUtil.switchToWidth(copy, 1);
      copy.drawRoundRect(x, y, w, h, arc, arc);
    } finally {
      copy.dispose();
    }
  }

  @Override
  public void paintGhost(InstancePainter painter) {
    final var loc = painter.getLocation();
    final var b = painter.getOffsetBounds().translate(loc.getX(), loc.getY());
    paintInlineFrame(painter.getGraphics(), b, Color.GRAY, true, false);
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    final var b = painter.getBounds();
    final var value = getValue(painter);
    final boolean dark = painter.shouldDrawColor() && AppPreferences.isDarkTheme(AppPreferences.LookAndFeel.get());
    final var outline = dark ? new Color(0x62DFCF) : new Color(AppPreferences.COMPONENT_COLOR.get());
    paintInlineFrame(painter.getGraphics(), b, outline, false, dark);
    paintCompactValue(painter, value, b, value.getWidth());
    painter.drawLabel();
    // The input port is at the center of the value label. Do not draw a
    // connection dot over the displayed digits.
  }

  @Override
  public void propagate(InstanceState state) {
    StateData oldData = (StateData) state.getData();
    Value oldValue = oldData == null ? Value.NIL : oldData.curValue;
    Value newValue = state.getPortValue(0);
    boolean same = Objects.equals(oldValue, newValue);
    if (!same) {
      if (oldData == null) {
        oldData = new StateData();
        oldData.curValue = newValue;
        state.setData(oldData);
      } else {
        oldData.curValue = newValue;
      }
      int oldWidth = oldValue == null ? 1 : oldValue.getBitWidth().getWidth();
      int newWidth = newValue.getBitWidth().getWidth();
      if (oldWidth != newWidth) {
        ProbeAttributes attrs = (ProbeAttributes) state.getAttributeSet();
        attrs.width = newValue.getBitWidth();
        state.getInstance().recomputeBounds();
        state.getInstance().computeLabelTextField(Instance.AVOID_LEFT);
      }
    }
  }

  public DynamicElement createDynamicElement(int x, int y, DynamicElement.Path path) {
    return new ProbeShape(x, y, path);
  }
}
