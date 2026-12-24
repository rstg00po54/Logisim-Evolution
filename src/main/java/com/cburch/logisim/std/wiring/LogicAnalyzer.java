/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.wiring;

import static com.cburch.logisim.util.StringUtil.constantGetter;

import com.cburch.logisim.circuit.CircuitAttributes;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.circuit.TickAware;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.InstanceData;
import com.cburch.logisim.instance.InstanceFactory;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstancePoker;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.InstanceStateImpl;
import com.cburch.logisim.instance.Port;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/** Passive sampled bus monitor. Trace buffers and cursors belong to the circuit state. */
public final class LogicAnalyzer extends InstanceFactory implements TickAware {
  public static final String _ID = "LogicAnalyzer";
  static final int DEPTH = 4096;
  private static final int W = 660, H = 390, X = 126, Y = 60, PLOT = 512, ROW = 60;
  private static final int CLK = 4;
  enum Trigger { RISING, FALLING, VALUE }
  enum Format { HEX, BIN, DEC, SIGNED }
  static final Attribute<Trigger> MODE = Attributes.forOption(
      "trigger", constantGetter("触发条件"), Trigger.values());
  static final Attribute<Integer> SOURCE = Attributes.forIntegerRange(
      "source", constantGetter("触发通道 (1=A, 4=D)"), 1, 4);
  static final Attribute<Integer> BIT = Attributes.forIntegerRange(
      "bit", constantGetter("边沿触发位 (LSB=0)"), 0, 63);
  static final Attribute<String> MATCH = Attributes.forString(
      "match", constantGetter("匹配码 (十进制 / 0x / 0b)"));
  static final Attribute<Double> RATE = Attributes.forDouble(
      "clockHz", constantGetter("外部时钟 Hz (0=只计周期)"));
  private static final Color INK = new Color(0xEDF6FF), MUTED = new Color(0xA9BED3),
      GRID = new Color(0x2B414F), GOLD = new Color(0xFFCD70), PINK = new Color(0xFF8DAD);
  private static final Color[] COLORS = {new Color(0x69E5CE), new Color(0x85BEFF),
      new Color(0xC8A5FF), new Color(0xFFBC83)};

  public LogicAnalyzer() {
    super(_ID, constantGetter("逻辑分析仪"));
    setIcon(new javax.swing.Icon() {
      public int getIconWidth() { return com.cburch.logisim.prefs.AppPreferences.getScaled(20); }
      public int getIconHeight() { return getIconWidth(); }
      public void paintIcon(java.awt.Component c, java.awt.Graphics graphics, int x, int y) {
        var g = (Graphics2D) graphics.create();
        try {
          g.translate(x, y);
          g.scale(getIconWidth() / 20.0, getIconHeight() / 20.0);
          g.setColor(c == null ? Color.BLACK : c.getForeground());
          g.drawRect(1, 2, 18, 16);
          g.drawPolyline(new int[] {3, 6, 6, 13, 13, 17}, new int[] {9, 9, 5, 5, 9, 9}, 6);
          g.drawPolyline(new int[] {3, 9, 9, 17}, new int[] {12, 12, 15, 15}, 4);
        } finally {
          g.dispose();
        }
      }
    });
    setOffsetBounds(Bounds.create(0, 0, W, H));
    setInstancePoker(Poker.class);
    setAttributes(new Attribute<?>[] {MODE, SOURCE, BIT, MATCH, RATE},
        new Object[] {Trigger.RISING, 1, 0, "0x0", 0.0});
    var ports = new Port[5];
    for (int i = 0; i < 4; i++) {
      ports[i] = new Port(0, 90 + ROW * i, Port.INPUT, BitWidth.UNKNOWN);
      ports[i].setToolTip(constantGetter("通道 " + "ABCD".charAt(i) + " (自动位宽)"));
    }
    ports[CLK] = new Port(0, 330, Port.INPUT, BitWidth.ONE);
    ports[CLK].setToolTip(constantGetter("CLK 上升沿采样，悬空时自动采样"));
    setPorts(ports);
  }

