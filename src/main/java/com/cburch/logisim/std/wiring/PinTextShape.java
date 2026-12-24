/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.std.wiring;

import com.cburch.draw.model.HandleGesture;
import com.cburch.draw.shapes.DrawAttr;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.circuit.appear.DynamicElement;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.util.LocaleManager;
import com.cburch.logisim.util.UnmodifiableList;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.Line2D;
import java.awt.font.FontRenderContext;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/** A display-only value-to-text label bound to a particular pin in each circuit instance. */
public class PinTextShape extends DynamicElement {
  private static final int LEGACY_WIDTH = 60;
  private static final FontRenderContext WIDTH_CONTEXT = new FontRenderContext(null, true, true);
  private static final int HEIGHT = 20;
  private static final String DEFAULT_MAPPING = "0=空闲;1=加;2=减";
  private static final Font DEFAULT_FONT = new Font("SansSerif", Font.PLAIN, 10);
  private static final Attribute<String> SOURCE = Attributes.forString(
      "sourcePin", new com.cburch.logisim.util.StringGetter() {
        @Override public String toString() {
          return chinese() ? "绑定引脚" : "Source pin";
        }
      });
  private static final Attribute<Boolean> MAPPING_ENABLED = Attributes.forBoolean(
      "mappingEnabled", new com.cburch.logisim.util.StringGetter() {
        @Override public String toString() {
          return chinese() ? "启用数值映射" : "Enable value mapping";
        }
      });
  private static final Attribute<String> MAPPING = Attributes.forString(
      "valueMapping", new com.cburch.logisim.util.StringGetter() {
        @Override public String toString() {
          return chinese() ? "数值映射 (1=加;2=减)" : "Value mapping (1=ADD;2=SUB)";
        }
      });
  private static final Attribute<Integer> WIDTH = Attributes.forIntegerRange(
      "textWidth", new com.cburch.logisim.util.StringGetter() {
        @Override public String toString() {
          return chinese() ? "显示宽度 (0=自动)" : "Display width (0=auto)";
        }
      }, 0, 1000);

  private int manualWidth; // zero selects a stable, content-based width
  private boolean mappingEnabled = true;
  private String mapping = DEFAULT_MAPPING;
  private Map<Long, String> labels = parseMapping(DEFAULT_MAPPING);

  public PinTextShape(int x, int y, Path path) {
    super(path, Bounds.create(x, y, LEGACY_WIDTH, HEIGHT));
    labelFont = DEFAULT_FONT;
    labelColor = Color.BLACK;
    bounds = Bounds.create(x, y, automaticWidth(), HEIGHT);
  }

  private static boolean chinese() {
    return "zh".equals(LocaleManager.getLocale().getLanguage());
  }

  static Map<Long, String> parseMapping(String source) {
    final var result = new HashMap<Long, String>();
    if (source == null) return Map.of();
    for (final var entry : source.split("[;；\\r\\n]+")) {
      final int separator = entry.indexOf('=');
      if (separator <= 0) continue;
      String key = entry.substring(0, separator).trim();
      final String label = entry.substring(separator + 1).trim();
      int radix = 10;
      if (key.startsWith("0x") || key.startsWith("0X")) {
        key = key.substring(2);
        radix = 16;
      } else if (key.startsWith("0b") || key.startsWith("0B")) {
        key = key.substring(2);
        radix = 2;
      }
      try {
        result.put(Long.parseUnsignedLong(key, radix), label);
      } catch (NumberFormatException ignored) {
        // An invalid entry cannot affect other mappings.
      }
    }
    return Map.copyOf(result);
  }

  @Override
  public List<Attribute<?>> getAttributes() {
    return UnmodifiableList.create(new Attribute<?>[] {
        SOURCE, MAPPING_ENABLED, MAPPING, WIDTH, StdAttr.LABEL_FONT, StdAttr.LABEL_COLOR
    });
  }

  @Override
  @SuppressWarnings("unchecked")
  public <V> V getValue(Attribute<V> attr) {
    if (attr == SOURCE) return (V) sourceDescription(true);
    if (attr == MAPPING_ENABLED) return (V) Boolean.valueOf(mappingEnabled);
    if (attr == MAPPING) return (V) mapping;
    if (attr == WIDTH) return (V) Integer.valueOf(manualWidth);
    return super.getValue(attr);
  }

  @Override
  public void updateValue(Attribute<?> attr, Object value) {
    if (attr == MAPPING_ENABLED) {
      mappingEnabled = Boolean.TRUE.equals(value);
      updateWidth();
    } else if (attr == MAPPING) {
      mapping = value == null ? "" : (String) value;
      labels = parseMapping(mapping);
      updateWidth();
    } else if (attr == WIDTH) {
      manualWidth = Math.max(0, Math.min(1000, (Integer) value));
      updateWidth();
    } else {
      super.updateValue(attr, value);
      if (attr == StdAttr.LABEL_FONT) updateWidth();
    }
  }

