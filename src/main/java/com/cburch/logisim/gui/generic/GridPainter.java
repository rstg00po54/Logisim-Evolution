/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.generic;

import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.gui.main.Canvas;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Image;
import java.awt.image.MemoryImageSource;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.Arrays;

public class GridPainter implements PropertyChangeListener {
  public static final String ZOOM_PROPERTY = "zoom";
  public static final String SHOW_GRID_PROPERTY = "showgrid";
  private final Component destination;
  private final PropertyChangeSupport support;
  private final int gridSize = 10;
  private Listener listener;
  private ZoomModel zoomModel;
  private boolean showGrid = true;
  private double zoomFactor = 1.0;
  private Image gridImage;
  private int gridImageWidth;

  public GridPainter(Component destination) {
    this.destination = destination;
    support = new PropertyChangeSupport(this);
    createGridImage(gridSize, zoomFactor);

    AppPreferences.LAYOUT_GRID_SPACING.addPropertyChangeListener(this);
    AppPreferences.GRID_BG_COLOR.addPropertyChangeListener(this);
    AppPreferences.GRID_DOT_COLOR.addPropertyChangeListener(this);
    AppPreferences.GRID_ZOOMED_DOT_COLOR.addPropertyChangeListener(this);
  }

  public void addPropertyChangeListener(String prop, PropertyChangeListener listener) {
    support.addPropertyChangeListener(prop, listener);
  }

  public boolean getShowGrid() {
    return showGrid;
  }

  public void setShowGrid(boolean value) {
    if (showGrid != value) {
      showGrid = value;
      support.firePropertyChange(SHOW_GRID_PROPERTY, !value, value);
    }
  }

  public double getZoomFactor() {
    return zoomFactor;
  }

  public void setZoomFactor(double value) {
    final var oldValue = zoomFactor;
    if (oldValue != value) {
      zoomFactor = value;
      createGridImage(gridSize, value);
      support.firePropertyChange(ZOOM_PROPERTY, oldValue, value);
    }
  }

  public ZoomModel getZoomModel() {
    return zoomModel;
  }

  public void setZoomModel(ZoomModel model) {
    final var old = zoomModel;
    if (model != old) {
      if (listener == null) {
        listener = new Listener();
      }
      if (old != null) {
        old.removePropertyChangeListener(ZoomModel.ZOOM, listener);
        old.removePropertyChangeListener(ZoomModel.SHOW_GRID, listener);
      }
      zoomModel = model;
      if (model != null) {
        model.addPropertyChangeListener(ZoomModel.ZOOM, listener);
        model.addPropertyChangeListener(ZoomModel.SHOW_GRID, listener);
      }
      setShowGrid(model.getShowGrid());
      setZoomFactor(model.getZoomFactor());
      destination.repaint();
    }
  }

  public void paintGrid(Graphics g) {
    if (!showGrid) return;
    if (destination instanceof Canvas) {
      paintLayoutGrid(g);
      return;
    }

    final var clip = g.getClipBounds();
    final var x0 = (clip.x / gridImageWidth) * gridImageWidth; // round down to multiple of w
    final var y0 = (clip.y / gridImageWidth) * gridImageWidth;
    for (var x = 0; x < clip.width + gridImageWidth; x += gridImageWidth) {
      for (var y = 0; y < clip.height + gridImageWidth; y += gridImageWidth) {
        g.drawImage(gridImage, x0 + x, y0 + y, destination);
      }
    }
  }

  private void paintLayoutGrid(Graphics g) {
    final var clip = g.getClipBounds();
    if (clip == null || zoomFactor <= 0) return;
    double spacing = AppPreferences.LAYOUT_GRID_SPACING.get();
    if (spacing != 10 && spacing != 5 && spacing != 2.5 && spacing != 1) spacing = 10;
    // Suppress minor dots when they would turn into a dense solid background.
    final double major = 10 * zoomFactor;
    double minor = spacing * zoomFactor;
    if (minor < 3) minor = major;
    while (minor < 3) minor *= 2;
    final int bg = AppPreferences.GRID_BG_COLOR.get();
    final int dot = softenDot(AppPreferences.GRID_DOT_COLOR.get(), bg);
    final var oldColor = g.getColor();
    g.setColor(new Color(bg, true));
    g.fillRect(clip.x, clip.y, clip.width, clip.height);
    g.setColor(new Color(softenDot(dot, bg), true));
    paintDots(g, clip, minor);
    if (major >= 3) {
      g.setColor(new Color(dot, true));
      paintDots(g, clip, major);
    }
    g.setColor(oldColor);
  }

