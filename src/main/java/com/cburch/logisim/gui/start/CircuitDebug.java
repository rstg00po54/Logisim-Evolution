/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.gui.start;

import com.cburch.logisim.Main;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.circuit.SubcircuitFactory;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.file.Loader;
import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.proj.Project;
import com.cburch.logisim.std.memory.Mem;
import com.cburch.logisim.std.memory.MemContents;
import com.cburch.logisim.std.wiring.Pin;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Bounded, read-mostly, headless circuit debugger. Never saves the input circuit. */
public final class CircuitDebug {
  private record Node(String id, CircuitState state, Component component) {
    String label() {
      var attrs = component.getAttributeSet();
      return attrs.containsAttribute(StdAttr.LABEL) ? attrs.getValue(StdAttr.LABEL) : "";
    }
  }

  private final Project project;
  private final com.cburch.logisim.circuit.Circuit circuit;
  private CircuitState root;
  private List<Node> nodes;
  private int failures;
  private long ticks;

  private CircuitDebug(LogisimFile file, String circuitName) {
    project = new Project(file);
    circuit = circuitName == null ? file.getMainCircuit() : file.getCircuit(circuitName);
    if (circuit == null) {
      project.getSimulator().shutDown();
      throw new IllegalArgumentException("Unknown circuit: " + circuitName);
    }
  }

  private void reset() {
    root = CircuitState.createRootState(project, circuit, Thread.currentThread());
    ticks = 0;
    settle();
    nodes = new ArrayList<>();
    collect(root, "/", 0);
    nodes.sort(Comparator.comparing(Node::id));
  }

  private void settle() {
    var prop = root.getPropagator();
    prop.propagate();
    if (prop.isOscillating()) throw new IllegalStateException("Circuit oscillation");
  }

  private void collect(CircuitState state, String prefix, int depth) {
    if (depth > 128) throw new IllegalStateException("Subcircuit depth limit");
    for (var c : state.getCircuit().getNonWires()) {
      if (nodes.size() >= 100000) throw new IllegalStateException("Component limit");
      var loc = c.getLocation();
      var id = prefix + loc.getX() + "," + loc.getY();
      nodes.add(new Node(id, state, c));
      if (c.getFactory() instanceof SubcircuitFactory && state.getData(c) instanceof CircuitState sub) {
        collect(sub, id + "/", depth + 1);
      }
    }
  }

  private Node node(String name) {
    Node match = null;
    for (var n : nodes) {
      if (n.id().equals(name) || (!name.isEmpty() && name.equals(n.label()))) {
        if (match != null) throw new IllegalArgumentException("Ambiguous selector: " + name);
        match = n;
      }
    }
    if (match == null) throw new IllegalArgumentException("Unknown selector: " + name);
    return match;
  }

  private static String clean(String value) {
    return value == null ? "" : value.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
  }

  private static long hex(String value) {
    return Long.parseUnsignedLong(value.replaceFirst("^(0x|0X)", ""), 16);
  }

  private static Value port(Node n, int index) {
    return n.state().getValue(n.component().getEnd(index).getLocation());
  }

  private static MemContents memory(Node n) {
    if (!(n.component().getFactory() instanceof Mem m)) {
      throw new IllegalArgumentException("Not a memory: " + n.id());
    }
    return m.getContents(n.state().getInstanceState(n.component()));
  }

  private static void checkFits(long value, int bits) {
    if (bits < 1 || bits > 64 || (bits < 64 && (value >>> bits) != 0)) {
      throw new IllegalArgumentException("Value exceeds width " + bits);
    }
  }

  private void result(String target, Value actual, String expected) {
    long value = hex(expected);
    checkFits(value, actual.getWidth());
    boolean pass = actual.isFullyDefined() && actual.toLongValue() == value;
    if (!pass) failures++;
    System.out.printf("%s\t%d\t%s\t%s\t%s%n",
        pass ? "PASS" : "FAIL", ticks, target, expected, actual.toHexString());
  }

  private CircuitState scope(String selector) {
    if (selector.equals("/")) return root;
    var n = node(selector);
    if (n.state().getData(n.component()) instanceof CircuitState sub) return sub;
    throw new IllegalArgumentException("Not a subcircuit instance: " + selector);
  }