  @Override
  public boolean isReadOnly(Attribute<?> attr) {
    return attr == SOURCE || super.isReadOnly(attr);
  }

  @Override
  public boolean isToSave(Attribute<?> attr) {
    return attr != SOURCE && super.isToSave(attr);
  }

  private String sourceDescription(boolean full) {
    final var leaf = path.leaf();
    final var pin = (Pin) leaf.getFactory();
    final boolean input = pin.isInputPin(leaf.getInstance());
    final String direction = chinese() ? (input ? "输入" : "输出") : (input ? "IN" : "OUT");
    final String name = leaf.getAttributeSet().getValue(StdAttr.LABEL);
    final var loc = leaf.getLocation();
    final String coordinate = "(" + loc.getX() + "," + loc.getY() + ")";
    final String shortName = direction + " "
        + (name == null || name.isBlank() ? coordinate : name);
    if (!full) return name == null || name.isBlank() ? coordinate : name;
    final var result = new StringBuilder();
    for (int i = 0; i < path.elt.length - 1; i++) {
      final var part = path.elt[i];
      result.append(part.getFactory().getName()).append(part.getLocation()).append(" / ");
    }
    result.append(shortName);
    if (name != null && !name.isBlank()) result.append(" ").append(coordinate);
    return result.toString();
  }

  @Override
  public String getDisplayNameAndLabel() {
    return getDisplayName() + " — " + sourceDescription(true);
  }

  // Unknown signals must not be mistaken for a valid zero or a mapped value.
  private String undefinedText(Pin pin) {
    final var leaf = path.leaf();
    if (!pin.isInputPin(leaf.getInstance())) return "—";
    final String name = leaf.getAttributeSet().getValue(StdAttr.LABEL);
    return name == null || name.isBlank() ? (chinese() ? "输入" : "IN") : name;
  }

  private String textFor(CircuitState state) {
    if (!mappingEnabled) return sourceDescription(false);
    if (!(path.leaf().getFactory() instanceof Pin pin)) return "—";
    if (state == null || getData(state) == null) return undefinedText(pin);
    final var pinState = getInstanceState(state);
    if (pinState == null) return undefinedText(pin);
    final Value value = pin.getValue(pinState);
    if (value == null || value.getWidth() == 0 || !value.isFullyDefined()) {
      return undefinedText(pin);
    }
    final long number = value.toLongValue();
    return labels.getOrDefault(number, Long.toUnsignedString(number));
  }

  private int automaticWidth() {
    // Use configuration, not live values: subcircuit bounds are shared by
    // all instances and must not change while the simulator is running.
    double max = labelFont.getStringBounds(sourceDescription(false), WIDTH_CONTEXT).getWidth();
    if (mappingEnabled) {
      final var leaf = path.leaf();
      if (leaf.getFactory() instanceof Pin pin) {
        max = Math.max(max, labelFont.getStringBounds(undefinedText(pin), WIDTH_CONTEXT).getWidth());
      }
      for (final var label : labels.values()) {
        max = Math.max(max, labelFont.getStringBounds(label, WIDTH_CONTEXT).getWidth());
      }
    }
    return Math.max(10, Math.min(1000, (int) Math.ceil(max) + 4));
  }

  private void updateWidth() {
    final int width = manualWidth == 0 ? automaticWidth() : Math.max(10, manualWidth);
    // Keep the center of the label at the same position when its width changes.
    final int x = getTextAnchor().getX() - width / 2;
    bounds = Bounds.create(x, bounds.getY(), width, HEIGHT);
  }

  /** Alignment anchor of the centered text, rather than its variable-width box. */
  public Location getTextAnchor() {
    return textAnchor(bounds);
  }

  public static Location textAnchor(Bounds bounds) {
    return Location.create(bounds.getX() + bounds.getWidth() / 2,
        bounds.getY() + bounds.getHeight() / 2, false);
  }

  private static boolean darkCanvas() {
    final var bg = new Color(AppPreferences.GRID_BG_COLOR.get());
    return 299 * bg.getRed() + 587 * bg.getGreen() + 114 * bg.getBlue() < 128000;
  }

  private void fitFont(Graphics g, String text, boolean live) {
    // Preserve the saved font and editor geometry. Fit tiny live labels to their own cells.
    final var font = live && labelFont.getSize2D() < 7.5f
        ? labelFont.deriveFont(7.5f) : labelFont;
    g.setFont(font);
    final var fm = g.getFontMetrics();
    final int w = bounds.getWidth(), h = bounds.getHeight();
    final int textWidth = fm.stringWidth(text);
    if (textWidth > Math.max(1, w - 4) || fm.getHeight() > h - 2) {
      final float scale = Math.min((float) Math.max(1, w - 4) / Math.max(1, textWidth),
          (float) (h - 2) / Math.max(1, fm.getHeight()));
      g.setFont(font.deriveFont(Math.max(1.0f, font.getSize2D() * scale)));
    }
  }

