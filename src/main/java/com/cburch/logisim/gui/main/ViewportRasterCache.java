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
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import javax.swing.Timer;

/**
 * Independent, canvas-coordinate raster tiles for right-button panning.
 * Normal painting stays direct. All circuit drawing stays on the EDT.
 */
final class ViewportRasterCache {
  private static final int TILE = 256;
  private static final int PAD = 384;
  private static final long MAX_PIXELS = 12_000_000L;
  private static final int IDLE_DELAY = 120;
  private static final int MAX_SYNC_MISSES = 2;
  private static final long PREFETCH_BUDGET_NS = 6_000_000L;
  private static final int MAX_PREFETCH_TILES = 4;

  private record Key(int x, int y) {}
  private record Request(Project project, double sx, double sy, Font font, RenderingHints hints) {}
  private static final class Tile {
    final BufferedImage image;
    long generation = -1;
    Tile(int w, int h) {
      image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    }
  }

  private final Canvas canvas;
  private final CanvasPainter painter;
  private final Timer fillTimer;
  // Access-order LRU; the budget includes invalid images kept for reuse.
  private final LinkedHashMap<Key, Tile> tiles = new LinkedHashMap<>(32, 0.75f, true);
  private long generation;
  // Repaint requests may arrive from the simulator thread. Only the EDT
  // mutates tiles; a bounded pending invalidation is handed off under a lock.
  private final Object dirtyLock = new Object();
  private boolean allDirty;
  private long fullInvalidationRequests, regionalInvalidationRequests;

  String getInvalidationSummary() {
    synchronized (dirtyLock) {
      return "full " + fullInvalidationRequests + " region " + regionalInvalidationRequests;
    }
  }

  int getValidTileCount() {
    int count = 0;
    for (final var tile : tiles.values()) if (valid(tile)) count++;
    return count;
  }
  private Rectangle dirtyRegion;
  private Rectangle lastView;
  private int directionX, directionY;
  private Object circuit, state;
  private double zoom, scaleX, scaleY;
  private Font font;
  private RenderingHints hints;
  private Project project;
  private Request pending;
  private int tileWidth, tileHeight, tileLimit;
  private int hits, misses;
  private double ensureMs, renderMs, blitMs;

  double getEnsureMs() { return ensureMs; }
  double getRenderMs() { return renderMs; }
  double getBlitMs() { return blitMs; }
  int getHits() { return hits; }
  int getMisses() { return misses; }
  int getTileCount() { return tiles.size(); }

  ViewportRasterCache(Canvas canvas, CanvasPainter painter) {
    this.canvas = canvas;
    this.painter = painter;
    fillTimer = new Timer(20, e -> fillNext());
    fillTimer.setRepeats(false);
  }

  void clear() {
    fillTimer.stop();
    tiles.clear();
    project = null;
    pending = null;
    circuit = state = null;
    lastView = null;
    directionX = directionY = 0;
    generation++;
  }

  void invalidateAll() {
    synchronized (dirtyLock) {
      fullInvalidationRequests++;
      allDirty = true;
      dirtyRegion = null;
    }
  }

  void invalidateRegion(Rectangle r) {
    if (r.isEmpty()) return;
    synchronized (dirtyLock) {
      regionalInvalidationRequests++;
      if (allDirty) return;
      if (dirtyRegion == null) dirtyRegion = new Rectangle(r);
      else dirtyRegion.add(r);
    }
  }

  private void applyInvalidations() {
    final boolean all;
    final Rectangle region;
    synchronized (dirtyLock) {
      all = allDirty;
      region = dirtyRegion;
      allDirty = false;
      dirtyRegion = null;
    }
    if (all) generation++;
    else if (region != null) {
      for (final var entry : tiles.entrySet()) {
        final var key = entry.getKey();
        if (region.intersects(key.x(), key.y(), TILE, TILE)) entry.getValue().generation = -1;
      }
    }
  }

  private void trackView(Rectangle view) {
    if (lastView != null) {
      final int dx = view.x - lastView.x, dy = view.y - lastView.y;
      if (dx != 0 || dy != 0) {
        directionX = Integer.signum(dx);
        directionY = Integer.signum(dy);
      }
    }
    lastView = new Rectangle(view);
  }