  static String format(Value v, Format fmt) {
    if (v == null || v.getWidth() == 0) return "-";
    if (fmt == Format.BIN) return v.toBinaryString();
    if (fmt == Format.HEX) return v.toHexString().toUpperCase(Locale.ROOT);
    if (!v.isFullyDefined()) return v.isErrorValue() ? "E" : "X";
    long raw = v.toLongValue();
    int shift = 64 - v.getWidth();
    return fmt == Format.SIGNED ? Long.toString((raw << shift) >> shift)
        : Long.toUnsignedString(raw);
  }

  static long parse(String input) {
    String s = input.strip().toLowerCase(Locale.ROOT).replace("_", "");
    if (s.startsWith("0x")) return Long.parseUnsignedLong(s.substring(2), 16);
    if (s.startsWith("0b")) return Long.parseUnsignedLong(s.substring(2), 2);
    return Long.parseUnsignedLong(s, 10);
  }

  static boolean matches(Trigger mode, int bit, long target, Value before, Value now) {
    if (now == null || now.getWidth() == 0) return false;
    if (mode == Trigger.VALUE) return now.isFullyDefined() && now.toLongValue() == target;
    if (before == null || bit >= before.getWidth() || bit >= now.getWidth()) return false;
    Value from = mode == Trigger.RISING ? Value.FALSE : Value.TRUE;
    Value to = mode == Trigger.RISING ? Value.TRUE : Value.FALSE;
    return before.get(bit) == from && now.get(bit) == to;
  }

  static final class Data implements InstanceData, Cloneable {
    // Rows are never mutated after insertion, so a shallow ring copy isolates clones.
    Value[][] ring = new Value[DEPTH][];
    Value last = Value.UNKNOWN;
    boolean pending, external, paused, armed;
    int count, span = 16, offset, expanded = -1, page, source, bit;
    long next, trigger = -1, a = -1, b = -1, target;
    boolean second;
    double hz;
    Format fmt = Format.HEX;
    Trigger mode = Trigger.RISING;
    String error = "";

    @Override
    public synchronized Data clone() {
      try {
        Data d = (Data) super.clone();
        d.ring = ring.clone();
        return d;
      } catch (CloneNotSupportedException ex) {
        throw new AssertionError(ex);
      }
    }

    long start() { return next - Math.min(count, span) - offset; }
    Value[] at(long n) {
      return n < next - count || n >= next ? null : ring[(int) (n % DEPTH)];
    }
    Value get(long n, int ch) {
      var row = at(n);
      return row == null ? null : row[ch];
    }
    void clear() {
      count = offset = 0;
      next = 0;
      a = b = trigger = -1;
      paused = armed = second = false;
      error = "";
    }
    void add(Value[] row) {
      if (paused) return;
      if (armed && matches(mode, bit, target, get(next - 1, source), row[source])) {
        trigger = next;
        armed = false;
      }
      ring[(int) (next % DEPTH)] = row;
      next++;
      count = Math.min(DEPTH, count + 1);
      if (trigger >= 0 && next - trigger >= Math.max(1, span / 2)) paused = true;
    }
    void view(long left) {
      offset = (int) Math.max(0, Math.min(Math.max(0, count - span), next - span - left));
    }
    void zoom(double fraction, double steps) {
      long left = start();
      int old = span;
      span = steps < 0 ? Math.max(4, span / 2) : Math.min(512, span * 2);
      if (paused) view(left + Math.round(fraction * (old - span)));
    }
    String csv() {
      var out = new StringBuilder("sample,time_s,A_bin,B_bin,C_bin,D_bin\n");
      for (long i = next - count; i < next; i++) {
        out.append(i).append(',');
        if (hz > 0) out.append(i / hz);
        for (Value v : at(i)) out.append(',').append(v == null ? "" : v.toBinaryString());
        out.append('\n');
      }
      return out.toString();
    }
  }

  private static Data data(InstanceState state) {
    if (state.getData() instanceof Data d) return d;
    var d = new Data();
    state.setData(d);
    return d;
  }

  @Override
  public boolean tick(CircuitState circuit, int ticks, Component component) {
    // The RF sources and converters advance on odd ticks. Observe the settled bus on even ticks.
    if ((ticks & 1) != 0) return false;
    var state = circuit.getReusableInstanceState(component);
    if (state.isPortConnected(CLK)) return false;
    var d = data(state);
    synchronized (d) { d.pending = true; }
    return true;
  }