  @Override
  public void paint(Graphics g, HandleGesture gesture) {
    paintText(g, sourceDescription(false), true);
  }

  @Override
  public void paintDynamic(Graphics g, CircuitState state) {
    paintText(g, textFor(state), false);
  }

  private void paintText(Graphics g, String text, boolean editor) {
    final var copy = g.create();
    try {
      final int x = bounds.getX(), y = bounds.getY();
      final int w = bounds.getWidth(), h = bounds.getHeight();
      copy.clipRect(x, y, w, h);
      copy.setColor(editor ? (darkCanvas() ? new Color(0x00e5ed) : new Color(0x007e8c))
          : DrawAttr.appearanceColor(labelColor, true));
      fitFont(copy, text, !editor && darkCanvas());
      final var fm = copy.getFontMetrics();
      copy.drawString(text, x + (w - fm.stringWidth(text)) / 2,
          y + (h - fm.getHeight()) / 2 + fm.getAscent());
    } finally {
      copy.dispose();
    }
  }

  /** Editor-only association guide. Never part of the symbol, its bounds, or its nets. */
  public void paintBindingGuide(Graphics2D g, Location port, double zoom) {
    if (!Double.isFinite(zoom) || zoom <= 0) return;
    final var copy = (Graphics2D) g.create();
    try {
      final String text = sourceDescription(false);
      fitFont(copy, text, false);
      final var fm = copy.getFontMetrics();
      final double cx = bounds.getX() + bounds.getWidth() / 2.0;
      final double cy = bounds.getY() + bounds.getHeight() / 2.0;
      final double dx = port.getX() - cx, dy = port.getY() - cy;
      if (dx == 0 && dy == 0) return;
      // Start just beyond the visible text rather than covering its glyphs.
      final double pad = Math.max(1.0, 3.0 / zoom);
      final double halfW = Math.min(bounds.getWidth(), fm.stringWidth(text)) / 2.0 + pad;
      final double halfH = Math.min(bounds.getHeight(), fm.getHeight()) / 2.0 + pad;
      final double t = Math.min(dx == 0 ? Double.POSITIVE_INFINITY : halfW / Math.abs(dx),
          dy == 0 ? Double.POSITIVE_INFINITY : halfH / Math.abs(dy));
      if (t >= 1) return;
      final float width = (float) Math.min(1.0, 1.5 / zoom);
      final float dash = (float) (9.0 / zoom);
      final float gap = (float) (6.0 / zoom);
      copy.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
          10.0f, new float[] {dash, gap}, 0));
      copy.setColor(darkCanvas() ? new Color(0xeeeeee) : new Color(0x606060));
      copy.draw(new Line2D.Double(cx + t * dx, cy + t * dy, port.getX(), port.getY()));
    } finally {
      copy.dispose();
    }
  }

  @Override
  public Element toSvgElement(Document doc) {
    final var elt = super.toSvgElement(doc.createElement("visible-pin-text"));
    elt.setAttribute("mapping-enabled", Boolean.toString(mappingEnabled));
    elt.setAttribute("mapping", mapping);
    elt.setAttribute("text-width-mode", manualWidth == 0 ? "auto" : "manual");
    return elt;
  }

  @Override
  public void parseSvgElement(Element elt) {
    super.parseSvgElement(elt);
    // Preserve the behavior of existing appearance files with no switch.
    mappingEnabled = !elt.hasAttribute("mapping-enabled")
        || Boolean.parseBoolean(elt.getAttribute("mapping-enabled"));
    if (elt.hasAttribute("mapping")) {
      mapping = elt.getAttribute("mapping");
      labels = parseMapping(mapping);
    }
    final int savedWidth = elt.hasAttribute("width")
        ? Math.max(10, Math.min(1000, (int) Double.parseDouble(elt.getAttribute("width"))))
        : LEGACY_WIDTH;
    // Legacy files did not distinguish the default 60-unit box from an
    // explicitly chosen 60-unit width. Migrate that default to auto, and
    // preserve other legacy widths as manual overrides.
    final String mode = elt.getAttribute("text-width-mode");
    manualWidth = "auto".equals(mode) || (mode.isEmpty() && savedWidth == LEGACY_WIDTH)
        ? 0 : savedWidth;
    bounds = Bounds.create(bounds.getX(), bounds.getY(), savedWidth, HEIGHT);
    updateWidth();
  }

  @Override
  public String getDisplayName() {
    return chinese() ? "动态文字" : "Dynamic text";
  }

  @Override
  public String toString() {
    return getDisplayName() + ":" + getBounds();
  }
}
