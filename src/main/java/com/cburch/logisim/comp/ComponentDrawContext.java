/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.comp;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.circuit.WireSet;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.util.GraphicsUtil;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Rectangle;

public class ComponentDrawContext {
  private static final int PIN_OFFS = 2;
  private static final int PIN_RAD = 4;

  private final java.awt.Component dest;
  private final Circuit circuit;
  private final CircuitState circuitState;
  private final Graphics base;
  private Graphics g;
  private boolean showState;
  private boolean showColor;
  private final boolean printView;
  private WireSet highlightedWires;
  private final InstancePainter instancePainter;
  private Rectangle screenCull;
  private int drawnComponents, totalComponents, drawnWires, totalWires;
  private long wirePaintNanos, componentPaintNanos;
  private boolean measureRendering;
  private Component slowestComponent;
  private long slowestComponentNanos, slowestBoundsNanos, slowestDrawNanos;

  public ComponentDrawContext(
      java.awt.Component dest,
      Circuit circuit,
      CircuitState circuitState,
      Graphics base,
      Graphics g) {
    this(dest, circuit, circuitState, base, g, false);
  }

  public ComponentDrawContext(
      java.awt.Component dest,
      Circuit circuit,
      CircuitState circuitState,
      Graphics base,
      Graphics g,
      boolean printView) {
    this.dest = dest;
    this.circuit = circuit;
    this.circuitState = circuitState;
    this.base = base;
    this.g = g;
    this.showState = true;
    this.showColor = true;
    this.printView = printView;
    this.highlightedWires = WireSet.EMPTY;
    this.instancePainter = new InstancePainter(this, null);
  }

  //
  // helper methods
  //
  public void drawBounds(Component comp) {
    GraphicsUtil.switchToWidth(g, 1);
    final var bds = comp.getBounds();
    g.drawRect(bds.getX(), bds.getY(), bds.getWidth(), bds.getHeight());
    GraphicsUtil.switchToWidth(g, 1);
  }

  public void drawClock(Component comp, int i, Direction dir) {
    GraphicsUtil.switchToWidth(g, 1);

    final var e = comp.getEnd(i);
    final var pt = e.getLocation();
    final var x = pt.getX();
    final var y = pt.getY();
    final var CLK_SZ = 4;
    final var CLK_SZD = CLK_SZ - 1;
    if (dir == Direction.NORTH) {
      g.drawLine(x - CLK_SZD, y - 1, x, y - CLK_SZ);
      g.drawLine(x + CLK_SZD, y - 1, x, y - CLK_SZ);
    } else if (dir == Direction.SOUTH) {
      g.drawLine(x - CLK_SZD, y + 1, x, y + CLK_SZ);
      g.drawLine(x + CLK_SZD, y + 1, x, y + CLK_SZ);
    } else if (dir == Direction.EAST) {
      g.drawLine(x + 1, y - CLK_SZD, x + CLK_SZ, y);
      g.drawLine(x + 1, y + CLK_SZD, x + CLK_SZ, y);
    } else if (dir == Direction.WEST) {
      g.drawLine(x - 1, y - CLK_SZD, x - CLK_SZ, y);
      g.drawLine(x - 1, y + CLK_SZD, x - CLK_SZ, y);
    }

    GraphicsUtil.switchToWidth(g, 1);
  }

  public void drawClockSymbol(Component comp, int xpos, int ypos) {
    GraphicsUtil.switchToWidth(g, 1);
    int[] xcoords = {xpos + 1, xpos + 8, xpos + 1};
    int[] ycoords = {ypos - 4, ypos, ypos + 4};
    g.drawPolyline(xcoords, ycoords, 3);
    GraphicsUtil.switchToWidth(g, 1);
  }

  public void drawDongle(int x, int y) {
    GraphicsUtil.switchToWidth(g, 1);
    g.drawOval(x - 4, y - 4, 9, 9);
  }

  public void drawHandle(int x, int y) {
    final var oldColor = g.getColor();
    GraphicsUtil.switchToWidth(g, 1);
    // Compact, dark handles keep selection affordances visible without overpowering the circuit.
    g.setColor(new Color(0x182333));
    g.fillRect(x - 1, y - 1, 3, 3);
    g.setColor(new Color(0x4B91D8));
    g.drawRect(x - 1, y - 1, 2, 2);
    g.setColor(oldColor);
  }

  public void drawHandle(Location loc) {
    drawHandle(loc.getX(), loc.getY());
  }

  public void drawHandles(Component comp) {
    final var b = comp.getBounds(g);
    final var left = b.getX();
    final var right = left + b.getWidth();
    final var top = b.getY();
    final var bot = top + b.getHeight();
    drawHandle(right, top);
    drawHandle(left, bot);
    drawHandle(right, bot);
    drawHandle(left, top);
  }


