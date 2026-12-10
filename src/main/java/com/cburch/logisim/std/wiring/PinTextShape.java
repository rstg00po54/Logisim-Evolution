/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.std.wiring;

import com.cburch.draw.shapes.DrawAttr;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.circuit.appear.DynamicElement;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.util.LocaleManager;
import com.cburch.logisim.util.UnmodifiableList;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/** A display-only value-to-text label bound to a particular pin in each circuit instance. */
public class PinTextShape extends DynamicElement {
  private static final int DEFAULT_WIDTH = 60;
  private static final int HEIGHT = 20;
  private static final String DEFAULT_MAPPING = "0=空闲;1=加;2=减";
  private static final Font DEFAULT_FONT = new Font("SansSerif", Font.PLAIN, 10);
  private static final Attribute<String> SOURCE = Attributes.forString(
      "sourcePin", new com.cburch.logisim.util.StringGetter() {
        @Override public String toString() {
          return chinese() ? "绑定引脚" : "Source pin";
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
          return chinese() ? "显示宽度" : "Display width";
        }
      }, 10, 1000);

  private String mapping = DEFAULT_MAPPING;
  private Map<Long, String> labels = parseMapping(DEFAULT_MAPPING);

  public PinTextShape(int x, int y, Path path) {
    super(path, Bounds.create(x, y, DEFAULT_WIDTH, HEIGHT));
    labelFont = DEFAULT_FONT;
    labelColor = Color.BLACK;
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
        SOURCE, MAPPING, WIDTH, StdAttr.LABEL_FONT, StdAttr.LABEL_COLOR
    });
  }

  @Override
  @SuppressWarnings("unchecked")
  public <V> V getValue(Attribute<V> attr) {
    if (attr == SOURCE) return (V) sourceDescription(true);
    if (attr == MAPPING) return (V) mapping;
    if (attr == WIDTH) return (V) Integer.valueOf(bounds.getWidth());
    return super.getValue(attr);
  }

  @Override
  public void updateValue(Attribute<?> attr, Object value) {
    if (attr == MAPPING) {
      mapping = value == null ? "" : (String) value;
      labels = parseMapping(mapping);
    } else if (attr == WIDTH) {
      bounds = Bounds.create(bounds.getX(), bounds.getY(), (Integer) value, HEIGHT);
    } else {
      super.updateValue(attr, value);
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
    if (!full) return shortName;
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

  private String textFor(CircuitState state) {
    if (state == null) return sourceDescription(false);
    if (getData(state) == null) return "?";
    final var pinState = getInstanceState(state);
    if (pinState == null || !(path.leaf().getFactory() instanceof Pin pin)) return "?";
    final Value value = pin.getValue(pinState);
    if (value == null || !value.isFullyDefined()) return "?";
    final long number = value.toLongValue();
    return labels.getOrDefault(number, Long.toUnsignedString(number));
  }

  @Override
  public void paintDynamic(Graphics g, CircuitState state) {
    final var copy = g.create();
    try {
      final String text = textFor(state);
      final int x = bounds.getX(), y = bounds.getY();
      final int w = bounds.getWidth(), h = bounds.getHeight();
      copy.clipRect(x, y, w, h);
      copy.setColor(DrawAttr.appearanceColor(labelColor, true));
      copy.setFont(labelFont);
      var fm = copy.getFontMetrics();
      final int textWidth = fm.stringWidth(text);
      if (textWidth > Math.max(1, w - 4) || fm.getHeight() > h - 2) {
        final float scale = Math.min((float) Math.max(1, w - 4) / Math.max(1, textWidth),
            (float) (h - 2) / Math.max(1, fm.getHeight()));
        copy.setFont(labelFont.deriveFont(Math.max(1.0f, labelFont.getSize2D() * scale)));
        fm = copy.getFontMetrics();
      }
      copy.drawString(text, x + (w - fm.stringWidth(text)) / 2,
          y + (h - fm.getHeight()) / 2 + fm.getAscent());
    } finally {
      copy.dispose();
    }
  }

  @Override
  public Element toSvgElement(Document doc) {
    final var elt = super.toSvgElement(doc.createElement("visible-pin-text"));
    elt.setAttribute("mapping", mapping);
    return elt;
  }

  @Override
  public void parseSvgElement(Element elt) {
    super.parseSvgElement(elt);
    if (elt.hasAttribute("mapping")) updateValue(MAPPING, elt.getAttribute("mapping"));
    if (elt.hasAttribute("width")) {
      final int width = (int) Double.parseDouble(elt.getAttribute("width"));
      updateValue(WIDTH, Math.max(10, Math.min(1000, width)));
    }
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