  @Override
  public void propagate(InstanceState state) {
    var d = data(state);
    boolean ext = state.isPortConnected(CLK);
    Value clk = ext ? state.getPortValue(CLK) : Value.UNKNOWN;
    double rate = 0;
    if (ext) {
      rate = state.getAttributeValue(RATE);
    } else if (state instanceof InstanceStateImpl impl) {
      rate = impl.getCircuitState().getCircuit().getStaticAttributes()
          .getValue(CircuitAttributes.DSP_SAMPLE_RATE);
    } else if (state instanceof InstancePainter painter) {
      rate = painter.getCircuit().getStaticAttributes().getValue(CircuitAttributes.DSP_SAMPLE_RATE);
    }
    if (!(rate > 0) || !Double.isFinite(rate)) rate = 0;
    synchronized (d) {
      if (d.external != ext || d.hz != rate) {
        d.clear();
        d.external = ext;
        d.hz = rate;
        d.last = Value.UNKNOWN;
      }
      boolean sample = ext ? d.last == Value.FALSE && clk == Value.TRUE : d.pending;
      d.last = clk;
      d.pending = false;
      if (!sample || d.paused) return;
      var row = new Value[4];
      for (int i = 0; i < 4; i++) {
        if (state.isPortConnected(i)) row[i] = state.getPortValue(i);
      }
      d.add(row);
    }
  }

