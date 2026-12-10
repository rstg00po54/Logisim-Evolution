/*
 * Logisim-evolution - digital logic design tool and simulator
 * This is free software released under GNU GPLv3 license
 */
package com.cburch.logisim.gui.main;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitMutation;
import com.cburch.logisim.circuit.Wire;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.util.StringGetter;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Moves an orthogonal wire segment without moving its electrical connections. */
final class WireSegmentDrag {
  private final Circuit circuit;
  private final Wire wire;
  private final MouseEvent press;
  private final Set<Wire> removed = new HashSet<>();
  private final Location anchor0;
  private final Location anchor1;
  private final boolean free0;
  private final boolean free1;
  private List<Wire> preview = List.of();
  private boolean valid = true;
  private boolean moved;
  private int offset;

  private WireSegmentDrag(Circuit circuit, Wire wire, MouseEvent press) {
    this.circuit = circuit;
    this.wire = wire;
    this.press = press;
    removed.add(wire);
    free0 = isFreeEnd(wire.getEnd0());
    free1 = isFreeEnd(wire.getEnd1());
    anchor0 = findAnchor(wire.getEnd0());
    anchor1 = findAnchor(wire.getEnd1());
  }

  static WireSegmentDrag begin(Canvas canvas, MouseEvent e) {
    final var circuit = canvas.getCircuit();
    if (circuit == null || !canvas.getProject().getLogisimFile().contains(circuit)) return null;
    final var raw = Location.create(e.getX(), e.getY(), false);
    final var p = Canvas.snapWiringLocation(canvas, e.getX(), e.getY());
    if (!circuit.getNonWires(p).isEmpty() || circuit.getAllContaining(raw).stream()
        .anyMatch(c -> !(c instanceof Wire))) return null;
    Wire found = null;
    for (final var w : circuit.getWires()) {
      if (!w.contains(p) || !w.contains(raw) || w.endsAt(p)) continue;
      if (found != null) return null;
      found = w;
    }
    if (found == null) return null;
    // A crossing or junction is still a wiring point, not a draggable segment.
    for (final var w : circuit.getWires()) {
      if (w != found && w.contains(p)) return null;
      if (w != found && (interior(found, w.getEnd0()) || interior(found, w.getEnd1()))) return null;
    }
    for (final var c : circuit.getNonWires()) {
      for (final var end : c.getEnds()) if (interior(found, end.getLocation())) return null;
    }
    return new WireSegmentDrag(circuit, found, e);
  }

  private static boolean interior(Wire w, Location p) {
    return w.contains(p) && !w.endsAt(p);
  }

  private boolean isFreeEnd(Location end) {
    if (!circuit.getNonWires(end).isEmpty()) return false;
    for (final var w : circuit.getWires()) {
      if (!w.equals(wire) && w.contains(end)) return false;
    }
    return true;
  }

  private Location findAnchor(Location end) {
    if (!circuit.getNonWires(end).isEmpty()) return end;
    Wire neighbor = null;
    for (final var w : circuit.getWires()) {
      if (w.equals(wire) || !w.contains(end)) continue;
      if (neighbor != null || !w.endsAt(end) || w.isVertical() == wire.isVertical()) return end;
      neighbor = w;
    }
    if (neighbor == null) return end;
    for (final var w : circuit.getWires()) {
      if (!w.equals(neighbor) && (interior(neighbor, w.getEnd0()) || interior(neighbor, w.getEnd1()))) return end;
    }
    for (final var c : circuit.getNonWires()) {
      for (final var port : c.getEnds()) if (interior(neighbor, port.getLocation())) return end;
    }
    if (!removed.add(neighbor)) return end;
    return neighbor.getEnd0().equals(end) ? neighbor.getEnd1() : neighbor.getEnd0();
  }

  MouseEvent pressEvent() {
    return press;
  }

  boolean isClick() {
    return !moved;
  }

  boolean isVertical() {
    return wire.isVertical();
  }

  void update(MouseEvent e) {
    final int dx = e.getX() - press.getX();
    final int dy = e.getY() - press.getY();
    moved |= Math.abs(dx) > 3 || Math.abs(dy) > 3;
    offset = wire.isVertical() ? Canvas.snapXToGrid(dx) : Canvas.snapYToGrid(dy);
    if (offset == 0) {
      preview = List.of();
      valid = true;
      return;
    }
    final var p = shifted(wire.getEnd0());
    final var q = shifted(wire.getEnd1());
    final List<Wire> next = new ArrayList<>();
    if (!free0) add(next, anchor0, p);
    add(next, p, q);
    if (!free1) add(next, q, anchor1);
    preview = next;
    valid = clear(next);
  }

