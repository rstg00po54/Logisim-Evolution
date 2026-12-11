/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.circuit.appear;

import com.cburch.draw.model.CanvasModelEvent;
import com.cburch.draw.model.CanvasModelListener;
import com.cburch.draw.model.CanvasObject;
import com.cburch.draw.model.Drawing;
import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitAttributes;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.circuit.ReplacementMap;
import com.cburch.logisim.data.AttributeEvent;
import com.cburch.logisim.data.AttributeListener;
import com.cburch.logisim.data.AttributeOption;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Location;
import com.cburch.draw.shapes.ImageShape;
import com.cburch.draw.shapes.Text;
import com.cburch.draw.util.EditableLabel;
import com.cburch.draw.util.TextMetrics;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.InstanceComponent;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.util.GraphicsUtil;
import com.cburch.logisim.util.EventSourceWeakSupport;
import com.cburch.logisim.util.ImageUtil;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

public class CircuitAppearance extends Drawing implements AttributeListener {
  public static final int PIN_LENGTH = 10;

  private class MyListener implements CanvasModelListener {
    @Override
    public void modelChanged(CanvasModelEvent event) {
      if (!suppressRecompute) {
        fireCircuitAppearanceChanged(CircuitAppearanceEvent.ALL_TYPES);
      }
    }
  }

  private final Circuit circuit;
  private final EventSourceWeakSupport<CircuitAppearanceListener> listeners;
  private final PortManager portManager;
  private final CircuitPins circuitPins;
  private final MyListener myListener;
  private final ArrayList<CanvasObject> defaultCanvasObjects;
  private boolean suppressRecompute;
  private List<CanvasObject> defaultCustomAppearance;

  public CircuitAppearance(Circuit circuit) {
    this.circuit = circuit;
    listeners = new EventSourceWeakSupport<>();
    portManager = new PortManager(this);
    circuitPins = new CircuitPins(portManager);
    myListener = new MyListener();
    suppressRecompute = false;
    addCanvasModelListener(myListener);
    if (circuit != null) circuit.getStaticAttributes().addAttributeListener(this);
    defaultCanvasObjects = new ArrayList<>();
    recomputeDefaultAppearance();
    defaultCustomAppearance = DefaultCustomAppearance.build(circuitPins.getPins());
    setObjectsForce(defaultCustomAppearance, false);
  }

  public boolean hasCustomAppearance() {
    final var currentCustom = new ArrayList<>(getCustomObjectsFromBottom());
    final var defaultCustom = new ArrayList<>(defaultCustomAppearance);
    if (currentCustom.size() != defaultCustom.size()) return true;
    var shapeIterator = currentCustom.iterator();
    while (shapeIterator.hasNext()) {
      final var currentShape = shapeIterator.next();
      var deleteIt = false;
      final var shapeDefaultIterator = defaultCustom.iterator();
      while (shapeDefaultIterator.hasNext()) {
        final var defaultShape = shapeDefaultIterator.next();
        final var matches = currentShape.matches(defaultShape);
        deleteIt |= matches;
        if (matches) shapeDefaultIterator.remove();
      }
      if (deleteIt) shapeIterator.remove();
    }
    return !currentCustom.isEmpty();
  }

  public void resetDefaultCustomAppearance() {
    super.removeObjects(this.getCustomObjectsFromBottom());
    defaultCustomAppearance = DefaultCustomAppearance.build(circuitPins.getPins());
    setObjectsForce(defaultCustomAppearance, false);
  }

  public void loadDefaultLogisimAppearance() {
    super.removeObjects(this.getCustomObjectsFromBottom());
    defaultCustomAppearance.clear();
    setObjectsForce(DefaultEvolutionAppearance.build(circuitPins.getPins(), circuit.getName(), true), false);
  }

  public String getName() {
    return (circuit == null || circuit.getStaticAttributes() == null)
        ? null
        : circuit.getStaticAttributes().getValue(CircuitAttributes.NAME_ATTR);
  }

  public void addCircuitAppearanceListener(CircuitAppearanceListener l) {
    listeners.add(l);
  }

  public Drawing getCustomAppearanceDrawing() {
    return new CircuitCustomAppearance(this);
  }

