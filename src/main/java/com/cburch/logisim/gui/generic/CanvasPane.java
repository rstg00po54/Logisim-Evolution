/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.generic;

import com.cburch.contracts.BaseComponentListenerContract;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

public class CanvasPane extends JScrollPane {
  private static final long serialVersionUID = 1L;
  private final CanvasPaneContents contents;
  private final Listener listener;
  private final ZoomListener zoomListener;
  private ZoomModel zoomModel;
  private Point appearanceZoomAnchor;
  private Point layoutZoomAnchor;
  private static final boolean PROFILE_APPEARANCE = Boolean.getBoolean("logisim.appearance.profile");

  public CanvasPane(CanvasPaneContents contents) {
    super((Component) contents);
    this.contents = contents;
    this.listener = new Listener();
    this.zoomListener = new ZoomListener();
    this.zoomModel = null;
    addComponentListener(listener);
    setWheelScrollingEnabled(false);
    addMouseWheelListener(zoomListener);
    contents.setCanvasPane(this);
  }

  public Dimension getViewportSize() {
    final var size = new Dimension();
    getViewport().getSize(size);
    return size;
  }

  public double getZoomFactor() {
    final var model = zoomModel;
    return model == null ? 1.0 : model.getZoomFactor();
  }

  public void setZoomModel(ZoomModel model) {
    final var oldModel = zoomModel;
    if (oldModel != null) {
      oldModel.removePropertyChangeListener(ZoomModel.ZOOM, listener);
      oldModel.removePropertyChangeListener(ZoomModel.CENTER, listener);
    }
    zoomModel = model;
    if (model != null) {
      model.addPropertyChangeListener(ZoomModel.ZOOM, listener);
      model.addPropertyChangeListener(ZoomModel.CENTER, listener);
    }
  }

  public Dimension supportPreferredSize(int width, int height) {
    final var zoom = getZoomFactor();
    if (zoom != 1.0) {
      width = (int) Math.ceil(width * zoom);
      height = (int) Math.ceil(height * zoom);
    }
    final var minSize = getViewportSize();
    if (minSize.width > width) width = minSize.width;
    if (minSize.height > height) height = minSize.height;
    return new Dimension(width, height);
  }

  public int supportScrollableBlockIncrement(
      Rectangle visibleRect, int orientation, int direction) {
    final var unit = supportScrollableUnitIncrement(visibleRect, orientation, direction);
    return (direction == SwingConstants.VERTICAL)
        ? visibleRect.height / unit * unit
        : visibleRect.width / unit * unit;
  }