  private void inspectNet(Node source, int portIndex, int bit, int limit) {
    if (limit < 1 || limit > 500) throw new IllegalArgumentException("NET limit 1..500");
    var end = source.component().getEnd(portIndex);
    var matches = com.cburch.logisim.circuit.DebugConnectivity.connectedBit(
        source.state().getCircuit(), end.getLocation(), bit);
    int count = 0;
    for (var n : nodes) {
      if (n.state() != source.state()) continue;
      for (int i = 0; i < n.component().getEnds().size(); i++) {
        var e = n.component().getEnd(i);
        var bits = matches.get(e.getLocation());
        if (bits == null) continue;
        if (count++ >= limit) continue;
        var direction = e.isInput() ? (e.isOutput() ? "IO" : "IN") : "OUT";
        System.out.printf("NET\t%s\t%d\t%s\t%s\t%s\t%s\t%s%n",
            n.id(), i, bits, direction, clean(n.component().getFactory().getName()),
            clean(n.label()), port(n, i).toHexString());
      }
    }
    System.out.printf("NET_TOTAL\t%d%n", count);
  }

  private record BitPort(Node node, int port, int bit) {}

  // Follow electrically connected bits within each circuit, and exact pin mappings
  // across subcircuit boundaries. Do not traverse combinational or sequential logic.
  private void traceBit(Node start, int portIndex, int bit, int limit) {
    if (limit < 1 || limit > 500) throw new IllegalArgumentException("TRACE limit 1..500");
    var startEnd = start.component().getEnd(portIndex);
    if (bit < 0 || bit >= startEnd.getWidth().getWidth())
      throw new IllegalArgumentException("TRACE bit outside port width");
    var queue = new java.util.ArrayDeque<BitPort>();
    var seen = new java.util.HashSet<BitPort>();
    queue.add(new BitPort(start, portIndex, bit));
    seen.add(queue.peek());
    int visited = 0;
    while (!queue.isEmpty() && visited < limit) {
      var current = queue.remove();
      var n = current.node();
      var end = n.component().getEnd(current.port());
      var direction = end.isInput() ? (end.isOutput() ? "IO" : "IN") : "OUT";
      System.out.printf("TRACE\t%s\t%d\t%d\t%s\t%s\t%s\t%s%n",
          n.id(), current.port(), current.bit(), direction,
          clean(n.component().getFactory().getName()), clean(n.label()),
          port(n, current.port()).toHexString());
      visited++;
      // Follow the real simulator's net, including splitter bit remapping.
      java.util.Map<Location, List<Integer>> matches;
      try {
        matches = com.cburch.logisim.circuit.DebugConnectivity.connectedBit(
            n.state().getCircuit(), end.getLocation(), current.bit());
      } catch (IllegalArgumentException ex) {
        System.out.printf("TRACE_STOP\t%s\t%d\t%s%n", n.id(), current.port(), clean(ex.getMessage()));
        matches = java.util.Map.of();
      }
      for (var other : nodes) {
        if (other.state() != n.state()) continue;
        for (int p = 0; p < other.component().getEnds().size(); p++) {
          var e = other.component().getEnd(p);
          var mappedBits = matches.get(e.getLocation());
          if (mappedBits == null) continue;
          for (int mapped : mappedBits) {
            if (mapped >= e.getWidth().getWidth()) continue;
            var next = new BitPort(other, p, mapped);
            if (seen.size() >= 10000) throw new IllegalArgumentException("TRACE traversal limit");
            if (seen.add(next)) queue.add(next);
          }
        }
      }
      // Parent component port -> child circuit pin, or the reverse.
      if (n.component().getFactory() instanceof SubcircuitFactory
          && n.component().getAttributeSet() instanceof com.cburch.logisim.circuit.CircuitAttributes attrs
          && n.state().getData(n.component()) instanceof CircuitState child) {
        var pin = attrs.getPinInstances()[current.port()].getComponent();
        for (var other : nodes) {
          if (other.state() == child && other.component() == pin) {
            addBoundary(current, new BitPort(other, 0, current.bit()), queue, seen);
          }
        }
      } else if (n.component().getFactory() instanceof Pin && n.state() != root) {
        for (var parent : nodes) {
          if (!(parent.component().getAttributeSet() instanceof com.cburch.logisim.circuit.CircuitAttributes attrs)
              || parent.state().getData(parent.component()) != n.state()) continue;
          var pins = attrs.getPinInstances();
          for (int p = 0; p < pins.length; p++) {
            if (pins[p].getComponent() == n.component())
              addBoundary(current, new BitPort(parent, p, current.bit()), queue, seen);
          }
        }
      }
    }
    System.out.printf("TRACE_TOTAL\t%d\ttruncated=%s%n", visited, !queue.isEmpty());
  }