  public void sortPinsList(List<Instance> pins, Direction facing) {
    DefaultAppearance.sortPinList(pins, facing);
  }

  @Override
  public void addObjects(int index, Collection<? extends CanvasObject> shapes) {
    super.addObjects(index, shapes);
    checkToFirePortsChanged(shapes);
  }

  @Override
  public void addObjects(Map<? extends CanvasObject, Integer> shapes) {
    super.addObjects(shapes);
    checkToFirePortsChanged(shapes.keySet());
  }

  private boolean affectsPorts(Collection<? extends CanvasObject> shapes) {
    for (CanvasObject obj : shapes) {
      if (obj instanceof AppearanceElement) return true;
    }
    return false;
  }

  private void checkToFirePortsChanged(Collection<? extends CanvasObject> shapes) {
    if (affectsPorts(shapes)) recomputePorts();
  }

  /**
   * Code taken from Cornell's version of Logisim: http://www.cs.cornell.edu/courses/cs3410/2015sp/
   */
  public boolean contains(Location loc) {
    Location query;
    final var anchor = findAnchor();

    if (anchor == null) {
      query = loc;
    } else {
      final var anchorLoc = anchor.getLocation();
      query = loc.translate(anchorLoc.getX(), anchorLoc.getY());
    }

    for (final var obj : getObjectsFromBottom()) {
      if (!(obj instanceof AppearanceElement) && obj.contains(query, true)) {
        return true;
      }
    }

    return false;
  }

  private AppearanceAnchor findAnchor() {
    for (CanvasObject shape : getObjectsFromBottom()) {
      if (shape instanceof AppearanceAnchor appAnchor) return appAnchor;
    }
    return null;
  }

  public Location getAnchorLocation() {
    return findAnchorLocation();
  }

  private Location findAnchorLocation() {
    final var anchor = findAnchor();
    return (anchor == null) ? Location.create(100, 100, true) : anchor.getLocation();
  }

  void fireCircuitAppearanceChanged(int affected) {
    final var event = new CircuitAppearanceEvent(circuit, affected);
    for (final var listener : listeners) {
      listener.circuitAppearanceChanged(event);
    }
  }

  public Bounds getAbsoluteBounds() {
    return getBounds(false);
  }

  private Bounds getBounds(boolean relativeToAnchor) {
    Bounds ret = null;
    Location offset = null;
    for (final var obj : getObjectsFromBottom()) {
      if (obj instanceof AppearanceElement appEl) {
        final var loc = appEl.getLocation();
        if (obj instanceof AppearanceAnchor) {
          offset = loc;
          // The anchor sets the instance origin but is not painted in the
          // parent circuit. Keep it in editor bounds only, so a remote
          // anchor does not inflate the visible component's selection box.
          if (relativeToAnchor) continue;
        }
        ret = (ret == null) ? Bounds.create(loc) : ret.add(loc);
      } else {
        ret = (ret == null) ? obj.getBounds() : ret.add(obj.getBounds());
      }
    }
    if (ret == null) {
      return Bounds.EMPTY_BOUNDS;
    } else if (relativeToAnchor && offset != null) {
      return ret.translate(-offset.getX(), -offset.getY());
    } else {
      return ret;
    }
  }

  public CircuitPins getCircuitPins() {
    return circuitPins;
  }

  public AttributeOption getCircuitAppearance() {
    return (circuit == null || circuit.getStaticAttributes() == null)
        ? null
        : circuit.getStaticAttributes().getValue(CircuitAttributes.APPEARANCE_ATTR);
  }

  public Direction getFacing() {
    final var anchor = findAnchor();
    return (anchor == null) ? Direction.EAST : anchor.getFacingDirection();
  }

  public Bounds getOffsetBounds() {
    return getBounds(true);
  }

