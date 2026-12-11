/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.appear;

import com.cburch.draw.actions.ModelAddAction;
import com.cburch.draw.actions.ModelReorderAction;
import com.cburch.draw.canvas.ActionDispatcher;
import com.cburch.draw.canvas.Canvas;
import com.cburch.draw.canvas.CanvasTool;
import com.cburch.draw.model.CanvasModel;
import com.cburch.draw.model.CanvasModelEvent;
import com.cburch.draw.model.CanvasModelListener;
import com.cburch.draw.model.CanvasObject;
import com.cburch.draw.model.ReorderRequest;
import com.cburch.draw.shapes.DrawAttr;
import com.cburch.draw.undo.UndoAction;
import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.circuit.appear.AppearanceElement;
import com.cburch.logisim.circuit.appear.AppearancePort;
import com.cburch.logisim.gui.generic.CanvasPane;
import com.cburch.logisim.gui.generic.CanvasPaneContents;
import com.cburch.logisim.gui.generic.GridPainter;
import com.cburch.logisim.proj.Project;
import com.cburch.logisim.std.wiring.PinTextShape;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.data.Location;
import java.util.IdentityHashMap;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import com.cburch.logisim.prefs.AppPreferences;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import javax.swing.JPopupMenu;

public class AppearanceCanvas extends Canvas implements CanvasPaneContents, ActionDispatcher {
  private static final long serialVersionUID = 1L;
  public static final int VIRTUAL_ORIGIN = 50_000;
  private static final int PAGE_SIZE = 2 * VIRTUAL_ORIGIN;
  private static final int PAN_THRESHOLD = 4;
  private static final boolean PROFILE = Boolean.getBoolean("logisim.appearance.profile");
  private final CanvasTool selectTool;
  private final Listener listener;
  private final GridPainter grid;
  private Project proj;
  private CircuitState circuitState;
  private CanvasPane canvasPane;
  private LayoutPopupManager popupManager;
  private MouseEvent panPress;
  private Point panStartScreen;
  private Point panStartView;
  private boolean panning;
  private Cursor cursorBeforePan;

  public AppearanceCanvas(CanvasTool selectTool) {
    this.selectTool = selectTool;
    setOpaque(true);
    this.grid = new GridPainter(this);
    this.listener = new Listener();
    setSelection(new AppearanceSelection(this));
    setTool(selectTool);

    CanvasModel model = super.getModel();
    if (model != null) model.addCanvasModelListener(listener);
    grid.addPropertyChangeListener(GridPainter.ZOOM_PROPERTY, listener);
  }

  static int getMaxIndex(CanvasModel model) {
    final var objects = model.getObjectsFromBottom();
    for (var i = objects.size() - 1; i >= 0; i--) {
      if (!(objects.get(i) instanceof AppearanceElement)) {
        return i;
      }
    }
    return -1;
  }

  public int getCanvasOriginPixels() {
    return (int) Math.round(VIRTUAL_ORIGIN * getZoomFactor());
  }

  @Override
  public int worldToCanvasPixel(int coordinate) {
    return getCanvasOriginPixels() + (int) Math.round(coordinate * getZoomFactor());
  }

  @Override
  public void center() {
    if (canvasPane == null || circuitState == null) return;
    final var viewport = canvasPane.getViewport();
    final var extent = viewport.getExtentSize();
    if (extent.width <= 0 || extent.height <= 0) return;
    computeSize(true);
    viewport.setViewSize(getPreferredSize());
    final var bounds = circuitState.getCircuit().getAppearance().getAbsoluteBounds();
    final int x = bounds.getX() + bounds.getWidth() / 2;
    final int y = bounds.getY() + bounds.getHeight() / 2;
    setPanPosition(worldToCanvasPixel(x) - extent.width / 2,
        worldToCanvasPixel(y) - extent.height / 2);
    repaint();
  }

  private void computeSize(boolean immediate) {
    hidePopup();
    // A fixed virtual page allows panning on all sides of the symbol,
    // without modifying its serialized coordinates or anchor.
    final var dim = canvasPane == null
        ? new Dimension(PAGE_SIZE, PAGE_SIZE)
        : canvasPane.supportPreferredSize(PAGE_SIZE, PAGE_SIZE);
    if (!dim.equals(getPreferredSize())) setPreferredSize(dim);
  }