  private static void text(Graphics2D g, String s, int x, int y, int size, Color color) {
    g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, size));
    g.setColor(color);
    g.drawString(s, x, y);
  }

  private static void lane(Graphics2D g, Data d, int ch, int bit, int y, int h) {
    Color c = COLORS[ch];
    int step = PLOT / d.span;
    long first = d.start();
    int prev = -1;
    for (int i = 0; i < Math.min(d.span, d.count); i++) {
      Value v = d.get(first + i, ch);
      if (v == null || v.getWidth() == 0 || bit >= v.getWidth()) { prev = -1; continue; }
      if (bit >= 0) v = v.get(bit);
      int x = X + i * step;
      g.setColor(v.isFullyDefined() ? c : PINK);
      if (v.getWidth() == 1) {
        int yy = y + (v == Value.TRUE ? -h : v == Value.FALSE ? h : 0);
        if (prev >= 0) g.drawLine(x, prev, x, yy);
        g.drawLine(x, yy, x + step, yy);
        prev = yy;
      } else {
        int slope = Math.min(3, step / 2);
        for (int sign = -1; sign <= 1; sign += 2) {
          int rail = y + sign * h;
          if (slope > 0) g.drawLine(x, y, x + slope, rail);
          g.drawLine(x + slope, rail, x + step - slope, rail);
          if (slope > 0) g.drawLine(x + step - slope, rail, x + step, y);
        }
      }
      if (step >= 16 && bit < 0 && v.getWidth() > 1) {
        var s = format(v, d.fmt);
        int size = Math.min(11, (step - 6) * 5 / (3 * s.length()));
        if (size >= 7) text(g, s, x + (step - s.length() * size * 3 / 5) / 2, y + 3, size, g.getColor());
      }
    }
  }

  private static String delta(Data d) {
    if (d.a < 0 || d.b < 0) return "";
    long n = Math.abs(d.a - d.b);
    return "dN=" + n + (d.hz > 0 ? String.format(Locale.ROOT, "  %.5g us", n * 1e6 / d.hz) : "");
  }

  private static void display(Graphics2D g, Data d) {
    text(g, "LOGIC ANALYZER", 14, 22, 15, INK);
    String status = !d.error.isEmpty() ? d.error : d.armed ? "ARM " + "ABCD".charAt(d.source)
        + " " + d.mode : d.trigger >= 0 ? "TRIG #" + d.trigger : d.paused ? "HOLD" : "RUN";
    text(g, status, 168, 22, 12, GOLD);
    text(g, (d.external ? "CLK" : "AUTO") + "  " + d.count + "/" + DEPTH, 335, 22, 11, MUTED);
    text(g, delta(d), 475, 22, 10, PINK);
    int step = PLOT / d.span;
    long first = d.start();
    long focus = d.b >= 0 && !d.second ? d.b : d.a >= 0 ? d.a : d.next - 1;
    for (int i = 0; i <= 4; i++) {
      int x = X + i * PLOT / 4;
      g.setColor(GRID);
      g.drawLine(x, Y, x, Y + 240);
      if (i < 4) text(g, "#" + (first + i * d.span / 4), x, 51, 10, MUTED);
    }
    text(g, "@" + Math.max(0, focus), 16, 51, 11, GOLD);
    for (int i = 0; i < 4; i++) text(g, "ABCD".substring(i, i+1), 5, 94 + i * ROW, 9, COLORS[i]);
    if (d.expanded < 0) {
      for (int i = 0; i < 4; i++) {
        int y = 90 + i * ROW;
        var v = d.get(focus, i);
        text(g, "+ " + "ABCD".charAt(i) + (v == null ? "" : " [" + v.getWidth() + "]"),
            20, y - 5, 11, COLORS[i]);
        String s = format(v, d.fmt);
        text(g, s.length() > 17 ? s.substring(0, 15) + ".." : s, 20, y + 11, 10, INK);
        g.setColor(GRID);
        g.drawLine(X, y + 30, X + PLOT, y + 30);
        lane(g, d, i, -1, y, 12);
      }
    } else {
      int ch = d.expanded;
      Value v = d.get(focus, ch);
      int width = v == null ? 0 : v.getWidth();
      int page = d.page * 12 >= width ? 0 : d.page;
      text(g, "- " + "ABCD".charAt(ch) + "  " + (page + 1) + "/" + Math.max(1, (width + 11) / 12),
          20, 76, 11, COLORS[ch]);
      lane(g, d, ch, -1, 73, 10);
      int high = Math.min(width, 12 * (page + 1)) - 1;
      for (int k = high; k >= page * 12; k--) {
        int y = 96 + 17 * (high - k);
        text(g, "D" + k + "  " + v.get(k).toBinaryString(), 36, y + 3, 10, INK);
        lane(g, d, ch, k, y, 5);
      }
      text(g, "ABCD".charAt(ch) + " = " + format(v, d.fmt), X, 315, 10, INK);
    }
    for (int i = 0; i < 3; i++) {
      long pos = i == 0 ? d.trigger : i == 1 ? d.a : d.b;
      if (pos < first || pos >= first + d.span) continue;
      int x = X + (int) (pos - first) * step + step / 2;
      var c = i == 0 ? COLORS[0] : i == 1 ? GOLD : PINK;
      g.setColor(c);
      g.drawLine(x, Y, x, Y + 240);
      text(g, "TAB".substring(i, i+1), x + 1, 37, 10, c);
    }
    text(g, "CLK", 6, 333, 10, MUTED);
    String rate = d.hz > 0 ? String.format(Locale.ROOT, "%.6g Hz", d.hz) : "cycles";
    text(g, rate + "   " + d.span + " samples   " + (d.expanded < 0
        ? "Click channel: bits" : "Click label: collapse") + "   Click trace: A/B   Drag: pan", 45, 335, 11, MUTED);
    String[] labels = {d.paused ? "RUN" : "HOLD", "ARM", "CLEAR", d.fmt.name(), "BITS >",
        "T+", "T-", "CSV"};
    for (int i = 0; i < labels.length; i++) {
      int x = 10 + 80 * i;
      g.setColor(GRID);
      g.fillRoundRect(x, 350, 74, 27, 6, 6);
      text(g, labels[i], x + 37 - labels[i].length() * 3, 368, 11, INK);
    }
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    var b = painter.getBounds();
    var g = (Graphics2D) painter.getGraphics().create();
    try {
      g.translate(b.getX(), b.getY());
      g.setColor(new Color(0x0B151F));
      g.fillRect(0, 0, W, H);
      g.setColor(MUTED);
      g.drawRect(0, 0, W, H);
      var d = painter.getShowState() && painter.getCircuitState() != null
          && painter.getData() instanceof Data trace ? trace : new Data();
      synchronized (d) { display(g, d); }
    } finally {
      g.dispose();
    }
    painter.drawPorts();
  }

  public static boolean hit(InstanceState state, int x, int y, boolean buttons) {
    var b = state.getInstance().getBounds();
    x -= b.getX();
    y -= b.getY();
    return (x >= (buttons ? 18 : X) && x < X + PLOT && y >= Y && y < Y + 240)
        || (buttons && x >= 10 && x < 650 && y >= 350 && y < 377);
  }

  public static void zoom(InstanceState state, int x, double steps) {
    var d = data(state);
    double fraction = (x - state.getInstance().getBounds().getX() - X) / (double) PLOT;
    synchronized (d) { d.zoom(fraction, steps); }
    state.fireInvalidated();
  }

  private static void export(java.awt.Component parent, String csv) {
    SwingUtilities.invokeLater(() -> {
      var chooser = new JFileChooser();
      chooser.setSelectedFile(new java.io.File("logic-trace.csv"));
      if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
      var file = chooser.getSelectedFile().toPath();
      if (Files.exists(file) && JOptionPane.showConfirmDialog(parent, "覆盖已有文件？",
          "CSV", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
      try {
        Files.writeString(file, csv);
      } catch (IOException ex) {
        JOptionPane.showMessageDialog(parent, ex.getMessage(), "CSV", JOptionPane.ERROR_MESSAGE);
      }
    });
  }

  public static final class Poker extends InstancePoker {
    private int down;
    private long left;
    private boolean trace, dragged;

    @Override
    public void mousePressed(InstanceState state, MouseEvent event) {
      var bounds = state.getInstance().getBounds();
      int x = event.getX() - bounds.getX(), y = event.getY() - bounds.getY();
      trace = dragged = false;
      var d = data(state);
      synchronized (d) {
        if (y >= 350 && y < 377 && x >= 10 && x < 650) {
          switch ((x - 10) / 80) {
            case 0 -> {
              if (d.paused) {
                d.offset = 0;
                d.trigger = d.a = d.b = -1;
                d.second = false;
                d.armed = false;
                d.error = "";
              }
              d.paused = !d.paused;
            }
            case 1 -> {
              d.mode = state.getAttributeValue(MODE);
              d.source = state.getAttributeValue(SOURCE) - 1;
              d.bit = state.getAttributeValue(BIT);
              d.error = "";
              d.armed = false;
              d.trigger = d.a = d.b = -1;
              d.second = false;
              try {
                if (d.mode == Trigger.VALUE) d.target = parse(state.getAttributeValue(MATCH));
                Value v = d.get(d.next - 1, d.source);
                if (v != null && (d.mode == Trigger.VALUE
                    ? v.getWidth() < 64 && (d.target >>> v.getWidth()) != 0
                    : d.bit >= v.getWidth())) {
                  d.error = "OUT OF RANGE";
                } else {
                  d.armed = true;
                  d.paused = false;
                  d.offset = 0;
                }
              } catch (NumberFormatException ex) {
                d.error = "BAD VALUE";
              }
            }
            case 2 -> d.clear();
            case 3 -> d.fmt = Format.values()[(d.fmt.ordinal() + 1) % Format.values().length];
            case 4 -> {
              if (d.expanded < 0) d.expanded = 0;
              else {
                var value = d.get(d.next - 1, d.expanded);
                int pages = value == null ? 1 : Math.max(1, (value.getWidth() + 11) / 12);
                d.page = (d.page + 1) % pages;
              }
            }
            case 5, 6 -> d.zoom(0.5, (x - 10) / 80 == 5 ? -1 : 1);
            case 7 -> export(event.getComponent(), d.csv());
          }
        } else if (y >= Y && y < Y + 240 && x >= 18 && x < X + PLOT) {
          if (x < X) {
            d.expanded = d.expanded < 0 ? (y - Y) / ROW : -1;
            d.page = 0;
          } else {
            down = x;
            left = d.start();
            d.paused = true;
            trace = true;
          }
        }
      }
      state.fireInvalidated();
    }

    @Override
    public void mouseDragged(InstanceState state, MouseEvent event) {
      if (!trace) return;
      int dx = event.getX() - state.getInstance().getBounds().getX() - down;
      if (Math.abs(dx) < 3 && !dragged) return;
      dragged = true;
      var d = data(state);
      synchronized (d) { d.view(left - Math.round(dx * d.span / (double) PLOT)); }
      state.fireInvalidated();
    }

    @Override
    public void mouseReleased(InstanceState state, MouseEvent event) {
      if (!trace) return;
      trace = false;
      if (dragged) return;
      var d = data(state);
      synchronized (d) {
        long sample = left + (down - X) * d.span / PLOT;
        if (d.at(sample) == null) return;
        if (d.second) d.b = sample;
        else {
          d.a = sample;
          d.b = -1;
        }
        d.second = !d.second;
      }
      state.fireInvalidated();
    }
  }
}
