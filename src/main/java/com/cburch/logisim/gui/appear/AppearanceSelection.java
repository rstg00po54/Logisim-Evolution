/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.appear;

import com.cburch.draw.canvas.Selection;
import com.cburch.draw.model.CanvasObject;
import com.cburch.draw.canvas.Canvas;
import com.cburch.draw.shapes.Text;
import com.cburch.draw.shapes.Rectangle;
import com.cburch.draw.shapes.RoundRectangle;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.circuit.appear.AppearanceElement;
import com.cburch.logisim.circuit.appear.AppearancePort;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.std.wiring.PinTextShape;
import com.cburch.logisim.std.memory.RegisterShape;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Collections;

public class AppearanceSelection extends Selection {
  private final AppearanceCanvas canvas;

  public AppearanceSelection(AppearanceCanvas canvas) {
    this.canvas = canvas;
  }

  @Override
  public void setMovingDelta(int dx, int dy) {
    if (shouldSnap(getSelected())) {
      dx = Math.round(dx / 10.0f) * 10;
      dy = Math.round(dy / 10.0f) * 10;
    } else if (dx != 0 || dy != 0) {
      final var textDelta = snapTextDelta(canvas, getSelected(), dx, dy);
      if (textDelta != null) {
        super.setMovingDelta(textDelta.getX(), textDelta.getY());
        return;
      }
      final var artworkDelta = snapArtworkDelta(getSelected(), dx, dy);
      if (artworkDelta != null) {
        dx = artworkDelta.getX();
        dy = artworkDelta.getY();
      }
    }
    super.setMovingDelta(dx, dy);
  }

  @Override
  public void setMovingShapes(Collection<? extends CanvasObject> shapes, int dx, int dy) {
    if (shouldSnap(shapes)) {
      dx = Math.round(dx / 10.0f) * 10;
      dy = Math.round(dy / 10.0f) * 10;
    }
    // Move every directly bound dynamic label with its selected port.
    // The label itself remains independently selectable and movable.
    final var moving = new HashSet<CanvasObject>(shapes);
    final var pins = Collections.newSetFromMap(new IdentityHashMap<Instance, Boolean>());
    for (final var obj : shapes) {
      if (obj instanceof AppearancePort port && port.getPin() != null) {
        pins.add(port.getPin());
      }
    }
    final var model = canvas.getModel();
    if (!pins.isEmpty() && model != null) {
      for (final var obj : model.getObjectsFromBottom()) {
        if (obj instanceof PinTextShape text && text.getPath().elt.length == 1
            && pins.contains(text.getPath().leaf().getInstance())) {
          moving.add(text);
        }
      }
    }
    super.setMovingShapes(moving, dx, dy);
  }

  // Text positions are alignment anchors, independent of font metrics,
  // string length and left/center/right alignment. A shared delta preserves
  // group spacing; mixed selections keep their original movement rules.
  static Location snapTextDelta(Canvas canvas, Collection<? extends CanvasObject> shapes,
      int dx, int dy) {
    if (shapes.isEmpty()) return null;
    int x = Integer.MAX_VALUE;
    int y = Integer.MAX_VALUE;
    for (final var shape : shapes) {
      final Location anchor;
      if (shape instanceof Text text) anchor = text.getLocation();
      else if (shape instanceof PinTextShape text) anchor = text.getTextAnchor();
      else return null;
      x = Math.min(x, anchor.getX());
      y = Math.min(y, anchor.getY());
    }
    if (dx == 0 && dy == 0) return Location.create(0, 0, false);
    return Location.create(canvas.snapX(x + dx) - x, canvas.snapY(y + dy) - y, false);
  }

  // Use actual rectangle corners, excluding any stroke expansion.
  // A shared delta preserves spacing when several objects move together.
  static Location snapArtworkDelta(Collection<? extends CanvasObject> shapes, int dx, int dy) {
    int x = Integer.MAX_VALUE;
    int y = Integer.MAX_VALUE;
    for (final var shape : shapes) {
      if (shape instanceof AppearanceElement) return null;
      if (shape instanceof RegisterShape) {
        x = Math.min(x, shape.getBounds().getX());
        y = Math.min(y, shape.getBounds().getY());
      } else if (shape instanceof Rectangle rect) {
        x = Math.min(x, rect.getX());
        y = Math.min(y, rect.getY());
      } else if (shape instanceof RoundRectangle rect) {
        x = Math.min(x, rect.getX());
        y = Math.min(y, rect.getY());
      }
    }
    if (x == Integer.MAX_VALUE) return null;
    if (dx == 0 && dy == 0) return Location.create(0, 0, false);
    return Location.create(snapRegisterCoordinate(x + dx) - x,
        snapRegisterCoordinate(y + dy) - y, false);
  }

  // Register displays and rectangles share the five-unit artwork grid.
  static int snapRegisterCoordinate(int value) {
    return Canvas.snapHalfGrid(value);
  }

  private boolean shouldSnap(Collection<? extends CanvasObject> shapes) {
    for (final var obj : shapes) {
      if (obj instanceof AppearanceElement) return true;
    }
    return false;
  }
}