  @Override
  public void doAction(UndoAction canvasAction) {
    final var circuit = circuitState.getCircuit();
    if (!proj.getLogisimFile().contains(circuit)) {
      return;
    }

    if (canvasAction instanceof ModelReorderAction reorder) {
      final var max = getMaxIndex(getModel());
      final var requests = reorder.getReorderRequests();
      final var mod = new ArrayList<ReorderRequest>(requests.size());
      var changed = false;
      var movedToMax = false;
      for (final var singleRequest : requests) {
        final var obj = singleRequest.getObject();
        if (obj instanceof AppearanceElement) {
          changed = true;
        } else {
          if (singleRequest.getToIndex() > max) {
            final var from = singleRequest.getFromIndex();
            changed = true;
            movedToMax = true;
            if (from == max && !movedToMax) {
              // this change is ineffective - don't add it
            } else {
              mod.add(new ReorderRequest(obj, from, max));
            }
          } else {
            if (singleRequest.getToIndex() == max) movedToMax = true;
            mod.add(singleRequest);
          }
        }
      }
      if (changed) {
        if (mod.isEmpty()) return;
        canvasAction = new ModelReorderAction(getModel(), mod);
      }
    }

    if (canvasAction instanceof ModelAddAction addAction) {
      final var cur = addAction.getDestinationIndex();
      final var max = getMaxIndex(getModel());
      if (cur > max) {
        canvasAction = new ModelAddAction(getModel(), addAction.getObjects(), max + 1);
      }
    }

    proj.doAction(new CanvasActionAdapter(circuit, canvasAction));
  }

  Circuit getCircuit() {
    return circuitState.getCircuit();
  }

  CircuitState getCircuitState() {
    return circuitState;
  }

  GridPainter getGridPainter() {
    return grid;
  }

  @Override
  public Dimension getPreferredScrollableViewportSize() {
    return new Dimension(800, 600);
  }

  @Override
  public void repaint() {
    // Swing still coalesces dirty regions; avoid enqueuing the entire zoomed canvas.
    if (isShowing()) {
      final var visible = getVisibleRect();
      if (!visible.isEmpty()) super.repaint(visible);
    } else {
      super.repaint();
    }
  }

  Project getProject() {
    return proj;
  }

