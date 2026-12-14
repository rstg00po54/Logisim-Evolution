/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.main;

import com.cburch.draw.shapes.DrawAttr;
import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.Wire;
import com.cburch.logisim.circuit.WireSet;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.comp.ComponentDrawContext;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.gui.generic.GridPainter;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.proj.Project;
import com.cburch.logisim.tools.PokeTool;
import com.cburch.logisim.util.CollectionUtil;
import com.cburch.logisim.util.GraphicsUtil;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Locale;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.Collections;
import java.util.Set;

class CanvasPainter implements PropertyChangeListener {
  private static final Set<Component> NO_COMPONENTS = Collections.emptySet();

  private static final boolean PROFILE = Boolean.getBoolean("logisim.canvas.profile");
  private static final boolean CULL = !Boolean.getBoolean("logisim.canvas.noCull");
  private long lastReport, frameWindowStart;
  private int frameCount;
  private double fps, frameMs, gridMs, wireMs, componentMs;
  private String inputKind = "none";
  private double inputQueueMs, inputPaintMs;
  private long inputSampleTime;
  private long lastSlowReport;
  private String slowestPart = "-";
  private double slowestPartMs, slowestBoundsMs, slowestDrawMs;
  private int drawnComponents, totalComponents, drawnWires, totalWires;
  private final Canvas canvas;
  private final GridPainter grid;
  private final ViewportRasterCache rasterCache;
  // Opt-in until raster upload performance has been verified on WSLg and X11.
  private static final boolean USE_RASTER_CACHE =
      Boolean.getBoolean("logisim.canvas.rasterCache")
          && !Boolean.getBoolean("logisim.canvas.noRasterCache");
  private Component haloedComponent = null;
  private Circuit haloedCircuit = null;
  private WireSet highlightedWires = WireSet.EMPTY;

  CanvasPainter(Canvas canvas) {
    this.canvas = canvas;
    this.grid = new GridPainter(canvas);
    this.rasterCache = new ViewportRasterCache(canvas, this);

    AppPreferences.ATTRIBUTE_HALO.addPropertyChangeListener(this);
    AppPreferences.CANVAS_BG_COLOR.addPropertyChangeListener(this);
    AppPreferences.GRID_BG_COLOR.addPropertyChangeListener(this);
    AppPreferences.GRID_DOT_COLOR.addPropertyChangeListener(this);
    AppPreferences.GRID_ZOOMED_DOT_COLOR.addPropertyChangeListener(this);
    AppPreferences.COMPONENT_COLOR.addPropertyChangeListener(this);
    AppPreferences.COMPONENT_SECONDARY_COLOR.addPropertyChangeListener(this);
    AppPreferences.COMPONENT_GHOST_COLOR.addPropertyChangeListener(this);
    AppPreferences.COMPONENT_ICON_COLOR.addPropertyChangeListener(this);
  }

  private void drawWidthIncompatibilityData(Graphics base, Graphics g, Project proj) {
    final var exceptions = proj.getCurrentCircuit().getWidthIncompatibilityData();
    if (CollectionUtil.isNullOrEmpty(exceptions)) return;

    final var fm = base.getFontMetrics(g.getFont());
    for (final var ex : exceptions) {
      final var common = ex.getCommonBitWidth();
      for (int i = 0; i < ex.size(); i++) {
        final var p = ex.getPoint(i);
        final var w = ex.getBitWidth(i);

        // ensure it hasn't already been drawn
        var drawn = false;
        for (var j = 0; j < i; j++) {
          if (ex.getPoint(j).equals(p)) {
            drawn = true;
            break;
          }
        }
        if (drawn) continue;

        // compute the caption combining all similar points
        final var caption = new StringBuilder("" + w.getWidth());
        for (var j = i + 1; j < ex.size(); j++) {
          if (ex.getPoint(j).equals(p)) {
            caption.append("/" + ex.getBitWidth(j));
            break;
          }
        }
        GraphicsUtil.switchToWidth(g, 2);
        if (common != null && !w.equals(common)) {
          g.setColor(Value.widthErrorHighlightColor);
          g.drawOval(p.getX() - 5, p.getY() - 5, 10, 10);
        }
        g.setColor(Value.widthErrorColor);
        g.drawOval(p.getX() - 4, p.getY() - 4, 8, 8);
        GraphicsUtil.switchToWidth(g, 3);
        GraphicsUtil.outlineText(
            g,
            caption.toString(),
            p.getX() + 4,
            p.getY() + 1 + fm.getAscent(),
            Value.widthErrorCaptionColor,
            common != null && !w.equals(common)
                ? Value.widthErrorHighlightColor
                : Value.widthErrorCaptionBgcolor);
      }
    }
    g.setColor(Color.BLACK);
    GraphicsUtil.switchToWidth(g, 1);
  }

