/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.main;

import static com.cburch.logisim.gui.Strings.S;

import com.cburch.contracts.BaseMouseInputListenerContract;
import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitEvent;
import com.cburch.logisim.circuit.CircuitListener;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.circuit.Simulator;
import com.cburch.logisim.circuit.SubcircuitFactory;
import com.cburch.logisim.circuit.Wire;
import com.cburch.logisim.circuit.WireSet;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.comp.ComponentUserEvent;
import com.cburch.logisim.comp.EndData;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.AttributeEvent;
import com.cburch.logisim.data.AttributeListener;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.file.LibraryEvent;
import com.cburch.logisim.file.LibraryListener;
import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.file.MouseMappings;
import com.cburch.logisim.file.Options;
import com.cburch.logisim.gui.generic.CanvasPane;
import com.cburch.logisim.gui.generic.CanvasPaneContents;
import com.cburch.logisim.gui.generic.GridPainter;
import com.cburch.logisim.instance.InstanceComponent;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.std.base.BaseLibrary;
import com.cburch.logisim.std.memory.Register;
import com.cburch.logisim.proj.Project;
import com.cburch.logisim.proj.ProjectEvent;
import com.cburch.logisim.proj.ProjectListener;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.std.dsp.DspInstrument;
import com.cburch.logisim.std.wiring.LogicAnalyzer;
import com.cburch.logisim.std.wiring.Tunnel;
import com.cburch.logisim.tools.AddTool;
import com.cburch.logisim.tools.EditTool;
import com.cburch.logisim.tools.Library;
import com.cburch.logisim.tools.PokeTool;
import com.cburch.logisim.tools.SelectTool;
import com.cburch.logisim.tools.SetAttributeAction;
import com.cburch.logisim.tools.TextTool;
import com.cburch.logisim.tools.Tool;
import com.cburch.logisim.tools.ToolTipMaker;
import com.cburch.logisim.util.GraphicsUtil;
import com.cburch.logisim.util.LocaleListener;
import com.cburch.logisim.util.LocaleManager;
import com.cburch.logisim.util.StringGetter;
import com.cburch.logisim.vhdl.base.HdlModel;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.AdjustmentEvent;
import java.awt.event.AdjustmentListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.awt.font.TextHitInfo;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.im.InputMethodRequests;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.text.AttributedCharacterIterator;
import java.text.AttributedString;
import java.util.List;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.JViewport;
import javax.swing.Timer;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