  private Color digitalPinColor(com.cburch.logisim.data.Location pt) {
    final var value = getCircuitState().getValue(pt);
    return !value.isFullyDefined() && !value.isErrorValue()
        ? com.cburch.logisim.data.Value.multiColor : value.getColor();
  }

  protected void drawPinMarker(int x, int y) {
    final String appearance = AppPreferences.PinAppearance.get();
    final double diameter;
    final double cap;
    switch (appearance) {
      case AppPreferences.PIN_APPEAR_DOT_MEDIUM -> {
        diameter = 4.5;
        cap = 6.5;
      }
      case AppPreferences.PIN_APPEAR_DOT_BIG -> {
        diameter = 5.5;
        cap = 7.0;
      }
      case AppPreferences.PIN_APPEAR_DOT_BIGGER -> {
        diameter = 6.5;
        cap = 8.0;
      }
      default -> {
        diameter = 4.0;
        cap = 6.0;
      }
    }
    GraphicsUtil.fillConnectionDot(g, x, y, diameter, cap);
  }

  public void drawPin(Component comp, int i) {
    final var e = comp.getEnd(i);
    final var pt = e.getLocation();
    final var curColor = g.getColor();
    g.setColor(getShowState()
            ? digitalPinColor(pt)
            : new Color(AppPreferences.COMPONENT_COLOR.get()));
    if (com.cburch.logisim.circuit.Circuit.isAnalogPort(comp, i)) g.setColor(com.cburch.logisim.circuit.Circuit.analogWireColor());
    drawPinMarker(pt.getX(), pt.getY());
    g.setColor(curColor);
  }

  public void drawPin(Component comp, int i, String label, Direction dir) {
    final var curColor = g.getColor();
    if (i < 0 || i >= comp.getEnds().size()) return;
    final var e = comp.getEnd(i);
    final var pt = e.getLocation();
    int x = pt.getX();
    int y = pt.getY();
    if (getShowState()) {
      g.setColor(digitalPinColor(pt));
    } else {
      g.setColor(Color.BLACK);
    }
    if (com.cburch.logisim.circuit.Circuit.isAnalogPort(comp, i)) g.setColor(com.cburch.logisim.circuit.Circuit.analogWireColor());
    drawPinMarker(x, y);
    g.setColor(curColor);
    // Port labels use canvas units, independently of the application's UI font size.
    final var oldFont = g.getFont();
    try {
      g.setFont(oldFont.deriveFont(6.0f));
      if (dir == Direction.EAST) {
        GraphicsUtil.drawText(g, label, x + 3, y, GraphicsUtil.H_LEFT, GraphicsUtil.V_CENTER);
      } else if (dir == Direction.WEST) {
        GraphicsUtil.drawText(g, label, x - 3, y, GraphicsUtil.H_RIGHT, GraphicsUtil.V_CENTER);
      } else if (dir == Direction.SOUTH) {
        GraphicsUtil.drawText(g, label, x, y - 3, GraphicsUtil.H_CENTER, GraphicsUtil.V_BASELINE);
      } else if (dir == Direction.NORTH) {
        GraphicsUtil.drawText(g, label, x, y + 3, GraphicsUtil.H_CENTER, GraphicsUtil.V_TOP);
      }
    } finally {
      g.setFont(oldFont);
    }
  }

  public void drawPins(Component comp) {
    final var curColor = g.getColor();
    int portIndex = 0;
    for (final var e : comp.getEnds()) {
      final var pt = e.getLocation();
      if (getShowState()) {
        g.setColor(digitalPinColor(pt));
      } else {
        g.setColor(Color.BLACK);
      }
      if (com.cburch.logisim.circuit.Circuit.isAnalogPort(comp, portIndex++)) g.setColor(com.cburch.logisim.circuit.Circuit.analogWireColor());
      drawPinMarker(pt.getX(), pt.getY());
    }
    g.setColor(curColor);
  }

  public void drawRectangle(Component comp) {
    drawRectangle(comp, "");
  }

  public void drawRectangle(Component comp, String label) {
    final var bds = comp.getBounds(g);
    drawRectangle(bds.getX(), bds.getY(), bds.getWidth(), bds.getHeight(), label);
  }

  public void drawRectangle(ComponentFactory source, int x, int y, AttributeSet attrs, String label) {
    final var bds = source.getOffsetBounds(attrs);
    drawRectangle(source, x + bds.getX(), y + bds.getY(), bds.getWidth(), bds.getHeight(), label);
  }