  private Rectangle view() {
    return canvas.getViewableBaseRect().intersection(
        new Rectangle(0, 0, canvas.getWidth(), canvas.getHeight()));
  }

  private Request request(Graphics2D g, Project proj) {
    final var transform = g.getTransform();
    if (transform.getShearX() != 0 || transform.getShearY() != 0) return null;
    return new Request(proj, transform.getScaleX(), transform.getScaleY(),
        g.getFont(), g.getRenderingHints());
  }

  private boolean ensure(Request req) {
    if (req == null) return false;
    final double sx = req.sx(), sy = req.sy();
    final double w = TILE * sx, h = TILE * sy;
    // Exact device-pixel boundaries avoid seams at fractional HiDPI scales.
    if (!(w >= 1 && h >= 1) || !Double.isFinite(w) || !Double.isFinite(h)
        || w * h > MAX_PIXELS || Math.abs(w - Math.rint(w)) > 0.000001
        || Math.abs(h - Math.rint(h)) > 0.000001) return false;
    final var proj = req.project();
    final var currentCircuit = proj.getCurrentCircuit();
    final var currentState = proj.getCircuitState();
    final double currentZoom = canvas.getZoomFactor();
    if (currentCircuit == null) return false;
    if (project == proj && circuit == currentCircuit && state == currentState
        && zoom == currentZoom && scaleX == sx && scaleY == sy
        && req.font().equals(font) && req.hints().equals(hints)) return true;
    tiles.clear();
    generation++;
    project = proj;
    circuit = currentCircuit;
    state = currentState;
    zoom = currentZoom;
    scaleX = sx;
    scaleY = sy;
    font = req.font();
    hints = req.hints();
    tileWidth = (int) Math.round(w);
    tileHeight = (int) Math.round(h);
    tileLimit = (int) (MAX_PIXELS / ((long) tileWidth * tileHeight));
    return true;
  }

  private long tileCount(Rectangle r) {
    if (r.isEmpty()) return 0;
    return (long) (Math.floorDiv(r.x + r.width - 1, TILE) - Math.floorDiv(r.x, TILE) + 1)
        * (Math.floorDiv(r.y + r.height - 1, TILE) - Math.floorDiv(r.y, TILE) + 1);
  }

  private List<Key> keys(Rectangle r) {
    final var result = new ArrayList<Key>();
    if (r.isEmpty()) return result;
    final int x0 = Math.floorDiv(r.x, TILE), y0 = Math.floorDiv(r.y, TILE);
    final int x1 = Math.floorDiv(r.x + r.width - 1, TILE);
    final int y1 = Math.floorDiv(r.y + r.height - 1, TILE);
    for (int y = y0; y <= y1; y++)
      for (int x = x0; x <= x1; x++) result.add(new Key(x * TILE, y * TILE));
    return result;
  }

  private boolean valid(Tile tile) {
    return tile != null && tile.generation == generation;
  }

  private Tile render(Key key, boolean measure) {
    var tile = tiles.get(key);
    if (tile == null) {
      while (tiles.size() >= tileLimit) {
        final var it = tiles.entrySet().iterator();
        it.next();
        it.remove();
      }
      tile = new Tile(tileWidth, tileHeight);
      tiles.put(key, tile);
    }
    tile.generation = -1;
    final var g = tile.image.createGraphics();
    try {
      g.setRenderingHints(hints);
      g.setFont(font);
      g.scale(scaleX, scaleY);
      g.translate(-key.x(), -key.y());
      g.setClip(key.x(), key.y(), TILE, TILE);
      g.setColor(canvas.getBackground());
      g.fillRect(key.x(), key.y(), TILE, TILE);
      painter.paintScene(g, project, true, measure);
      tile.generation = generation;
      return tile;
    } finally {
      g.dispose();
    }
  }

  // Exposure/scroll paints do not themselves change circuit content.
  // Explicit repaint requests and project/simulation events invalidate tiles.
  private void prepare(Graphics g, Project proj) {
    applyInvalidations();
    if (canvas.getDragTool() != null) {
      generation++;
      fillTimer.stop();
      pending = null;
      return;
    }
    if (!(g instanceof Graphics2D g2) || !canvas.isShowing()
        || canvas.getCanvasPane() == null || proj.getCurrentCircuit() == null
        || canvas.getDragTool() != null) return;
    pending = request(g2, proj);
    if (pending == null) return;
    // Do not starve incremental prefetch on exposure-only repaints.
    if (!fillTimer.isRunning()) {
      fillTimer.setInitialDelay(IDLE_DELAY);
      fillTimer.start();
    }
  }