  private static void paintDots(Graphics g, java.awt.Rectangle clip, double spacing) {
    final long x0 = (long) Math.floor(clip.x / spacing);
    final long y0 = (long) Math.floor(clip.y / spacing);
    final long x1 = (long) Math.ceil(((double) clip.x + clip.width) / spacing);
    final long y1 = (long) Math.ceil(((double) clip.y + clip.height) / spacing);
    for (long y = y0; y <= y1; y++) {
      final int py = (int) Math.round(y * spacing);
      for (long x = x0; x <= x1; x++) {
        g.fillRect((int) Math.round(x * spacing), py, 1, 1);
      }
    }
  }

  public void removePropertyChangeListener(String prop, PropertyChangeListener listener) {
    support.removePropertyChangeListener(prop, listener);
  }

  private static int softenDot(int dot, int bg) {
    // Blend 45% of the configured dot color with the background, in either theme.
    int rgb = 0xff000000;
    for (int shift = 0; shift <= 16; shift += 8) {
      final int d = (dot >>> shift) & 255;
      final int b = (bg >>> shift) & 255;
      rgb |= ((45 * d + 55 * b + 50) / 100) << shift;
    }
    return rgb;
  }

  private void createGridImage(int size, double f) {
    var ww = f * size * 5;
    while (2 * ww < 150) ww *= 2;
    final var w = (int) Math.round(ww);
    final var pix = new int[w * w];
    final int background = AppPreferences.GRID_BG_COLOR.get();
    final int normalDot = softenDot(AppPreferences.GRID_DOT_COLOR.get(), background);
    Arrays.fill(pix, background);

    if (f == 1.0) {
      final var lineStep = size * w;
      for (var j = 0; j < pix.length; j += lineStep) {
        for (var i = 0; i < w; i += size) {
          pix[i + j] = normalDot;
        }
      }
    } else {
      int off0 = 0;
      int off1 = 1;
      if (f >= 4.0) { // Cap the dot at two screen pixels, even at high zoom.
        off0 = -1;
        off1 = 1;
      }

      final var dotColor =
          f <= 0.5
              ? softenDot(AppPreferences.GRID_ZOOMED_DOT_COLOR.get(), background)
              : normalDot;
      for (int j = 0; true; j += size) {
        int y = (int) Math.round(f * j);
        if (y + off0 >= w) break;

        for (int yo = y + off0; yo < y + off1; yo++) {
          if (yo >= 0 && yo < w) {
            int base = yo * w;
            for (int i = 0; true; i += size) {
              int x = (int) Math.round(f * i);
              if (x + off0 >= w) break;
              for (int xo = x + off0; xo < x + off1; xo++) {
                if (xo >= 0 && xo < w) {
                  pix[base + xo] = dotColor;
                }
              }
            }
          }
        }
      }
      if (f <= 0.5) { // repaint over every 5th pixel so it is darker
        int size5 = size * 5;
        for (int j = 0; true; j += size5) {
          int y = (int) Math.round(f * j);
          if (y >= w) break;
          y *= w;

          for (int i = 0; true; i += size5) {
            int x = (int) Math.round(f * i);
            if (x >= w) break;
            pix[y + x] = normalDot;
          }
        }
      }
    }
    gridImage = destination.createImage(new MemoryImageSource(w, w, pix, 0, w));
    gridImageWidth = w;
  }

  @Override
  public void propertyChange(PropertyChangeEvent event) {
    if (AppPreferences.LAYOUT_GRID_SPACING.isSource(event)) {
      destination.repaint();
      return;
    }
    if (AppPreferences.GRID_BG_COLOR.isSource(event)
        || AppPreferences.GRID_DOT_COLOR.isSource(event)
        || AppPreferences.GRID_ZOOMED_DOT_COLOR.isSource(event)) {
      createGridImage(gridSize, zoomFactor);
    }
  }

  private class Listener implements PropertyChangeListener {
    @Override
    public void propertyChange(PropertyChangeEvent event) {
      final var prop = event.getPropertyName();
      final var val = event.getNewValue();
      if (prop.equals(ZoomModel.ZOOM)) {
        setZoomFactor((Double) val);
        destination.repaint();
      } else if (prop.equals(ZoomModel.SHOW_GRID)) {
        setShowGrid((Boolean) val);
        destination.repaint();
      }
    }
  }
}
