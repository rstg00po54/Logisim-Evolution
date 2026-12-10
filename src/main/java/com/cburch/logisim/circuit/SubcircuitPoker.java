/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.circuit;

import com.cburch.logisim.circuit.appear.DynamicElementWithPoker;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.std.memory.RegisterShape;
import com.cburch.logisim.gui.main.Canvas;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstancePoker;
import com.cburch.logisim.instance.InstanceState;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;

public class SubcircuitPoker extends InstancePoker {

  private static final Color MAGNIFYING_INTERIOR = new Color(200, 200, 255, 64);
  private static final Color MAGNIFYING_INTERIOR_DOWN = new Color(128, 128, 255, 192);

  private boolean mouseDown;
  private RegisterShape register;
  private int digitCaret;
  private boolean registerPress;

  private static com.cburch.logisim.circuit.appear.CircuitAppearance appearance(InstanceState state) {
    return ((SubcircuitFactory) state.getInstance().getFactory()).getSubcircuit().getAppearance();
  }

  private Location localPoint(InstanceState state, MouseEvent e) {
    final var app = appearance(state);
    final var anchor = app.getAnchorLocation();
    final var origin = state.getInstance().getLocation();
    return Location.create(e.getX() - origin.getX(), e.getY() - origin.getY(), false)
        .rotate(state.getAttributeValue(StdAttr.FACING), app.getFacing(), 0, 0)
        .translate(anchor.getX(), anchor.getY());
  }

  private boolean selectRegister(InstanceState state, MouseEvent e) {
    final var point = localPoint(state, e);
    for (final var shape : appearance(state).getObjectsFromTop()) {
      if (shape instanceof RegisterShape candidate && candidate.getValueBounds().contains(point)) {
        register = candidate;
        digitCaret = candidate.digitAt(point.getX());
        registerPress = true;
        mouseDown = false;
        return true;
      }
    }
    register = null;
    registerPress = false;
    return false;
  }

  @Override
  public void keyTyped(InstanceState state, KeyEvent e) {
    if (register == null || e.isControlDown() || e.isAltDown() || e.isMetaDown()) return;
    final int value = Character.digit(e.getKeyChar(), 16);
    if (value < 0) return;
    final var project = state.getProject();
    final var parent = project.getCircuitState();
    final var component = state.getInstance().getComponent();
    if (parent == null || !parent.getCircuit().contains(component)) return;
    final var child = ((SubcircuitFactory) component.getFactory()).getSubstate(parent, component);
    if (register.editDigit(child, digitCaret, value)) {
      digitCaret = (digitCaret + 1) % register.digitCount();
      project.getSimulator().nudge();
      e.consume();
    }
  }

  @Override
  public void keyPressed(InstanceState state, KeyEvent e) {
    if (register == null) return;
    switch (e.getKeyCode()) {
      case KeyEvent.VK_LEFT -> digitCaret = Math.max(0, digitCaret - 1);
      case KeyEvent.VK_RIGHT -> digitCaret = Math.min(register.digitCount() - 1, digitCaret + 1);
      case KeyEvent.VK_HOME -> digitCaret = 0;
      case KeyEvent.VK_END -> digitCaret = register.digitCount() - 1;
      case KeyEvent.VK_ENTER, KeyEvent.VK_ESCAPE -> register = null;
      default -> { return; }
    }
    e.consume();
  }

  @Override
  public void stopEditing(InstanceState state) {
    register = null;
    registerPress = false;
    mouseDown = false;
  }

  @Override
  public Bounds getBounds(InstancePainter painter) {
    if (register != null) {
      final var app = ((SubcircuitFactory) painter.getInstance().getFactory())
          .getSubcircuit().getAppearance();
      final var anchor = app.getAnchorLocation();
      final var origin = painter.getInstance().getLocation();
      return register.getValueBounds().translate(-anchor.getX(), -anchor.getY())
          .rotate(app.getFacing(), painter.getAttributeValue(StdAttr.FACING), 0, 0)
          .translate(origin.getX(), origin.getY());
    }
    final var bds = painter.getInstance().getBounds();
    int cx = bds.getX() + bds.getWidth() / 2;
    int cy = bds.getY() + bds.getHeight() / 2;
    return Bounds.create(cx - 5, cy - 5, 15, 15);
  }

  private boolean isWithin(InstanceState state, MouseEvent e) {
    final var bds = state.getInstance().getBounds();
    int cx = bds.getX() + bds.getWidth() / 2;
    int cy = bds.getY() + bds.getHeight() / 2;
    int dx = e.getX() - cx;
    int dy = e.getY() - cy;
    return dx * dx + dy * dy <= 60;
  }

  @Override
  public void mousePressed(InstanceState state, MouseEvent e) {
    if (selectRegister(state, e)) return;
    for (final var c :
        ((SubcircuitFactory) state.getInstance().getFactory())
            .getSubcircuit()
            .getAppearance()
            .getObjectsFromTop()) {
      if (c instanceof DynamicElementWithPoker dynEl)
        dynEl.mousePressed(state, e);
    }
    if (isWithin(state, e)) {
      mouseDown = true;
      state.getInstance().fireInvalidated();
    }
  }

  @Override
  public void mouseReleased(InstanceState state, MouseEvent e) {
    if (registerPress) {
      registerPress = false;
      return;
    }
    for (final var c :
        ((SubcircuitFactory) state.getInstance().getFactory())
            .getSubcircuit()
            .getAppearance()
            .getObjectsFromTop()) {
      if (c instanceof DynamicElementWithPoker dynEl)
        dynEl.mouseReleased(state, e);
    }
    if (mouseDown) {
      mouseDown = false;
      Object sub = state.getData();
      if (e.getClickCount() == 2 && isWithin(state, e) && sub instanceof CircuitState) {
        state.getProject().setCircuitState((CircuitState) sub);
      } else {
        state.getInstance().fireInvalidated();
      }
    }
  }

  @Override
  public void paint(InstancePainter painter) {
    if (register != null) {
      final var app = ((SubcircuitFactory) painter.getInstance().getFactory())
          .getSubcircuit().getAppearance();
      final var anchor = app.getAnchorLocation();
      final var origin = painter.getInstance().getLocation();
      final var copy = (Graphics2D) painter.getGraphics().create();
      try {
        copy.translate(origin.getX(), origin.getY());
        copy.rotate(app.getFacing().toRadians()
            - painter.getAttributeValue(StdAttr.FACING).toRadians());
        copy.translate(-anchor.getX(), -anchor.getY());
        register.getValueBounds();
        register.paintDigitCaret(copy, digitCaret);
      } finally {
        copy.dispose();
      }
      return;
    }
    if (painter.getDestination() instanceof Canvas && painter.getData() instanceof CircuitState) {
      final var bds = painter.getInstance().getBounds();
      final var cx = bds.getX() + bds.getWidth() / 2;
      final var cy = bds.getY() + bds.getHeight() / 2;

      final var tx = cx + 7;
      final var ty = cy + 7;
      int[] xp = {tx - 2, cx + 13, cx + 15, tx + 2};
      int[] yp = {ty + 2, cy + 15, cy + 13, ty - 2};
      final var g = painter.getGraphics();
      if (mouseDown) {
        g.setColor(MAGNIFYING_INTERIOR_DOWN);
      } else {
        g.setColor(MAGNIFYING_INTERIOR);
      }
      g.fillOval(cx - 9, cy - 9, 18, 18);
      g.setColor(Color.GRAY);
      g.drawOval(cx - 9, cy - 9, 18, 18);
      g.fillPolygon(xp, yp, xp.length);
    }
  }
}
