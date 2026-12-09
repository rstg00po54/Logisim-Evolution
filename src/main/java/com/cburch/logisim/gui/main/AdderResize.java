/*
 * Logisim-evolution - digital logic design tool and simulator
 * This is free software released under GNU GPLv3 license
 */
package com.cburch.logisim.gui.main;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitMutation;
import com.cburch.logisim.circuit.Wire;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.std.arith.Adder;
import com.cburch.logisim.util.StringGetter;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Corner resizing of supported arithmetic components, with a conservative local wire router. */
final class AdderResize {
  private final Circuit circuit;
  private final Component component;
  private final Bounds original;
  private final boolean left;
  private final boolean top;
  private Bounds preview;

  private record Lead(Location start, Location goal) {}

  private AdderResize(Circuit circuit, Component component, boolean left, boolean top) {
    this.circuit = circuit;
    this.component = component;
    this.original = component.getBounds();
    this.preview = original;
    this.left = left;
    this.top = top;
  }

  static AdderResize begin(Canvas canvas, MouseEvent e) {
    final var circuit = canvas.getCircuit();
    final var selection = canvas.getSelection();
    if (circuit == null || !canvas.getProject().getLogisimFile().contains(circuit)
        || selection.getComponents().size() != 1
        || selection.getAnchoredComponents().size() != 1) return null;
    final var comp = selection.getAnchoredComponents().iterator().next();
    if (!comp.getAttributeSet().containsAttribute(Adder.BODY_WIDTH)
        || !comp.getAttributeSet().containsAttribute(Adder.BODY_HEIGHT)) return null;
    final var b = comp.getBounds();
    final int x = e.getX(), y = e.getY();
    final boolean l = Math.abs(x - b.getX()) <= 4;
    final boolean r = Math.abs(x - b.getX() - b.getWidth()) <= 4;
    final boolean t = Math.abs(y - b.getY()) <= 4;
    final boolean d = Math.abs(y - b.getY() - b.getHeight()) <= 4;
    return (l || r) && (t || d) ? new AdderResize(circuit, comp, l, t) : null;
  }

  void update(MouseEvent e) {
    final int fixedX = left ? original.getX() + original.getWidth() : original.getX();
    final int fixedY = top ? original.getY() + original.getHeight() : original.getY();
    int w = Adder.snapBodySize(left ? fixedX - e.getX() : e.getX() - fixedX);
    int h = Adder.snapBodySize(top ? fixedY - e.getY() : e.getY() - fixedY);
    if (left) w = Math.min(w, fixedX / Adder.BODY_STEP * Adder.BODY_STEP);
    if (top) h = Math.min(h, fixedY / Adder.BODY_STEP * Adder.BODY_STEP);
    if (w < Adder.MIN_BODY_SIZE || h < Adder.MIN_BODY_SIZE) return;
    preview = Bounds.create(left ? fixedX - w : fixedX, top ? fixedY - h : fixedY, w, h);
  }

  void paint(Graphics2D g) {
    g.setColor(new Color(0x25, 0x63, 0xeb, 32));
    g.fillRect(preview.getX(), preview.getY(), preview.getWidth(), preview.getHeight());
    g.setColor(new Color(0x25, 0x63, 0xeb));
    g.setStroke(new BasicStroke(1.0f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
        10.0f, new float[] {4.0f, 3.0f}, 0.0f));
    g.drawRect(preview.getX(), preview.getY(), preview.getWidth(), preview.getHeight());
  }

  void finish(Canvas canvas) {
    if (preview.equals(original) || canvas.getCircuit() != circuit
        || !circuit.contains(component)
        || !canvas.getProject().getLogisimFile().contains(circuit)) return;
    final var attrs = (AttributeSet) component.getAttributeSet().clone();
    attrs.setValue(Adder.BODY_WIDTH, preview.getWidth() / Adder.BODY_STEP);
    attrs.setValue(Adder.BODY_HEIGHT, preview.getHeight() / Adder.BODY_STEP);
    final var loc = Location.create(preview.getX() + preview.getWidth(),
        preview.getY() + preview.getHeight() / 2, false);
    final var next = component.getFactory().createComponent(loc, attrs);
    final var mutation = plan(next);
    if (mutation == null) {
      canvas.setErrorMessage(message("Cannot resize: nearby components or wiring would conflict."));
      return;
    }
    canvas.setErrorMessage(null);
    canvas.getProject().doAction(mutation.toAction(message("Resize component")));
  }