  public void drawRectangle(ComponentFactory source, int x, int y, int width, int height, String label) {
    GraphicsUtil.switchToWidth(g, 1);
    g.drawRect(x + 1, y + 1, width - 1, height - 1);
    if (label != null && !label.equals("")) {
      final var fm = base.getFontMetrics(g.getFont());
      final var lwid = fm.stringWidth(label);
      if (height > 20) { // centered at top edge
        g.drawString(label, x + (width - lwid) / 2, y + 2 + fm.getAscent());
      } else { // centered overall
        g.drawString(label, x + (width - lwid) / 2, y + (height + fm.getAscent()) / 2 - 1);
      }
    }
  }

  public void drawRectangle(int x, int y, int width, int height, String label) {
    GraphicsUtil.switchToWidth(g, 1);
    g.drawRect(x, y, width, height);
    if (label != null && !label.equals("")) {
      final var fm = base.getFontMetrics(g.getFont());
      final var lwid = fm.stringWidth(label);
      if (height > 20) { // centered at top edge
        g.drawString(label, x + (width - lwid) / 2, y + 2 + fm.getAscent());
      } else { // centered overall
        g.drawString(label, x + (width - lwid) / 2, y + (height + fm.getAscent()) / 2 - 1);
      }
    }
  }

  public Circuit getCircuit() {
    return circuit;
  }

  public CircuitState getCircuitState() {
    return circuitState;
  }

  public void configureScreenRendering(Rectangle clip, boolean measure) {
    screenCull = clip == null ? null : new Rectangle(clip);
    measureRendering = measure;
  }

  public Rectangle getScreenCull() { return screenCull; }
  public boolean measuresRendering() { return measureRendering; }

  public void recordComponents(int drawn, int total, long nanos) {
    drawnComponents = drawn;
    totalComponents = total;
    componentPaintNanos = nanos;
  }

  public void recordWires(int drawn, int total, long nanos) {
    drawnWires = drawn;
    totalWires = total;
    wirePaintNanos = nanos;
  }

  public void recordComponentSample(Component component, long boundsNanos, long drawNanos) {
    final long total = boundsNanos + drawNanos;
    if (total > slowestComponentNanos) {
      slowestComponent = component;
      slowestComponentNanos = total;
      slowestBoundsNanos = boundsNanos;
      slowestDrawNanos = drawNanos;
    }
  }

  public String getSlowestComponentDescription() {
    if (slowestComponent == null) return "-";
    return slowestComponent.getFactory().getName() + "@" + slowestComponent.getLocation();
  }
  public long getSlowestComponentNanos() { return slowestComponentNanos; }
  public long getSlowestBoundsNanos() { return slowestBoundsNanos; }
  public long getSlowestDrawNanos() { return slowestDrawNanos; }

  public int getDrawnComponents() { return drawnComponents; }
  public int getTotalComponents() { return totalComponents; }
  public int getDrawnWires() { return drawnWires; }
  public int getTotalWires() { return totalWires; }
  public long getWirePaintNanos() { return wirePaintNanos; }
  public long getComponentPaintNanos() { return componentPaintNanos; }

  public java.awt.Component getDestination() {
    return dest;
  }

  public Object getGateShape() {
    return AppPreferences.GATE_SHAPE.get();
  }

  public Graphics getGraphics() {
    return g;
  }

  public WireSet getHighlightedWires() {
    return highlightedWires;
  }

  public InstancePainter getInstancePainter() {
    return instancePainter;
  }

  public boolean getShowState() {
    return !printView && showState;
  }

  public boolean isPrintView() {
    return printView;
  }

  public void setGraphics(Graphics g) {
    this.g = g;
  }

  public void setHighlightedWires(WireSet value) {
    this.highlightedWires = value == null ? WireSet.EMPTY : value;
  }

  public void setShowColor(boolean value) {
    showColor = value;
  }

  public void setShowState(boolean value) {
    showState = value;
  }

  public boolean shouldDrawColor() {
    return !printView && showColor;
  }

  public void drawRoundBounds(Component comp, Bounds bds, Color color) {
    GraphicsUtil.switchToWidth(g, 1);
    if (color != null && !color.equals(Color.WHITE)) {
      g.setColor(color);
      g.fillRoundRect(bds.getX(), bds.getY(), bds.getWidth(), bds.getHeight(), 10, 10);
    }
    g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
    g.drawRoundRect(bds.getX(), bds.getY(), bds.getWidth(), bds.getHeight(), 10, 10);
    GraphicsUtil.switchToWidth(g, 1);
  }

  public void drawRoundBounds(Component comp, Color color) {
    drawRoundBounds(comp, comp.getBounds(), color);
  }
}
