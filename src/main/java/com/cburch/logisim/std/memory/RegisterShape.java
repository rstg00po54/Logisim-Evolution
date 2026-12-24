/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.std.memory;

import static com.cburch.logisim.std.Strings.S;

import com.cburch.draw.shapes.DrawAttr;
import com.cburch.draw.shapes.SvgCreator;
import com.cburch.draw.shapes.SvgReader;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.circuit.SubcircuitFactory;
import com.cburch.logisim.circuit.appear.DynamicElement;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.std.base.Text;
import com.cburch.logisim.util.GraphicsUtil;
import com.cburch.logisim.util.LocaleManager;
import com.cburch.logisim.util.StringGetter;
import com.cburch.logisim.util.StringUtil;
import com.cburch.logisim.util.UnmodifiableList;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.font.FontRenderContext;
import java.util.List;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

public class RegisterShape extends DynamicElement {
  static final Font DEFAULT_FONT = new Font("monospaced", Font.PLAIN, 10);
  private static final FontRenderContext MEASURE = new FontRenderContext(null, true, true);

  private static final Attribute<String> SOURCE = Attributes.forString(
      "sourceRegister", new StringGetter() {
        @Override public String toString() {
          return chinese() ? "来源寄存器" : "Source register";
        }
      });
  private static final Attribute<String> DISPLAY_LABEL = Attributes.forString(
      "registerDisplayLabel", new StringGetter() {
        @Override public String toString() {
          return chinese() ? "显示名称" : "Display name";
        }
      });

  private Font valueFont = DEFAULT_FONT;
  private String displayLabel = "";

  public RegisterShape(int x, int y, DynamicElement.Path p) {
    super(p, Bounds.create(x, y, 1, 1));
    labelLoc = LABEL_TOP;
    labelColor = Color.BLACK;
    calculateBounds();
  }

  private static boolean chinese() {
    return "zh".equals(LocaleManager.getLocale().getLanguage());
  }

  private String sourceLabel() {
    final var name = path.leafGetAttributeValue(StdAttr.LABEL);
    return name == null ? "" : name;
  }

  private String sourceDescription() {
    // Keep the serialized path unchanged: these names are display-only.
    final var description = new StringBuilder();
    for (final var component : path.elt) {
      final var label = component.getAttributeSet().getValue(StdAttr.LABEL);
      if (!description.isEmpty()) description.append(" / ");
      if (label != null && !label.isBlank()) description.append(label);
      else description.append(component.getFactory().getName()).append(component.getLocation());
    }
    return description.toString();
  }

  private String editorLabel() {
    final var name = displayLabel.isBlank() ? sourceLabel() : displayLabel;
    return name.isBlank() ? "REG" : name;
  }

  @Override
  public String getDisplayNameAndLabel() {
    return getDisplayName() + " — " + sourceDescription();
  }

  void calculateBounds() {
    final var widthVal = path.leaf().getAttributeSet().getValue(StdAttr.WIDTH);
    int width = (widthVal == null ? 8 : widthVal.getWidth());
    // Reserve enough room for every hexadecimal digit, with padding.
    // Quantize dimensions so equal-width displays line up on the grid.
    double digitWidth = 0;
    for (final char ch : "0123456789abcdefABCDEF?".toCharArray()) {
      digitWidth = Math.max(digitWidth,
          valueFont.getStringBounds(String.valueOf(ch), MEASURE).getWidth());
    }
    final int digits = Math.max(1, (width + 3) / 4);
    final int w = Math.max(10, (int) Math.ceil((digitWidth * digits + 4) / 5.0) * 5);
    // The appearance editor uses a ten-unit electrical grid.
    bounds = Bounds.create(bounds.getX(), bounds.getY(), w, 10);
  }

  @Override
  public List<Attribute<?>> getAttributes() {
    return UnmodifiableList.create(
        new Attribute<?>[] {SOURCE, DISPLAY_LABEL, Text.ATTR_FONT, ATTR_LABEL,
            StdAttr.LABEL_FONT, StdAttr.LABEL_COLOR});
  }