  private static StringGetter message(String value) {
    return new StringGetter() {
      @Override
      public String toString() {
        return value;
      }
    };
  }

  private CircuitMutation plan(Component next) {
    final Set<Wire> removed = new HashSet<>();
    final Set<Location> unchanged = new HashSet<>();
    final Set<Location> oldPorts = new HashSet<>();
    final List<Lead> leads = new ArrayList<>();
    final Set<Location> goals = new HashSet<>();
    for (final var end : component.getEnds()) oldPorts.add(end.getLocation());
    for (int i = 0; i < component.getEnds().size(); i++) {
      final var old = component.getEnd(i).getLocation();
      final var now = next.getEnd(i).getLocation();
      if (old.equals(now)) {
        unchanged.add(old);
        continue;
      }
      // Directly abutting component ports and multi-branch junctions are not
      // automatically rewritten in this initial implementation.
      for (final var other : circuit.getNonWires(old)) {
        if (other != component) return null;
      }
      final var wires = new ArrayList<Wire>();
      for (final var wire : circuit.getWires()) {
        if (wire.contains(old)) wires.add(wire);
      }
      if (wires.isEmpty()) continue;
      if (wires.size() != 1) return null;
      final var wire = wires.getFirst();
      final Location goal;
      if (wire.getEnd0().equals(old)) goal = wire.getEnd1();
      else if (wire.getEnd1().equals(old)) goal = wire.getEnd0();
      else return null;
      if (oldPorts.contains(goal) || !removed.add(wire) || !goals.add(goal)) return null;
      // Never remove a lead that has an additional connection along its interior.
      for (final var other : circuit.getWires()) {
        if (other.equals(wire)) continue;
        if (interior(wire, other.getEnd0()) || interior(wire, other.getEnd1())) return null;
      }
      for (final var other : circuit.getNonWires()) {
        if (other == component) continue;
        for (final var end : other.getEnds()) {
          if (interior(wire, end.getLocation())) return null;
        }
      }
      leads.add(new Lead(now, goal));
    }

    final List<Component> others = new ArrayList<>(circuit.getNonWires());
    others.remove(component);
    final List<Wire> remaining = new ArrayList<>(circuit.getWires());
    remaining.removeAll(removed);
    final var body = next.getBounds();
    for (final var other : others) {
      final var overlap = body.intersect(other.getBounds());
      if (overlap.getWidth() > 0 && overlap.getHeight() > 0) return null;
      for (final var end : next.getEnds()) {
        final var p = end.getLocation();
        if (!unchanged.contains(p) && inside(other.getBounds(), p)) return null;
      }
    }
    // The new body may touch unchanged ports, but must not swallow existing wires.
    for (final var wire : remaining) {
      if (!bodyClear(body, wire, unchanged)) return null;
    }

    final List<Wire> added = new ArrayList<>();
    for (final var lead : leads) {
      if (lead.start().equals(lead.goal())) continue;
      final var path = findPath(lead, body, others, remaining, added, goals);
      if (path == null) return null;
      for (int i = 1; i < path.size(); i++) {
        final var a = path.get(i - 1);
        final var b = path.get(i);
        if (!a.equals(b)) added.add(Wire.create(a, b));
      }
    }

    final var mutation = new CircuitMutation(circuit);
    mutation.removeAll(removed);
    mutation.replace(component, next);
    mutation.addAll(added);
    return mutation;
  }

  private static boolean interior(Wire wire, Location point) {
    return wire.contains(point) && !point.equals(wire.getEnd0()) && !point.equals(wire.getEnd1());
  }

  private static boolean inside(Bounds b, Location p) {
    return p.getX() >= b.getX() && p.getX() <= b.getX() + b.getWidth()
        && p.getY() >= b.getY() && p.getY() <= b.getY() + b.getHeight();
  }