  public SortedMap<Location, Instance> getPortOffsets(Direction facing) {
    Location anchor = null;
    var defaultFacing = Direction.EAST;
    final var ports = new ArrayList<AppearancePort>();
    for (final var shape : getObjectsFromBottom()) {
      if (shape instanceof AppearancePort appPort) {
        ports.add(appPort);
      } else if (shape instanceof AppearanceAnchor appAnchor) {
        anchor = appAnchor.getLocation();
        defaultFacing = appAnchor.getFacingDirection();
      }
    }

    final var ret = new TreeMap<Location, Instance>();
    for (final var port : ports) {
      var loc = port.getLocation();
      if (anchor != null) {
        loc = loc.translate(-anchor.getX(), -anchor.getY());
      }
      if (facing != defaultFacing) {
        loc = loc.rotate(defaultFacing, facing, 0, 0);
      }
      ret.put(loc, port.getPin());
    }
    return ret;
  }

  public boolean isDefaultAppearance() {
    return (circuit == null) || !circuit.getStaticAttributes().getValue(CircuitAttributes.APPEARANCE_ATTR).equals(CircuitAttributes.APPEAR_CUSTOM);
  }

  public List<CanvasObject> getCustomObjectsFromBottom() {
    return super.getObjectsFromBottom();
  }

  @Override
  public List<CanvasObject> getObjectsFromBottom() {
    return isDefaultAppearance() ? Collections.unmodifiableList(defaultCanvasObjects) : super.getObjectsFromBottom();
  }

  @Override
  public List<CanvasObject> getObjectsFromTop() {
    final var ret = new ArrayList<>(getObjectsFromBottom());
    Collections.reverse(ret);
    return ret;
  }