  private Location shifted(Location p) {
    return Location.create(p.getX() + (wire.isVertical() ? offset : 0),
        p.getY() + (wire.isVertical() ? 0 : offset), false);
  }

  private static void add(List<Wire> list, Location a, Location b) {
    if (!a.equals(b)) list.add(Wire.create(a, b));
  }

  private boolean clear(List<Wire> next) {
    final Set<Location> occupied = new HashSet<>();
    // Use the original electrical net, not signal values or wire color.
    // Reconnecting to another segment of this same net is safe.
    final var originalNet = circuit.getWireSet(wire);
    // An originally dangling end may be deliberately dropped on an unused
    // component terminal. Connected ends and segment interiors must not
    // acquire new connections while rerouting.
    final var freeTarget0 = free0 ? shifted(wire.getEnd0()) : null;
    final var freeTarget1 = free1 ? shifted(wire.getEnd1()) : null;
    for (final var w : next) {
      final var a = w.getEnd0();
      final var b = w.getEnd1();
      final int dx = Integer.compare(b.getX(), a.getX()) * 5;
      final int dy = Integer.compare(b.getY(), a.getY()) * 5;
      if (a.getX() % 5 != 0 || a.getY() % 5 != 0 || b.getX() % 5 != 0 || b.getY() % 5 != 0) return false;
      final long length = Math.abs((long) b.getX() - a.getX()) + Math.abs((long) b.getY() - a.getY());
      if (length > 20000) return false;
      int x = a.getX(), y = a.getY();
      while (true) {
        final var p = Location.create(x, y, false);
        final boolean anchor = (!free0 && p.equals(anchor0)) || (!free1 && p.equals(anchor1));
        if (!occupied.add(p) && !w.endsAt(p)) return false;
        if (!anchor) {
          for (final var old : circuit.getWires()) {
            if (removed.contains(old) || !old.contains(p)) continue;
            // WireRepair merges overlaps and splits at junctions. Permit these
            // contacts only within the original net; for other nets, allow
            // ordinary interior-to-interior perpendicular crossings only.
            if (originalNet.containsWire(old)) continue;
            if (w.isVertical() == old.isVertical() || w.endsAt(p) || old.endsAt(p)) {
              return false;
            }
          }
          for (final var c : circuit.getNonWires()) {
            if (c.getEnd(p) != null) {
              final boolean freeTarget = w.endsAt(p)
                  && (p.equals(freeTarget0) || p.equals(freeTarget1));
              if (!freeTarget) return false;
              // A wire from a different net is still rejected by the wire
              // checks above. Only an intentional endpoint-to-pin connection
              // bypasses the component obstacle at this exact coordinate.
              continue;
            }
            final var bds = c.getBounds();
            if (x > bds.getX() && x < bds.getX() + bds.getWidth()
                && y > bds.getY() && y < bds.getY() + bds.getHeight()) return false;
          }
        }
        if (x == b.getX() && y == b.getY()) break;
        x += dx;
        y += dy;
      }
    }
    return true;
  }

  void paint(Graphics2D g) {
    if (offset == 0) return;
    g.setColor(valid ? new Color(0x25, 0x63, 0xeb) : new Color(0xdc, 0x26, 0x26));
    g.setStroke(new BasicStroke(1.0f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
        10.0f, new float[] {5.0f, 3.0f}, 0.0f));
    for (final var w : preview) {
      final var a = w.getEnd0();
      final var b = w.getEnd1();
      g.drawLine(a.getX(), a.getY(), b.getX(), b.getY());
    }
  }

  void finish(Canvas canvas) {
    if (offset == 0 || canvas.getCircuit() != circuit
        || !canvas.getProject().getLogisimFile().contains(circuit)) return;
    if (!valid || !circuit.getWires().containsAll(removed) || !clear(preview)) {
      canvas.setErrorMessage(message("Cannot move wire: the new route would conflict."));
      return;
    }
    final var mutation = new CircuitMutation(circuit);
    mutation.removeAll(removed);
    // An exact segment already present on the original net needs no second
    // insertion. Partial overlaps are normalized by the circuit's WireRepair.
    final var additions = new ArrayList<Wire>();
    for (final var w : preview) {
      if (removed.contains(w) || !circuit.getWires().contains(w)) additions.add(w);
    }
    mutation.addAll(additions);
    canvas.setErrorMessage(null);
    canvas.getProject().doAction(mutation.toAction(message("Move wire segment")));
  }

  private static StringGetter message(String text) {
    return new StringGetter() {
      @Override public String toString() { return text; }
    };
  }
}
