/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 * This is free software released under GNU GPLv3 license
 */
package com.cburch.logisim.gui.main;

import com.cburch.logisim.proj.Project;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Area;
import java.awt.image.BufferedImage;
import javax.swing.Timer;

/**
 * Bounded raster cache around the main viewport. Normal editing renders the dirty
 * clip; right-button panning blits the previously rendered pixels instead.
 * All access to the live circuit stays on the Swing event thread.
 */
final class ViewportRasterCache {
  private static final int PAD = 384;
  private static final int TILE = 256;
  private static final long MAX_PIXELS = 12_000_000L;
  private final Canvas canvas;
  private final CanvasPainter painter;
  private final Timer fillTimer;
  private BufferedImage image;
  private Rectangle region;
  private Area valid = new Area();
  private Object circuit, state;
  private double zoom, scaleX, scaleY;
  private Font font;
  private RenderingHints hints;
  private Project project;
  private boolean panning;

  ViewportRasterCache(Canvas canvas, CanvasPainter painter) {
    this.canvas = canvas;
    this.painter = painter;
    fillTimer = new Timer(35, e -> fillNext());
    fillTimer.setRepeats(false);
  }

  void clear() {
    fillTimer.stop();
    image = null;
    region = null;
    valid.reset();
    project = null;
    panning = false;
  }

  private Rectangle view() {
    return canvas.getViewableBaseRect().intersection(
        new Rectangle(0, 0, canvas.getWidth(), canvas.getHeight()));
  }

  private boolean ensure(Rectangle view, Graphics2D g, Project proj) {
    final double sx = Math.abs(g.getTransform().getScaleX());
    final double sy = Math.abs(g.getTransform().getScaleY());
    if (!(sx > 0 && sy > 0) || view.isEmpty()) return false;
    final var currentCircuit = proj.getCurrentCircuit();
    final var currentState = proj.getCircuitState();
    final double currentZoom = canvas.getZoomFactor();
    final var currentFont = g.getFont();
    final var currentHints = g.getRenderingHints();
    final boolean same = image != null && circuit == currentCircuit && state == currentState
        && zoom == currentZoom && scaleX == sx && scaleY == sy
        && currentFont.equals(font) && currentHints.equals(hints);
    if (!same) clear();
    if (same && region.contains(view)) return true;

    int padding = PAD;
    Rectangle next;
    int w, h;
    do {
      next = new Rectangle(view);
      next.grow(padding, padding);
      next = next.intersection(new Rectangle(0, 0, canvas.getWidth(), canvas.getHeight()));
      w = (int) Math.ceil(next.width * sx);
      h = (int) Math.ceil(next.height * sy);
      if (w > 0 && h > 0 && (long) w * h <= MAX_PIXELS) break;
      if (padding == 0) return false;
      padding /= 2;
    } while (true);

    final var fresh = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    if (same) {
      final var overlap = region.intersection(next);
      if (!overlap.isEmpty()) {
        final var copy = fresh.createGraphics();
        try {
          // Copy existing pixels without redrawing the circuit.
          final int dx = (int) Math.round((region.x - next.x) * sx);
          final int dy = (int) Math.round((region.y - next.y) * sy);
          // Fractional device-pixel offsets cannot be copied exactly.
          if (Math.abs(dx - (region.x - next.x) * sx) < 0.000001
              && Math.abs(dy - (region.y - next.y) * sy) < 0.000001) {
            copy.drawImage(image, dx, dy, null);
            valid.intersect(new Area(next));
          } else valid.reset();
        } finally {
          copy.dispose();
        }
      } else valid.reset();
    }
    image = fresh;
    region = next;
    circuit = currentCircuit;
    state = currentState;
    zoom = currentZoom;
    scaleX = sx;
    scaleY = sy;
    font = currentFont;
    hints = currentHints;
    project = proj;
    return true;
  }

  private void render(Area area, boolean measure) {
    if (area.isEmpty()) return;
    final var g = image.createGraphics();
    try {
      g.setRenderingHints(hints);
      g.setFont(font);
      g.scale(scaleX, scaleY);
      g.translate(-region.x, -region.y);
      g.setClip(area);
      final var clip = area.getBounds();
      g.setColor(canvas.getBackground());
      g.fillRect(clip.x, clip.y, clip.width, clip.height);
      painter.paintScene(g, project, true, measure);
      valid.add(area);
    } finally {
      g.dispose();
    }
  }