  public void paintSubcircuit(InstancePainter painter, Graphics g, Direction facing) {
    final var defaultFacing = getFacing();
    var rotate = 0.0D;
    if (facing != defaultFacing && g instanceof Graphics2D g2d) {
      rotate = defaultFacing.toRadians() - facing.toRadians();
      g2d.rotate(rotate);
    }
    final var offset = findAnchorLocation();
    g.translate(-offset.getX(), -offset.getY());
    CircuitState state = null;
    if (painter.getShowState()) {
      try {
        state = (CircuitState) painter.getData();
      } catch (UnsupportedOperationException ignored) {
        // Do nothing.
      }
    }
    final var isPrintView = painter.isPrintView();
    final var shapes = getObjectsFromBottom();
    final var body = getOffsetBounds();
    final int left = body.getX() + offset.getX();
    final int top = body.getY() + offset.getY();
    final int right = left + body.getWidth();
    final int bottom = top + body.getHeight();
    final boolean dark = !isPrintView
        && AppPreferences.isDarkTheme(AppPreferences.LookAndFeel.get());
    final var widthColor = dark ? new Color(0xb8c1c8) : new Color(0x505862);
    final var portLabels = new HashMap<Text, AppearancePort>();
    final var matchedPorts = new HashSet<AppearancePort>();

    // Associate existing artwork text with its actual pin, without modifying the
    // saved drawing. Pick the closest matching label for repeated pin names.
    for (final var shape : shapes) {
      if (!(shape instanceof AppearancePort port) || port.getPin() == null) continue;
      final var name = port.getPin().getAttributeValue(StdAttr.LABEL);
      if (name == null || name.isBlank()) continue;
      final var loc = port.getLocation();
      Text best = null;
      long bestDistance = Long.MAX_VALUE;
      for (final var candidate : shapes) {
        if (!(candidate instanceof Text text) || portLabels.containsKey(text)) continue;
        final String value = text.getText();
        final boolean abbreviated = isDefaultAppearance() && value.endsWith("...")
            && name.startsWith(value.substring(0, value.length() - 3));
        if (!name.equals(value) && !abbreviated) continue;
        final var labelLoc = text.getLocation();
        final long dx = (long) labelLoc.getX() - loc.getX();
        final long dy = (long) labelLoc.getY() - loc.getY();
        final long distance = dx * dx + dy * dy;
        if (distance < bestDistance) {
          best = text;
          bestDistance = distance;
        }
      }
      if (best != null) {
        portLabels.put(best, port);
        matchedPorts.add(port);
      }
    }

    for (final var shape : shapes) {
      if (!(shape instanceof AppearanceElement)) {
        final var dup = g.create();
        if (shape instanceof ImageShape imgShape && isPrintView) {
          final var grayImg = ImageUtil.toGrayscale(ImageUtil.loadBufferedImage(imgShape.getImageSource()));
          if (grayImg != null) {
            final var origSrc = imgShape.getImageSource();
            imgShape.setImageSource(ImageUtil.bufferedImageToBase64(grayImg));
            shape.paint(dup, null);
            imgShape.setImageSource(origSrc);
          } else {
            shape.paint(dup, null);
          }
        } else if (shape instanceof DynamicElement dynEl) {
          dynEl.paintDynamic(dup, state);
          if (shape instanceof DynamicElementWithPoker dynElWithPoker)
            dynElWithPoker.setAnchor(offset);
        } else if (shape instanceof Text text && portLabels.containsKey(text)) {
          final var port = portLabels.get(text);
          final var bits = port.getPin().getAttributeValue(StdAttr.WIDTH);
          if (bits == null) {
            shape.paint(dup, null);
          } else {
            paintPortLabel(dup, text, "(" + bits.getWidth() + "b)", left, right, widthColor);
          }
        } else shape.paint(dup, null);
        dup.dispose();
      }
    }
    // Unlabeled/custom artwork ports still show a small width inside the body.
    final var widthGraphics = g.create();
    try {
      widthGraphics.setColor(widthColor);
      widthGraphics.setFont(widthGraphics.getFont().deriveFont(4.5f));
      for (final var shape : shapes) {
        if (!(shape instanceof AppearancePort port) || port.getPin() == null
            || matchedPorts.contains(port)) continue;
        final var bits = port.getPin().getAttributeValue(StdAttr.WIDTH);
        if (bits == null) continue;
        final var loc = port.getLocation();
        final int x = loc.getX();
        final int y = loc.getY();
        final int dl = Math.abs(x - left);
        final int dr = Math.abs(x - right);
        final int dt = Math.abs(y - top);
        final int db = Math.abs(y - bottom);
        final int nearest = Math.min(Math.min(dl, dr), Math.min(dt, db));
        final String suffix = "(" + bits.getWidth() + "b)";
        if (nearest == dl) {
          GraphicsUtil.drawText(widthGraphics, suffix, left + 3, y - 2,
              GraphicsUtil.H_LEFT, GraphicsUtil.V_BASELINE);
        } else if (nearest == dr) {
          GraphicsUtil.drawText(widthGraphics, suffix, right - 3, y - 2,
              GraphicsUtil.H_RIGHT, GraphicsUtil.V_BASELINE);
        } else {
          final int textWidth = widthGraphics.getFontMetrics().stringWidth(suffix);
          final int tx = Math.max(left + 2, Math.min(x + 2, right - textWidth - 2));
          GraphicsUtil.drawText(widthGraphics, suffix, tx,
              nearest == dt ? top + 2 : bottom - 2,
              GraphicsUtil.H_LEFT, nearest == dt
                  ? GraphicsUtil.V_TOP : GraphicsUtil.V_BASELINE);
        }
      }
    } finally {
      widthGraphics.dispose();
    }
    g.translate(offset.getX(), offset.getY());
    if (rotate != 0.0) {
      ((Graphics2D) g).rotate(-rotate);
    }
  }

