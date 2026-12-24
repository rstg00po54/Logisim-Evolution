/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.circuit;

import com.cburch.logisim.comp.ComponentDrawContext;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.util.GraphicsUtil;
import java.awt.Color;
import java.awt.Graphics2D;

class SplitterPainter {
  static void drawLabels(ComponentDrawContext context, SplitterAttributes attrs, Location origin) {
    // compute labels
    final var ends = new String[attrs.fanout + 1];
    var curEnd = -1;
    var cur0 = 0;
    for (int i = 0, n = attrs.bitEnd.length; i <= n; i++) {
      final var bit = i == n ? -1 : attrs.bitEnd[i];
      if (bit != curEnd) {
        int cur1 = i - 1;
        String toAdd;
        if (curEnd <= 0) {
          toAdd = null;
        } else if (cur0 == cur1) {
          toAdd = "" + cur0;
        } else {
          toAdd = cur1 + ":" + cur0;
        }
        if (toAdd != null) {
          final var old = ends[curEnd];
          if (old == null) {
            ends[curEnd] = toAdd;
          } else {
            ends[curEnd] = toAdd + "," + old;
          }
        }
        curEnd = bit;
        cur0 = i;
      }
    }

    final var g = context.getGraphics().create();
    g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
    final var font = g.getFont();
    if (context.shouldDrawColor() && AppPreferences.isDarkTheme(AppPreferences.LookAndFeel.get())) {
      g.setColor(new Color(0xEDF3FC));
    }
    final var labelFont = font.deriveFont(6.0f);

    final var parms = attrs.getParameters();
    int x = origin.getX() + parms.getEnd0X() + parms.getEndToSpineDeltaX();
    int y = origin.getY() + parms.getEnd0Y() + parms.getEndToSpineDeltaY();
    int dx = parms.getEndToEndDeltaX();
    int dy = parms.getEndToEndDeltaY();
    if (parms.getTextAngle() != 0) {
      ((Graphics2D) g).rotate(Math.PI / 2.0);
      int t;
      t = -x;
      x = y;
      y = t;
      t = -dx;
      dx = dy;
      dy = t;
    }
    final var halign = parms.getTextHorzAlign();
    final var valign = parms.getTextVertAlign();
    x += (halign == GraphicsUtil.H_RIGHT ? -1 : 1) * (SPINE_WIDTH / 2 + 1);
    y += valign == GraphicsUtil.V_TOP ? 1 : -2;
    for (int i = 0, n = attrs.fanout; i < n; i++) {
      final var text = ends[i + 1];
      if (text != null) {
        final var label = "[" + text + "]";
        g.setFont(labelFont);
        final var metrics = g.getFontMetrics();
        final int available = Math.abs(parms.getEndToSpineDeltaX())
            + Math.abs(parms.getEndToSpineDeltaY()) - 2;
        final String range = metrics.stringWidth(label) <= available ? label : text;
        if (metrics.stringWidth(range) > available) {
          g.setFont(labelFont.deriveFont(Math.max(5f, 6f * available / metrics.stringWidth(range))));
        }
        GraphicsUtil.drawText(g, range, x, y, halign, valign);
      }
      x += dx;
      y += dy;
    }

    g.dispose();
  }

  static void drawLegacy(ComponentDrawContext context, SplitterAttributes attrs, Location origin) {
    drawLines(context, attrs, origin);
  }

  static void drawLines(ComponentDrawContext context, SplitterAttributes attrs, Location origin) {
    var showState = context.getShowState();
    final var state = showState ? context.getCircuitState() : null;
    if (state == null) showState = false;

    final var parms = attrs.getParameters();
    final var x0 = origin.getX();
    final var y0 = origin.getY();
    var x = x0 + parms.getEnd0X();
    var y = y0 + parms.getEnd0Y();
    var dx = parms.getEndToEndDeltaX();
    var dy = parms.getEndToEndDeltaY();
    final var dxEndSpine = parms.getEndToSpineDeltaX();
    final var dyEndSpine = parms.getEndToSpineDeltaY();
    final var endBitCounts = new int[attrs.fanout + 1];
    for (final var b : attrs.bitEnd) {
      if (b >= 1 && b <= attrs.fanout) {
        endBitCounts[b]++;
      }
    }

    final var g = context.getGraphics().create();
    for (int i = 0, n = attrs.fanout; i < n; i++) {
      if (showState) {
        final var val = state.getValue(Location.create(x, y, true));
        g.setColor(val.getColor());
      }
      Wire.useRenderStroke(g, endBitCounts[i + 1] >= 2, false);
      g.drawLine(x, y, x + dxEndSpine, y + dyEndSpine);
      x += dx;
      y += dy;
    }
    // Join the actual branch endpoints, including reversed and offset layouts.
    GraphicsUtil.switchToWidth(g, 2);
    g.setColor(Value.multiColor);
    final int sx = x0 + parms.getEnd0X() + dxEndSpine;
    final int sy = y0 + parms.getEnd0Y() + dyEndSpine;
    final int last = attrs.fanout - 1;
    if (dxEndSpine != 0) {
      g.drawLine(x0, y0, sx, y0);
      g.drawLine(sx, Math.min(y0, Math.min(sy, sy + last * dy)),
          sx, Math.max(y0, Math.max(sy, sy + last * dy)));
    } else {
      g.drawLine(x0, y0, x0, sy);
      g.drawLine(Math.min(x0, Math.min(sx, sx + last * dx)), sy,
          Math.max(x0, Math.max(sx, sx + last * dx)), sy);
    }
    g.dispose();
  }

  private static final int SPINE_WIDTH = 2;
}
