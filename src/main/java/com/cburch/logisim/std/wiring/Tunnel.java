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

import com.cburch.logisim.comp.TextField;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.InstanceFactory;
import com.cburch.logisim.instance.InstanceLogger;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.tools.key.BitWidthConfigurator;
import com.cburch.logisim.util.GraphicsUtil;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;

public class Tunnel extends InstanceFactory {
  /**
   * Unique identifier of the tool, used as reference in project files.
   * Do NOT change as it will prevent project files from loading.
   *
   * Identifier value must MUST be unique string among all tools.
   */
  public static final String _ID = "Tunnel";

  public static final Tunnel FACTORY = new Tunnel();

  public static class TunnelLogger extends InstanceLogger {
    @Override
    public String getLogName(InstanceState state, Object option) {
      final var label = state.getAttributeValue(StdAttr.LABEL);
      if (label == null || label.isEmpty()) {
        return "Tunnel" + state.getInstance().getLocation();
      }
      return label;
    }

    @Override
    public BitWidth getBitWidth(InstanceState state, Object option) {
      return state.getAttributeValue(StdAttr.WIDTH);
    }

    @Override
    public Value getLogValue(InstanceState state, Object option) {
      return state.getPortValue(0);
    }
  }

  static final int MARGIN = 1;
  static final int ARROW_MARGIN = 4;
  static final int ARROW_DEPTH = 4;
  static final int ARROW_MIN_WIDTH = 16;
  static final int ARROW_MAX_WIDTH = 20;

  public Tunnel() {
    super(_ID, S.getter("tunnelComponent"));
    setIconName("tunnel.gif");
    setFacingAttribute(StdAttr.FACING);
    setKeyConfigurator(new BitWidthConfigurator(StdAttr.WIDTH));
    setInstanceLogger(TunnelLogger.class);
  }

  private Bounds computeBounds(
      TunnelAttributes attrs, int textWidth, int textHeight, Graphics g, String label, boolean dark) {
    int x = attrs.getLabelX();
    int y = attrs.getLabelY();
    int halign = attrs.getLabelHAlign();
    int valign = attrs.getLabelVAlign();

    int bw = Math.max(4, textWidth);
    int bh = Math.max(4, textHeight);
    int bx;
    int by;
    bx = switch (halign) {
      case TextField.H_LEFT -> x;
      case TextField.H_RIGHT -> x - bw;
      default -> x - (bw / 2);
    };
    by = switch (valign) {
      case TextField.V_TOP -> y;
      case TextField.V_BOTTOM -> y - bh;
      default -> y - (bh / 2);
    };

    if (g != null) {
      final int l = bx - MARGIN, r = bx + bw + MARGIN;
      final int t = by - MARGIN, b = by + bh + MARGIN;
      final var dir = attrs.getFacing();
      final var tag = new java.awt.Polygon();
      tag.addPoint(l, t);
      if (dir == Direction.NORTH) tag.addPoint(0, 0);
      tag.addPoint(r, t);
      if (dir == Direction.EAST) tag.addPoint(0, 0);
      tag.addPoint(r, b);
      if (dir == Direction.SOUTH) tag.addPoint(0, 0);
      tag.addPoint(l, b);
      if (dir == Direction.WEST) tag.addPoint(0, 0);
      if (dark) {
        g.setColor(new Color(0x18212E));
        g.fillPolygon(tag);
        g.setColor(new Color(0xB69AFC));
      }
      GraphicsUtil.switchToWidth(g, 1);
      g.drawPolygon(tag);
      if (dark) g.setColor(new Color(0xEDF3FC));
      GraphicsUtil.drawVisualCenteredText(g, label, bx + bw / 2.0, by + bh / 2.0);
    }

    return Bounds.create(bx, by, bw, bh).expand(MARGIN)
        .add(Bounds.create(-2, -2, 4, 4));
  }

  //
  // private methods
  //
  private void configureLabel(Instance instance) {
    TunnelAttributes attrs = (TunnelAttributes) instance.getAttributeSet();
    Location loc = instance.getLocation();
    instance.setTextField(
        StdAttr.LABEL,
        StdAttr.LABEL_FONT,
        loc.getX() + attrs.getLabelX(),
        loc.getY() + attrs.getLabelY(),
        attrs.getLabelHAlign(),
        attrs.getLabelVAlign());
  }

  //
  // methods for instances
  //
  @Override
  protected void configureNewInstance(Instance instance) {
    instance.addAttributeListener();
    instance.setPorts(new Port[] {new Port(0, 0, Port.INOUT, StdAttr.WIDTH)});
    configureLabel(instance);
  }

  @Override
  public AttributeSet createAttributeSet() {
    return new TunnelAttributes();
  }

  // Render the normal default label more compactly without overriding a
  // deliberately customized font stored in an existing project.
  private static Font displayFont(TunnelAttributes attrs) {
    final var font = attrs.getFont();
    return font.equals(StdAttr.DEFAULT_LABEL_FONT) ? font.deriveFont(8.0f) : font;
  }

  @Override
  public Bounds getOffsetBounds(AttributeSet attrsBase) {
    TunnelAttributes attrs = (TunnelAttributes) attrsBase;
    Bounds bds = attrs.getOffsetBounds();
    if (bds == null) {
      int ht = displayFont(attrs).getSize();
      int wd = ht * attrs.getLabel().length() / 2;
      bds = computeBounds(attrs, wd, ht, null, "", false);
      attrs.setOffsetBounds(bds);
    }
    return bds;
  }

  @Override
  public boolean isHDLSupportedComponent(AttributeSet attrs) {
    return true;
  }

  @Override
  protected void instanceAttributeChanged(Instance instance, Attribute<?> attr) {
    if (attr == StdAttr.FACING) {
      configureLabel(instance);
      instance.recomputeBounds();
    } else if (attr == StdAttr.LABEL || attr == StdAttr.LABEL_FONT) {
      instance.recomputeBounds();
    }
  }

  //
  // graphics methods
  //
  @Override
  public void paintGhost(InstancePainter painter) {
    final var attrs = (TunnelAttributes) painter.getAttributeSet();
    paintTag(painter, attrs, false);
  }

  private void paintTag(InstancePainter painter, TunnelAttributes attrs, boolean dark) {
    final var label = attrs.getLabel();
    final var g = painter.getGraphics().create();
    try {
      g.setFont(displayFont(attrs));
      final FontMetrics fm = g.getFontMetrics();
      final Bounds bds = computeBounds(attrs, fm.stringWidth(label),
          fm.getAscent() + fm.getDescent(), g, label, dark);
      if (attrs.setOffsetBounds(bds)) {
        final Instance instance = painter.getInstance();
        if (instance != null) instance.recomputeBounds();
      }
    } finally {
      g.dispose();
    }
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    Location loc = painter.getLocation();
    int x = loc.getX();
    int y = loc.getY();
    Graphics g = painter.getGraphics();
    g.translate(x, y);
    g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
    paintTag(painter, (TunnelAttributes) painter.getAttributeSet(),
        painter.shouldDrawColor() && AppPreferences.isDarkTheme(AppPreferences.LookAndFeel.get()));
    g.translate(-x, -y);
    painter.drawPorts();
  }

  @Override
  public void propagate(InstanceState state) {
    // nothing to do - handled by circuit
  }
}