  boolean paint(Graphics g, Project proj, boolean pan, boolean measure) {
    ensureMs = renderMs = blitMs = 0;
    hits = misses = 0;
    if (!pan) {
      prepare(g, proj);
      return false;
    }
    fillTimer.stop();
    pending = null;
    if (!(g instanceof Graphics2D g2) || !canvas.isShowing() || canvas.getCanvasPane() == null)
      return false;
    long started = measure ? System.nanoTime() : 0;
    final var view = view();
    if (view.isEmpty() || !ensure(request(g2, proj)) || tileCount(view) > tileLimit) return false;
    trackView(view);
    applyInvalidations();
    final var clip = g.getClipBounds();
    final var dirty = clip == null ? view : clip.intersection(view);
    if (dirty.isEmpty()) return true;
    final var visible = keys(dirty);
    final var missing = new ArrayList<Key>();
    // Touch all present visible tiles before allocating any new ones.
    for (final var key : visible) {
      if (!valid(tiles.get(key))) missing.add(key);
      else hits++;
    }
    misses = missing.size();
    if (measure) ensureMs = (System.nanoTime() - started) / 1_000_000.0;
    // Avoid redrawing a large circuit once per tile on a cold cache or jump.
    // The caller paints the entire dirty clip directly in this case.
    if (misses > MAX_SYNC_MISSES || hits == 0) return false;
    started = measure ? System.nanoTime() : 0;
    for (final var key : missing) render(key, measure);
    if (measure) renderMs = (System.nanoTime() - started) / 1_000_000.0;
    started = measure ? System.nanoTime() : 0;
    // A simulator event may have arrived during a tile render.
    applyInvalidations();
    // Validate all images before presenting any cached pixels.
    for (final var key : visible) if (!valid(tiles.get(key))) return false;
    for (final var key : visible) {
      final var tile = tiles.get(key);
      g2.drawImage(tile.image, key.x(), key.y(), key.x() + TILE, key.y() + TILE,
          0, 0, tileWidth, tileHeight, null);
    }
    if (measure) blitMs = (System.nanoTime() - started) / 1_000_000.0;
    return true;
  }

  private void fillNext() {
    if (!canvas.isShowing() || canvas.isRightPanning() || canvas.getDragTool() != null) return;
    if (pending != null) {
      final var req = pending;
      pending = null;
      if (!ensure(req)) return;
    }
    if (project == null || project.getCurrentCircuit() != circuit
        || project.getCircuitState() != state || canvas.getZoomFactor() != zoom) return;
    applyInvalidations();
    final var view = view();
    if (view.isEmpty() || tileCount(view) > tileLimit) return;
    trackView(view);
    final var target = new Rectangle(view);
    target.grow(PAD, PAD);
    final var clipped = target.intersection(new Rectangle(0, 0, canvas.getWidth(), canvas.getHeight()));
    // Reserve the visible working set, then fill as much of the directional
    // margin as fits. A large display need not fit the whole ring.
    final var visible = keys(view);
    final var ordered = new ArrayList<>(visible);
    final var margin = keys(clipped);
    margin.removeAll(visible);
    final double focusX = view.getCenterX() + directionX * PAD;
    final double focusY = view.getCenterY() + directionY * PAD;
    margin.sort(java.util.Comparator.comparingDouble(key ->
        Math.hypot(key.x() + TILE / 2.0 - focusX, key.y() + TILE / 2.0 - focusY)));
    final int spare = Math.max(0, tileLimit - ordered.size());
    ordered.addAll(margin.subList(0, Math.min(spare, margin.size())));
    // Refresh access order for the whole working set before allocations.
    for (final var key : ordered) tiles.get(key);
    final long started = System.nanoTime();
    int count = 0;
    for (final var key : ordered) {
      if (valid(tiles.get(key))) continue;
      if (count >= MAX_PREFETCH_TILES
          || (count > 0 && System.nanoTime() - started >= PREFETCH_BUDGET_NS)) {
        fillTimer.setInitialDelay(20);
        fillTimer.start();
        return;
      }
      render(key, false);
      count++;
    }
  }
}