public class Canvas extends JPanel
    implements LocaleListener, CanvasPaneContents, AdjustmentListener, InputMethodRequests {

  public static final byte ZOOM_BUTTON_SIZE = 52;
  public static final byte ZOOM_BUTTON_MARGIN = 30;
  public static final Color HALO_COLOR = new Color(255, 0, 255);
  // don't bother to update the size if it hasn't changed more than this
  static final double SQRT_2 = Math.sqrt(2.0);
  private static final long serialVersionUID = 1L;
  // Fixed logical page, centered at world (0,0). A launch-time override
  // permits opening older projects that used the previous larger virtual range.
  public static final int VIRTUAL_ORIGIN = 10 * (Math.max(1_000,
      Math.min(1_000_000, Integer.getInteger("logisim.canvas.halfSize", 50_000))) / 10);
  public static final int LOGICAL_CANVAS_SIZE = 2 * VIRTUAL_ORIGIN;
  private static final int BUTTONS_MASK =
      InputEvent.BUTTON1_DOWN_MASK | InputEvent.BUTTON2_DOWN_MASK | InputEvent.BUTTON3_DOWN_MASK;
  private static final int AUTO_PAN_MARGIN = 32;
  private static final int AUTO_PAN_MIN_STEP = 4;
  private static final int AUTO_PAN_MAX_STEP = 16;
  private static final int AUTO_PAN_DELAY = 40;
  private static final Color DEFAULT_ERROR_COLOR = new Color(192, 0, 0);
  private static final Color OSC_ERR_COLOR = DEFAULT_ERROR_COLOR;
  private static final Color SIM_EXCEPTION_COLOR = DEFAULT_ERROR_COLOR;
  private static final Font ERR_MSG_FONT = new Font("Sans Serif", Font.BOLD, 18);
  private static final Color TICK_RATE_COLOR = new Color(0, 0, 92, 92);
  private static final Font TICK_RATE_FONT = new Font("Monospaced", Font.PLAIN, 28);
  private static final Color SINGLE_STEP_MSG_COLOR = Color.BLUE;
  private static final Font SINGLE_STEP_MSG_FONT = new Font("Sans Serif", Font.BOLD, 12);
  public static final Color DEFAULT_ZOOM_BUTTON_COLOR = Color.WHITE;
  private static final float FONT_SIZE = 10f;
  // public static BufferedImage image;
  private final Project proj;
  private final Selection selection;
  private final MyListener myListener = new MyListener();
  private final MyViewport viewport = new MyViewport();
  private final MyProjectListener myProjectListener = new MyProjectListener();
  private final TickCounter tickCounter;
  private final CanvasPaintCoordinator paintCoordinator;
  private final CanvasPainter painter;
  private final Timer autoPanTimer;
  private final Timer arrowUpdateTimer;
  private static final boolean PROFILE_INPUT = Boolean.getBoolean("logisim.canvas.profile");
  private long lastInputNanos;
  private double lastInputQueueMs;
  private String lastInputKind;
  private final Object repaintLock = new Object(); // for waitForRepaintDone
  private int autoPanDeltaX;
  private int autoPanDeltaY;
  private Tool dragTool;
  private Tool tempTool;
  private MouseMappings mappings;
  private CanvasPane canvasPane;
  private volatile boolean inPaint = false; // only for within paintComponent

  /** Hide only the original label in this canvas's live drag preview. */
  public boolean isDraggingRegisterLabel(Component component) {
    final var drag = myListener.labelDrag;
    return drag != null && drag.moved && drag.component == component
        && drag.circuit == getCircuit();
  }

  private void paintRegisterLabelGuides(Graphics2D g) {
    final var drag = myListener.labelDrag;
    // The association line is a transient drag preview, never a static overlay.
    if (drag != null && drag.moved && drag.circuit == getCircuit()
        && (proj.getTool() instanceof EditTool || proj.getTool() instanceof SelectTool)) {
      drag.paint(g, getZoomFactor());
    }
  }

  private static Bounds registerVisibleBody(InstanceComponent component) {
    if (component.getFactory() instanceof Register
        && component.getAttributeSet().getValue(StdAttr.APPEARANCE) != StdAttr.APPEAR_CLASSIC) {
      final var loc = component.getLocation();
      // Match Register.drawRegisterEvolution's actual rectangle, not the
      // larger hit box which also includes leads and empty label space.
      return Bounds.create(loc.getX() + 10, loc.getY() + 20, 40, 60);
    }
    return component.getBounds();
  }

  private static void drawRegisterLabelGuide(Graphics2D g, Bounds label, Bounds body, double zoom) {
    if (!Double.isFinite(zoom) || zoom <= 0) return;
    final double lx = label.getX() + label.getWidth() / 2.0;
    final double ly = label.getY() + label.getHeight() / 2.0;
    final double bx = body.getX() + body.getWidth() / 2.0;
    final double by = body.getY() + body.getHeight() / 2.0;
    final double dx = bx - lx, dy = by - ly;
    if (dx == 0 && dy == 0) return;
    final double pad = 1.0 / zoom;
    final double a = Math.min(
        dx == 0 ? Double.POSITIVE_INFINITY : (label.getWidth() / 2.0 + pad) / Math.abs(dx),
        dy == 0 ? Double.POSITIVE_INFINITY : (label.getHeight() / 2.0 + pad) / Math.abs(dy));
    final double b = Math.min(
        dx == 0 ? Double.POSITIVE_INFINITY : (body.getWidth() / 2.0) / Math.abs(dx),
        dy == 0 ? Double.POSITIVE_INFINITY : (body.getHeight() / 2.0) / Math.abs(dy));
    // When the label overlaps the body, point farther into the body
    // instead of dropping the guide solely because the rectangles touch.
    final double end = a + b < 1 ? 1 - b : 1;
    if (end <= a) return;
    final double length = Math.hypot(dx, dy) * (end - a) * zoom;
    final float dash = (float) (Math.min(6.0, Math.max(1.0, length / 3.0)) / zoom);
    final var copy = (Graphics2D) g.create();
    try {
      final var bg = new Color(AppPreferences.GRID_BG_COLOR.get());
      final boolean dark = 299 * bg.getRed() + 587 * bg.getGreen() + 114 * bg.getBlue() < 128000;
      copy.setColor(dark ? new Color(0xf0f0f0) : new Color(0x505050));
      copy.setStroke(new BasicStroke((float) (1.5 / zoom), BasicStroke.CAP_BUTT,
          BasicStroke.JOIN_ROUND, 10f, new float[] {dash, dash * 0.7f}, 0));
      copy.draw(new Line2D.Double(lx + a * dx, ly + a * dy,
          lx + end * dx, ly + end * dy));
    } finally {
      copy.dispose();
    }
  }

  /** A label-only gesture; never changes component placement or wire topology. */
  private static final class RegisterLabelDrag {
    private final Circuit circuit;
    private final InstanceComponent component;
    private final MouseEvent press;
    private final int startX;
    private final int startY;
    private int x;
    private int y;
    private boolean moved;

    private RegisterLabelDrag(Circuit circuit, InstanceComponent component,
        MouseEvent press, Bounds label) {
      this.circuit = circuit;
      this.component = component;
      this.press = press;
      this.startX = label.getCenterX();
      this.startY = label.getCenterY();
      this.x = startX;
      this.y = startY;
    }

    static RegisterLabelDrag begin(Canvas canvas, MouseEvent e) {
      final var circuit = canvas.getCircuit();
      if (circuit == null || !canvas.getProject().getLogisimFile().contains(circuit)) return null;
      final var g = canvas.getGraphics();
      if (g == null) return null;
      try {
        for (final var comp : circuit.getNonWires()) {
          if (!(comp instanceof InstanceComponent instance)
              || !instance.getAttributeSet().containsAttribute(Register.ATTR_LABEL_OFFSET)) continue;
          final var label = instance.getLabelBounds(g);
          if (label.getWidth() > 0 && label.getHeight() > 0
              && label.contains(e.getX(), e.getY())) {
            return new RegisterLabelDrag(circuit, instance, e, label);
          }
        }
      } finally {
        g.dispose();
      }
      return null;
    }

    boolean isClick() {
      return !moved;
    }

    void update(MouseEvent e) {
      final int dx = e.getX() - press.getX(), dy = e.getY() - press.getY();
      moved |= Math.abs(dx) + Math.abs(dy) > 2;
      if (!moved) return;
      x = Canvas.snapXToGrid(startX + dx);
      y = Canvas.snapYToGrid(startY + dy);
    }

    void paint(Graphics2D g, double zoom) {
      if (!moved) return;
      final var attrs = component.getAttributeSet();
      final var text = attrs.getValue(StdAttr.LABEL);
      if (text == null || text.isEmpty()) return;
      g.setFont(attrs.getValue(StdAttr.LABEL_FONT));
      final var fm = g.getFontMetrics();
      final int w = fm.stringWidth(text), h = fm.getAscent() + fm.getDescent();
      drawRegisterLabelGuide(g, Bounds.create(x - w / 2, y - h / 2, w, h),
          registerVisibleBody(component), zoom);
      g.setColor(StdAttr.getDefaultLabelColor());
      GraphicsUtil.drawText(g, text, x, y, GraphicsUtil.H_CENTER, GraphicsUtil.V_CENTER_OVERALL);
    }

    void finish(Canvas canvas) {
      if (!moved || canvas.getCircuit() != circuit || !circuit.contains(component)
          || !canvas.getProject().getLogisimFile().contains(circuit)) return;
      final var origin = component.getLocation();
      final var offset = Location.create(x - origin.getX(), y - origin.getY(), false);
      final var action = new SetAttributeAction(circuit, new StringGetter() {
        @Override public String toString() {
          return "Move register label";
        }
      });
      action.set(component, Register.ATTR_LABEL_OFFSET, offset.toString());
      canvas.getProject().doAction(action);
    }
  }

  public Canvas(Project proj) {
    this.proj = proj;
    this.selection = new Selection(proj, this);
    this.painter = new CanvasPainter(this);
    this.paintCoordinator = new CanvasPaintCoordinator(this);
    this.mappings = proj.getOptions().getMouseMappings();
    this.canvasPane = null;
    this.tickCounter = new TickCounter();
    this.autoPanTimer = new Timer(AUTO_PAN_DELAY, event -> autoPanPreview());
    this.autoPanTimer.setCoalesce(true);
    this.arrowUpdateTimer = new Timer(16, event -> updateArrows());
    this.arrowUpdateTimer.setRepeats(false);

    // font size scales with OS display scaling on some OSes (not Windows)
    // so force a fixed font size, without forcing a whole font
    this.setFont(this.getFont().deriveFont(FONT_SIZE));
    enableInputMethods(true);

    setBackground(new Color(AppPreferences.CANVAS_BG_COLOR.get()));
    addMouseListener(myListener);
    addMouseMotionListener(myListener);
    addMouseWheelListener(myListener);
    addKeyListener(myListener);

    proj.addProjectListener(myProjectListener);
    proj.addLibraryListener(myProjectListener);
    proj.addCircuitListener(myProjectListener);
    proj.getSimulator().addSimulatorListener(tickCounter);
    selection.addListener(myProjectListener);
    LocaleManager.addLocaleListener(this);

    final var options = proj.getOptions().getAttributeSet();
    options.addAttributeListener(myProjectListener);
    AppPreferences.COMPONENT_TIPS.addPropertyChangeListener(myListener);
    AppPreferences.GATE_SHAPE.addPropertyChangeListener(myListener);
    AppPreferences.SHOW_TICK_RATE.addPropertyChangeListener(myListener);
    AppPreferences.CANVAS_BG_COLOR.addPropertyChangeListener(myListener);
    loadOptions(options);
  }

  @Override
  public Rectangle getTextLocation(TextHitInfo offset) {
    final var caret = getActiveTextCaret();
    final var graphics = getGraphics();
    final Rectangle bounds;
    try {
      bounds = caret == null ? null : caret.getCaretBounds(graphics);
    } finally {
      if (graphics != null) graphics.dispose();
    }
    final var location = isShowing() ? getLocationOnScreen() : new Point(0, 0);
    if (bounds == null) {
      return new Rectangle(
          location.x, location.y, 1, getFontMetrics(getFont()).getHeight());
    }
    final var zoom = getZoomFactor();
    return new Rectangle(
        location.x + worldToCanvasPixel(bounds.x),
        location.y + worldToCanvasPixel(bounds.y),
        Math.max(1, (int) Math.ceil(bounds.width * zoom)),
        Math.max(1, (int) Math.ceil(bounds.height * zoom)));
  }

  @Override
  public TextHitInfo getLocationOffset(int x, int y) {
    return null;
  }

  @Override
  public int getInsertPositionOffset() {
    return getActiveTextCaret() == null ? 0 : getActiveTextCaret().getInsertPositionOffset();
  }

  @Override
  public AttributedCharacterIterator getCommittedText(
      int beginIndex, int endIndex, AttributedCharacterIterator.Attribute[] attributes) {
    final var text = getActiveTextCaret() == null ? "" : getActiveTextCaret().getCaretText();
    if (beginIndex < 0 || endIndex < beginIndex || endIndex > text.length()) {
      throw new IllegalArgumentException("invalid committed-text range");
    }
    return new AttributedString(text.substring(beginIndex, endIndex)).getIterator();
  }

  @Override
  public int getCommittedTextLength() {
    return getActiveTextCaret() == null ? 0 : getActiveTextCaret().getCaretText().length();
  }

  @Override
  public AttributedCharacterIterator getSelectedText(
      AttributedCharacterIterator.Attribute[] attributes) {
    final var caret = getActiveTextCaret();
    final var selectedText = caret == null ? null : caret.getSelectedText();
    return selectedText == null ? null : new AttributedString(selectedText).getIterator();
  }

  @Override
  public AttributedCharacterIterator cancelLatestCommittedText(
      AttributedCharacterIterator.Attribute[] attributes) {
    return null;
  }

  @Override
  public InputMethodRequests getInputMethodRequests() {
    return this;
  }

  private TextTool getActiveTextCaret() {
    return proj.getTool() instanceof TextTool textTool ? textTool : null;
  }

  public static boolean autoZoomButtonClicked(final Dimension sz,
                                              final double x, final double y) {
    return Point2D.distance(
            x,
            y,
            sz.width - ZOOM_BUTTON_SIZE / 2 - ZOOM_BUTTON_MARGIN,
            sz.height - ZOOM_BUTTON_MARGIN - ZOOM_BUTTON_SIZE / 2)
        <= ZOOM_BUTTON_SIZE / 2;
  }

  public static void paintAutoZoomButton(final Graphics g,
                                         final Dimension sz, final Color zoomButtonColor) {
    final var oldColor = g.getColor();
    g.setColor(TICK_RATE_COLOR);
    g.fillOval(
            sz.width - ZOOM_BUTTON_SIZE - 33,
            sz.height - ZOOM_BUTTON_SIZE - 33,
            ZOOM_BUTTON_SIZE + 6,
            ZOOM_BUTTON_SIZE + 6);
    g.setColor(zoomButtonColor);
    g.fillOval(
        sz.width - ZOOM_BUTTON_SIZE - 30,
        sz.height - ZOOM_BUTTON_SIZE - 30,
        ZOOM_BUTTON_SIZE,
        ZOOM_BUTTON_SIZE);
    g.setColor(Value.unknownColor);
    GraphicsUtil.switchToWidth(g, 3);
    int width = sz.width - ZOOM_BUTTON_MARGIN;
    int height = sz.height - ZOOM_BUTTON_MARGIN;
    g.drawOval(
            width - ZOOM_BUTTON_SIZE * 3 / 4,
            height - ZOOM_BUTTON_SIZE * 3 / 4,
            ZOOM_BUTTON_SIZE / 2,
            ZOOM_BUTTON_SIZE / 2);
    g.drawLine(
        width - ZOOM_BUTTON_SIZE / 4 + 4,
        height - ZOOM_BUTTON_SIZE / 2,
        width - ZOOM_BUTTON_SIZE * 3 / 4 - 4,
        height - ZOOM_BUTTON_SIZE / 2);
    g.drawLine(
        width - ZOOM_BUTTON_SIZE / 2,
        height - ZOOM_BUTTON_SIZE / 4 + 4,
        width - ZOOM_BUTTON_SIZE / 2,
        height - ZOOM_BUTTON_SIZE * 3 / 4 - 4);
    g.setColor(oldColor);
  }

  public static void snapToGrid(final MouseEvent e) {
    final var oldX = e.getX();
    final var oldY = e.getY();
    final var newX = snapXToGrid(oldX);
    final var newY = snapYToGrid(oldY);
    e.translatePoint(newX - oldX, newY - oldY);
  }

  //
  // static methods
  //
  private static int snapCoordinate(int value, int step) {
    return (int) (Math.round(Math.abs((long) value) / (double) step)
        * step * (value < 0 ? -1 : 1));
  }

  public static int snapXToGrid(int x) {
    return snapCoordinate(x, AppPreferences.LAYOUT_GRID_SPACING.get() == 10.0 ? 10 : 5);
  }

  public static int snapYToGrid(int y) {
    return snapXToGrid(y);
  }

  /** Existing fine-grid terminals remain reachable even in the coarse grid mode. */
  public static Location snapWiringLocation(Canvas canvas, int x, int y) {
    final var fine = Location.create(snapCoordinate(x, 5), snapCoordinate(y, 5), false);
    final var circuit = canvas.getCircuit();
    if (circuit != null) {
      if (!circuit.getComponents(fine).isEmpty()) return fine;
      for (final var wire : circuit.getWires()) {
        if (wire.contains(fine)) return fine;
      }
    }
    return Location.create(snapXToGrid(x), snapYToGrid(y), false);
  }

  public static void snapWiringToGrid(Canvas canvas, MouseEvent e) {
    final var loc = snapWiringLocation(canvas, e.getX(), e.getY());
    e.translatePoint(loc.getX() - e.getX(), loc.getY() - e.getY());
  }

  public CanvasPane getCanvasPane() {
    return canvasPane;
  }

  //
  // CanvasPaneContents methods
  //
  @Override
  public void setCanvasPane(final CanvasPane value) {
    canvasPane = value;
    canvasPane.setViewport(viewport);
    canvasPane.getHorizontalScrollBar().addAdjustmentListener(this);
    canvasPane.getVerticalScrollBar().addAdjustmentListener(this);
    viewport.setView(this);
    setOpaque(false);
    computeSize(true);
  }

  @Override
  public void center() {
    if (canvasPane == null || proj.getCurrentCircuit() == null) return;
    final var g = getGraphics();
    final Bounds bounds;
    try {
      bounds = g == null ? proj.getCurrentCircuit().getBounds()
          : proj.getCurrentCircuit().getBounds(g);
    } finally {
      if (g != null) g.dispose();
    }
    final var extent = canvasPane.getViewport().getExtentSize();
    final int cx = bounds == Bounds.EMPTY_BOUNDS ? 0 : bounds.getX() + bounds.getWidth() / 2;
    final int cy = bounds == Bounds.EMPTY_BOUNDS ? 0 : bounds.getY() + bounds.getHeight() / 2;
    setScrollBar(worldToCanvasPixel(cx) - extent.width / 2,
        worldToCanvasPixel(cy) - extent.height / 2);
  }

  public int getCanvasOriginPixels() {
    return canvasPane == null ? 0 : (int) Math.round(VIRTUAL_ORIGIN * getZoomFactor());
  }

  public int worldToCanvasPixel(int coordinate) {
    return getCanvasOriginPixels() + (int) Math.round(coordinate * getZoomFactor());
  }

  public int canvasPixelToWorld(int coordinate) {
    return (int) Math.round((coordinate - getCanvasOriginPixels()) / getZoomFactor());
  }

  public void closeCanvas() {
    clearTunnelTrace();
    hidePortHover();
    painter.clearRasterCache();
    stopAutoPan();
    arrowUpdateTimer.stop();
    // paintCoordinator.requestStop();
  }

  private void completeAction() {
    if (proj.getCurrentCircuit() == null) return;
    // Poke/tool changes can modify display state without a propagation.
    invalidateRasterCache();
    computeSize(false);
    // After any interaction, nudge the simulator, which in autoPropagate mode
    // will (if needed) eventually, fire a propagateCompleted event, which will
    // cause a repaint. If not in autoPropagate mode, do the repaint here
    // instead.
    if (!proj.getSimulator().nudge()) paintCoordinator.requestRepaint();
  }

  public void computeSize(final boolean immediate) {
    // The page size no longer depends on circuit bounds. Adding a component,
    // moving wires, or propagating signals cannot expand the virtual surface.
    final var dim = canvasPane == null
        ? new Dimension(LOGICAL_CANVAS_SIZE, LOGICAL_CANVAS_SIZE)
        : canvasPane.supportPreferredSize(LOGICAL_CANVAS_SIZE, LOGICAL_CANVAS_SIZE);
    if (!dim.equals(getPreferredSize())) setPreferredSize(dim);
  }

  public Rectangle getViewableBaseRect() {
    Rectangle viewableBase;
    if (canvasPane != null) {
      viewableBase = canvasPane.getViewport().getViewRect();
    } else {
      final var bds = proj.getCurrentCircuit().getBounds();
      viewableBase = new Rectangle(0, 0, bds.getWidth(), bds.getHeight());
    }
    return viewableBase;
  }

  public Rectangle getViewableRect() {
    final var view = getViewableBaseRect();
    final var zoom = getZoomFactor();
    final var origin = getCanvasOriginPixels();
    final int x = (int) Math.floor((view.x - origin) / zoom);
    final int y = (int) Math.floor((view.y - origin) / zoom);
    final int right = (int) Math.ceil((view.x + view.width - origin) / zoom);
    final int bottom = (int) Math.ceil((view.y + view.height - origin) / zoom);
    return new Rectangle(x, y, right - x, bottom - y);
  }

  void computeViewportContents() {
    final var exceptions = proj.getCurrentCircuit().getWidthIncompatibilityData();
    if (exceptions == null || exceptions.size() == 0) {
      viewport.setWidthMessage(null);
      return;
    }
    viewport.setWidthMessage(
        S.get("canvasWidthError") + (exceptions.size() == 1 ? "" : " (" + exceptions.size() + ")"));
    viewport.clearArrows();
    for (final var ex : exceptions) {
      final var p = ex.getPoint(0);
      setArrows(p.getX(), p.getY(), p.getX(), p.getY(), false, false);
    }
  }

  //
  // access methods
  //
  public Circuit getCircuit() {
    return proj.getCurrentCircuit();
  }

  public HdlModel getCurrentHdl() {
    return proj.getCurrentHdl();
  }

  public CircuitState getCircuitState() {
    return proj.getCircuitState();
  }

  Tool getDragTool() {
    return dragTool;
  }

  public StringGetter getErrorMessage() {
    return viewport.errorMessage;
  }

  MyViewport getViewport() {
    return viewport;
  }

  public void updatePreviewAutoPan(int x, int y) {
    if (canvasPane == null) {
      return;
    }

    final var view = canvasPane.getViewport().getViewRect();
    final var deltaX = autoPanDelta(worldToCanvasPixel(x), view.x, view.width);
    final var deltaY = autoPanDelta(worldToCanvasPixel(y), view.y, view.height);
    autoPanDeltaX = deltaX;
    autoPanDeltaY = deltaY;

    if (deltaX == 0 && deltaY == 0) {
      stopAutoPan();
    } else if (!autoPanTimer.isRunning()) {
      autoPanTimer.start();
    }
  }

  public void stopAutoPan() {
    autoPanTimer.stop();
    autoPanDeltaX = 0;
    autoPanDeltaY = 0;
  }

  static int autoPanDelta(int pointer, int viewStart, int viewExtent) {
    final var offset = pointer - viewStart;
    if (offset < AUTO_PAN_MARGIN) {
      return -autoPanStep(AUTO_PAN_MARGIN - offset);
    }

    final var trailingEdge = viewExtent - AUTO_PAN_MARGIN;
    if (offset >= trailingEdge) {
      return autoPanStep(offset - trailingEdge + 1);
    }
    return 0;
  }

  private static int autoPanStep(int depth) {
    final var boundedDepth = Math.min(AUTO_PAN_MARGIN, Math.max(1, depth));
    return AUTO_PAN_MIN_STEP
        + (AUTO_PAN_MAX_STEP - AUTO_PAN_MIN_STEP) * boundedDepth / AUTO_PAN_MARGIN;
  }

  private void autoPanPreview() {
    if (canvasPane == null || !(proj.getTool() instanceof AddTool tool)) {
      stopAutoPan();
      return;
    }

    final var horizontal = canvasPane.getHorizontalScrollBar();
    final var vertical = canvasPane.getVerticalScrollBar();
    final var oldX = horizontal.getValue();
    final var oldY = vertical.getValue();
    horizontal.setValue(oldX + autoPanDeltaX);
    vertical.setValue(oldY + autoPanDeltaY);
    if (horizontal.getValue() == oldX && vertical.getValue() == oldY) {
      stopAutoPan();
      return;
    }

    final var pointer = getMousePosition();
    if (pointer == null) {
      stopAutoPan();
      return;
    }

    final var event =
        new MouseEvent(
            this,
            MouseEvent.MOUSE_MOVED,
            System.currentTimeMillis(),
            0,
            pointer.x,
            pointer.y,
            0,
            false,
            MouseEvent.NOBUTTON);
    repairMouseEvent(event);
    tool.mouseMoved(this, getGraphics(), event);
  }

  public void setErrorMessage(final StringGetter message) {
    viewport.setErrorMessage(message, null);
  }

  public void setErrorMessage(final StringGetter message, final Color color) {
    viewport.setErrorMessage(message, color);
  }

  GridPainter getGridPainter() {
    return painter.getGridPainter();
  }

  Component getHaloedComponent() {
    return painter.getHaloedComponent();
  }

  public int getHorizontalScrollBar() {
    return canvasPane.getHorizontalScrollBar().getValue();
  }

  public int getVerticalScrollBar() {
    return canvasPane.getVerticalScrollBar().getValue();
  }

  public void setVerticalScrollBar(int posY) {
    canvasPane.getVerticalScrollBar().setValue(posY);
  }

  @Override
  public Dimension getPreferredScrollableViewportSize() {
    return new Dimension(1000, 700);
  }

  public Project getProject() {
    return proj;
  }

  private Tool findToolForShortcut(String toolId) {
    // Prefer the project toolbar instance so the selected icon and tool state stay in sync.
    for (final var tool : proj.getOptions().getToolbarData().getContents()) {
      if (tool != null && toolId.equals(tool.getName())) return tool;
    }
    // Keep the shortcuts available even if the user removed a tool from the visible toolbar.
    final var baseLibrary = proj.getLogisimFile().getLibrary(BaseLibrary._ID);
    return baseLibrary == null ? null : baseLibrary.getTool(toolId);
  }

  @Override
  public int getScrollableBlockIncrement(final Rectangle visibleRect,
                                         final int orientation, final int direction) {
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
  public int getScrollableUnitIncrement(final Rectangle visibleRect,
                                        final int orientation, final int direction) {
    return canvasPane.supportScrollableUnitIncrement(visibleRect, orientation, direction);
  }

  public Selection getSelection() {
    return selection;
  }

  @Override
  public String getToolTipText(final MouseEvent event) {
    final var pointer = getMousePosition();
    return pointer == null ? null : portHoverText(canvasPixelToWorld(pointer.x), canvasPixelToWorld(pointer.y));
  }

  private javax.swing.Popup portHoverPopup;
  private String portHoverPending;
  private final Timer portHoverTimer = new Timer(450, event -> showPortHover());

  // Keep tracing independent of selection, the poke tool and the cached circuit image.
  private record TunnelTrace(Circuit circuit, Component source, String label,
                             List<Component> peers, List<Wire> wires) {}

  private TunnelTrace tunnelTrace;

  private void clearTunnelTrace() {
    if (tunnelTrace == null) return;
    tunnelTrace = null;
    hidePortHover();
    repaintVisibleOnly();
  }

  private static String tunnelLabel(Component component) {
    return component.getAttributeSet().getValue(StdAttr.LABEL).trim();
  }

  private void updateTunnelTrace(int x, int y) {
    final var circuit = getCircuit();
    if (circuit == null) {
      clearTunnelTrace();
      return;
    }
    final var point = Location.create(x, y, false);
    if (tunnelTrace != null && tunnelTrace.circuit() == circuit
        && tunnelTrace.source().getBounds().contains(point, 1)) return;
    clearTunnelTrace();
    for (final var source : circuit.getNonWires()) {
      if (!(source.getFactory() instanceof Tunnel) || !source.getBounds().contains(point, 1)) continue;
      final var label = tunnelLabel(source);
      if (label.isEmpty()) continue;
      final var peers = new java.util.ArrayList<Component>();
      WireSet net = WireSet.EMPTY;
      for (final var other : circuit.getNonWires()) {
        if (!(other.getFactory() instanceof Tunnel) || !label.equals(tunnelLabel(other))) continue;
        peers.add(other);
        if (net == WireSet.EMPTY) {
          for (final var wire : circuit.getWires(other.getLocation())) {
            net = circuit.getWireSet(wire);
            break;
          }
        }
      }
      final var wires = new java.util.ArrayList<Wire>();
      if (net != WireSet.EMPTY) {
        for (final var wire : circuit.getWires()) {
          if (net.containsWire(wire)) wires.add(wire);
        }
      }
      tunnelTrace = new TunnelTrace(circuit, source, label, peers, wires);
      repaintVisibleOnly();
      return;
    }
  }

  private void paintTunnelTrace(Graphics graphics) {
    final var trace = tunnelTrace;
    if (trace == null || trace.circuit() != getCircuit()) return;
    final var g = (Graphics2D) graphics.create();
    try {
      final var view = getVisibleRect();
      final boolean dark = getBackground().getRed() + getBackground().getGreen()
          + getBackground().getBlue() < 384;
      final var peerColor = new Color(dark ? 0x38F4DF : 0x007F85);
      final var sourceColor = new Color(dark ? 0xFFBE49 : 0xC65700);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setStroke(new BasicStroke(7, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.setColor(new Color((peerColor.getRGB() & 0xffffff) | 0x89000000, true));
      for (final var wire : trace.wires()) {
        final var a = wire.getEnd0();
        final var b = wire.getEnd1();
        g.drawLine(worldToCanvasPixel(a.getX()), worldToCanvasPixel(a.getY()),
            worldToCanvasPixel(b.getX()), worldToCanvasPixel(b.getY()));
      }
      g.setStroke(new BasicStroke(3));
      for (final var peer : trace.peers()) {
        final var b = peer.getBounds();
        final int x = worldToCanvasPixel(b.getX()) - 5;
        final int y = worldToCanvasPixel(b.getY()) - 5;
        final int w = worldToCanvasPixel(b.getX() + b.getWidth()) - x + 5;
        final int h = worldToCanvasPixel(b.getY() + b.getHeight()) - y + 5;
        final var color = peer == trace.source() ? sourceColor : peerColor;
        if (view.intersects(x, y, w, h)) {
          g.setColor(new Color((color.getRGB() & 0xffffff) | 0x36000000, true));
          g.fillRoundRect(x, y, w, h, 10, 10);
          g.setColor(color);
          g.drawRoundRect(x, y, w, h, 10, 10);
        } else if (view.width > 48 && view.height > 48) {
          // Project the direction of an off-screen peer onto the viewport border.
          final double dx = x + w * .5 - view.getCenterX();
          final double dy = y + h * .5 - view.getCenterY();
          final double scale = Math.max(Math.abs(dx) / (view.width * .5 - 17),
              Math.abs(dy) / (view.height * .5 - 17));
          final var arrow = (Graphics2D) g.create();
          try {
            arrow.translate(view.getCenterX() + dx / scale, view.getCenterY() + dy / scale);
            arrow.rotate(Math.atan2(dy, dx));
            final var shape = new java.awt.Polygon(new int[] {10, -7, -4, -7},
                new int[] {0, -8, 0, 8}, 4);
            arrow.setColor(getBackground());
            arrow.draw(shape);
            arrow.setColor(color);
            arrow.fill(shape);
          } finally {
            arrow.dispose();
          }
        }
      }
    } finally {
      g.dispose();
    }
  }

  private String dspHoverText(Location loc) {
    final double radius = 8.0 / getZoomFactor();
    InstanceComponent target = null;
    int nearest = -1;
    double best = radius * radius;
    for (final var comp : getCircuit().getNonWires()) {
      if (!(comp instanceof InstanceComponent instance)
          || !instance.getBounds().contains(loc, (int) Math.ceil(radius) + 1)
          || !instance.getFactory().getName().startsWith("Dsp")) continue;
      if (target == null && instance.getBounds().contains(loc, 1)) target = instance;
      final var ends = instance.getEnds();
      for (int i = 0; i < ends.size(); i++) {
        final var point = ends.get(i).getLocation();
        final double dx = point.getX() - loc.getX();
        final double dy = point.getY() - loc.getY();
        final double distance = dx * dx + dy * dy;
        if (distance <= best) {
          target = instance;
          nearest = i;
          best = distance;
        }
      }
    }
    if (target == null) return null;
    final var html = new StringBuilder("<html><b>")
        .append(escapeHoverText(target.getFactory().getDisplayName())).append("</b>");
    final var ports = target.getInstance().getPorts();
    for (int i = 0; i < ports.size(); i++) {
      final var port = ports.get(i);
      final int bits = target.getEnd(i).getWidth().getWidth();
      final String direction = port.getType() == EndData.INPUT_ONLY ? "输入"
          : port.getType() == EndData.OUTPUT_ONLY ? "输出" : "双向";
      final String type = Circuit.isAnalogPort(target, i) ? "模拟波形 · Float32"
          : bits == 1 ? "数字逻辑 · 1 bit" : "数字数值 · " + bits + " bit";
      html.append("<br>");
      if (i == nearest) html.append("<b>");
      html.append(direction).append(" · ").append(type);
      final var description = port.getToolTip();
      if (description != null) html.append("　").append(escapeHoverText(description));
      if (i == nearest) html.append("</b>");
    }
    return html.append("</html>").toString();
  }

  private static String escapeHoverText(String text) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  private String portHoverText(int x, int y) {
    if (!AppPreferences.COMPONENT_TIPS.getBoolean() || getCircuit() == null) return null;
    final var e = new ComponentUserEvent(this, x, y);
    final var loc = Location.create(x, y, false);
    final var trace = tunnelTrace;
    if (trace != null && trace.circuit() == getCircuit()
        && trace.source().getBounds().contains(loc, 1)) {
      final int others = trace.peers().size() - 1;
      return "<html><b>" + escapeHoverText(trace.label()) + "</b> · "
          + (others == 0 ? "当前电路没有其他同名隧道" : "另有 " + others + " 个同名隧道") + "</html>";
    }
    final var dsp = dspHoverText(loc);
    if (dsp != null) return dsp;
    final var snapped = snapWiringLocation(this, x, y);
    for (final var point : new Location[] {loc, snapped}) {
      for (final var comp : getCircuit().getAllContaining(point)) {
        if (comp.getFeature(ToolTipMaker.class) instanceof ToolTipMaker maker) {
          final var tip = maker.getToolTip(e);
          if (tip != null) return tip;
        }
      }
    }
    return null;
  }

  private void hidePortHover() {
    portHoverTimer.stop();
    portHoverPending = null;
    if (portHoverPopup != null) {
      portHoverPopup.hide();
      portHoverPopup = null;
    }
  }

  private void updatePortHover(MouseEvent e) {
    final var tip = portHoverText(e.getX(), e.getY());
    if (java.util.Objects.equals(tip, portHoverPending)) return;
    hidePortHover();
    if (tip != null) {
      portHoverPending = tip;
      portHoverTimer.setRepeats(false);
      portHoverTimer.restart();
    }
  }

  private void showPortHover() {
    final var pointer = getMousePosition();
    if (pointer == null || portHoverPending == null || !isShowing()) {
      hidePortHover();
      return;
    }
    final var tip = portHoverText(canvasPixelToWorld(pointer.x), canvasPixelToWorld(pointer.y));
    if (!java.util.Objects.equals(tip, portHoverPending)) {
      hidePortHover();
      return;
    }
    final var tooltip = createToolTip();
    tooltip.setTipText(tip);
    javax.swing.SwingUtilities.convertPointToScreen(pointer, this);
    portHoverPopup = javax.swing.PopupFactory.getSharedInstance().getPopup(this, tooltip, pointer.x + 16, pointer.y + 20);
    portHoverPopup.show();
  }

  //
  // graphics methods
  //
  double getZoomFactor() {
    final var pane = canvasPane;
    return pane == null ? 1.0 : pane.getZoomFactor();
  }

  boolean isPopupMenuUp() {
    return myListener.menuOn;
  }

  private void loadOptions(final AttributeSet options) {
    hidePortHover();
    setToolTipText(null);

    proj.getSimulator().removeSimulatorListener(myProjectListener);
    proj.getSimulator().addSimulatorListener(myProjectListener);
  }

  @Override
  public void localeChanged() {
    paintCoordinator.requestRepaint();
  }

  @Override
  public void paintComponent(final Graphics g) {
    final long inputAtPaint = lastInputNanos;
    // Also update register values showing in the state registers tab
    getProject().getFrame().getRegTabContent().writeValuesToLabels();

    if (AppPreferences.AntiAliassing.getBoolean()) {
      final var g2 = (Graphics2D) g;
      g2.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    }

    inPaint = true; // volatile
    try {
      super.paintComponent(g);
      painter.paintContents(g, proj);
      paintTunnelTrace(g);
      if (myListener.adderResize != null || myListener.wireSegmentDrag != null
          || (myListener.labelDrag != null && myListener.labelDrag.moved)) {
        final var previewGraphics = (Graphics2D) g.create();
        try {
          final var zoom = getZoomFactor();
          previewGraphics.translate(getCanvasOriginPixels(), getCanvasOriginPixels());
          previewGraphics.scale(zoom, zoom);
          if (myListener.adderResize != null) myListener.adderResize.paint(previewGraphics);
          if (myListener.wireSegmentDrag != null) myListener.wireSegmentDrag.paint(previewGraphics);
          paintRegisterLabelGuides(previewGraphics);
        } finally {
          previewGraphics.dispose();
        }
      }
      if (canvasPane == null) {
        viewport.paintContents(g);
      }
    } finally {
      synchronized (repaintLock) {
        inPaint = false;
        repaintLock.notifyAll();
      }
      if (PROFILE_INPUT && inputAtPaint != 0) {
        painter.recordInputLatency(lastInputKind, lastInputQueueMs,
            (System.nanoTime() - inputAtPaint) / 1_000_000.0);
        if (lastInputNanos == inputAtPaint) lastInputNanos = 0;
      }
      paintCoordinator.repaintCompleted();
    }
  }

  // AWT event timestamps measure queue age, not device-to-screen latency.
  private void noteInput(MouseEvent e, String kind) {
    if (!PROFILE_INPUT) return;
    lastInputNanos = System.nanoTime();
    lastInputQueueMs = Math.max(0, System.currentTimeMillis() - e.getWhen());
    lastInputKind = kind;
  }

  @Override
  protected void processMouseEvent(final MouseEvent e) {
    if (e.getID() == MouseEvent.MOUSE_PRESSED || e.getID() == MouseEvent.MOUSE_RELEASED) {
      noteInput(e, "click");
    }
    repairMouseEvent(e);
    super.processMouseEvent(e);
  }

  @Override
  protected void processMouseMotionEvent(final MouseEvent e) {
    noteInput(e, e.getID() == MouseEvent.MOUSE_DRAGGED ? "drag" : "move");
    repairMouseEvent(e);
    super.processMouseMotionEvent(e);
  }

  @Override
  public void recomputeSize() {
    computeSize(true);
  }

  boolean isRightPanning() {
    return myListener.rightPanning;
  }

  void repaintRasterRegion(Rectangle r) {
    super.repaint(0L, r.x, r.y, r.width, r.height);
  }

  // Called by the simulator coordinator even when its repaint is delayed.
  void invalidateRasterCache() {
    if (painter != null) painter.invalidateRasterCache();
  }

  @Override
  public void repaint() {
    // Swing can request a repaint when the view itself is moved. During a
    // right pan this is exposure, not a circuit edit. Explicit circuit and
    // simulator listeners still invalidate regardless of the gesture.
    if (myListener == null || !isRightPanning()) invalidateRasterCache();
    repaintVisibleOnly();
  }

  // Exposure after a pan does not change the circuit. Bypass the explicit
  // full-content invalidation above, but still draw live state on release.
  void repaintVisibleOnly() {
    // A virtual canvas can be millions of pixels across. Never request a full
    // virtual-surface repaint when a visible viewport is available.
    if (canvasPane != null && isShowing()) {
      final var visible = getVisibleRect();
      if (!visible.isEmpty()) {
        super.repaint(0L, visible.x, visible.y, visible.width, visible.height);
        return;
      }
    }
    super.repaint();
  }

  @Override
  public void repaint(int x, int y, int width, int height) {
    final var zoom = getZoomFactor();
    final int origin = getCanvasOriginPixels();
    final int left = origin + (int) Math.floor(x * zoom);
    final int top = origin + (int) Math.floor(y * zoom);
    final int right = origin + (int) Math.ceil((x + (double) width) * zoom);
    final int bottom = origin + (int) Math.ceil((y + (double) height) * zoom);
    if (painter != null && (myListener == null || !isRightPanning())) {
      final var dirty = new Rectangle(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
      // Include strokes, labels and selection handles outside nominal bounds.
      dirty.grow(Math.max(16, (int) Math.ceil(64 * zoom)), Math.max(16, (int) Math.ceil(64 * zoom)));
      painter.invalidateRasterRegion(dirty);
    }
    super.repaint(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
  }

  @Override
  public void repaint(Rectangle r) {
    this.repaint(r.x, r.y, r.width, r.height);
  }

  private void repairMouseEvent(MouseEvent e) {
    final int x = canvasPixelToWorld(e.getX());
    final int y = canvasPixelToWorld(e.getY());
    e.translatePoint(x - e.getX(), y - e.getY());
  }

  public void updateArrows() {
    /* Disable for VHDL content */
    if (proj.getCurrentCircuit() == null) {
      viewport.clearArrows();
      viewport.repaint();
      return;
    }
    final var g = getGraphics();
    final Bounds circBds;
    try {
      circBds = g != null ? proj.getCurrentCircuit().getBounds(g)
          : proj.getCurrentCircuit().getBounds();
    } finally {
      if (g != null) g.dispose();
    }
    // no circuit
    if (circBds == null || circBds.getHeight() == 0 || circBds.getWidth() == 0) {
      viewport.clearArrows();
      viewport.repaint();
      return;
    }
    final var x = circBds.getX();
    final var y = circBds.getY();
    setArrows(x, y, x + circBds.getWidth(), y + circBds.getHeight());
  }

  public void setArrows(int x0, int y0, int x1, int y1) {
    setArrows(x0, y0, x1, y1, true, true);
  }

  public void setArrows(int x0, int y0, int x1, int y1, boolean clear, boolean repaint) {
    /* Disable for VHDL content */
    if (proj.getCurrentCircuit() == null) return;
    if (clear) {
      viewport.clearArrows();
    }
    final var viewable = getViewableRect();
    final var isWest = x0 < viewable.x;
    final var isEast = x1 >= viewable.x + viewable.width;
    final var isNorth = y0 < viewable.y;
    final var isSouth = y1 >= viewable.y + viewable.height;

    if (isNorth) {
      if (isEast) viewport.setNortheast(true);
      if (isWest) viewport.setNorthwest(true);
      if (!isWest && !isEast) viewport.setNorth(true);
    }
    if (isSouth) {
      if (isEast) viewport.setSoutheast(true);
      if (isWest) viewport.setSouthwest(true);
      if (!isWest && !isEast) viewport.setSouth(true);
    }
    if (isEast && !viewport.isSoutheast && !viewport.isNortheast) viewport.setEast(true);
    if (isWest && !viewport.isSouthwest && !viewport.isNorthwest) viewport.setWest(true);
    if (repaint) {
      viewport.repaint();
    }
  }

  void setHaloedComponent(Circuit circ, Component comp) {
    painter.setHaloedComponent(circ, comp);
  }

  public void setHighlightedWires(WireSet value) {
    painter.setHighlightedWires(value);
  }

  public void setHorizontalScrollBar(int posX) {
    canvasPane.getHorizontalScrollBar().setValue(posX);
  }

  public void setScrollBar(int posX, int posY) {
    if (canvasPane == null) return;
    final var size = viewport.getViewSize();
    final var extent = viewport.getExtentSize();
    final int x = Math.max(0, Math.min(posX, size.width - extent.width));
    final int y = Math.max(0, Math.min(posY, size.height - extent.height));
    final var old = viewport.getViewPosition();
    if (x != old.x || y != old.y) viewport.setViewPosition(new Point(x, y));
  }

  public void showPopupMenu(JPopupMenu menu, int x, int y) {
    x = worldToCanvasPixel(x);
    y = worldToCanvasPixel(y);
    myListener.menuOn = true;
    menu.addPopupMenuListener(myListener);
    menu.show(this, x, y);
  }

  private void unrepairMouseEvent(MouseEvent e) {
    final int x = worldToCanvasPixel(e.getX());
    final int y = worldToCanvasPixel(e.getY());
    e.translatePoint(x - e.getX(), y - e.getY());
  }

  private void waitForRepaintDone() {
    synchronized (repaintLock) {
      try {
        while (inPaint) {
          repaintLock.wait();
        }
      } catch (InterruptedException ignored) {
      }
    }
  }


  @Override
  public void adjustmentValueChanged(AdjustmentEvent e) {
    clearTunnelTrace();
    // Horizontal and vertical changes share one boundary update per frame.
    if (arrowUpdateTimer != null && !arrowUpdateTimer.isRunning()) arrowUpdateTimer.start();
  }

  private void doZoom(Point mouseLocation, boolean zoomIn) {
    if (canvasPane == null) {
      final var control = proj.getFrame().getZoomControl();
      if (zoomIn) control.zoomIn(); else control.zoomOut();
      return;
    }
    final var view = getViewableBaseRect();
    final Point anchor = mouseLocation == null ? null : new Point(
        worldToCanvasPixel(mouseLocation.x) - view.x,
        worldToCanvasPixel(mouseLocation.y) - view.y);
    canvasPane.zoomLayoutSteps(anchor, zoomIn ? 1 : -1);
  }


  private class MyListener
      implements BaseMouseInputListenerContract,
          KeyListener,
          PopupMenuListener,
          PropertyChangeListener,
          MouseWheelListener {

    boolean menuOn = false;
    private static final int RIGHT_PAN_THRESHOLD = 4;
    private MouseEvent rightPanPress;
    private Point rightPanLastScreen;
    private boolean rightPanning;
    private AdderResize adderResize;
    private WireSegmentDrag wireSegmentDrag;
    private RegisterLabelDrag labelDrag;
    private InstanceState scopeState;
    private com.cburch.logisim.instance.InstancePoker scopeGesture;

    private InstanceState scopeAt(int x, int y, boolean buttons) {
      var state = getCircuitState();
      if (state == null) return null;
      for (var comp : state.getCircuit().getAllContaining(Location.create(x, y, false))) {
        if (comp.getFactory() instanceof DspInstrument) {
          var instance = state.getInstanceState(comp);
          if (DspInstrument.hitScope(instance, x, y, buttons)) return instance;
        } else if (comp.getFactory() instanceof LogicAnalyzer) {
          var instance = state.getInstanceState(comp);
          if (LogicAnalyzer.hit(instance, x, y, buttons)) return instance;
        }
      }
      return null;
    }

    private Tool getToolFor(MouseEvent e) {
      if (menuOn) {
        return null;
      }

      Tool ret = mappings.getToolFor(e);
      if (ret == null) {
        return proj.getTool();
      } else {
        return ret;
      }
    }

    //
    // KeyListener methods
    //
    @Override
    public void keyPressed(KeyEvent e) {
      if (scopeGesture != null || adderResize != null || wireSegmentDrag != null || labelDrag != null) {
        if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
          adderResize = null;
          wireSegmentDrag = null;
          labelDrag = null;
          scopeGesture = null;
          scopeState = null;
          restoreToolCursor();
          Canvas.this.repaint();
        }
        e.consume();
        return;
      }
      if (e.isControlDown()) { // If CTRL is pressed, check for + or -
        final var ml = Canvas.this.getMousePosition(); // Determine mouse location
        if (ml != null) { // Handle the Cursor not being on the component
          final var oldx = ml.x;
          final var oldy = ml.y;
          final var newx = canvasPixelToWorld(ml.x);
          final var newy = canvasPixelToWorld(ml.y);
          ml.translate(newx - oldx, newy - oldy);
        }
        switch (e.getKeyCode()) {
          case KeyEvent.VK_PLUS: // Accept keycode for plus on main block
          case KeyEvent.VK_ADD: // Also accept for the plus on the num-pad
            doZoom(ml, true);
            return;
          case KeyEvent.VK_MINUS: // Keycode for minus on main block
          case KeyEvent.VK_SUBTRACT: // Keycode for minus on num-pad
            doZoom(ml, false); // For - zoom out
            return;
          default: // If another key was pressed do nothing
        }
      }
      final var tool = proj.getTool();
      // While a text/value caret is active, 1 and 2 remain ordinary editing input.
      final boolean editingText =
          tool instanceof TextTool textTool && textTool.hasActiveCaret();
      final boolean editingValue =
          tool instanceof PokeTool pokeTool && pokeTool.hasActiveCaret();
      if (!editingText && !editingValue) {
        final var shortcutToolId =
            KeyboardToolSelection.getFixedToolIdForKey(e.getKeyCode(), e.getModifiersEx());
        if (shortcutToolId != null) {
          final var shortcutTool = findToolForShortcut(shortcutToolId);
          if (shortcutTool != null) {
            proj.setTool(shortcutTool);
            e.consume();
            return;
          }
        }
      }
      if (tool != null) {
        tool.keyPressed(Canvas.this, e);
      }
    }

    @Override
    public void keyReleased(KeyEvent e) {
      final var tool = proj.getTool();
      if (tool != null) {
        tool.keyReleased(Canvas.this, e);
      }
    }

    @Override
    public void keyTyped(KeyEvent e) {
      final var tool = proj.getTool();
      if (tool != null) {
        tool.keyTyped(Canvas.this, e);
      }
    }

    //
    // MouseListener methods
    //
    @Override
    public void mouseClicked(MouseEvent mouseEvent) {
      // do nothing
    }

    @Override
    public void mouseDragged(MouseEvent e) {
      clearTunnelTrace();
      hidePortHover();
      if (scopeGesture != null) {
        scopeGesture.mouseDragged(scopeState, e);
        Canvas.this.repaint();
        e.consume();
        return;
      }
      if (labelDrag != null) {
        labelDrag.update(e);
        Canvas.this.repaint();
        e.consume();
        return;
      }
      if (wireSegmentDrag != null) {
        wireSegmentDrag.update(e);
        Canvas.this.repaint();
        e.consume();
        return;
      }
      if (adderResize != null) {
        adderResize.update(e);
        Canvas.this.repaint();
        e.consume();
        return;
      }
      if (rightPanPress != null) {
        final var screen = e.getLocationOnScreen();
        if (!rightPanning && screen.distance(rightPanLastScreen) < RIGHT_PAN_THRESHOLD) {
          return;
        }
        if (!rightPanning) {
          rightPanning = true;
          setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        // Use the actual viewport position and move both axes in one operation.
        // Scrollbar models may be updated by layout after the view has already moved.
        final var position = viewport.getViewPosition();
        setScrollBar(position.x + rightPanLastScreen.x - screen.x,
            position.y + rightPanLastScreen.y - screen.y);
        rightPanLastScreen = screen;
        e.consume();
        return;
      }
      if (dragTool != null) {
        final var graphics = getGraphics();
        try {
          dragTool.mouseDragged(Canvas.this, graphics, e);
        } finally {
          if (graphics != null) graphics.dispose();
        }
        final int x = worldToCanvasPixel(e.getX());
        final int y = worldToCanvasPixel(e.getY());
        if (!getViewableBaseRect().contains(x, y)) {
          scrollRectToVisible(new Rectangle(x, y, 1, 1));
        }
      }
    }

    @Override
    public void mouseEntered(MouseEvent e) {
      if (scopeGesture != null || rightPanPress != null || adderResize != null || wireSegmentDrag != null || labelDrag != null) return;
      if (dragTool != null) {
        dragTool.mouseEntered(Canvas.this, getGraphics(), e);
      } else {
        final var tool = getToolFor(e);
        if (tool != null) {
          tool.mouseEntered(Canvas.this, getGraphics(), e);
        }
      }
    }

    @Override
    public void mouseExited(MouseEvent e) {
      clearTunnelTrace();
      hidePortHover();
      if (scopeGesture != null || rightPanPress != null || adderResize != null || wireSegmentDrag != null || labelDrag != null) return;
      if (dragTool != null) {
        dragTool.mouseExited(Canvas.this, getGraphics(), e);
      } else {
        final var tool = getToolFor(e);
        if (tool != null) {
          tool.mouseExited(Canvas.this, getGraphics(), e);
        }
      }
    }

    @Override
    public void mouseMoved(MouseEvent e) {
      if ((e.getModifiersEx() & BUTTONS_MASK) == 0) {
        updateTunnelTrace(e.getX(), e.getY());
        updatePortHover(e);
      } else {
        clearTunnelTrace();
        hidePortHover();
      }
      if ((e.getModifiersEx() & BUTTONS_MASK) != 0) {
        // If the control key is down while the mouse is being
        // dragged, mouseMoved is called instead. This may well be
        // an issue specific to the MacOS Java implementation,
        // but it exists there in the 1.4 and 5.0 versions.
        mouseDragged(e);
        return;
      }

      final var tool = getToolFor(e);
      if (tool != null) {
        final var graphics = getGraphics();
        try {
          tool.mouseMoved(Canvas.this, graphics, e);
        } finally {
          if (graphics != null) graphics.dispose();
        }
      }
    }

    @Override
    public void mousePressed(MouseEvent e) {
      clearTunnelTrace();
      hidePortHover();
      if (scopeGesture != null || rightPanPress != null || adderResize != null || wireSegmentDrag != null || labelDrag != null) {
        e.consume();
        return;
      }
      if (e.getButton() == MouseEvent.BUTTON3
          && canvasPane != null
          && !menuOn
          && dragTool == null
          && tempTool == null
          && (e.getModifiersEx() & (InputEvent.BUTTON1_DOWN_MASK | InputEvent.BUTTON2_DOWN_MASK)) == 0) {
        Canvas.this.requestFocus();
        stopAutoPan();
        rightPanPress = e;
        rightPanLastScreen = e.getLocationOnScreen();
        rightPanning = false;
        return;
      }
      if (e.getButton() == MouseEvent.BUTTON1 && !menuOn && dragTool == null
          && !e.isShiftDown() && !e.isControlDown() && !e.isAltDown()
          && (e.getModifiersEx() & (InputEvent.BUTTON2_DOWN_MASK | InputEvent.BUTTON3_DOWN_MASK)) == 0
          && (proj.getTool() instanceof EditTool || proj.getTool() instanceof SelectTool)) {
        scopeState = scopeAt(e.getX(), e.getY(), true);
        if (scopeState != null) {
          Canvas.this.requestFocusInWindow();
          stopAutoPan();
          scopeGesture = scopeState.getFactory() instanceof LogicAnalyzer
              ? new LogicAnalyzer.Poker() : new DspInstrument.ScopePoker();
          scopeGesture.mousePressed(scopeState, e);
          setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
          e.consume();
          return;
        }
        labelDrag = RegisterLabelDrag.begin(Canvas.this, e);
        if (labelDrag != null) {
          Canvas.this.requestFocusInWindow();
          stopAutoPan();
          setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
          e.consume();
          return;
        }
        adderResize = AdderResize.begin(Canvas.this, e);
        if (adderResize != null) {
          Canvas.this.requestFocusInWindow();
          stopAutoPan();
          final var b = selection.getAnchoredComponents().iterator().next().getBounds();
          final var left = Math.abs(e.getX() - b.getX()) <= 4;
          final var top = Math.abs(e.getY() - b.getY()) <= 4;
          final int cursor = left == top ? Cursor.NW_RESIZE_CURSOR : Cursor.NE_RESIZE_CURSOR;
          setCursor(Cursor.getPredefinedCursor(cursor));
          e.consume();
          return;
        }
        if (proj.getTool() instanceof EditTool) {
          wireSegmentDrag = WireSegmentDrag.begin(Canvas.this, e);
          if (wireSegmentDrag != null) {
            Canvas.this.requestFocusInWindow();
            stopAutoPan();
            setCursor(Cursor.getPredefinedCursor(wireSegmentDrag.isVertical()
                ? Cursor.E_RESIZE_CURSOR : Cursor.N_RESIZE_CURSOR));
            e.consume();
            return;
          }
        }
      }
      handleMousePressed(e);
    }

    private void restoreToolCursor() {
      final var tool = proj.getTool();
      setCursor(tool == null ? Cursor.getDefaultCursor() : tool.getCursor());
    }

    private void handleMousePressed(MouseEvent e) {
      int button = e.getButton();
      if (button >= 4 && button <= 7) {
        if (canvasPane != null) {
          final var bar = canvasPane.getHorizontalScrollBar();
          int direction = (button == 4 || button == 6) ? -1 : 1;
          int scrollAmount = bar.getUnitIncrement() * 10 * direction;
          bar.setValue(bar.getValue() + scrollAmount);
        }
        return;
      }

      viewport.setErrorMessage(null, null);
      if (proj.isStartupScreen()) {
        final var g = getGraphics();
        final var bounds = (g != null)
              ? proj.getCurrentCircuit().getBounds(getGraphics())
              : proj.getCurrentCircuit().getBounds();
        if (bounds.getHeight() != 0 || bounds.getWidth() != 0) proj.setStartupScreen(false);
      }
      if (e.getButton() == MouseEvent.BUTTON1
          && viewport.zoomButtonVisible
          && autoZoomButtonClicked(
              viewport.getSize(),
              worldToCanvasPixel(e.getX()) - getHorizontalScrollBar(),
              worldToCanvasPixel(e.getY()) - getVerticalScrollBar())) {
        viewport.zoomButtonColor = DEFAULT_ZOOM_BUTTON_COLOR.darker();
        viewport.repaint();
      } else {
        Canvas.this.requestFocus();
        dragTool = getToolFor(e);
        if (dragTool != null) {
          dragTool.mousePressed(Canvas.this, getGraphics(), e);
          if (e.getButton() != MouseEvent.BUTTON1) {
            tempTool = proj.getTool();
            proj.setTool(dragTool);
          }
          completeAction();
        }
      }
    }

    @Override
    public void mouseReleased(MouseEvent e) {
      if (scopeGesture != null) {
        if (e.getButton() == MouseEvent.BUTTON1) {
          scopeGesture.mouseReleased(scopeState, e);
          scopeGesture = null;
          scopeState = null;
          restoreToolCursor();
          Canvas.this.repaint();
        }
        e.consume();
        return;
      }
      if (labelDrag != null) {
        if (e.getButton() == MouseEvent.BUTTON1) {
          final var gesture = labelDrag;
          labelDrag = null;
          gesture.update(e);
          restoreToolCursor();
          if (gesture.isClick()) {
            handleMousePressed(gesture.press);
            handleMouseReleased(e);
          } else {
            gesture.finish(Canvas.this);
          }
          Canvas.this.repaint();
        }
        e.consume();
        return;
      }
      if (wireSegmentDrag != null) {
        if (e.getButton() == MouseEvent.BUTTON1) {
          final var gesture = wireSegmentDrag;
          wireSegmentDrag = null;
          gesture.update(e);
          restoreToolCursor();
          if (gesture.isClick()) {
            handleMousePressed(gesture.pressEvent());
            handleMouseReleased(e);
          } else {
            gesture.finish(Canvas.this);
          }
          Canvas.this.repaint();
        }
        e.consume();
        return;
      }
      if (adderResize != null) {
        if (e.getButton() == MouseEvent.BUTTON1) {
          final var resize = adderResize;
          adderResize = null;
          resize.update(e);
          restoreToolCursor();
          resize.finish(Canvas.this);
          Canvas.this.repaint();
        }
        e.consume();
        return;
      }
      if (rightPanPress != null) {
        if (e.getButton() != MouseEvent.BUTTON3) {
          e.consume();
          return;
        }
        // Account for a final movement even if no drag event was delivered.
        if (rightPanning
            || e.getLocationOnScreen().distance(rightPanLastScreen) >= RIGHT_PAN_THRESHOLD) {
          mouseDragged(e);
        }
        final var press = rightPanPress;
        final var wasPanning = rightPanning;
        rightPanPress = null;
        rightPanLastScreen = null;
        rightPanning = false;
        if (wasPanning) {
          // Draw current simulation state, but keep still-valid nearby tiles.
          Canvas.this.repaintVisibleOnly();
          final var tool = proj.getTool();
          setCursor(tool == null ? Cursor.getDefaultCursor() : tool.getCursor());
          e.consume();
          return;
        }
        // A stationary right click keeps the original mouse-tool mapping/menu.
        handleMousePressed(press);
      }
      handleMouseReleased(e);
    }

    private void handleMouseReleased(MouseEvent e) {
      if ((e.getButton() == MouseEvent.BUTTON1
              && viewport.zoomButtonVisible
              && autoZoomButtonClicked(
                  viewport.getSize(),
                  worldToCanvasPixel(e.getX()) - getHorizontalScrollBar(),
                  worldToCanvasPixel(e.getY()) - getVerticalScrollBar())
              && viewport.zoomButtonColor != DEFAULT_ZOOM_BUTTON_COLOR)
          || (AppPreferences.RECENTER_ON_DOUBLE_MIDDLE_MOUSE.get()
              && e.getButton() == MouseEvent.BUTTON2
              && e.getClickCount() == 2)) {
        center();
        setCursor(proj.getTool().getCursor());
      }
      if (dragTool != null) {
        dragTool.mouseReleased(Canvas.this, getGraphics(), e);
        dragTool = null;
      }
      if (tempTool != null) {
        proj.setTool(tempTool);
        tempTool = null;
      }
      final var tool = proj.getTool();
      if (tool != null && !(tool instanceof EditTool)) {
        tool.mouseMoved(Canvas.this, getGraphics(), e);
        setCursor(tool.getCursor());
      }
      completeAction();
      viewport.zoomButtonColor = DEFAULT_ZOOM_BUTTON_COLOR;
    }

    @Override
    public void mouseWheelMoved(MouseWheelEvent mwe) {
      clearTunnelTrace();
      noteInput(mwe, "wheel");
      if (canvasPane == null || rightPanPress != null || adderResize != null
          || wireSegmentDrag != null || labelDrag != null || scopeGesture != null || mwe.getPreciseWheelRotation() == 0) {
        mwe.consume();
        return;
      }
      final var tool = proj.getTool();
      if (!mwe.isControlDown() && !mwe.isAltDown()
          && getCircuit() != null && getCircuitState() != null) {
        final int wx = canvasPixelToWorld(mwe.getX());
        final int wy = canvasPixelToWorld(mwe.getY());
        var scope = scopeAt(wx, wy, false);
        if (scope != null) {
          if (scope.getFactory() instanceof LogicAnalyzer) {
            LogicAnalyzer.zoom(scope, wx, mwe.getPreciseWheelRotation());
          } else if (mwe.isShiftDown()) {
            DspInstrument.zoomVertical(scope, mwe.getPreciseWheelRotation());
          } else {
            DspInstrument.zoomAt(scope, wx, wy, mwe.getPreciseWheelRotation());
          }
          proj.repaintCanvas();
          mwe.consume();
          return;
        }
      }
      if (mwe.getWheelRotation() == 0) {
        mwe.consume();
        return;
      }
      if (mwe.isShiftDown() && !mwe.isControlDown()) {
        final var bar = canvasPane.getHorizontalScrollBar();
        bar.setValue(scrollValue(bar, mwe.getWheelRotation()));
      } else if (mwe.isAltDown() && tool instanceof PokeTool pokeTool && pokeTool.isScrollable()) {
        final var id = (mwe.getWheelRotation() < 0) ? KeyEvent.VK_UP : KeyEvent.VK_DOWN;
        final var e = new KeyEvent(mwe.getComponent(), KeyEvent.KEY_PRESSED, mwe.getWhen(), 0, id, '\0');
        tool.keyPressed(Canvas.this, e);
      } else {
        final var view = getViewableBaseRect();
        final var anchor = new Point(mwe.getX() - view.x, mwe.getY() - view.y);
        // Avoid adding a fixed frame of latency to the first wheel event.
        // Swing still coalesces repaint requests generated by rapid input.
        canvasPane.zoomLayoutSteps(anchor, -mwe.getWheelRotation());
      }
      mwe.consume();
    }

    //
    // PopupMenuListener mtehods
    //
    @Override
    public void popupMenuCanceled(PopupMenuEvent e) {
      menuOn = false;
    }

    @Override
    public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
      menuOn = false;
    }

    @Override
    public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
      // do nothing
    }

    @Override
    public void propertyChange(PropertyChangeEvent event) {
      if (AppPreferences.GATE_SHAPE.isSource(event)
          || AppPreferences.SHOW_TICK_RATE.isSource(event)
          || AppPreferences.AntiAliassing.isSource(event)) {
        paintCoordinator.requestRepaint();
      } else if (AppPreferences.COMPONENT_TIPS.isSource(event)) {
        hidePortHover();
      } else if (AppPreferences.CANVAS_BG_COLOR.isSource(event)) {
        setBackground(new Color(AppPreferences.CANVAS_BG_COLOR.get()));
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

  private class MyProjectListener
      implements ProjectListener,
          LibraryListener,
          CircuitListener,
          AttributeListener,
          Simulator.Listener,
          Selection.Listener {

    @Override
    public void attributeValueChanged(AttributeEvent e) {
      Attribute<?> attr = e.getAttribute();
      if (attr == Options.ATTR_GATE_UNDEFINED) {
        final var circState = getCircuitState();
        circState.markComponentsDirty(getCircuit().getNonWires());
        // TODO: actually, we'd want to mark all components in
        // subcircuits as dirty as well
      }
    }

    @Override
    public void circuitChanged(CircuitEvent event) {
      if (event.getAction() == CircuitEvent.TRANSACTION_DONE
          || event.getAction() == CircuitEvent.ACTION_CLEAR) clearTunnelTrace();
      // Structural changes may affect connected wires and old component bounds.
      invalidateRasterCache();
      int act = event.getAction();
      if (act == CircuitEvent.ACTION_REMOVE) {
        final var c = (Component) event.getData();
        if (c == painter.getHaloedComponent()) {
          proj.getFrame().viewComponentAttributes(null, null);
        }
        completeAction();
      } else if (act == CircuitEvent.ACTION_CLEAR) {
        if (painter.getHaloedComponent() != null) {
          proj.getFrame().viewComponentAttributes(null, null);
        }
        completeAction();
      } else if (act == CircuitEvent.ACTION_INVALIDATE) {
        completeAction();
      }
      updateArrows();
      viewport.repaint();
    }

    private Tool findTool(List<? extends Tool> opts) {
      Tool ret = null;
      for (Tool o : opts) {
        if (ret == null && o != null) {
          ret = o;
        } else if (o instanceof EditTool) {
          ret = o;
        }
      }
      return ret;
    }

    @Override
    public void libraryChanged(LibraryEvent event) {
      if (event.getAction() == LibraryEvent.REMOVE_TOOL) {
        Object t = event.getData();
        Circuit circ = null;
        if (t instanceof AddTool) {
          t = ((AddTool) t).getFactory();
          if (t instanceof SubcircuitFactory subFact) {
            circ = subFact.getSubcircuit();
          }
        }

        if (t == proj.getCurrentCircuit() && t != null) {
          proj.setCurrentCircuit(proj.getLogisimFile().getMainCircuit());
        }

        if (proj.getTool() == event.getData()) {
          var next = findTool(proj.getLogisimFile().getOptions().getToolbarData().getContents());
          if (next == null) {
            for (Library lib : proj.getLogisimFile().getLibraries()) {
              next = findTool(lib.getTools());
              if (next != null) {
                break;
              }
            }
          }
          proj.setTool(next);
        }

        if (circ != null) {
          var state = getCircuitState();
          var last = state;
          while (state != null && state.getCircuit() != circ) {
            last = state;
            state = state.getParentState();
          }
          if (state != null) {
            getProject().setCircuitState(last.cloneAsNewRootState());
          }
        }
      }
    }

    @Override
    public void projectChanged(ProjectEvent event) {
      invalidateRasterCache();
      int act = event.getAction();
      if (act == ProjectEvent.ACTION_SET_CURRENT) {
        clearTunnelTrace();
        viewport.setErrorMessage(null, null);
        if (painter.getHaloedComponent() != null) {
          proj.getFrame().viewComponentAttributes(null, null);
        }
      } else if (act == ProjectEvent.ACTION_SET_FILE) {
        final var old = (LogisimFile) event.getOldData();
        if (old != null) {
          old.getOptions().getAttributeSet().removeAttributeListener(this);
        }
        final var file = (LogisimFile) event.getData();
        if (file != null) {
          AttributeSet attrs = file.getOptions().getAttributeSet();
          attrs.addAttributeListener(this);
          loadOptions(attrs);
          mappings = file.getOptions().getMouseMappings();
        }
      } else if (act == ProjectEvent.ACTION_SET_TOOL) {
        viewport.setErrorMessage(null, null);
        // Immediately show or hide editor-only association guides.
        repaintVisibleOnly();

        final var t = event.getTool();
        if (t == null) {
          setCursor(Cursor.getDefaultCursor());
        } else {
          setCursor(t.getCursor());
        }
      } else if (act == ProjectEvent.ACTION_SET_STATE) {
        final var oldState = (CircuitState) event.getOldData();
        final var newState = (CircuitState) event.getData();
        if (oldState != null && newState != null) {
          final var oldProp = oldState.getPropagator();
          final var newProp = newState.getPropagator();
          if (oldProp != newProp) {
            tickCounter.clear(proj.getSimulator());
          }
        }
      }

      if (act != ProjectEvent.ACTION_SELECTION
          && act != ProjectEvent.ACTION_START
          && act != ProjectEvent.UNDO_START) {
        completeAction();
      }
    }

    @Override
    public void selectionChanged(Selection.Event event) {
      invalidateRasterCache();
      repaintVisibleOnly();
    }

    @Override
    public void propagationCompleted(Simulator.Event e) {
      // A no-op nudge still requests a live repaint, but must not throw away
      // a pan snapshot just because the simulator acknowledged the nudge.
      if (e.didTick() || e.didSingleStep() || e.didPropagate()) {
        paintCoordinator.requestRepaint();
      } else {
        paintCoordinator.requestDisplayRepaint();
      }
    }

    @Override
    public void simulatorStateChanged(Simulator.Event e) {
      paintCoordinator.requestRepaint();
    }

    @Override
    public void simulatorReset(Simulator.Event e) {
      invalidateRasterCache();
      waitForRepaintDone();
    }
  }

  class MyViewport extends JViewport {

    private static final long serialVersionUID = 1L;
    StringGetter errorMessage = null;
    String widthMessage = null;
    Color errorColor = DEFAULT_ERROR_COLOR;
    boolean isNorth = false;
    boolean isSouth = false;
    boolean isWest = false;
    boolean isEast = false;
    boolean isNortheast = false;
    boolean isNorthwest = false;
    boolean isSoutheast = false;
    boolean isSouthwest = false;
    boolean zoomButtonVisible = false;
    Color zoomButtonColor = DEFAULT_ZOOM_BUTTON_COLOR;

    MyViewport() {
      // dummy
    }

    void clearArrows() {
      isNorth = false;
      isSouth = false;
      isWest = false;
      isEast = false;
      isNortheast = false;
      isNorthwest = false;
      isSoutheast = false;
      isSouthwest = false;
    }

    @Override
    public Color getBackground() {
      return getView() == null ? super.getBackground() : getView().getBackground();
    }

    @Override
    public void paintChildren(Graphics g) {
      super.paintChildren(g);
      paintContents(g);
      painter.paintPerformanceOverlay(g, getWidth(), getHeight());
    }

    void paintContents(Graphics g) {
      /*
       * TODO this is for the SimulatorPrototype class int speed =
       * proj.getSimulator().getSimulationSpeed(); String speedStr; if
       * (speed >= 10000000) { speedStr = (speed / 1000000) + " MHz"; }
       * else if (speed >= 1000000) { speedStr = (speed / 100000) / 10.0 +
       * " MHz"; } else if (speed >= 10000) { speedStr = (speed / 1000) +
       * " kHz"; } else if (speed >= 10000) { speedStr = (speed / 100) /
       * 10.0 + " kHz"; } else { speedStr = speed + " Hz"; } FontMetrics
       * fm = g.getFontMetrics(); g.drawString(speedStr, getWidth() - 10 -
       * fm.stringWidth(speedStr), getHeight() - 10);
       */
      if (AppPreferences.AntiAliassing.getBoolean()) {
        final var g2 = (Graphics2D) g;
        g2.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      }

      int msgY = getHeight() - 23;
      final var message = errorMessage;
      if (message != null) {
        g.setColor(errorColor);
        msgY = paintString(g, msgY, message.toString());
      }

      if (proj.getSimulator().isOscillating()) {
        g.setColor(OSC_ERR_COLOR);
        msgY = paintString(g, msgY, S.get("canvasOscillationError"));
      }

      if (proj.getSimulator().isExceptionEncountered()) {
        g.setColor(SIM_EXCEPTION_COLOR);
        final var exceptionMessage = proj.getSimulator().getExceptionMessage();
        msgY =
            paintString(
                g,
                msgY,
                exceptionMessage == null || exceptionMessage.isBlank()
                    ? S.get("canvasExceptionError")
                    : exceptionMessage);
      }

      computeViewportContents();
      final var sz = getSize();

      if (widthMessage != null) {
        g.setColor(Value.widthErrorColor);
        msgY = paintString(g, msgY, widthMessage);
      } else g.setColor(TICK_RATE_COLOR);

      if (isNorth
          || isSouth
          || isEast
          || isWest
          || isNortheast
          || isNorthwest
          || isSoutheast
          || isSouthwest) {
        zoomButtonVisible = true;
        paintAutoZoomButton(g, getSize(), zoomButtonColor);
        if (isNorth)
          GraphicsUtil.drawArrow2(g, sz.width / 2 - 20, 15, sz.width / 2, 5, sz.width / 2 + 20, 15);
        if (isSouth)
          GraphicsUtil.drawArrow2(
              g,
              sz.width / 2 - 20,
              sz.height - 15,
              sz.width / 2,
              sz.height - 5,
              sz.width / 2 + 20,
              sz.height - 15);
        if (isEast)
          GraphicsUtil.drawArrow2(
              g,
              sz.width - 15,
              sz.height / 2 + 20,
              sz.width - 5,
              sz.height / 2,
              sz.width - 15,
              sz.height / 2 - 20);
        if (isWest)
          GraphicsUtil.drawArrow2(
              g, 15, sz.height / 2 + 20, 5, sz.height / 2, 15, sz.height / 2 + (-20));
        if (isNortheast)
          GraphicsUtil.drawArrow2(g, sz.width - 30, 5, sz.width - 5, 5, sz.width - 5, 30);
        if (isNorthwest) GraphicsUtil.drawArrow2(g, 30, 5, 5, 5, 5, 30);
        if (isSoutheast)
          GraphicsUtil.drawArrow2(
              g,
              sz.width - 30,
              sz.height - 5,
              sz.width - 5,
              sz.height - 5,
              sz.width - 5,
              sz.height - 30);
        if (isSouthwest)
          GraphicsUtil.drawArrow2(g, 30, sz.height - 5, 5, sz.height - 5, 5, sz.height - 30);
      } else zoomButtonVisible = false;
      if (AppPreferences.SHOW_TICK_RATE.getBoolean()) {
        final var hz = tickCounter.getTickRate();
        if (hz != null && !hz.equals("")) {
          final var fm = g.getFontMetrics();
          final var x = 10;
          final var y = fm.getAscent() + 10;

          g.setColor(new Color(AppPreferences.CLOCK_FREQUENCY_COLOR.get()));
          g.setFont(TICK_RATE_FONT);
          g.drawString(hz, x, y);
        }
      }

      if (!proj.getSimulator().isAutoPropagating()) {
        g.setColor(SINGLE_STEP_MSG_COLOR);
        final var old = g.getFont();
        g.setFont(SINGLE_STEP_MSG_FONT);
        g.drawString(proj.getSimulator().getSingleStepMessage(), 10, 15);
        g.setFont(old);
      }

      g.setColor(Color.BLACK);
    }

    private int paintString(Graphics g, int y, String msg) {
      final var old = g.getFont();
      g.setFont(ERR_MSG_FONT);
      final var fm = g.getFontMetrics();
      var x = (getWidth() - fm.stringWidth(msg)) / 2;
      if (x < 0) {
        x = 0;
      }
      g.drawString(msg, x, y);
      g.setFont(old);
      return y - 23;
    }

    void setEast(boolean value) {
      isEast = value;
    }

    void setErrorMessage(StringGetter msg, Color color) {
      if (errorMessage != msg) {
        errorMessage = msg;
        errorColor = color == null ? DEFAULT_ERROR_COLOR : color;
        paintCoordinator.requestRepaint();
      }
    }

    void setNorth(boolean value) {
      isNorth = value;
    }

    void setNortheast(boolean value) {
      isNortheast = value;
    }

    void setNorthwest(boolean value) {
      isNorthwest = value;
    }

    void setSouth(boolean value) {
      isSouth = value;
    }

    void setSoutheast(boolean value) {
      isSoutheast = value;
    }

    void setSouthwest(boolean value) {
      isSouthwest = value;
    }

    void setWest(boolean value) {
      isWest = value;
    }

    void setWidthMessage(String msg) {
      widthMessage = msg;
    }
  }
}