  public int supportScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
    return (int) Math.round(10 * getZoomFactor());
  }

  private boolean isAppearanceEditor() {
    return contents instanceof com.cburch.logisim.gui.appear.AppearanceCanvas;
  }

  // Anchor is in viewport pixels, not world or virtual canvas coordinates.
  public void zoomLayoutSteps(Point anchor, int steps) {
    if (zoomModel == null || steps == 0) return;
    final var choices = zoomModel.getZoomOptions();
    double target = zoomModel.getZoomFactor();
    final int direction = Integer.signum(steps);
    for (int n = 0; n < Math.min(32, Math.abs(steps)); n++) {
      final double old = target;
      if (direction > 0) {
        for (final var choice : choices) {
          if (choice > target * 100.0 * 1.001) {
            target = choice / 100.0;
            break;
          }
        }
      } else {
        for (int i = choices.size() - 1; i >= 0; i--) {
          if (choices.get(i) < target * 100.0 * 0.999) {
            target = choices.get(i) / 100.0;
            break;
          }
        }
      }
      if (old == target) break;
    }
    layoutZoomAnchor = anchor;
    try {
      zoomModel.setZoomFactor(target);
    } finally {
      layoutZoomAnchor = null;
    }
  }

  private void updateAppearanceZoom(double oldZoom, double newZoom) {
    final long started = PROFILE_APPEARANCE ? System.nanoTime() : 0L;
    final var viewport = getViewport();
    final var before = viewport.getViewRect();
    final var anchor = appearanceZoomAnchor != null ? appearanceZoomAnchor
        : new Point(before.width / 2, before.height / 2);
    final double ratio = newZoom / oldZoom;
    final int oldOrigin = (int) Math.round(
        com.cburch.logisim.gui.appear.AppearanceCanvas.VIRTUAL_ORIGIN * oldZoom);
    final int newOrigin = (int) Math.round(
        com.cburch.logisim.gui.appear.AppearanceCanvas.VIRTUAL_ORIGIN * newZoom);
    final int x = (int) Math.round(newOrigin + (before.x + anchor.x - oldOrigin) * ratio - anchor.x);
    final int y = (int) Math.round(newOrigin + (before.y + anchor.y - oldOrigin) * ratio - anchor.y);

    contents.recomputeSize();
    final var view = viewport.getView();
    final var size = view.getPreferredSize();
    final var extent = viewport.getExtentSize();
    viewport.setViewSize(size);
    viewport.setViewPosition(new Point(
        Math.max(0, Math.min(x, size.width - extent.width)),
        Math.max(0, Math.min(y, size.height - extent.height))));
    if (PROFILE_APPEARANCE) {
      System.err.printf("[appearance] zoom %.2f -> %.2f: %.2f ms%n",
          oldZoom, newZoom, (System.nanoTime() - started) / 1_000_000.0);
    }
  }

  private class Listener implements BaseComponentListenerContract, PropertyChangeListener {

    @Override
    public void componentHidden(ComponentEvent e) {
      // do nothing
    }

    @Override
    public void componentMoved(ComponentEvent e) {
      // do nothing
    }

    //
    // ComponentListener methods
    //
    @Override
    public void componentResized(ComponentEvent e) {
      contents.recomputeSize();
    }

    @Override
    public void propertyChange(PropertyChangeEvent e) {
      final var prop = e.getPropertyName();
      if (prop.equals(ZoomModel.ZOOM)) {
        if (isAppearanceEditor()) {
          updateAppearanceZoom((Double) e.getOldValue(), (Double) e.getNewValue());
          return;
        }
        final var oldZoom = (Double) e.getOldValue();
        if (contents instanceof com.cburch.logisim.gui.main.Canvas canvas) {
          final var viewport = getViewport();
          final var before = viewport.getViewRect();
          final var anchor = layoutZoomAnchor != null ? layoutZoomAnchor
              : new Point(before.width / 2, before.height / 2);
          final double newZoom = (Double) e.getNewValue();
          final double ratio = newZoom / oldZoom;
          final int oldOrigin = (int) Math.round(com.cburch.logisim.gui.main.Canvas.VIRTUAL_ORIGIN * oldZoom);
          final int newOrigin = canvas.getCanvasOriginPixels();
          final int x = (int) Math.round(
              newOrigin + (before.x + (double) anchor.x - oldOrigin) * ratio - anchor.x);
          final int y = (int) Math.round(
              newOrigin + (before.y + (double) anchor.y - oldOrigin) * ratio - anchor.y);
          contents.recomputeSize();
          final var size = viewport.getView().getPreferredSize();
          final var extent = viewport.getExtentSize();
          if (!size.equals(viewport.getViewSize())) viewport.setViewSize(size);
          viewport.setViewPosition(new Point(
              Math.max(0, Math.min(x, size.width - extent.width)),
              Math.max(0, Math.min(y, size.height - extent.height))));
          return;
        }
        var r = getViewport().getViewRect();
        final var cx = (r.x + r.width / 2) / oldZoom;
        final var cy = (r.y + r.height / 2) / oldZoom;

        final var newZoom = (Double) e.getNewValue();
        r = getViewport().getViewRect();
        final var hv = (int) (cx * newZoom) - r.width / 2;
        final var vv = (int) (cy * newZoom) - r.height / 2;
        contents.recomputeSize();
        getHorizontalScrollBar().setValue(hv);
        getVerticalScrollBar().setValue(vv);
      } else if (prop.equals(ZoomModel.CENTER)) {
        contents.center();
      }
    }
  }

  private class ZoomListener implements MouseWheelListener {
    private double pendingWheel;
    private Point pendingAnchor;
    private final Timer frameTimer = new Timer(16, e -> applyAppearanceWheel());

    ZoomListener() {
      frameTimer.setRepeats(false);
    }

    private void applyAppearanceWheel() {
      final double rotation = pendingWheel;
      final Point anchor = pendingAnchor;
      pendingWheel = 0;
      pendingAnchor = null;
      if (zoomModel == null || rotation == 0 || !isShowing()) return;
      final var options = zoomModel.getZoomOptions();
      final double old = zoomModel.getZoomFactor();
      final double value = Math.max(options.get(0) / 100.0,
          Math.min(options.get(options.size() - 1) / 100.0,
              Math.rint(old * Math.pow(1.12, -rotation) * 100.0) / 100.0));
      appearanceZoomAnchor = anchor;
      try {
        // The appearance listener applies the cursor anchor in one pass.
        zoomModel.setZoomFactor(value);
      } finally {
        appearanceZoomAnchor = null;
      }
    }

    @Override
    public void mouseWheelMoved(MouseWheelEvent mwe) {
      if (zoomModel == null) return;
      if (mwe.isControlDown() && isAppearanceEditor()) {
        pendingWheel += mwe.getPreciseWheelRotation();
        pendingAnchor = SwingUtilities.convertPoint(
            mwe.getComponent(), mwe.getPoint(), getViewport());
        if (!frameTimer.isRunning()) frameTimer.start();
        mwe.consume();
        return;
      }
      if (mwe.isControlDown()) {
        var zoom = zoomModel.getZoomFactor();
        final var opts = zoomModel.getZoomOptions();
        if (mwe.getWheelRotation() < 0) { // ZOOM IN
          zoom += 0.1;
          final var max = opts.get(opts.size() - 1) / 100.0;
          zoomModel.setZoomFactor(Math.min(zoom, max), mwe);
        } else { // ZOOM OUT
          zoom -= 0.1;
          final var min = opts.get(0) / 100.0;
          zoomModel.setZoomFactor(Math.max(zoom, min), mwe);
        }
      } else if (mwe.isShiftDown()) {
        getHorizontalScrollBar()
            .setValue(scrollValue(getHorizontalScrollBar(), mwe.getWheelRotation()));
      } else {
        getVerticalScrollBar()
            .setValue(scrollValue(getVerticalScrollBar(), mwe.getWheelRotation()));
      }
    }

    private int scrollValue(JScrollBar bar, int val) {
      if (val > 0) {
        if (bar.getValue() < bar.getMaximum() + val * 2 * bar.getBlockIncrement()) {
          return bar.getValue() + val * 2 * bar.getBlockIncrement();
        }
      } else {
        if (bar.getValue() > bar.getMinimum() + val * 2 * bar.getBlockIncrement()) {
          return bar.getValue() + val * 2 * bar.getBlockIncrement();
        }
      }
      return 0;
    }
  }
}
