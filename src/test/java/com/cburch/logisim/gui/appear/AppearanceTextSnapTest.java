/*
 * Logisim-evolution - digital logic design tool and simulator
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.appear;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.cburch.draw.canvas.Canvas;
import com.cburch.draw.shapes.DrawAttr;
import com.cburch.draw.shapes.Text;
import com.cburch.draw.shapes.Rectangle;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.std.wiring.PinTextShape;
import java.util.List;
import org.junit.jupiter.api.Test;

class AppearanceTextSnapTest {
  private final Canvas canvas = new Canvas() {
    @Override
    public int snapX(int x) {
      return x < 0 ? -((-x + 5) / 10 * 10) : (x + 5) / 10 * 10;
    }

    @Override
    public int snapY(int y) {
      return snapX(y);
    }
  };

  @Test
  void snapsLegacyOffGridAnchorsRatherThanBoundingBox() {
    final var text = new Text(13, -17, "Addr");
    text.setValue(DrawAttr.HALIGNMENT, DrawAttr.HALIGN_CENTER);
    final var delta = AppearanceSelection.snapTextDelta(canvas, List.of(text), 13, -8);
    assertEquals(Location.create(17, -13, false), delta);
    text.translate(delta.getX(), delta.getY());
    assertEquals(Location.create(30, -30, false), text.getLocation());
    text.setText("Longer label");
    assertEquals(Location.create(30, -30, false), text.getLocation());
  }

  @Test
  void movesTextGroupByOneSharedDelta() {
    final var a = new Text(10, 20, "A");
    final var b = new Text(50, 40, "B");
    final var delta = AppearanceSelection.snapTextDelta(canvas, List.of(a, b), 16, -7);
    assertEquals(Location.create(20, -10, false), delta);
    a.translate(delta.getX(), delta.getY());
    b.translate(delta.getX(), delta.getY());
    assertEquals(40, b.getLocation().getX() - a.getLocation().getX());
    assertEquals(20, b.getLocation().getY() - a.getLocation().getY());
  }

  @Test
  void clickingDoesNotMoveText() {
    final var text = new Text(13, 17, "Addr");
    assertEquals(Location.create(0, 0, false),
        AppearanceSelection.snapTextDelta(canvas, List.of(text), 0, 0));
    assertNull(AppearanceSelection.snapTextDelta(canvas, List.of(), 10, 10));
  }

  @Test
  void dynamicPinTextUsesCenterRatherThanBoxOrigin() {
    assertEquals(Location.create(30, 40, false),
        PinTextShape.textAnchor(Bounds.create(13, 30, 34, 20)));
    assertEquals(Location.create(30, 40, false),
        PinTextShape.textAnchor(Bounds.create(9, 30, 43, 20)));
  }

  @Test
  void registerDisplaysCanStopAtHalfGridPositions() {
    assertEquals(5, AppearanceSelection.snapRegisterCoordinate(3));
    assertEquals(5, AppearanceSelection.snapRegisterCoordinate(7));
    assertEquals(55, AppearanceSelection.snapRegisterCoordinate(54));
    assertEquals(55, AppearanceSelection.snapRegisterCoordinate(56));
    assertEquals(-5, AppearanceSelection.snapRegisterCoordinate(-3));
    assertEquals(-55, AppearanceSelection.snapRegisterCoordinate(-56));
    assertEquals(0, AppearanceSelection.snapRegisterCoordinate(2));
    assertEquals(10, AppearanceSelection.snapRegisterCoordinate(8));
  }

  @Test
  void rectangleCanMoveToHalfGridWithoutChangingSize() {
    final var rect = new Rectangle(10, 20, 55, 30);
    final var delta = AppearanceSelection.snapArtworkDelta(List.of(rect), 4, -6);
    assertEquals(Location.create(5, -5, false), delta);
    rect.translate(delta.getX(), delta.getY());
    assertEquals(15, rect.getX());
    assertEquals(15, rect.getY());
    assertEquals(55, rect.getWidth());
    assertEquals(30, rect.getHeight());
    assertEquals(Location.create(0, 0, false),
        AppearanceSelection.snapArtworkDelta(List.of(rect), 0, 0));
  }
}