  private BufferedImage createSelectionHalo(BufferedImage componentImage, int radius) {
    final int width = componentImage.getWidth();
    final int height = componentImage.getHeight();
    final int[] source = componentImage.getRGB(0, 0, width, height, null, 0, width);
    final byte[] distance = new byte[width * height];
    Arrays.fill(distance, (byte) (radius + 1));
    final var halo = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    final int blue = 0x38A8FF;

    for (int i = 0; i < source.length; i++) {
      if ((source[i] >>> 24) > 16) distance[i] = 0;
    }

    // Two-pass 8-neighbour distance transform (Chebyshev distance).
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        final int index = y * width + x;
        int best = distance[index] & 0xff;
        if (x > 0) best = Math.min(best, (distance[index - 1] & 0xff) + 1);
        if (y > 0) best = Math.min(best, (distance[index - width] & 0xff) + 1);
        if (x > 0 && y > 0) best = Math.min(best, (distance[index - width - 1] & 0xff) + 1);
        if (x + 1 < width && y > 0) best = Math.min(best, (distance[index - width + 1] & 0xff) + 1);
        distance[index] = (byte) Math.min(best, radius + 1);
      }
    }

    for (int y = height - 1; y >= 0; y--) {
      for (int x = width - 1; x >= 0; x--) {
        final int index = y * width + x;
        int best = distance[index] & 0xff;
        if (x + 1 < width) best = Math.min(best, (distance[index + 1] & 0xff) + 1);
        if (y + 1 < height) best = Math.min(best, (distance[index + width] & 0xff) + 1);
        if (x + 1 < width && y + 1 < height) best = Math.min(best, (distance[index + width + 1] & 0xff) + 1);
        if (x > 0 && y + 1 < height) best = Math.min(best, (distance[index + width - 1] & 0xff) + 1);
        distance[index] = (byte) Math.min(best, radius + 1);
      }
    }

    for (int i = 0; i < source.length; i++) {
      if ((source[i] >>> 24) > 16) continue;
      final int nearest = distance[i] & 0xff;
      if (nearest > 0 && nearest <= radius) {
        final int alpha = Math.round(96.0f * (radius + 1 - nearest) / (radius + 1));
        halo.setRGB(i % width, i / width, (alpha << 24) | blue);
      }
    }
    return halo;
  }

  private void drawSelectedComponentHighlights(
      Graphics base, Graphics g, Project proj, Selection selection,
      Set<Component> hidden, ComponentDrawContext sourceContext) {
    if (!(g instanceof Graphics2D target)) return;

    final double zoom = Math.max(0.01, canvas.getZoomFactor());
    final int haloRadius = 5;
    final double margin = haloRadius / zoom;

    for (final var component : selection.getAnchoredComponents()) {
      if (component instanceof Wire || hidden.contains(component)) continue;

      final var bounds = component.getBounds(g);
      if (bounds == Bounds.EMPTY_BOUNDS || bounds.getWidth() <= 0 || bounds.getHeight() <= 0) {
        continue;
      }

      final int imageWidth = (int) Math.ceil(bounds.getWidth() * zoom) + haloRadius * 2;
      final int imageHeight = (int) Math.ceil(bounds.getHeight() * zoom) + haloRadius * 2;
      if (imageWidth <= 0 || imageHeight <= 0 || imageWidth > 1024 || imageHeight > 1024
          || (long) imageWidth * imageHeight > 1_000_000L) {
        continue;
      }

      final var componentImage =
          new BufferedImage(imageWidth, imageHeight, BufferedImage.TYPE_INT_ARGB);
      final var maskGraphics = componentImage.createGraphics();
      try {
        maskGraphics.setRenderingHint(
            RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        maskGraphics.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        maskGraphics.scale(zoom, zoom);
        maskGraphics.translate(-bounds.getX() + margin, -bounds.getY() + margin);

        final var maskContext = new ComponentDrawContext(
            canvas, proj.getCurrentCircuit(), proj.getCircuitState(),
            base, maskGraphics, false);
        maskContext.setShowState(sourceContext.getShowState());
        maskContext.setShowColor(sourceContext.shouldDrawColor());
        component.draw(maskContext);
      } finally {
        maskGraphics.dispose();
      }

      final var halo = createSelectionHalo(componentImage, haloRadius);
      final var imageTransform = new AffineTransform();
      imageTransform.translate(bounds.getX() - margin, bounds.getY() - margin);
      imageTransform.scale(1.0 / zoom, 1.0 / zoom);
      target.drawImage(halo, imageTransform, null);
    }
  }

  private void drawWithUserState(Graphics base, Graphics g, Project proj, boolean measure) {
    final var circ = proj.getCurrentCircuit();
    final var sel = proj.getSelection();
    final var dragTool = canvas.getDragTool();
    var hidden = (dragTool == null)
            ? NO_COMPONENTS
            : dragTool.getHiddenComponents(canvas);
    if (hidden == null) hidden = NO_COMPONENTS;

    // Indicate the component in the attribute panel without obscuring the schematic.
    if (AppPreferences.ATTRIBUTE_HALO.getBoolean()
        && haloedComponent != null
        && haloedCircuit == circ
        && !hidden.contains(haloedComponent)
        && !sel.getComponents().contains(haloedComponent)) {
      final var mark = g.create();
      try {
        final var bds = haloedComponent.getBounds().expand(2);
        mark.setColor(new Color(0x5296b8));
        GraphicsUtil.switchToWidth(mark, 1);
        final int x = bds.getX(), y = bds.getY();
        final int r = x + bds.getWidth(), b = y + bds.getHeight();
        final int arm = Math.min(3, Math.min(bds.getWidth(), bds.getHeight()) / 3);
        for (int sx : new int[] {-1, 1}) {
          for (int sy : new int[] {-1, 1}) {
            final int cx = sx > 0 ? x : r, cy = sy > 0 ? y : b;
            mark.drawLine(cx, cy, cx + sx * arm, cy);
            mark.drawLine(cx, cy, cx, cy + sy * arm);
          }
        }
      } finally {
        mark.dispose();
      }
    }

    // draw circuit and selection
    final var circState = proj.getCircuitState();
    final var context = new ComponentDrawContext(canvas, circ, circState, base, g, false);
    context.setHighlightedWires(highlightedWires);
    final var clip = g.getClipBounds();
    if (clip != null) {
      // Include labels, connection dots, and strokes outside nominal bounds.
      final int margin = Math.max(64, (int) Math.ceil(16 / canvas.getZoomFactor()));
      clip.grow(margin, margin);
    }
    context.configureScreenRendering(CULL ? clip : null, measure);
    // Paint a shape-following halo first; the normal circuit render then stays crisp above it.
    if (!(proj.getTool() instanceof PokeTool)) {
      drawSelectedComponentHighlights(base, g, proj, sel, hidden, context);
    }
    circ.draw(context, hidden);
    if (measure) {
      // A frame can render several independent tiles. Sum actual work;
      // draw counts can include the same component in multiple tiles.
      wireMs += context.getWirePaintNanos() / 1_000_000.0;
      componentMs += context.getComponentPaintNanos() / 1_000_000.0;
      drawnWires += context.getDrawnWires();
      totalWires = context.getTotalWires();
      drawnComponents += context.getDrawnComponents();
      totalComponents = context.getTotalComponents();
      final double partMs = context.getSlowestComponentNanos() / 1_000_000.0;
      if (partMs > slowestPartMs) {
        slowestPart = context.getSlowestComponentDescription();
        slowestPartMs = partMs;
        slowestBoundsMs = context.getSlowestBoundsNanos() / 1_000_000.0;
        slowestDrawMs = context.getSlowestDrawNanos() / 1_000_000.0;
      }
    }
    if (!(proj.getTool() instanceof PokeTool)) {
      sel.draw(context, hidden);
    }

    // draw tool
    final var tool = dragTool != null ? dragTool : proj.getTool();
    if (tool != null && !canvas.isPopupMenuUp()) {
      final var gfxCopy = g.create();
      context.setGraphics(gfxCopy);
      tool.draw(canvas, context);
      gfxCopy.dispose();
    }
  }

  private void exposeHaloedComponent(Graphics gfx) {
    final var comp = haloedComponent;
    if (comp == null) return;
    final var bds = comp.getBounds(gfx).expand(7);
    final var width = bds.getWidth();
    final var height = bds.getHeight();
    final var a = Canvas.SQRT_2 * width;
    final var b = Canvas.SQRT_2 * height;
    canvas.repaint(
        (int) Math.round(bds.getX() + width / 2.0 - a / 2.0),
        (int) Math.round(bds.getY() + height / 2.0 - b / 2.0),
        (int) Math.round(a),
        (int) Math.round(b));
  }

  //
  // accessor methods
  //
  GridPainter getGridPainter() {
    return grid;
  }

  Component getHaloedComponent() {
    return haloedComponent;
  }

  //
  // painting methods
  //
  void clearRasterCache() {
    rasterCache.clear();
  }

  void invalidateRasterCache() {
    if (USE_RASTER_CACHE) rasterCache.invalidateAll();
  }

  void invalidateRasterRegion(java.awt.Rectangle region) {
    if (USE_RASTER_CACHE) rasterCache.invalidateRegion(region);
  }

  void paintContents(Graphics g, Project proj) {
    final long started = PROFILE ? System.nanoTime() : 0;
    final boolean pan = canvas.isRightPanning();
    if (PROFILE) {
      gridMs = wireMs = componentMs = 0;
      drawnWires = drawnComponents = 0;
      slowestPart = "-";
      slowestPartMs = slowestBoundsMs = slowestDrawMs = 0;
    }
    final boolean rasterUsed = USE_RASTER_CACHE && rasterCache.paint(g, proj, pan, PROFILE);
    if (!rasterUsed) paintScene(g, proj, false, PROFILE);
    if (PROFILE) finishFrame(started, rasterUsed);
  }

  void paintScene(Graphics g, Project proj, boolean offscreen, boolean measure) {
    final long started = measure ? System.nanoTime() : 0;
    final double zoomFactor = canvas.getZoomFactor();

    grid.paintGrid(g, !offscreen);
    if (measure) gridMs += (System.nanoTime() - started) / 1_000_000.0;
    g.setColor(Color.black);

    final var gfxScaled = g.create();
    if (gfxScaled instanceof Graphics2D g2d) {
      g2d.translate(canvas.getCanvasOriginPixels(), canvas.getCanvasOriginPixels());
      g2d.scale(zoomFactor, zoomFactor);
    }
    final var circ = proj.getCurrentCircuit();
    if (circ == null) {
      gfxScaled.dispose();
      return;
    }
    // Custom subcircuit symbols use the drawing model's stored black defaults.
    // Apply the same display-only theme mapping as the appearance editor,
    // including placement ghosts and selected components, but not exports.
    GraphicsUtil.withSchematicStrokes(() ->
        DrawAttr.withAppearanceColors(() -> {
          GraphicsUtil.switchToWidth(gfxScaled, 1);
          drawWithUserState(g, gfxScaled, proj, measure);
        }));
    drawWidthIncompatibilityData(g, gfxScaled, proj);

    final var circState = proj.getCircuitState();
    final var ptContext = new ComponentDrawContext(canvas, circ, circState, g, gfxScaled);
    ptContext.setHighlightedWires(highlightedWires);
    gfxScaled.setColor(Color.RED);
    circState.drawOscillatingPoints(ptContext);
    gfxScaled.setColor(Color.BLUE);
    proj.getSimulator().drawStepPoints(ptContext);
    gfxScaled.setColor(Color.MAGENTA); // fixme
    proj.getSimulator().drawPendingInputs(ptContext);
    gfxScaled.dispose();
  }

  private void finishFrame(long started, boolean rasterUsed) {
    final long now = System.nanoTime();
    frameMs = (now - started) / 1_000_000.0;
    if (frameMs >= 20 && (lastSlowReport == 0 || now - lastSlowReport >= 250_000_000L)) {
      lastSlowReport = now;
      System.err.printf(Locale.ROOT,
          "[slow-frame] total %.2f ms | parts %.2f | other %.2f | raster %s | worst %s %.2f (bounds %.2f, draw %.2f)%n",
          frameMs, componentMs, Math.max(0, frameMs - gridMs - wireMs - componentMs),
          rasterUsed ? "on" : "off", slowestPart, slowestPartMs, slowestBoundsMs, slowestDrawMs);
      if (USE_RASTER_CACHE && canvas.isRightPanning()) reportTiles(rasterUsed);
    }
    if (frameWindowStart == 0) frameWindowStart = started;
    frameCount++;
    final long elapsed = now - frameWindowStart;
    if (elapsed >= 1_000_000_000L) {
      fps = frameCount * 1_000_000_000.0 / elapsed;
      frameCount = 0;
      frameWindowStart = now;
    }
    if (now - lastReport >= 1_000_000_000L) {
      lastReport = now;
      System.err.printf(Locale.ROOT,
          "[canvas] paints/s %.1f | paint %.2f ms | raster %s | grid %.2f | wires %.2f (%d/%d) | components %.2f (%d/%d) | last input %s queue %.1f ms paint %.1f ms%n",
          fps, frameMs, rasterUsed ? "on" : "off", gridMs, wireMs, drawnWires, totalWires,
          componentMs, drawnComponents, totalComponents, inputKind, inputQueueMs, inputPaintMs);
      if (USE_RASTER_CACHE && canvas.isRightPanning()) reportTiles(rasterUsed);
    }
  }

  private void reportTiles(boolean rasterUsed) {
    System.err.printf(Locale.ROOT,
        "[tiles] %s | hit %d miss %d resident %d valid %d | ensure %.2f ms | render %.2f ms | blit %.2f ms | invalidations %s%n",
        rasterUsed ? "cached" : "direct", rasterCache.getHits(), rasterCache.getMisses(),
        rasterCache.getTileCount(), rasterCache.getValidTileCount(), rasterCache.getEnsureMs(),
        rasterCache.getRenderMs(), rasterCache.getBlitMs(), rasterCache.getInvalidationSummary());
  }

  void recordInputLatency(String kind, double queueMs, double paintMs) {
    inputKind = kind;
    inputQueueMs = queueMs;
    inputPaintMs = paintMs;
    inputSampleTime = System.nanoTime();
  }

  void paintPerformanceOverlay(Graphics g, int width, int height) {
    if (!PROFILE || width < 220 || height < 135) return;
    final var copy = g.create();
    try {
      final String[] lines = {
        String.format(Locale.ROOT, "Paints/s %.1f   %.2f ms", fps, frameMs),
        String.format(Locale.ROOT, "Grid %.2f ms", gridMs),
        String.format(Locale.ROOT, "Wires %.2f ms  %d/%d", wireMs, drawnWires, totalWires),
        String.format(Locale.ROOT, "Parts %.2f ms  %d/%d", componentMs, drawnComponents, totalComponents),
        String.format(Locale.ROOT, "Input: %s%s", inputKind,
            inputSampleTime == 0 || System.nanoTime() - inputSampleTime > 1_000_000_000L ? " (idle)" : ""),
        String.format(Locale.ROOT, "Queue %.1f + paint %.1f ms", inputQueueMs, inputPaintMs)
      };
      copy.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
      final var fm = copy.getFontMetrics();
      int w = 0;
      for (final var line : lines) w = Math.max(w, fm.stringWidth(line));
      w += 16;
      final int h = 12 + lines.length * fm.getHeight();
      final int x = Math.max(4, width - w - 12);
      final int y = Math.max(4, height - h - 34);
      copy.setColor(new Color(0xe622292a, true));
      copy.fillRoundRect(x, y, w, h, 8, 8);
      copy.setColor(new Color(0x597475));
      copy.drawRoundRect(x, y, w, h, 8, 8);
      copy.setColor(new Color(0xdadfda));
      for (int i = 0; i < lines.length; i++) {
        copy.drawString(lines[i], x + 8, y + 6 + fm.getAscent() + i * fm.getHeight());
      }
    } finally {
      copy.dispose();
    }
  }

  @Override
  public void propertyChange(PropertyChangeEvent event) {
    if (AppPreferences.GRID_BG_COLOR.isSource(event)
        || AppPreferences.GRID_DOT_COLOR.isSource(event)
        || AppPreferences.GRID_ZOOMED_DOT_COLOR.isSource(event)
        || AppPreferences.COMPONENT_COLOR.isSource(event)
        || AppPreferences.COMPONENT_SECONDARY_COLOR.isSource(event)
        || AppPreferences.COMPONENT_GHOST_COLOR.isSource(event)
        || AppPreferences.COMPONENT_ICON_COLOR.isSource(event)) {
      invalidateRasterCache();
      canvas.repaint();
    }
  }

  void setHaloedComponent(Circuit circ, Component comp) {
    if (comp == haloedComponent) return;
    final var g = canvas.getGraphics();
    exposeHaloedComponent(g);
    haloedCircuit = circ;
    haloedComponent = comp;
    exposeHaloedComponent(g);
  }

  //
  // mutator methods
  //
  void setHighlightedWires(WireSet value) {
    final var next = value == null ? WireSet.EMPTY : value;
    if (highlightedWires != next) invalidateRasterCache();
    highlightedWires = next;
  }
}
