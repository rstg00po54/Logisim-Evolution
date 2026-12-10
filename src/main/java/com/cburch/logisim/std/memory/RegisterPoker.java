/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.std.memory;

import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstancePoker;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.StdAttr;
import java.awt.Color;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;

public class RegisterPoker extends InstancePoker {
  private long initValue;
  private long curValue;

  @Override
  public boolean init(InstanceState state, MouseEvent e) {
    RegisterData data = (RegisterData) state.getData();
    if (data == null) {
      data = new RegisterData(state.getAttributeValue(StdAttr.WIDTH));
      state.setData(data);
    }
    initValue = (data.value.isFullyDefined()) ? data.value.toLongValue() : 0;
    curValue = initValue;
    return true;
  }

  @Override
  public void keyTyped(InstanceState state, KeyEvent e) {
    final var val = Character.digit(e.getKeyChar(), 16);
    if (val < 0) return;

    var dataWidth = state.getAttributeValue(StdAttr.WIDTH);
    if (dataWidth == null) dataWidth = BitWidth.create(8);
    curValue = (curValue * 16 + val) & dataWidth.getMask();
    final var data = (RegisterData) state.getData();
    data.value = Value.createKnown(dataWidth, curValue);
    state.fireInvalidated();
  }

  @Override
  public void keyPressed(InstanceState state, KeyEvent e) {
    var dataWidth = state.getAttributeValue(StdAttr.WIDTH);
    if (dataWidth == null) dataWidth = BitWidth.create(8);
    if (e.getKeyCode() == KeyEvent.VK_UP) {
      final var maxVal = dataWidth.getMask();
      if (curValue != maxVal) {
        curValue = curValue + 1;
        final var data = (RegisterData) state.getData();
        data.value = Value.createKnown(dataWidth, curValue);
        state.fireInvalidated();
      }
    } else if (e.getKeyCode() == KeyEvent.VK_DOWN) {
      if (curValue != 0) {
        curValue = curValue - 1;
        final var data = (RegisterData) state.getData();
        data.value = Value.createKnown(dataWidth, curValue);
        state.fireInvalidated();
      }
    }
  }

  @Override
  public void paint(InstancePainter painter) {
    final var bds = painter.getBounds();
    final var dataWidth = painter.getAttributeValue(StdAttr.WIDTH);
    final var width = dataWidth == null ? 8 : dataWidth.getWidth();
    final var len = (width + 3) / 4;

    final var g = painter.getGraphics().create();
    try {
      if (painter.getAttributeValue(StdAttr.APPEARANCE) == StdAttr.APPEAR_CLASSIC) {
        g.setColor(Color.RED);
        final var wid = 8 * len + 2;
        g.drawRect(bds.getX() + (bds.getWidth() - wid) / 2, bds.getY(), wid, 16);
      } else {
        // Match the value rows inside Register.drawRegisterEvolution.
        final var loc = painter.getLocation();
        final int cx = loc.getX() + 30;
        final int rows = Math.max(1, (len + 7) / 8);
        g.setColor(new Color(0x5296b8));
        g.setFont(g.getFont().deriveFont(len > 6 ? 6.0f : 8.0f));
        if (g instanceof java.awt.Graphics2D g2) {
          final var tx = g2.getTransform();
          final double scale = Math.hypot(tx.getScaleX(), tx.getShearY());
          final float stroke = Double.isFinite(scale) && scale > 0
              ? (float) Math.min(1.0, 1.5 / scale) : 1.0f;
          g2.setStroke(new java.awt.BasicStroke(stroke));
        }
        for (int row = 0; row < rows; row++) {
          final int digits = Math.min(8, len - row * 8);
          final int half = Math.min(18,
              (g.getFontMetrics().stringWidth("0".repeat(digits)) + 3) / 2);
          final int y = loc.getY() + 40 + row * 20 + 5;
          g.drawLine(cx - half, y, cx + half, y);
        }
      }
    } finally {
      g.dispose();
    }
  }
}
