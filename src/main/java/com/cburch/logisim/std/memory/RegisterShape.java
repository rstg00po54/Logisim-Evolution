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
import com.cburch.logisim.circuit.appear.DynamicElement;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.std.base.Text;
import com.cburch.logisim.util.GraphicsUtil;
import com.cburch.logisim.util.LocaleManager;
import com.cburch.logisim.util.StringGetter;
import com.cburch.logisim.util.StringUtil;
import com.cburch.logisim.util.UnmodifiableList;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.util.List;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

public class RegisterShape extends DynamicElement {
  static final Font DEFAULT_FONT = new Font("monospaced", Font.PLAIN, 10);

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
    final var name = sourceLabel();
    return (name.isBlank() ? "" : name + " — ") + path.toSvgString();
  }

  private String editorLabel() {
    final var name = displayLabel.isBlank() ? sourceLabel() : displayLabel;
    final var location = path.leaf().getLocation();
    return name.isBlank() ? "REG " + location
        : name + " " + location;
  }

  @Override
  public String getDisplayNameAndLabel() {
    return getDisplayName() + " — " + sourceDescription();
  }

  void calculateBounds() {
    final var widthVal = path.leaf().getAttributeSet().getValue(StdAttr.WIDTH);
    int width = (widthVal == null ? 8 : widthVal.getWidth());
    final var zeros = StringUtil.toHexString(width, 0);
    int x = bounds.getX();
    int y = bounds.getY();
    bounds = StringUtil.estimateBounds(zeros, valueFont).translate(x, y);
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
    int va = GraphicsUtil.V_CENTER;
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
      GraphicsUtil.switchToWidth(copy, 1);
      copy.setColor(DrawAttr.appearanceColor(Color.BLACK, false));
      copy.drawRect(x, y, w, h);
      copy.setColor(DrawAttr.appearanceColor(Color.BLACK, true));
      copy.setFont(valueFont);
      GraphicsUtil.drawCenteredText(copy, text, bounds.getCenterX(), bounds.getCenterY());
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