  private static void addBoundary(BitPort from, BitPort to,
      java.util.ArrayDeque<BitPort> queue, java.util.Set<BitPort> seen) {
    if (seen.size() >= 10000) throw new IllegalArgumentException("TRACE traversal limit");
    if (seen.add(to)) {
      queue.add(to);
      System.out.printf("BRIDGE\t%s\t%d\t%d\t%s\t%d\t%d%n",
          from.node().id(), from.port(), from.bit(), to.node().id(), to.port(), to.bit());
    }
  }

  private java.awt.Rectangle imageBounds(CircuitState state) {
    var probe = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB);
    var g = probe.createGraphics();
    try {
      var bounds = state.getCircuit().getBounds(g).expand(40);
      return new java.awt.Rectangle(bounds.getX(), bounds.getY(), bounds.getWidth(), bounds.getHeight());
    } finally {
      g.dispose();
    }
  }

  private void render(CircuitState state, java.awt.Rectangle region, String filename) throws java.io.IOException {
    if (region.width < 1 || region.height < 1 || region.width > 4096 || region.height > 4096
        || (long)region.width * region.height > 12000000)
      throw new IllegalArgumentException("PNG region exceeds pixel limit");
    var image = new java.awt.image.BufferedImage(region.width, region.height, java.awt.image.BufferedImage.TYPE_INT_RGB);
    var g = image.createGraphics();
    try {
      g.setColor(java.awt.Color.WHITE);
      g.fillRect(0, 0, region.width, region.height);
      g.setColor(java.awt.Color.BLACK);
      g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
      g.translate(-region.x, -region.y);
      var panel = new javax.swing.JPanel();
      var context = new com.cburch.logisim.comp.ComponentDrawContext(panel, state.getCircuit(), state, g, g, true);
      context.setShowState(true);
      context.configureScreenRendering(region, false);
      state.getCircuit().draw(context, null);
    } finally {
      g.dispose();
    }
    if (!javax.imageio.ImageIO.write(image, "PNG", new File(filename)))
      throw new java.io.IOException("PNG writer unavailable");
    System.out.printf("PNG\t%s\t%d\t%d%n", filename, region.width, region.height);
  }

  private void command(String line) {
    var a = line.strip().split("\\s+");
    switch (a[0]) {
      case "RESET" -> { arity(a, 1); reset(); }
      case "LIST" -> {
        if (a.length > 3) throw new IllegalArgumentException("LIST [filter] [limit]");
        String filter = a.length >= 2 ? a[1].toLowerCase(java.util.Locale.ROOT) : "";
        int limit = a.length == 3 ? Integer.parseInt(a[2]) : 100;
        if (limit < 1 || limit > 1000) throw new IllegalArgumentException("LIST limit 1..1000");
        int count = 0;
        for (var n : nodes) {
          String type = n.component().getFactory().getName();
          if (!(n.id() + " " + n.label() + " " + type).toLowerCase(java.util.Locale.ROOT).contains(filter)) continue;
          if (count++ < limit) System.out.printf("NODE\t%s\t%s\t%s\t%d%n",
              n.id(), clean(type), clean(n.label()), n.component().getEnds().size());
        }
        System.out.printf("LIST_TOTAL\t%d%n", count);
      }
      case "PORTS" -> {
        arity(a, 2);
        var n = node(a[1]);
        for (int i = 0; i < n.component().getEnds().size(); i++) {
          var end = n.component().getEnd(i);
          var value = port(n, i);
          System.out.printf("PORT\t%s\t%d\t%s\t%d\t%s%n",
              n.id(), i, end.getLocation(), end.getWidth().getWidth(), value.toHexString());
        }
      }
      case "READ" -> {
        arity(a, 3);
        var value = port(node(a[1]), Integer.parseInt(a[2]));
        System.out.printf("READ\t%d\t%s\t%s\t%s%n", ticks, a[1], a[2], value.toHexString());
      }
      case "EXPECT" -> {
        arity(a, 4);
        result(a[1] + ":" + a[2], port(node(a[1]), Integer.parseInt(a[2])), a[3]);
      }
      case "TRACE" -> {
        if (a.length < 4 || a.length > 5) throw new IllegalArgumentException("TRACE selector port bit [limit]");
        traceBit(node(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]),
            a.length == 5 ? Integer.parseInt(a[4]) : 100);
      }
      case "NET" -> {
        if (a.length < 4 || a.length > 5) throw new IllegalArgumentException("NET selector port bit [limit]");
        inspectNet(node(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]),
            a.length == 5 ? Integer.parseInt(a[4]) : 100);
      }
      case "PNG_AUTO" -> {
        arity(a, 3);
        var state = scope(a[1]);
        try {
          render(state, imageBounds(state), a[2]);
        } catch (java.io.IOException ex) { throw new IllegalArgumentException(ex); }
      }
      case "PNG" -> {
        arity(a, 7);
        try {
          render(scope(a[1]), new java.awt.Rectangle(Integer.parseInt(a[2]), Integer.parseInt(a[3]),
              Integer.parseInt(a[4]), Integer.parseInt(a[5])), a[6]);
        } catch (java.io.IOException ex) { throw new IllegalArgumentException(ex); }
      }
      case "WIRE" -> {
        arity(a, 4);
        CircuitState state = root;
        if (!a[1].equals("/")) {
          var n = node(a[1]);
          if (!(n.state().getData(n.component()) instanceof CircuitState sub))
            throw new IllegalArgumentException("Not a subcircuit: " + a[1]);
          state = sub;
        }
        var v = state.getValue(Location.create(Integer.parseInt(a[2]), Integer.parseInt(a[3]), false));
        System.out.printf("WIRE\t%d\t%s\t%s,%s\t%s%n", ticks, a[1], a[2], a[3], v.toHexString());
      }
      case "SET" -> {
        arity(a, 3);
        var n = node(a[1]);
        if (n.state() != root || !(n.component().getFactory() instanceof Pin pin)
            || !pin.isInputPin(Instance.getInstanceFor(n.component())))
          throw new IllegalArgumentException("SET requires a root input pin");
        var state = root.getInstanceState(n.component());
        var width = state.getAttributeValue(StdAttr.WIDTH);
        long value = hex(a[2]);
        checkFits(value, width.getWidth());
        pin.driveInputPin(state, Value.createKnown(width, value));
        root.markComponentAsDirty(n.component());
        settle();
      }
      case "TICK" -> {
        arity(a, 2);
        int count = Integer.parseInt(a[1]);
        if (count < 1 || count > 100000 || ticks + count > 1000000)
          throw new IllegalArgumentException("Tick limit exceeded");
        for (int i = 0; i < count; i++) {
          root.getPropagator().toggleClocks();
          ticks++;
          settle();
        }
        System.out.printf("TICK\t%d%n", ticks);
      }
      case "MEM_READ", "MEM_WRITE", "MEM_EXPECT" -> {
        arity(a, a[0].equals("MEM_READ") ? 3 : 4);
        var n = node(a[1]);
        var mem = memory(n);
        long addr = hex(a[2]);
        checkFits(addr, mem.getLogLength());
        if (a[0].equals("MEM_WRITE")) {
          long value = hex(a[3]);
          checkFits(value, mem.getWidth());
          mem.set(addr, value);
          n.state().markComponentAsDirty(n.component());
          settle();
        } else if (a[0].equals("MEM_EXPECT")) {
          result(a[1] + "[" + a[2] + "]", Value.createKnown(mem.getWidth(), mem.get(addr)), a[3]);
        } else {
          System.out.printf("MEM_READ\t%d\t%s\t%s\t%x%n", ticks, a[1], a[2], mem.get(addr));
        }
      }
      default -> throw new IllegalArgumentException("Unknown command: " + a[0]);
    }
  }

  private static void arity(String[] args, int count) {
    if (args.length != count) throw new IllegalArgumentException("Wrong argument count: " + args[0]);
  }

  public static void main(String[] args) {
    Main.headless = true;
    int exit = 2;
    CircuitDebug debug = null;
    try {
      if (args.length < 2 || args.length > 3)
        throw new IllegalArgumentException("Usage: CircuitDebug circuit.circ commands.txt [circuitName]");
      var file = new Loader(null).openLogisimFile(new File(args[0]));
      debug = new CircuitDebug(file, args.length == 3 ? args[2] : null);
      debug.reset();
      try (var lines = Files.lines(Path.of(args[1]))) {
        var iterator = lines.iterator();
        int lineNo = 0;
        while (iterator.hasNext()) {
          String line = iterator.next().strip();
          if (++lineNo > 10000) throw new IllegalArgumentException("Command limit exceeded");
          if (line.isEmpty() || line.startsWith("#")) continue;
          try { debug.command(line); }
          catch (Exception ex) { throw new IllegalArgumentException("Line " + lineNo + ": " + ex.getMessage(), ex); }
        }
      }
      System.out.printf("SUMMARY\tfailed=%d\tticks=%d%n", debug.failures, debug.ticks);
      exit = debug.failures == 0 ? 0 : 1;
    } catch (Exception ex) {
      System.err.println("ERROR\t" + clean(ex.toString()));
    } finally {
      if (debug != null) debug.project.getSimulator().shutDown();
    }
    System.exit(exit);
  }
}