  private void blit(Graphics2D g, Area area) {
    if (area.isEmpty()) return;
    final var copy = (Graphics2D) g.create();
    try {
      copy.clip(area);
      // Upload only the pixels that will actually be visible. In particular,
      // do not submit the entire overscan raster to the Java2D affine blitter.
      final var b = area.getBounds().intersection(region);
      if (b.isEmpty()) return;
      final int sx0 = (int) Math.round((b.x - region.x) * scaleX);
      final int sy0 = (int) Math.round((b.y - region.y) * scaleY);
      final int sx1 = (int) Math.round((b.x + b.width - region.x) * scaleX);
      final int sy1 = (int) Math.round((b.y + b.height - region.y) * scaleY);
      copy.drawImage(image, b.x, b.y, b.x + b.width, b.y + b.height,
          sx0, sy0, sx1, sy1, null);
    } finally {
      copy.dispose();
    }
  }

  boolean paint(Graphics g, Project proj, boolean pan, boolean measure) {
    if (!(g instanceof Graphics2D g2) || !canvas.isShowing() || canvas.getCanvasPane() == null
        || proj.getCurrentCircuit() == null) return false;
    final var view = view();
    if (!ensure(view, g2, proj)) {
      clear();
      return false;
    }
    panning = pan;
    final var clip = g.getClipBounds();
    final var dirty = clip == null ? view : clip.intersection(view);
    if (dirty.isEmpty()) return true;
    final var area = new Area(dirty);
    if (!pan) {
      // Normal edits and simulation updates must always use current circuit state.
      // The surrounding snapshot is rebuilt lazily, so stale offscreen pixels
      // cannot survive a normal repaint.
      valid.intersect(new Area(view));
      render(area, measure);
      blit(g2, area);
      if (canvas.getDragTool() == null) fillTimer.restart();
      else fillTimer.stop();
    } else {
      // The old snapshot can remain visible during the gesture. The underlying
      // simulator is not paused. Missing pixels are filled incrementally.
      final var covered = new Area(area);
      covered.intersect(valid);
      final var missing = new Area(area);
      missing.subtract(covered);
      if (!missing.isEmpty()) {
        final var bg = (Graphics2D) g2.create();
        try {
          bg.clip(missing);
          bg.setColor(canvas.getBackground());
          bg.fillRect(dirty.x, dirty.y, dirty.width, dirty.height);
          painter.getGridPainter().paintGrid(bg);
        } finally {
          bg.dispose();
        }
      }
      blit(g2, covered);
      if (!fillTimer.isRunning()) fillTimer.start();
    }
    return true;
  }

  private Area nextMissing(Rectangle target) {
    final var missing = new Area(target.intersection(region));
    missing.subtract(valid);
    if (missing.isEmpty()) return missing;
    final var first = missing.getBounds();
    // Prioritize one small rectangle at a time. Scan for an actual missing tile
    // rather than assuming the bounding rectangle has a missing top-left point.
    for (int y = first.y; y < first.y + first.height; y += TILE) {
      for (int x = first.x; x < first.x + first.width; x += TILE) {
        final var tile = new Area(new Rectangle(x, y, TILE, TILE));
        tile.intersect(missing);
        if (!tile.isEmpty()) return tile;
      }
    }
    return new Area();
  }

  private void fillNext() {
    if (image == null || !canvas.isShowing() || project == null
        || project.getCurrentCircuit() != circuit || project.getCircuitState() != state
        || canvas.getZoomFactor() != zoom || (!panning && canvas.getDragTool() != null)) return;
    final var view = view();
    Area missing = nextMissing(view);
    if (missing.isEmpty()) missing = nextMissing(region);
    if (missing.isEmpty()) return;
    final var dirty = missing.getBounds().intersection(view);
    render(missing, false);
    if (panning && !dirty.isEmpty()) canvas.repaintRasterRegion(dirty);
    fillTimer.start();
  }
}