  @Override
  public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
    return canvasPane.supportScrollableBlockIncrement(visibleRect, orientation, direction);
  }

  @Override
  public boolean getScrollableTracksViewportHeight() {
    return false;
  }

  @Override
  public boolean getScrollableTracksViewportWidth() {
    return false;
  }

  @Override
  public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
    return canvasPane.supportScrollableUnitIncrement(visibleRect, orientation, direction);
  }

  @Override
  public double getZoomFactor() {
    return grid.getZoomFactor();
  }

  private void hidePopup() {
    final var man = popupManager;
    if (man != null) {
      man.hideCurrentPopup();
    }
  }

  @Override
  public void paintComponent(Graphics g) {
    if (!PROFILE) {
      super.paintComponent(g);
      return;
    }
    final long start = System.nanoTime();
    super.paintComponent(g);
    final double elapsed = (System.nanoTime() - start) / 1_000_000.0;
    if (elapsed >= 12) {
      System.err.printf("[appearance] paint %.2f ms, zoom %.2f, clip %s%n",
          elapsed, getZoomFactor(), g.getClipBounds());
    }
  }

  @Override
  protected void paintBackground(Graphics g) {
    if (AppPreferences.AntiAliassing.getBoolean() && g instanceof Graphics2D g2) {
      g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
          RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
          RenderingHints.VALUE_ANTIALIAS_ON);
    }
    // The buffered grid is opaque, so it already paints the background.
    if (grid.getShowGrid()) {
      grid.paintGrid(g);
    } else {
      final var clip = g.getClipBounds();
      g.setColor(new Color(AppPreferences.GRID_BG_COLOR.get()));
      if (clip == null) g.fillRect(0, 0, getWidth(), getHeight());
      else g.fillRect(clip.x, clip.y, clip.width, clip.height);
    }
  }

  private void paintPinTextGuides(Graphics2D g, double zoom) {
    final var model = getModel();
    if (model == null) return;
    final var objects = model.getObjectsFromBottom();
    final var ports = new IdentityHashMap<Instance, Location>();
    final var selection = getSelection();
    final var delta = selection.getMovingDelta();
    for (final var object : objects) {
      if (object instanceof AppearancePort port && port.getPin() != null) {
        final var loc = port.getLocation();
        ports.put(port.getPin(), selection.isTranslating(port)
            ? Location.create(loc.getX() + delta.getX(), loc.getY() + delta.getY(), false)
            : loc);
      }
    }
    for (final var object : objects) {
      if (object instanceof PinTextShape text && text.getPath().elt.length == 1) {
        final var port = ports.get(text.getPath().leaf().getInstance());
        if (port == null) continue;
        if (selection.isTranslating(text)) {
          final var copy = (Graphics2D) g.create();
          try {
            copy.translate(delta.getX(), delta.getY());
            text.paintBindingGuide(copy, Location.create(port.getX() - delta.getX(),
                port.getY() - delta.getY(), false), zoom);
          } finally {
            copy.dispose();
          }
        } else {
          text.paintBindingGuide(g, port, zoom);
        }
      }
    }
  }

  @Override
  protected void paintForeground(Graphics g) {
    final var zoom = grid.getZoomFactor();
    final var gfxScaled = g.create();
    if (gfxScaled instanceof Graphics2D g2d) {
      final int origin = getCanvasOriginPixels();
      g2d.translate(origin, origin);
      if (zoom != 1.0 && zoom != 0.0) g2d.scale(zoom, zoom);
    }
    try {
      DrawAttr.withAppearanceColors(() -> super.paintForeground(gfxScaled));
      if (gfxScaled instanceof Graphics2D guideGraphics) {
        paintPinTextGuides(guideGraphics, zoom);
      }
    } finally {
      gfxScaled.dispose();
    }
  }

  @Override
  protected void processMouseEvent(MouseEvent e) {
    if (handlePanEvent(e)) return;
    repairEvent(e, grid.getZoomFactor());
    super.processMouseEvent(e);
  }

  @Override
  protected void processMouseMotionEvent(MouseEvent e) {
    if (handlePanMotion(e)) return;
    repairEvent(e, grid.getZoomFactor());
    super.processMouseMotionEvent(e);
  }

  @Override
  public void recomputeSize() {
    computeSize(true);
    repaint();
  }

  @Override
  public void repaintCanvasCoords(int x, int y, int width, int height) {
    final double zoom = getZoomFactor();
    final int origin = getCanvasOriginPixels();
    final int left = origin + (int) Math.floor(x * zoom) - 2;
    final int top = origin + (int) Math.floor(y * zoom) - 2;
    final int right = origin + (int) Math.ceil((x + (double) width) * zoom) + 2;
    final int bottom = origin + (int) Math.ceil((y + (double) height) * zoom) + 2;
    super.repaintCanvasCoords(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
  }

  private void repairEvent(MouseEvent e, double zoom) {
    final int origin = getCanvasOriginPixels();
    final int oldx = e.getX(), oldy = e.getY();
    final int newx = (int) Math.round((oldx - origin) / zoom);
    final int newy = (int) Math.round((oldy - origin) / zoom);
    e.translatePoint(newx - oldx, newy - oldy);
  }

  private void setPanPosition(int x, int y) {
    final var viewport = canvasPane.getViewport();
    final var size = viewport.getViewSize();
    final var extent = viewport.getExtentSize();
    viewport.setViewPosition(new Point(
        Math.max(0, Math.min(x, size.width - extent.width)),
        Math.max(0, Math.min(y, size.height - extent.height))));
  }

  private void beginPan() {
    if (panning) return;
    panning = true;
    hidePopup();
    setTooltip(null, null);
    cursorBeforePan = getCursor();
    setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
  }

  private boolean handlePanEvent(MouseEvent e) {
    final int button = e.getButton(), id = e.getID();
    if (id == MouseEvent.MOUSE_PRESSED && canvasPane != null
        && (button == MouseEvent.BUTTON2 || button == MouseEvent.BUTTON3)
        && (e.getModifiersEx() & MouseEvent.BUTTON1_DOWN_MASK) == 0 && panPress == null) {
      requestFocusInWindow();
      panPress = e;
      panStartScreen = e.getLocationOnScreen();
      panStartView = canvasPane.getViewport().getViewPosition();
      if (button == MouseEvent.BUTTON2) beginPan();
      return true;
    }
    if (panPress != null) {
      if (id == MouseEvent.MOUSE_RELEASED && button == panPress.getButton()) {
        if (panning || panStartScreen.distance(e.getLocationOnScreen()) >= PAN_THRESHOLD) {
          handlePanMotion(e);
        }
        final var press = panPress;
        final boolean moved = panning;
        panPress = null;
        panStartScreen = panStartView = null;
        panning = false;
        if (moved) {
          setCursor(cursorBeforePan);
          cursorBeforePan = null;
          e.consume();
        } else {
          // Preserve platform-specific popup triggers for a stationary right click.
          repairEvent(press, getZoomFactor());
          super.processMouseEvent(press);
          repairEvent(e, getZoomFactor());
          super.processMouseEvent(e);
        }
      }
      return true;
    }
    return id == MouseEvent.MOUSE_CLICKED
        && (button == MouseEvent.BUTTON2 || button == MouseEvent.BUTTON3);
  }

  private boolean handlePanMotion(MouseEvent e) {
    if (panPress == null) return false;
    if (!panning && panStartScreen.distance(e.getLocationOnScreen()) < PAN_THRESHOLD) return true;
    beginPan();
    setPanPosition(panStartView.x + panStartScreen.x - e.getXOnScreen(),
        panStartView.y + panStartScreen.y - e.getYOnScreen());
    e.consume();
    return true;
  }

  //
  // CanvasPaneContents methods
  //
  @Override
  public void setCanvasPane(CanvasPane value) {
    canvasPane = value;
    computeSize(true);
    popupManager = new LayoutPopupManager(value, this);
  }

  public void setCircuit(Project proj, CircuitState circuitState) {
    this.proj = proj;
    this.circuitState = circuitState;
    final var circuit = circuitState.getCircuit();
    setModel(circuit.getAppearance().getCustomAppearanceDrawing(), this);
  }

  @Override
  public void setModel(CanvasModel value, ActionDispatcher dispatcher) {
    final var oldModel = super.getModel();
    if (oldModel != null) {
      oldModel.removeCanvasModelListener(listener);
    }
    super.setModel(value, dispatcher);
    if (value != null) {
      value.addCanvasModelListener(listener);
    }
    computeSize(true);
  }

  @Override
  public void setTool(CanvasTool value) {
    hidePopup();
    super.setTool(value);
  }

  @Override
  public JPopupMenu showPopupMenu(MouseEvent e, CanvasObject clicked) {
    int x = worldToCanvasPixel(e.getX());
    int y = worldToCanvasPixel(e.getY());
    if (clicked != null && getSelection().isSelected(clicked)) {
      AppearanceEditPopup popup = new AppearanceEditPopup(this);
      popup.show(this, x, y);
      return popup;
    }
    return null;
  }

  @Override
  public boolean usesHalfGridForRectangles() {
    return true;
  }

  @Override
  public int snapX(int x) {
    return (x < 0)
         ? -((-x + 5) / 10 * 10)
         : (x + 5) / 10 * 10;
  }

  @Override
  public int snapY(int y) {
    return (y < 0)
         ? -((-y + 5) / 10 * 10)
         : (y + 5) / 10 * 10;
  }

  @Override
  public void toolGestureComplete(CanvasTool tool, CanvasObject created) {
    if (tool == getTool() && tool != selectTool) {
      setTool(selectTool);
      if (created != null) {
        getSelection().clearSelected();
        getSelection().setSelected(created, true);
      }
    }
  }

  private class Listener implements CanvasModelListener, PropertyChangeListener {
    @Override
    public void modelChanged(CanvasModelEvent event) {
      computeSize(false);
    }

    @Override
    public void propertyChange(PropertyChangeEvent evt) {
      final var prop = evt.getPropertyName();
      if (prop.equals(GridPainter.ZOOM_PROPERTY)) {
        final var t = getTool();
        if (t != null) {
          t.zoomFactorChanged(AppearanceCanvas.this);
        }
      }
    }
  }
}
