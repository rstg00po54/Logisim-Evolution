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
import com.cburch.logisim.gui.appear.AppearanceCanvas;
import java.awt.image.BufferedImage;
import javax.swing.SwingUtilities;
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
  private BufferedImage layoutTile;
  private double tileZoom = -1;
  private double tileSpacing = -1;
  private int tileBackground;
  private int tileDot;

  public GridPainter(Component destination) {
    this.destination = destination;
    support = new PropertyChangeSupport(this);
    if (!usesBufferedGrid()) createGridImage(gridSize, zoomFactor);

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
      if (!usesBufferedGrid()) createGridImage(gridSize, value);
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

  private boolean usesBufferedGrid() {
    return destination instanceof Canvas || destination instanceof AppearanceCanvas;
  }

  public void paintGrid(Graphics g) {
    paintGrid(g, true);
  }

  public void paintGrid(Graphics g, boolean restrictToVisible) {
    if (!showGrid) return;
    if (usesBufferedGrid()) {
      paintLayoutGrid(g, restrictToVisible);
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

  private void paintLayoutGrid(Graphics g, boolean restrictToVisible) {
    final var clip = g.getClipBounds();
    final double zoom = zoomFactor;
    if (clip == null || clip.isEmpty() || !Double.isFinite(zoom) || zoom <= 0) return;
    if (restrictToVisible && destination instanceof javax.swing.JComponent component && component.isShowing()) {
      final var visible = clip.intersection(component.getVisibleRect());
      if (visible.isEmpty()) return;
      clip.setBounds(visible);
    }
    double spacing = destination instanceof Canvas ? AppPreferences.LAYOUT_GRID_SPACING.get() : 10;
    if (spacing != 10 && spacing != 5 && spacing != 2.5 && spacing != 1) spacing = 10;
    final int bg = AppPreferences.GRID_BG_COLOR.get();
    final int dot = AppPreferences.GRID_DOT_COLOR.get();
    if (tileZoom != zoom || tileSpacing != spacing
        || tileBackground != bg || tileDot != dot) {
      layoutTile = createLayoutTile(zoom, spacing, bg, dot,
          384);
      tileZoom = zoom;
      tileSpacing = spacing;
      tileBackground = bg;
      tileDot = dot;
    }
    final int origin = destination instanceof Canvas canvas ? canvas.getCanvasOriginPixels()
        : destination instanceof AppearanceCanvas appearance ? appearance.getCanvasOriginPixels() : 0;
    if (layoutTile == null) {
      // No exact bounded repeat exists: render the visible grid from world coordinates.
      paintUncachedGrid(g, clip, origin, zoom, spacing, bg, dot);
      return;
    }
    final int w = layoutTile.getWidth();
    final long x0 = origin + Math.floorDiv((long) clip.x - origin, w) * w;
    final long y0 = origin + Math.floorDiv((long) clip.y - origin, w) * w;
    final long x1 = (long) clip.x + clip.width;
    final long y1 = (long) clip.y + clip.height;
    for (long y = y0; y < y1; y += w) {
      for (long x = x0; x < x1; x += w) {
        g.drawImage(layoutTile, (int) x, (int) y, destination);
      }
    }
  }

  private static BufferedImage createLayoutTile(double zoom, double spacing, int bg, int dot,
      int targetTileSize) {
    final double major = 10 * zoom;
    double minor = spacing * zoom;
    if (minor < 3) minor = major;
    if (minor < 3) minor = major * Math.ceil(3 / major);
    // Match the major grid period at the supported percentage zoom settings.
    final double period = major < 3 ? minor : major;
    final int maxTileSize = 1024;
    int base = 0;
    for (int i = 1; i <= 100 && i * period <= maxTileSize + 0.000001; i++) {
      final double width = i * period;
      if (Math.abs(width - Math.rint(width)) < 0.0000001) {
        base = (int) Math.round(width);
        break;
      }
    }
    if (base <= 0) return null;
    final int multiples = Math.max(1, Math.min(maxTileSize / base,
        (targetTileSize + base - 1) / base));
    final int w = base * multiples;
    final var tile = new BufferedImage(w, w, BufferedImage.TYPE_INT_RGB);
    final var pixels = new int[w * w];
    Arrays.fill(pixels, bg);
    final int normalDot = blendDot(dot, bg, 100);
    final int minorDot = blendDot(dot, bg, 23);
    // A major point must always stand out: minor points remain one pixel.
    if (minor < major) paintTileDots(pixels, w, minor, minorDot, 1);
    if (major >= 3) {
      paintTileDots(pixels, w, major, normalDot, major >= 28 ? 2 : 1);
    } else {
      paintTileDots(pixels, w, minor, normalDot, 1);
    }
    tile.setRGB(0, 0, w, w, pixels, 0, w);
    return tile;
  }

  private static void paintUncachedGrid(Graphics g, java.awt.Rectangle clip, int origin,
      double zoom, double spacing, int bg, int dot) {
    final var copy = g.create();
    try {
      copy.setColor(new java.awt.Color(bg));
      copy.fillRect(clip.x, clip.y, clip.width, clip.height);
      final double major = 10 * zoom;
      double minor = spacing * zoom;
      if (minor < 3) minor = major;
      if (minor < 3) minor = major * Math.ceil(3 / major);
      if (minor < major) {
        copy.setColor(new java.awt.Color(blendDot(dot, bg, 23)));
        paintVisibleDots(copy, clip, origin, minor, 1);
      }
      copy.setColor(new java.awt.Color(dot));
      paintVisibleDots(copy, clip, origin, major >= 3 ? major : minor, major >= 28 ? 2 : 1);
    } finally {
      copy.dispose();
    }
  }

  private static void paintVisibleDots(Graphics g, java.awt.Rectangle clip, int origin,
      double step, int size) {
    if (!Double.isFinite(step) || step < 3) return;
    final long firstX = (long) Math.floor(((double) clip.x - origin - size) / step);
    final long firstY = (long) Math.floor(((double) clip.y - origin - size) / step);
    final long endX = (long) Math.ceil(((double) clip.x + clip.width - origin) / step);
    final long endY = (long) Math.ceil(((double) clip.y + clip.height - origin) / step);
    for (long iy = firstY; iy <= endY; iy++) {
      final int y = (int) (origin + Math.round(iy * step));
      for (long ix = firstX; ix <= endX; ix++) {
        final int x = (int) (origin + Math.round(ix * step));
        g.fillRect(x, y, size, size);
      }
    }
  }

  private static void paintTileDots(int[] pixels, int w, double spacing, int color, int size) {
    if (!Double.isFinite(spacing) || spacing < 3) return;
    final int count = Math.min(w, (int) Math.ceil(w / spacing));
    for (int y = 0; y < count; y++) {
      final int py = (int) Math.round(y * spacing);
      if (py >= w) break;
      for (int x = 0; x < count; x++) {
        final int px = (int) Math.round(x * spacing);
        if (px >= w) break;
        for (int dy = 0; dy < size; dy++) {
          for (int dx = 0; dx < size; dx++) {
            pixels[((py + dy) % w) * w + (px + dx) % w] = color;
          }
        }
      }
    }
  }

  public void removePropertyChangeListener(String prop, PropertyChangeListener listener) {
    support.removePropertyChangeListener(prop, listener);
  }

  private static int softenDot(int dot, int bg) {
    return blendDot(dot, bg, 45);
  }

  private static int blendDot(int dot, int bg, int strength) {
    int rgb = 0xff000000;
    for (int shift = 0; shift <= 16; shift += 8) {
      final int d = (dot >>> shift) & 255;
      final int b = (bg >>> shift) & 255;
      rgb |= ((strength * d + (100 - strength) * b + 50) / 100) << shift;
    }
    return rgb;
  }

  private void createGridImage(int size, double f) {
    if (!Double.isFinite(f) || f <= 0) return;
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
      SwingUtilities.invokeLater(destination::repaint);
      return;
    }
    if (AppPreferences.GRID_BG_COLOR.isSource(event)
        || AppPreferences.GRID_DOT_COLOR.isSource(event)
        || AppPreferences.GRID_ZOOMED_DOT_COLOR.isSource(event)) {
      SwingUtilities.invokeLater(() -> {
        if (!usesBufferedGrid()) createGridImage(gridSize, zoomFactor);
        destination.repaint();
      });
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
