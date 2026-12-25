/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import com.cburch.logisim.prefs.AppPreferences;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import javax.swing.Icon;

/** Palette artwork only. Circuit symbols are painted separately. */
final class DspToolIcon implements Icon {
  private final String id;

  DspToolIcon(String id) {
    this.id = id;
  }

  @Override public int getIconWidth() { return AppPreferences.getScaled(20); }
  @Override public int getIconHeight() { return getIconWidth(); }

  private static void line(Graphics2D g, int... xy) {
    var path = new Path2D.Float();
    path.moveTo(xy[0], xy[1]);
    for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
    g.draw(path);
  }

  private static void wave(Graphics2D g, int y, int height) {
    var path = new Path2D.Float();
    path.moveTo(2, y);
    path.curveTo(5, y - height, 7, y - height, 10, y);
    path.curveTo(13, y + height, 15, y + height, 18, y);
    g.draw(path);
  }

  @Override
  public void paintIcon(Component component, Graphics graphics, int x, int y) {
    var g = (Graphics2D) graphics.create();
    try {
      g.translate(x, y);
      g.scale(getIconWidth() / 20.0, getIconHeight() / 20.0);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      Color ink = component == null ? g.getColor() : component.getForeground();
      if (ink == null) ink = g.getColor();
      boolean dark = ink.getRed() + ink.getGreen() + ink.getBlue() > 382;
      Color analog = new Color(dark ? 0x68E6CE : 0x007D70);
      Color digital = new Color(dark ? 0xC7AEFF : 0x6841BB);
      Color accent = new Color(dark ? 0xFFCC79 : 0x9A5400);
      g.setColor(analog);
      switch (id) {
        case DspWaveSource._ID -> wave(g, 10, 9);
        case DspSource._ID -> {
          wave(g, 6, 4);
          g.setColor(digital);
          var q = new Path2D.Float();
          q.moveTo(2, 11);
          q.curveTo(6, 11, 6, 17, 10, 17);
          q.curveTo(14, 17, 14, 11, 18, 11);
          g.draw(q);
        }
        case DspNco._ID -> {
          g.drawOval(2, 2, 16, 16);
          g.setColor(accent);
          line(g, 10, 10, 14, 6);
          g.fillOval(8, 8, 4, 4);
          line(g, 4, 10, 5, 10);
          line(g, 10, 4, 10, 5);
          line(g, 15, 10, 16, 10);
        }
        case DspMixer._ID, DspAdd._ID, DspSubtract._ID -> {
          g.setColor(ink);
          g.drawOval(2, 2, 16, 16);
          if (id.equals(DspMixer._ID)) {
            g.setColor(analog);
            line(g, 6, 6, 14, 14);
            line(g, 6, 14, 14, 6);
          } else {
            g.setColor(digital);
            line(g, 5, 10, 15, 10);
            if (id.equals(DspAdd._ID)) line(g, 10, 5, 10, 15);
          }
        }
        case DspLowPass._ID -> {
          g.setColor(ink);
          line(g, 2, 2, 2, 17, 18, 17);
          g.setColor(analog);
          line(g, 4, 5, 10, 5, 16, 14);
        }
        case DspBitSource._ID -> {
          g.setColor(digital);
          line(g, 2, 15, 5, 15, 5, 5, 9, 5, 9, 15, 13, 15, 13, 5, 18, 5);
        }
        case DspSampleMux._ID -> {
          g.setColor(ink);
          line(g, 5, 2, 15, 6, 15, 13, 5, 17, 5, 2);
          line(g, 1, 6, 5, 6);
          line(g, 1, 13, 5, 13);
          line(g, 15, 10, 19, 10);
          g.setColor(digital);
          line(g, 10, 15, 10, 19);
          line(g, 5, 6, 15, 10);
        }
        case DspBitToSample._ID -> {
          g.setColor(digital);
          line(g, 2, 15, 8, 15, 12, 5, 18, 5);
          g.setColor(accent);
          g.fillOval(2, 13, 4, 4);
          g.fillOval(14, 3, 4, 4);
        }
        case DspThreshold._ID -> {
          g.setColor(ink);
          line(g, 4, 2, 17, 10, 4, 18, 4, 2);
          line(g, 17, 10, 19, 10);
          g.setColor(accent);
          line(g, 1, 6, 4, 6);
          line(g, 1, 14, 4, 14);
          line(g, 7, 8, 10, 8);
          line(g, 8, 7, 8, 9);
          line(g, 7, 12, 10, 12);
        }
        case DspInstrument._ID -> {
          g.setColor(ink);
          g.drawRoundRect(1, 3, 18, 13, 3, 3);
          line(g, 7, 19, 13, 19);
          g.setColor(analog);
          line(g, 3, 10, 6, 10, 8, 6, 11, 13, 13, 9, 17, 9);
        }
        case DspAdc._ID, DspDac._ID -> {
          boolean adc = id.equals(DspAdc._ID);
          int waveY = adc ? 6 : 14;
          wave(g, waveY, 4);
          g.setColor(digital);
          int base = 20 - waveY;
          line(g, 2, base + 3, 7, base + 3, 7, base, 12, base, 12, base - 3, 18, base - 3);
          g.setColor(accent);
          if (adc) line(g, 2, 10, 4, 12, 6, 10);
          else line(g, 14, 10, 16, 8, 18, 10);
        }
        default -> wave(g, 10, 8);
      }
    } finally {
      g.dispose();
    }
  }
}