  private static boolean bodyClear(Bounds b, Wire wire, Set<Location> allowed) {
    final var a = wire.getEnd0();
    final var z = wire.getEnd1();
    final int x0 = Math.max(b.getX(), Math.min(a.getX(), z.getX()));
    final int x1 = Math.min(b.getX() + b.getWidth(), Math.max(a.getX(), z.getX()));
    final int y0 = Math.max(b.getY(), Math.min(a.getY(), z.getY()));
    final int y1 = Math.min(b.getY() + b.getHeight(), Math.max(a.getY(), z.getY()));
    if (x0 > x1 || y0 > y1) return true;
    return x0 == x1 && y0 == y1 && allowed.contains(Location.create(x0, y0, false));
  }

  private static Location point(int x, int y) {
    return Location.create(x, y, false);
  }

  private static List<Location> findPath(Lead lead, Bounds body, List<Component> others,
      List<Wire> remaining, List<Wire> added, Set<Location> goals) {
    final var a = lead.start();
    final var z = lead.goal();
    if (inside(body, z)) return null;
    final List<List<Location>> candidates = new ArrayList<>();
    candidates.add(List.of(a, point(a.getX(), z.getY()), z));
    candidates.add(List.of(a, point(z.getX(), a.getY()), z));
    for (int delta = 10; delta <= 80; delta += 10) {
      for (final int x : new int[] {Math.min(a.getX(), z.getX()) - delta,
          Math.max(a.getX(), z.getX()) + delta, body.getX() - delta,
          body.getX() + body.getWidth() + delta}) {
        candidates.add(List.of(a, point(x, a.getY()), point(x, z.getY()), z));
      }
      for (final int y : new int[] {Math.min(a.getY(), z.getY()) - delta,
          Math.max(a.getY(), z.getY()) + delta, body.getY() - delta,
          body.getY() + body.getHeight() + delta}) {
        candidates.add(List.of(a, point(a.getX(), y), point(z.getX(), y), z));
      }
    }
    List<Location> best = null;
    long bestLength = Long.MAX_VALUE;
    for (final var candidate : candidates) {
      final var path = new ArrayList<Location>();
      for (final var p : candidate) {
        if (path.isEmpty() || !path.getLast().equals(p)) path.add(p);
      }
      long length = 0;
      for (int i = 1; i < path.size(); i++) {
        length += Math.abs((long) path.get(i).getX() - path.get(i - 1).getX())
            + Math.abs((long) path.get(i).getY() - path.get(i - 1).getY());
      }
      if (length >= bestLength || length > 20000) continue;
      if (clearPath(path, lead, body, others, remaining, added, goals)) {
        best = path;
        bestLength = length;
      }
    }
    return best;
  }

  private static boolean clearPath(List<Location> path, Lead lead, Bounds body,
      List<Component> others, List<Wire> remaining, List<Wire> added, Set<Location> goals) {
    final Set<Location> seen = new HashSet<>();
    for (int i = 1; i < path.size(); i++) {
      final var a = path.get(i - 1);
      final var b = path.get(i);
      if ((a.getX() != b.getX() && a.getY() != b.getY())
          || a.getX() % 10 != 0 || a.getY() % 10 != 0
          || b.getX() % 10 != 0 || b.getY() % 10 != 0) return false;
      final int dx = Integer.compare(b.getX(), a.getX()) * 10;
      final int dy = Integer.compare(b.getY(), a.getY()) * 10;
      int x = a.getX(), y = a.getY();
      if (i > 1) {
        x += dx;
        y += dy;
      }
      while (true) {
        final var p = point(x, y);
        final boolean start = p.equals(lead.start());
        final boolean goal = p.equals(lead.goal());
        if (x < 0 || y < 0 || !seen.add(p) || (!start && inside(body, p))) return false;
        if (!goal && goals.contains(p)) return false;
        for (final var other : others) {
          if (!goal && inside(other.getBounds(), p)) return false;
        }
        for (final var wire : remaining) {
          if (!goal && wire.contains(p)) return false;
        }
        for (final var wire : added) {
          if (wire.contains(p)) return false;
        }
        if (x == b.getX() && y == b.getY()) break;
        x += dx;
        y += dy;
      }
    }
    return true;
  }
}