  @Override
  @SuppressWarnings("unchecked")
  public <V> V getValue(Attribute<V> attr) {
    if (attr == SOURCE) return (V) sourceDescription();
    if (attr == DISPLAY_LABEL) return (V) displayLabel;
    if (attr == Text.ATTR_FONT) return (V) valueFont;
    return super.getValue(attr);
  }

  @Override
  public void updateValue(Attribute<?> attr, Object value) {
    if (attr == DISPLAY_LABEL) {
      displayLabel = value == null ? "" : (String) value;
    } else if (attr == Text.ATTR_FONT) {
      valueFont = (Font) value;
      calculateBounds();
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

  private void drawRegisterLabel(Graphics g, boolean editor) {
    final var name = displayLabel.isBlank() ? sourceLabel() : displayLabel;
    final var text = editor ? editorLabel() : name;
    if (text.isBlank() || (!editor && labelLoc == LABEL_NONE)) return;
    final var position = editor && labelLoc == LABEL_NONE ? LABEL_TOP : labelLoc;
    int x = bounds.getCenterX();
    int y = bounds.getCenterY();
    int ha = GraphicsUtil.H_CENTER;
    int va = GraphicsUtil.V_CENTER_OVERALL;
    if (position == LABEL_TOP) {
      y = bounds.getY() - 2;
      va = GraphicsUtil.V_BOTTOM;
    } else if (position == LABEL_BOTTOM) {
      y = bounds.getY() + bounds.getHeight() + 2;
      va = GraphicsUtil.V_TOP;
    } else if (position == LABEL_LEFT) {
      x = bounds.getX() - 2;
      ha = GraphicsUtil.H_RIGHT;
    } else if (position == LABEL_RIGHT) {
      x = bounds.getX() + bounds.getWidth() + 2;
      ha = GraphicsUtil.H_LEFT;
    }
    g.setColor(DrawAttr.appearanceColor(labelColor, true));
    GraphicsUtil.drawText(g, labelFont, text, x, y, ha, va);
  }

  private BitWidth registerWidth() {
    final var width = path.leafGetAttributeValue(StdAttr.WIDTH);
    return width == null ? BitWidth.create(8) : width;
  }

  public int digitCount() {
    return Math.max(1, (registerWidth().getWidth() + 3) / 4);
  }

  public Bounds getValueBounds() {
    calculateBounds();
    return bounds;
  }

  private Font fittedFont() {
    final double glyphHeight = valueFont.createGlyphVector(MEASURE,
        "0123456789abcdefABCDEF?").getVisualBounds().getHeight();
    final double scale = Math.min(1.0, (bounds.getHeight() - 2.0)
        / Math.max(1.0, glyphHeight));
    return valueFont.deriveFont((float) (valueFont.getSize2D() * scale));
  }

  private double digitAdvance() {
    return Math.max(1.0, fittedFont().getStringBounds("0", MEASURE).getWidth());
  }

  private double digitLeft() {
    return bounds.getX() + bounds.getWidth() / 2.0 - digitCount() * digitAdvance() / 2.0;
  }

  public int digitAt(int x) {
    return Math.max(0, Math.min(digitCount() - 1,
        (int) Math.floor((x - digitLeft()) / digitAdvance())));
  }

  public void paintDigitCaret(Graphics2D g, int digit) {
    final double step = digitAdvance();
    final double x = digitLeft() + digit * step;
    final double y = bounds.getY() + bounds.getHeight() - 1;
    g.setColor(new Color(0x5296b8));
    final var tx = g.getTransform();
    final double scale = Math.hypot(tx.getScaleX(), tx.getShearY());
    g.setStroke(new BasicStroke((float) (scale > 0 ? Math.min(1.0, 1.5 / scale) : 1.0)));
    g.draw(new java.awt.geom.Line2D.Double(x, y, x + step, y));
  }

  /** Edit only the selected placed instance's simulation data. */
  public boolean editDigit(CircuitState state, int digit, int value) {
    for (int i = 0; i < path.elt.length - 1; i++) {
      if (state == null || !state.getCircuit().contains(path.elt[i])
          || !(path.elt[i].getFactory() instanceof SubcircuitFactory factory)) return false;
      state = factory.getSubstate(state, path.elt[i]);
    }
    if (state == null || !state.getCircuit().contains(path.leaf())
        || digit < 0 || digit >= digitCount() || value < 0 || value > 15) return false;
    final var width = registerWidth();
    final int shift = 4 * (digitCount() - 1 - digit);
    if (shift >= 64) return false;
    var data = (RegisterData) state.getData(path.leaf());
    if (data == null) {
      data = new RegisterData(width);
      state.setData(path.leaf(), data);
    }
    final long old = data.value.isFullyDefined() ? data.value.toLongValue() : 0;
    final long next = ((old & ~(15L << shift)) | ((long) value << shift)) & width.getMask();
    data.value = Value.createKnown(width, next);
    state.markComponentAsDirty(path.leaf());
    return true;
  }

  @Override
  public void paintDynamic(Graphics g, CircuitState state) {
    calculateBounds();
    final var copy = g.create();
    try {
      final int x = bounds.getX(), y = bounds.getY();
      final int w = bounds.getWidth(), h = bounds.getHeight();
      final var widthVal = path.leafGetAttributeValue(StdAttr.WIDTH);
      final int width = widthVal == null ? 8 : widthVal.getWidth();
      final var data = state == null ? null : (RegisterData) getData(state);
      final String text = data != null && !data.value.isFullyDefined()
          ? "?".repeat((width + 3) / 4)
          : StringUtil.toHexString(width, data == null ? 0 : data.value.toLongValue());
      if (copy instanceof Graphics2D g2) {
        g2.setStroke(new BasicStroke(0.5f));
      } else {
        GraphicsUtil.switchToWidth(copy, 1);
      }
      final var outline = DrawAttr.appearanceColor(Color.BLACK, false);
      if (outline.getRGB() == AppPreferences.DARK_COMPONENT_COLOR) {
        copy.setColor(AppPreferences.DARK_BODY_FILL);
        copy.fillRect(x, y, w, h);
      }
      copy.setColor(outline);
      copy.drawRect(x, y, w, h);
      copy.setColor(DrawAttr.appearanceColor(Color.BLACK, true));
      // Fit the visible glyphs to the compact cell without changing the
      // saved font preference or letting the text touch the border.
      copy.setFont(fittedFont());
      GraphicsUtil.drawVisualCenteredText(copy, text, x + w / 2.0, y + h / 2.0);
      drawRegisterLabel(copy, state == null);
    } finally {
      copy.dispose();
    }
  }

  @Override
  public Element toSvgElement(Document doc) {
    return toSvgElement(doc.createElement("visible-register"));
  }

  @Override
  public Element toSvgElement(Element ret) {
    ret = super.toSvgElement(ret);
    if (!valueFont.equals(DEFAULT_FONT)) SvgCreator.setFontAttribute(ret, valueFont, "value-");
    if (!displayLabel.isBlank()) ret.setAttribute("register-display-label", displayLabel);
    if (labelLoc == LABEL_NONE) ret.setAttribute("label", "none");
    return ret;
  }

  @Override
  public void parseSvgElement(Element elt) {
    super.parseSvgElement(elt);
    // Older symbols had no explicit display name; use the source label.
    displayLabel = elt.getAttribute("register-display-label");
    if (!elt.hasAttribute("label")) labelLoc = LABEL_TOP;
    if (!elt.hasAttribute("label-color")) labelColor = Color.BLACK;
    setValue(Text.ATTR_FONT, SvgReader.getFontAttribute(elt, "value-", "monospaced", 10));
  }

  @Override
  public String getDisplayName() {
    return S.get("registerComponent");
  }

  @Override
  public String toString() {
    return "Register:" + getBounds();
  }
}
