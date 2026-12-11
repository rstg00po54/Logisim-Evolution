/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.draw.canvas;

import com.cburch.draw.model.CanvasModel;
import com.cburch.draw.model.CanvasObject;
import com.cburch.draw.undo.UndoAction;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.prefs.AppPreferences;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.util.Objects;
import javax.swing.UIManager;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;

public class Canvas extends JComponent {
  public static final String TOOL_PROPERTY = "tool";
  public static final String MODEL_PROPERTY = "model";
  private static final long serialVersionUID = 1L;
  private final CanvasListener listener;
  private CanvasModel model;
  private ActionDispatcher dispatcher;
  private Selection selection;
  private Location tooltipLocation;
  private String tooltipName;

  public Canvas() {
    model = null;
    listener = new CanvasListener(this);
    selection = new Selection();

    addMouseListener(listener);
    addMouseMotionListener(listener);
    addKeyListener(listener);
    setPreferredSize(new Dimension(200, 200));
  }

  public void doAction(UndoAction action) {
    dispatcher.doAction(action);
  }

  public CanvasModel getModel() {
    return model;
  }

  public Selection getSelection() {
    return selection;
  }

  protected void setSelection(Selection value) {
    selection = value;
    repaint();
  }

  public CanvasTool getTool() {
    return listener.getTool();
  }

  public void setTool(CanvasTool value) {
    CanvasTool oldValue = listener.getTool();
    if (value != oldValue) {
      listener.setTool(value);
      firePropertyChange(TOOL_PROPERTY, oldValue, value);
    }
  }

  // FIXME: if this is **must** be overriden (as per code comment), then we need to turn this into
  // abstract class.
  public double getZoomFactor() {
    return 1.0; // subclass will have to override this
  }

  public int worldToCanvasPixel(int coordinate) {
    return (int) Math.round(coordinate * getZoomFactor());
  }

  protected void paintBackground(Graphics g) {
    if (AppPreferences.AntiAliassing.getBoolean()) {
      final var g2 = (Graphics2D) g;
      g2.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    }
    g.clearRect(0, 0, getWidth(), getHeight());
  }

  @Override
  public void paintComponent(Graphics g) {
    paintBackground(g);
    paintForeground(g);
    paintTooltip(g);
  }

  public void setTooltip(Location loc, String name) {
    if (Objects.equals(tooltipLocation, loc) && Objects.equals(tooltipName, name)) return;
    tooltipLocation = loc;
    tooltipName = name;
    repaint(getVisibleRect());
  }

  private void paintTooltip(Graphics g) {
    if (tooltipLocation == null || tooltipName == null || tooltipName.isBlank()) return;
    final var view = getVisibleRect();
    if (view.width < 20 || view.height < 20) return;
    final var copy = g.create();
    try {
      // Tooltips are UI overlays, not schematic shapes: never scale their font with zoom.
      final var uiFont = UIManager.getFont("ToolTip.font");
      copy.setFont(uiFont == null ? new Font(Font.SANS_SERIF, Font.PLAIN, 12) : uiFont);
      if (copy instanceof Graphics2D g2) {
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
            RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      }
      final var fm = copy.getFontMetrics();
      String text = tooltipName;
      final int maxTextWidth = Math.max(1, view.width - 20);
      if (fm.stringWidth(text) > maxTextWidth) {
        while (text.length() > 1 && fm.stringWidth(text + "…") > maxTextWidth) {
          text = text.substring(0, text.offsetByCodePoints(text.length(), -1));
        }
        text += "…";
      }
      final int width = Math.min(view.width - 4, fm.stringWidth(text) + 12);
      final int height = Math.min(view.height - 4, fm.getHeight() + 8);
      final int anchorX = worldToCanvasPixel(tooltipLocation.getX());
      final int anchorY = worldToCanvasPixel(tooltipLocation.getY());
      int x = anchorX + 12;
      int y = anchorY + 12;
      if (x + width > view.x + view.width - 2) x = anchorX - width - 12;
      if (y + height > view.y + view.height - 2) y = anchorY - height - 12;
      x = Math.max(view.x + 2, Math.min(x, view.x + view.width - width - 2));
      y = Math.max(view.y + 2, Math.min(y, view.y + view.height - height - 2));
      final boolean dark = AppPreferences.isDarkTheme(AppPreferences.LookAndFeel.get());
      copy.setColor(dark ? new Color(0x242a2d) : new Color(0xf5f5f5));
      copy.fillRoundRect(x, y, width, height, 8, 8);
      copy.setColor(dark ? new Color(0x59666c) : new Color(0xaaaaaa));
      copy.drawRoundRect(x, y, width - 1, height - 1, 8, 8);
      copy.setColor(dark ? new Color(0xe6e9e6) : new Color(0x222222));
      copy.clipRect(x + 4, y + 2, Math.max(1, width - 8), Math.max(1, height - 4));
      copy.drawString(text, x + 6, y + 4 + fm.getAscent());
    } finally {
      copy.dispose();
    }
  }

  protected void paintForeground(Graphics g) {
    final var canvasModel = this.model;
    final var tool = listener.getTool();
    if (canvasModel != null) {
      final var dup = g.create();
      canvasModel.paint(g, selection);
      dup.dispose();
    }
    if (tool != null) {
      var dup = g.create();
      tool.draw(this, dup);
      dup.dispose();
    }
  }

  public void repaintCanvasCoords(int x, int y, int width, int height) {
    repaint(x, y, width, height);
  }

  public void setModel(CanvasModel value, ActionDispatcher dispatcher) {
    final var oldValue = model;
    if (oldValue != null) {
      if (!oldValue.equals(value)) {
        oldValue.removeCanvasModelListener(listener);
      }
    }
    model = value;
    this.dispatcher = dispatcher;
    if (value != null) {
      value.addCanvasModelListener(listener);
    }

    selection.clearSelected();
    repaint();
    firePropertyChange(MODEL_PROPERTY, oldValue, value);
  }

  protected JPopupMenu showPopupMenu(MouseEvent e, CanvasObject clicked) {
    return null; // subclass will override if it supports popup menus
  }

  // FIXME: if this is **must** be overriden (as per code comment), then we need to turn this into
  // abstract class.
  public int snapX(int x) {
    return x; // subclass will have to override this
  }

  // FIXME: if this is **must** be overriden (as per code comment), then we need to turn this into
  // abstract class.
  public int snapY(int y) {
    return y; // subclass will have to override this
  }

  /** Appearance artwork may use a finer grid than electrical ports. */
  public boolean usesHalfGridForRectangles() {
    return false;
  }

  public static int snapHalfGrid(int coordinate) {
    return (int) (Math.round(coordinate / 5.0) * 5);
  }

  public void toolGestureComplete(CanvasTool tool, CanvasObject created) {
    // nothing to do - subclass may override
  }
}