  private static void paintPortLabel(Graphics g, Text text, String suffix,
      int left, int right, Color widthColor) {
    final var label = text.getLabel();
    final var font = label.getFont();
    final var metrics = new TextMetrics(g, font, text.getText());
    final float textX = switch (label.getHorizontalAlignment()) {
      case EditableLabel.RIGHT -> label.getX() - metrics.width;
      case EditableLabel.CENTER -> label.getX() - metrics.width / 2.0f;
      default -> label.getX();
    };
    final float baseline = switch (label.getVerticalAlignment()) {
      case EditableLabel.TOP -> label.getY() + metrics.ascent;
      case EditableLabel.MIDDLE -> label.getY() + (metrics.ascent - metrics.descent) / 2.0f;
      case EditableLabel.BOTTOM -> label.getY() - metrics.descent;
      default -> label.getY();
    };
    final var small = font.deriveFont(Math.max(3.0f, Math.min(5.0f, font.getSize2D() * 0.55f)));
    final int suffixWidth = new TextMetrics(g, small, suffix).width;
    final float suffixX = textX + metrics.width + 1.5f;
    // Right-aligned labels may already be close to the edge. Move only the
    // painted label just enough to fit the suffix; do not move its saved anchor.
    final int shift = Math.min(0, (int) Math.floor(right - 3 - suffixWidth - suffixX));
    final int safeShift = Math.max(shift, Math.min(0, (int) Math.ceil(left + 2 - textX)));
    g.translate(safeShift, 0);
    text.paint(g, null);
    g.translate(-safeShift, 0);
    g.setFont(small);
    g.setColor(widthColor);
    final int sx = Math.round(suffixX + safeShift);
    // In an exceptionally narrow hand-drawn symbol, keep the label unchanged
    // rather than overflowing; the real width remains available on the pin.
    if (sx + suffixWidth <= right - 1 && sx >= left) {
      g.drawString(suffix, sx, Math.round(baseline));
    }
  }

  public boolean isNamedBoxShapedFixedSize() {
    if (circuit == null || circuit.getStaticAttributes() == null) return true;
    final var staticAttrs = circuit.getStaticAttributes();
    return staticAttrs.containsAttribute(CircuitAttributes.NAMED_CIRCUIT_BOX_FIXED_SIZE)
        ? staticAttrs.getValue(CircuitAttributes.NAMED_CIRCUIT_BOX_FIXED_SIZE)
        : true;
  }

  public void recomputeDefaultAppearance() {
    final var shapes = DefaultAppearance.build(circuitPins.getPins(), getCircuitAppearance(),
        isNamedBoxShapedFixedSize(), getName());
    setObjectsForce(shapes, true);
  }

  void recomputePorts() {
    if (isDefaultAppearance()) {
      recomputeDefaultAppearance();
    } else {
      fireCircuitAppearanceChanged(CircuitAppearanceEvent.ALL_TYPES);
    }
  }

  public void removeCircuitAppearanceListener(CircuitAppearanceListener l) {
    listeners.remove(l);
  }

  @Override
  public void removeObjects(Collection<? extends CanvasObject> shapes) {
    super.removeObjects(shapes);
    checkToFirePortsChanged(shapes);
  }

  public void repairCustomAppearance(List<CanvasObject> oldCustomAppearanceElements) {
    final var pinByLocation = new HashMap<Location, Instance>();
    for (final var pin : circuitPins.getPins()) {
      pinByLocation.put(pin.getLocation(), pin);
    }
    final var cloned = new ArrayList<CanvasObject>(oldCustomAppearanceElements.size());
    for (final var obj : oldCustomAppearanceElements) {
      if (obj instanceof AppearancePort srcPort) {
        final var targetPin = pinByLocation.get(srcPort.getPin().getLocation());
        if (targetPin != null) {
          cloned.add(new AppearancePort(srcPort.getLocation(), targetPin));
        }
      } else {
        cloned.add(obj.clone());
      }
    }
    setObjectsForce(cloned);
  }

  public void removeDynamicElement(InstanceComponent c) {
    final var toRemove = new ArrayList<CanvasObject>();
    for (final var obj : super.getObjectsFromBottom()) {
      if (obj instanceof DynamicElement el && el.getPath().contains(c)) {
        toRemove.add(obj);
      }
    }
    if (toRemove.isEmpty()) return;
    var oldSuppress = suppressRecompute;
    try {
      suppressRecompute = true;
      removeObjects(toRemove);
    } finally {
      suppressRecompute = oldSuppress;
    }
    fireCircuitAppearanceChanged(CircuitAppearanceEvent.ALL_TYPES);
  }

  public void repairDynamicElementPaths(ReplacementMap replacements) {
    final var removals = replacements.getRemovals();
    if (removals.isEmpty()) return;

    var changed = false;
    final var toRemove = new ArrayList<CanvasObject>();
    for (final var obj : super.getObjectsFromBottom()) {
      if (obj instanceof DynamicElement el && el.getPath().containsAny(removals)) {
        if (el.getPath().replaceComponents(replacements)) {
          changed = true;
        } else {
          toRemove.add(obj);
        }
      }
    }

    if (!toRemove.isEmpty()) {
      var oldSuppress = suppressRecompute;
      try {
        suppressRecompute = true;
        removeObjects(toRemove);
      } finally {
        suppressRecompute = oldSuppress;
      }
      changed = true;
    }
    if (changed) fireCircuitAppearanceChanged(CircuitAppearanceEvent.ALL_TYPES);
  }

  void replaceAutomatically(List<AppearancePort> removes, List<AppearancePort> adds) {
    // this should be called only when substituting ports for the custom appearance
    var oldSuppress = suppressRecompute;
    try {
      suppressRecompute = true;
      final var hasCustom = hasCustomAppearance();
      if (hasCustom) {
        defaultCustomAppearance = DefaultCustomAppearance.build(circuitPins.getPins());
        removeObjects(removes);
        addObjects(getCustomObjectsFromBottom().size() - 1, adds);
      } else {
        super.removeObjects(getCustomObjectsFromBottom());
        defaultCustomAppearance = DefaultCustomAppearance.build(circuitPins.getPins());
        setObjectsForce(defaultCustomAppearance, false);
      }
    } finally {
      suppressRecompute = oldSuppress;
    }
    fireCircuitAppearanceChanged(CircuitAppearanceEvent.ALL_TYPES);
  }

  public void setObjectsForce(List<? extends CanvasObject> shapesBase) {
    setObjectsForce(shapesBase, false);
  }

  public void setObjectsForce(List<? extends CanvasObject> shapesBase, boolean isDefault) {
    // Outside the appearance editor, the anchor is not drawn at all, and ports
    // are always drawn last (as the top layer) by the simulation rendering
    // code. So, the layer-order of ports and anchor within the shape lists does
    // not really matter much. However, we force the anchor to be in the last
    // position (top  layer), so it is easier to move, and we force the ports to
    // be next to last (near top layer), so it matches the simulation rendering.

    // Must manually deep-copy arrays in Java...
    // final var shapes = new ArrayList<CanvasObject>(shapesBase);
    final var nrOfShapes = shapesBase.size();
    final var shapes = new ArrayList<CanvasObject>(nrOfShapes);
    final var end = nrOfShapes - 1;
    for (var shapeCount = 0; shapeCount < nrOfShapes; shapeCount++) {
      shapes.add(shapesBase.get(shapeCount).clone());
    }
    var reserved = 0;
    for (var shapeIndex = end; shapeIndex >= 0; shapeIndex--) { // count ports, move anchor to end
      final var obj = shapes.get(shapeIndex);
      if (obj instanceof AppearanceAnchor) {
        if (shapeIndex != end) {
          shapes.remove(shapeIndex);
          shapes.add(obj);
        }
        reserved++;
      } else if (obj instanceof AppearancePort) {
        if (shapeIndex != end - reserved) {
          shapes.remove(shapeIndex);
          shapes.add(end - reserved, obj);
        }
        reserved++;
      }
    }

    try {
      suppressRecompute = true;
      if (isDefault) {
        defaultCanvasObjects.clear();
        defaultCanvasObjects.addAll(shapes);
      } else {
        super.removeObjects(new ArrayList<>(getCustomObjectsFromBottom()));
        super.addObjects(0, shapes);
      }
    } finally {
      suppressRecompute = false;
    }
    fireCircuitAppearanceChanged(CircuitAppearanceEvent.ALL_TYPES);
  }

  @Override
  public void translateObjects(Collection<? extends CanvasObject> shapes, int dx, int dy) {
    super.translateObjects(shapes, dx, dy);
    checkToFirePortsChanged(shapes);
  }

  @Override
  public void attributeValueChanged(AttributeEvent e) {
    if (e.getAttribute() == CircuitAttributes.APPEARANCE_ATTR) {
      if (e.getValue() == CircuitAttributes.APPEAR_CLASSIC
          || e.getValue() == CircuitAttributes.APPEAR_FPGA
          || e.getValue() == CircuitAttributes.APPEAR_EVOLUTION) {
        recomputeDefaultAppearance();
      }
    }
  }
}
