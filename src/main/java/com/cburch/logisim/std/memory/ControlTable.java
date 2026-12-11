/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.std.memory;

import com.cburch.logisim.circuit.CircuitMutation;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.InstanceFactory;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstancePoker;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.InstanceStateImpl;
import com.cburch.logisim.instance.Port;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.util.GraphicsUtil;
import com.cburch.logisim.util.StringGetter;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Asynchronous, independently sized control-word outputs selected by CTRL. */
public final class ControlTable extends InstanceFactory {
  public static final String _ID = "ControlTable";

  static final int MAX_COLUMNS = 64;
  static final int MAX_ROWS = 256;
  private static final int LEFT = 40;
  private static final int CELL = 40;
  private static final int ROW = 10;
  private static final int TOP = 30;
  private static final int BODY_TOP = -10;
  private static final int FORMAT_ROW = 30;
  private static final int FORMAT_MIN_CELL = 30;
  private static final int FOOTER = 20;
  private static final int PAGE_ROWS = 16;
  private static final int PAGE_ARROW = 12;

  static StringGetter label(String english, String chinese) {
    return new StringGetter() {
      @Override
      public String toString() {
        return "zh".equals(com.cburch.logisim.util.LocaleManager.getLocale().getLanguage())
            ? chinese : english;
      }
    };
  }

  static final StringGetter DISPLAY = label("Control Table", "控制字表");

  static final Attribute<BitWidth> CTRL_WIDTH = Attributes.forBitWidth(
      "ctrlWidth", label("CTRL bits", "CTRL 位宽"), 1, 32);
  static final Attribute<BitWidth> OPCODE_WIDTH = Attributes.forBitWidth(
      "opcodeWidth", label("Opcode bits", "操作码位宽"), 1, 8);
  static final Attribute<Integer> OPCODE_LSB = Attributes.forIntegerRange(
      "opcodeLsb", label("Opcode start bit", "操作码起始位"), 0, 31);
  static final Attribute<String> ROW_NAMES = Attributes.forString(
      "rowNames", label("Row names (; separated)", "行名称（分号分隔）"));
  static final Attribute<Boolean> SHOW_WIDTH = Attributes.forBoolean(
      "showWidths", label("Show widths", "显示位宽"));
  static final Attribute<Boolean> HIGHLIGHT = Attributes.forBoolean(
      "highlightRow", label("Highlight active row", "高亮当前行"));

  // -1 follows the input opcode; nonnegative values pin a display page.
  // This attribute only affects appearance, never decoding or stored rows.
  static final Attribute<Integer> DISPLAY_PAGE = Attributes.forIntegerRange(
      "displayPage", label("Display page (-1 = auto)", "显示页（-1 自动）"), -1, 15);

  // A nonnegative source bit means this column is wired directly to CTRL.
  record Column(String name, int bits, int sourceLsb) {
    boolean direct() {
      return sourceLsb >= 0;
    }

    String sourceLabel() {
      return "[" + (sourceLsb + bits - 1) + ":" + sourceLsb + "]";
    }
  }

  /** An immutable attribute value, so copies and undo do not share mutable data. */
  record Columns(List<Column> items) {
    Columns {
      items = List.copyOf(items);
      if (items.isEmpty() || items.size() > MAX_COLUMNS) {
        throw new IllegalArgumentException("Expected 1 to 64 columns");
      }
      final var names = new HashSet<String>();
      for (final var col : items) {
        if (col.name().isBlank() || col.name().length() > 32
            || col.name().contains(",") || col.name().contains(":")
            || col.bits() < 1 || col.bits() > 32 || col.sourceLsb() < -1
            || (col.direct() && col.sourceLsb() + (long) col.bits() > 32)
            || !names.add(col.name())) {
          throw new IllegalArgumentException("Use unique name:width fields, width 1 to 32");
        }
      }
    }

    static Columns parse(String value) {
      final var items = new ArrayList<Column>();
      for (final var field : value.trim().split(",", -1)) {
        final int colon = field.lastIndexOf(':');
        if (colon < 1) throw new IllegalArgumentException("Example: RA:3,RB:3,WE:1");
        final var spec = field.substring(colon + 1).trim().split("@", -1);
        if (spec.length > 2) throw new IllegalArgumentException("Use name:bits@start");
        final int bits = Integer.parseInt(spec[0].trim());
        final int lsb = spec.length == 2 ? Integer.parseInt(spec[1].trim()) : -1;
        if (spec.length == 2 && lsb < 0) throw new IllegalArgumentException("Negative start bit");
        items.add(new Column(field.substring(0, colon).trim(), bits, lsb));
      }
      return new Columns(items);
    }

    @Override
    public String toString() {
      final var fields = new ArrayList<String>();
      for (final var col : items) {
        fields.add(col.name() + ":" + col.bits() + (col.direct() ? "@" + col.sourceLsb() : ""));
      }
      return String.join(",", fields);
    }
  }

  /** Sparse table: entries are stored as row,column=hex; omitted cells are zero. */
  record Contents(Map<Integer, Long> entries) {
    Contents {
      entries = Map.copyOf(entries);
    }

    long get(int row, int col) {
      return entries.getOrDefault(row * MAX_COLUMNS + col, 0L);
    }

    Contents with(int row, int col, long value) {
      final var copy = new HashMap<>(entries);
      final int key = row * MAX_COLUMNS + col;
      if (value == 0) copy.remove(key);
      else copy.put(key, value);
      return new Contents(copy);
    }

    static Contents parse(String value) {
      final var map = new HashMap<Integer, Long>();
      if (!value.isBlank()) {
        for (final var entry : value.split(";")) {
          final var fields = entry.trim().split("[,=]", -1);
          if (fields.length != 3) {
            throw new IllegalArgumentException("Use row,column=hex; e.g. 0,4=1");
          }
          final int row = Integer.parseInt(fields[0].trim());
          final int col = Integer.parseInt(fields[1].trim());
          final long v = Long.parseUnsignedLong(fields[2].trim(), 16);
          if (row < 0 || row >= MAX_ROWS || col < 0 || col >= MAX_COLUMNS
              || Long.compareUnsigned(v, 0xffffffffL) > 0) {
            throw new IllegalArgumentException("Table entry out of range");
          }
          final int key = row * MAX_COLUMNS + col;
          if (v != 0) map.put(key, v);
          else map.remove(key);
        }
      }
      return new Contents(map);
    }

    @Override
    public String toString() {
      final var fields = new ArrayList<String>();
      for (final var entry : new TreeMap<>(entries).entrySet()) {
        final int key = entry.getKey();
        fields.add((key / MAX_COLUMNS) + "," + (key % MAX_COLUMNS) + "="
            + Long.toHexString(entry.getValue()));
      }
      return String.join(";", fields);
    }
  }

  static final Attribute<Columns> COLUMNS = new Attribute<>(
      "columns", label("Columns (name:bits[@start])", "列配置（名称:位宽[@起始位]）")) {
    @Override
    public Columns parse(String value) {
      return Columns.parse(value);
    }
  };
  static final Attribute<Contents> CONTENTS = new Attribute<>(
      "contents", label("Table data (hex)", "表格数据（十六进制）")) {
    @Override
    public Contents parse(String value) {
      return Contents.parse(value);
    }
  };

  public ControlTable() {
    super(_ID, DISPLAY);
    setAttributes(new Attribute<?>[] {CTRL_WIDTH, OPCODE_WIDTH, OPCODE_LSB,
        COLUMNS, ROW_NAMES, SHOW_WIDTH, HIGHLIGHT, CONTENTS, DISPLAY_PAGE},
        new Object[] {BitWidth.create(16), BitWidth.create(4), 0,
            Columns.parse("RA:3@4,RB:3@7,WA:3@10,ALU:3,WE:1"),
            "", true, true, new Contents(Map.of()), -1});
    setInstancePoker(Poker.class);
  }

  private static int rows(AttributeSet attrs) {
    return 1 << attrs.getValue(OPCODE_WIDTH).getWidth();
  }

  static int visibleRows(AttributeSet attrs) {
    return Math.min(PAGE_ROWS, rows(attrs));
  }

  static int pageCount(AttributeSet attrs) {
    return Math.max(1, rows(attrs) / PAGE_ROWS);
  }

  static int displayPage(AttributeSet attrs, int active) {
    final int pinned = attrs.getValue(DISPLAY_PAGE);
    final int page = pinned < 0 ? Math.max(0, active) / PAGE_ROWS : pinned;
    return Math.min(pageCount(attrs) - 1, page);
  }

  static int firstVisibleRow(AttributeSet attrs, int active) {
    return displayPage(attrs, active) * PAGE_ROWS;
  }

  static int rowAt(AttributeSet attrs, int active, int y) {
    final int local = y - TOP;
    if (local < 0 || local >= visibleRows(attrs) * ROW) return -1;
    return firstVisibleRow(attrs, active) + local / ROW;
  }

  private static List<Column> columns(AttributeSet attrs) {
    return attrs.getValue(COLUMNS).items();
  }

  // Keep configuration/storage indices stable; only the visual order changes.
  // Table-controlled outputs first, then direct fields MSB to LSB, then OP.
  static List<Integer> displayOrder(AttributeSet attrs) {
    final var cols = columns(attrs);
    final var order = new ArrayList<Integer>();
    for (int i = 0; i < cols.size(); i++) order.add(i);
    order.sort((a, b) -> {
      final var first = cols.get(a);
      final var second = cols.get(b);
      if (first.direct() != second.direct()) return first.direct() ? 1 : -1;
      if (!first.direct()) return Integer.compare(a, b);
      final int byBit = Integer.compare(second.sourceLsb(), first.sourceLsb());
      return byBit == 0 ? Integer.compare(a, b) : byBit;
    });
    return order;
  }

  private static int width(AttributeSet attrs) {
    return LEFT + CELL * columns(attrs).size();
  }

  // Build contiguous groups of instruction bits from the actual decoder
  // configuration. Overlapping fields are shown together, not hidden.
  record FormatField(int high, int low, String name) {
    String range() {
      return high == low ? Integer.toString(high) : high + ":" + low;
    }
  }

  private static String bitName(AttributeSet attrs, int bit) {
    final var names = new ArrayList<String>();
    final int opStart = attrs.getValue(OPCODE_LSB);
    if (bit >= opStart && bit < opStart + attrs.getValue(OPCODE_WIDTH).getWidth()) {
      names.add("OP");
    }
    for (final var col : columns(attrs)) {
      if (col.direct() && bit >= col.sourceLsb() && bit < col.sourceLsb() + col.bits()) {
        names.add(col.name());
      }
    }
    return names.isEmpty() ? "RSV" : String.join("/", names);
  }

  static List<FormatField> formatFields(AttributeSet attrs) {
    final var fields = new ArrayList<FormatField>();
    final int last = attrs.getValue(CTRL_WIDTH).getWidth() - 1;
    int high = last;
    String name = bitName(attrs, last);
    for (int bit = last - 1; bit >= 0; bit--) {
      final String next = bitName(attrs, bit);
      if (!name.equals(next)) {
        fields.add(new FormatField(high, bit + 1, name));
        high = bit;
        name = next;
      }
    }
    fields.add(new FormatField(high, 0, name));
    return fields;
  }

  private static int formatColumns(AttributeSet attrs) {
    return Math.max(1, width(attrs) / FORMAT_MIN_CELL);
  }

  private static int formatTop(AttributeSet attrs) {
    final int count = formatFields(attrs).size();
    final int cols = formatColumns(attrs);
    return BODY_TOP - FORMAT_ROW * ((count + cols - 1) / cols);
  }

  private static int bottom(AttributeSet attrs) {
    return TOP + ROW * visibleRows(attrs) + FOOTER;
  }

  private static long mask(int bits) {
    return (1L << bits) - 1;
  }

  static long cell(AttributeSet attrs, int row, int col) {
    return attrs.getValue(CONTENTS).get(row, col) & mask(columns(attrs).get(col).bits());
  }

  @Override
  public Bounds getOffsetBounds(AttributeSet attrs) {
    final int top = formatTop(attrs);
    return Bounds.create(0, top, width(attrs), bottom(attrs) - top);
  }

  @Override
  protected void configureNewInstance(Instance instance) {
    instance.addAttributeListener();
    updatePorts(instance);
  }

  private void updatePorts(Instance instance) {
    final var attrs = instance.getAttributeSet();
    final var cols = columns(attrs);
    final var ports = new Port[cols.size() + 1];
    ports[0] = new Port(0, 0, Port.INPUT, CTRL_WIDTH);
    ports[0].setToolTip(label("CTRL instruction word", "CTRL 完整指令"));
    final var order = displayOrder(attrs);
    for (int slot = 0; slot < order.size(); slot++) {
      final int col = order.get(slot);
      final var field = cols.get(col);
      ports[col + 1] = new Port(slot * CELL + CELL / 2, bottom(attrs),
          Port.OUTPUT, field.bits());
      ports[col + 1].setToolTip(com.cburch.logisim.util.StringUtil.constantGetter(
          field.name() + ":" + field.bits()
              + (field.direct() ? " = CTRL" + field.sourceLabel() : "")));
    }
    instance.setPorts(ports);
  }

  @Override
  protected void instanceAttributeChanged(Instance instance, Attribute<?> attr) {
    if (attr == CTRL_WIDTH || attr == COLUMNS || attr == OPCODE_WIDTH) {
      updatePorts(instance);
      instance.recomputeBounds();
    } else if (attr == OPCODE_LSB) {
      instance.recomputeBounds();
    }
    instance.fireInvalidated();
  }

  // Preserve unknown/error bits independently: an unknown register field
  // must not prevent a fully known opcode from selecting its control word.
  static Value slice(Value ctrl, int start, int bits, int inputWidth) {
    final var width = BitWidth.create(bits);
    if (start < 0 || start + bits > inputWidth) return Value.createError(width);
    if (ctrl.getWidth() != inputWidth) {
      return ctrl.isErrorValue() ? Value.createError(width) : Value.createUnknown(width);
    }
    final var result = new Value[bits];
    for (int i = 0; i < bits; i++) result[i] = ctrl.get(start + i);
    return Value.create(result);
  }

  private static Value opcode(AttributeSet attrs, Value ctrl) {
    return slice(ctrl, attrs.getValue(OPCODE_LSB), attrs.getValue(OPCODE_WIDTH).getWidth(),
        attrs.getValue(CTRL_WIDTH).getWidth());
  }

  private static int selected(AttributeSet attrs, Value ctrl) {
    final var op = opcode(attrs, ctrl);
    return op.isFullyDefined() ? (int) op.toLongValue() : -1;
  }

  static Value output(AttributeSet attrs, Value ctrl, int col) {
    final var field = columns(attrs).get(col);
    if (field.direct()) {
      return slice(ctrl, field.sourceLsb(), field.bits(), attrs.getValue(CTRL_WIDTH).getWidth());
    }
    final var bits = BitWidth.create(field.bits());
    final var op = opcode(attrs, ctrl);
    if (op.isFullyDefined()) return Value.createKnown(bits, cell(attrs, (int) op.toLongValue(), col));
    return op.isErrorValue() ? Value.createError(bits) : Value.createUnknown(bits);
  }

  @Override
  public void propagate(InstanceState state) {
    final var attrs = state.getAttributeSet();
    final var ctrl = state.getPortValue(0);
    for (int col = 0; col < columns(attrs).size(); col++) {
      state.setPort(col + 1, output(attrs, ctrl, col), 1);
    }
  }

  private static String hex(long value, int bits) {
    return String.format(Locale.ROOT, "%0" + ((bits + 3) / 4) + "X", value);
  }

  private static String displayValue(Value value, int bits) {
    return value.isFullyDefined() ? hex(value.toLongValue(), bits)
        : value.isErrorValue() ? "!".repeat((bits + 3) / 4) : value.toHexString();
  }

  private static void centered(Graphics g, String text, int x, int y, int maxWidth) {
    final var old = g.getFont();
    if (g.getFontMetrics().stringWidth(text) > maxWidth) {
      final float size = old.getSize2D() * maxWidth / g.getFontMetrics().stringWidth(text);
      g.setFont(old.deriveFont(Math.max(4.0f, size)));
    }
    GraphicsUtil.drawVisualCenteredText(g, text, x, y);
    g.setFont(old);
  }

  private static void paintFormat(Graphics g, AttributeSet attrs, Value ctrl, boolean live,
      Color fg, Color muted, Color grid, boolean dark) {
    final var fields = formatFields(attrs);
    final int maxCols = formatColumns(attrs);
    final int top = formatTop(attrs);
    final int w = width(attrs);
    final var font = g.getFont();
    for (int first = 0; first < fields.size(); first += maxCols) {
      final int count = Math.min(maxCols, fields.size() - first);
      final int y = top + (first / maxCols) * FORMAT_ROW;
      for (int i = 0; i < count; i++) {
        final var f = fields.get(first + i);
        final int x = i * w / count;
        final int right = (i + 1) * w / count;
        final int cellWidth = right - x;
        final int cx = (x + right) / 2;
        final var cell = g.create();
        try {
          cell.clipRect(x + 1, y + 1, cellWidth - 1, FORMAT_ROW - 1);
          if (f.name().equals("OP")) {
            cell.setColor(dark ? new Color(0x19482b) : new Color(0xd7f0dc));
            cell.fillRect(x + 1, y + 1, cellWidth - 1, FORMAT_ROW - 1);
          }
          cell.setFont(font.deriveFont(7.0f));
          cell.setColor(muted);
          centered(cell, f.range(), cx, y + 5, cellWidth - 4);
          cell.setFont(font.deriveFont(8.0f));
          cell.setColor(f.name().equals("RSV") ? muted : fg);
          centered(cell, f.name(), cx, y + 15, cellWidth - 4);
          final int bits = f.high() - f.low() + 1;
          final Value value = live
              ? slice(ctrl, f.low(), bits, attrs.getValue(CTRL_WIDTH).getWidth())
              : Value.createUnknown(BitWidth.create(bits));
          cell.setFont(new Font("Monospaced", Font.PLAIN, 8));
          cell.setColor(live && value.isFullyDefined()
              ? (dark ? new Color(0xa4ffaf) : new Color(0x245b34)) : muted);
          centered(cell, displayValue(value, bits), cx, y + 25, cellWidth - 4);
        } finally {
          cell.dispose();
        }
        g.setColor(grid);
        if (i > 0) g.drawLine(x, y, x, y + FORMAT_ROW);
      }
      g.setColor(grid);
      g.drawLine(0, y + FORMAT_ROW, w, y + FORMAT_ROW);
    }
    g.setFont(font);
  }

  private static void paintBody(Graphics g, AttributeSet attrs, Value ctrl, boolean live,
      boolean dark, Color outline) {
    final int active = live ? selected(attrs, ctrl) : -1;
    final var cols = columns(attrs);
    final var order = displayOrder(attrs);
    final int rowCount = visibleRows(attrs);
    final int firstRow = firstVisibleRow(attrs, active);
    final int w = width(attrs);
    final int end = bottom(attrs);
    final var fg = dark ? new Color(0xe2e7e3) : Color.BLACK;
    final var muted = dark ? new Color(0x9ab1a4) : new Color(0x52645a);
    final var grid = dark ? new Color(0x31533e) : new Color(0xb3c3b8);
    final var names = attrs.getValue(ROW_NAMES).split(";", -1);
    final var clip = g.getClipBounds();
    g.setFont(new Font("SansSerif", Font.PLAIN, 9));
    GraphicsUtil.switchToWidth(g, 1);

    if (active >= firstRow && active < firstRow + rowCount && attrs.getValue(HIGHLIGHT)) {
      g.setColor(dark ? new Color(0x19482b) : new Color(0xd7f0dc));
      g.fillRect(1, TOP + (active - firstRow) * ROW + 1, w - 1, ROW - 1);
    }

    paintFormat(g, attrs, ctrl, live, fg, muted, grid, dark);
    g.setColor(outline);
    final int top = formatTop(attrs);
    g.drawRect(0, top, w, end - top);
    g.setColor(fg);
    centered(g, "CTRL:" + attrs.getValue(CTRL_WIDTH).getWidth(), LEFT / 2, 0, LEFT - 4);
    if (pageCount(attrs) > 1) {
      final int bits = attrs.getValue(OPCODE_WIDTH).getWidth();
      final boolean auto = attrs.getValue(DISPLAY_PAGE) < 0;
      final String range = hex(firstRow, bits) + "-" + hex(firstRow + rowCount - 1, bits);
      g.setColor(muted);
      centered(g, "<", LEFT + PAGE_ARROW / 2, 0, PAGE_ARROW - 2);
      centered(g, ">", w - PAGE_ARROW / 2, 0, PAGE_ARROW - 2);
      g.setColor(fg);
      centered(g, "Control Table  " + range + (auto ? " AUTO" : " MAN"),
          (LEFT + w) / 2, 0, Math.max(4, w - LEFT - 2 * PAGE_ARROW - 2));
    } else {
      centered(g, "Control Table", (LEFT + w) / 2, 0, w - LEFT - 4);
    }
    g.setColor(grid);
    g.drawLine(0, 10, w, 10);
    g.drawLine(0, TOP, w, TOP);
    final int opX = w - LEFT;
    final int opCenter = opX + LEFT / 2;
    g.drawLine(opX, 10, opX, end);
    g.setColor(muted);
    centered(g, "OP", opCenter, 15, LEFT - 4);
    g.setFont(g.getFont().deriveFont(7.0f));
    final int opStart = attrs.getValue(OPCODE_LSB);
    centered(g, "[" + (opStart + attrs.getValue(OPCODE_WIDTH).getWidth() - 1)
        + ":" + opStart + "]", opCenter, 25, LEFT - 4);
    g.setFont(g.getFont().deriveFont(9.0f));

    for (int slot = 0; slot < order.size(); slot++) {
      final int x = slot * CELL;
      final int cx = x + CELL / 2;
      final var field = cols.get(order.get(slot));
      g.setColor(grid);
      if (slot > 0) g.drawLine(x, 10, x, end);
      g.setColor(fg);
      centered(g, field.name(), cx, (field.direct() || attrs.getValue(SHOW_WIDTH)) ? 15 : 20,
          CELL - 4);
      if (field.direct() || attrs.getValue(SHOW_WIDTH)) {
        g.setColor(muted);
        g.setFont(g.getFont().deriveFont(7.0f));
        centered(g, field.direct() ? field.sourceLabel() : field.bits() + "b", cx, 25, CELL - 4);
        g.setFont(g.getFont().deriveFont(9.0f));
      }
    }

    final int first = clip == null ? 0 : Math.max(0, (clip.y - TOP) / ROW);
    final int last = clip == null ? rowCount :
        Math.min(rowCount, Math.max(0, (clip.y + clip.height - TOP) / ROW + 1));
    for (int localRow = first; localRow < last; localRow++) {
      final int row = firstRow + localRow;
      final int y = TOP + localRow * ROW;
      g.setColor(grid);
      g.drawLine(0, y + ROW, w, y + ROW);
      g.setColor(row == active && dark ? new Color(0xa4ffaf) : fg);
      g.setFont(new Font("Monospaced", Font.PLAIN, 7));
      final String name = row < names.length ? names[row].trim() : "";
      final String prefix = (row == active ? "> " : "") + hex(row,
          attrs.getValue(OPCODE_WIDTH).getWidth());
      centered(g, name.isEmpty() ? prefix : prefix + " " + name, opCenter,
          y + ROW / 2, LEFT - 4);
      for (int slot = 0; slot < order.size(); slot++) {
        final int col = order.get(slot);
        final var field = cols.get(col);
        g.setColor(field.direct() ? muted : (row == active && dark ? new Color(0xa4ffaf) : fg));
        final String text = field.direct() ? "-" : hex(cell(attrs, row, col), field.bits());
        centered(g, text, slot * CELL + CELL / 2, y + ROW / 2, CELL - 4);
      }
    }

    g.setFont(new Font("SansSerif", Font.PLAIN, 9));
    g.setColor(muted);
    centered(g, "OUT", opCenter, end - FOOTER / 2, LEFT - 4);
    g.setFont(new Font("Monospaced", Font.PLAIN, 10));
    for (int slot = 0; slot < order.size(); slot++) {
      final int col = order.get(slot);
      final int bits = cols.get(col).bits();
      g.setColor(active >= 0 && dark ? new Color(0xa4ffaf) : fg);
      final Value out = live ? output(attrs, ctrl, col) : Value.createUnknown(BitWidth.create(bits));
      centered(g, displayValue(out, bits), slot * CELL + CELL / 2,
          end - FOOTER / 2, CELL - 4);
    }
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    final var g = painter.getGraphics().create();
    try {
      final var loc = painter.getLocation();
      g.translate(loc.getX(), loc.getY());
      final boolean live = painter.getShowState();
      paintBody(g, painter.getAttributeSet(), live ? painter.getPortValue(0) : Value.UNKNOWN, live,
          !painter.isPrintView() && AppPreferences.isDarkTheme(AppPreferences.LookAndFeel.get()),
          new Color(AppPreferences.COMPONENT_COLOR.get()));
    } finally {
      g.dispose();
    }
    painter.drawPorts();
  }

  @Override
  public void paintGhost(InstancePainter painter) {
    final var g = painter.getGraphics().create();
    try {
      final var attrs = painter.getAttributeSet();
      GraphicsUtil.switchToWidth(g, 1);
      final int top = formatTop(attrs);
      g.drawRect(0, top, width(attrs), bottom(attrs) - top);
      GraphicsUtil.drawCenteredText(g, "Control Table", width(attrs) / 2, 0);
    } finally {
      g.dispose();
    }
  }

  @Override
  public void paintIcon(InstancePainter painter) {
    final var g = painter.getGraphics();
    g.drawRect(2, 3, 15, 12);
    g.drawLine(2, 7, 17, 7);
    g.drawLine(2, 11, 17, 11);
    g.drawLine(7, 3, 7, 15);
    g.drawLine(12, 3, 12, 15);
  }

  /** Click to increment any cell; type hexadecimal to replace its value. */
  public static final class Poker extends InstancePoker {
    private int row = -1;
    private int col = -1;
    private boolean fresh = true;
    private int pageAction = 0;

    private boolean valid(AttributeSet attrs) {
      return row >= 0 && row < rows(attrs) && col >= 0 && col < columns(attrs).size()
          && !columns(attrs).get(col).direct();
    }

    private static int activeRow(InstanceState state) {
      return selected(state.getAttributeSet(), state.getPortValue(0));
    }

    private boolean visible(InstanceState state) {
      final var attrs = state.getAttributeSet();
      final int first = firstVisibleRow(attrs, activeRow(state));
      return valid(attrs) && row >= first && row < first + visibleRows(attrs);
    }

    // Header arrows pin the previous/next page. Clicking the range restores AUTO.
    private static int headerAction(AttributeSet attrs, int x, int y) {
      if (pageCount(attrs) <= 1 || y < BODY_TOP || y >= 10
          || x < LEFT || x >= width(attrs)) return 0;
      if (x < LEFT + PAGE_ARROW) return -1;
      if (x >= width(attrs) - PAGE_ARROW) return 1;
      return 2;
    }

    private static void changePage(InstanceState state, int action) {
      final var attrs = state.getAttributeSet();
      final int count = pageCount(attrs);
      final int current = displayPage(attrs, activeRow(state));
      final int next = action == 2 ? -1 : Math.floorMod(current + action, count);
      if (attrs.getValue(DISPLAY_PAGE) == next) return;
      final var proj = state.getProject();
      if (proj == null || !(state instanceof InstanceStateImpl impl)) return;
      final var mutation = new CircuitMutation(impl.getCircuitState().getCircuit());
      mutation.set(state.getInstance().getComponent(), DISPLAY_PAGE, next);
      proj.doAction(mutation.toAction(label("Change control table page", "切换控制字表页")));
      state.fireInvalidated();
      proj.repaintCanvas();
    }

    private boolean select(InstanceState state, MouseEvent e) {
      final var loc = state.getInstance().getLocation();
      final int x = e.getX() - loc.getX();
      final int y = e.getY() - loc.getY();
      final var attrs = state.getAttributeSet();
      final var order = displayOrder(attrs);
      pageAction = headerAction(attrs, x, y);
      row = rowAt(attrs, activeRow(state), y);
      col = x < 0 || x / CELL >= order.size() ? -1 : order.get(x / CELL);
      fresh = true;
      return pageAction != 0 || valid(attrs);
    }

    @Override
    public boolean init(InstanceState state, MouseEvent e) {
      return select(state, e);
    }

    @Override
    public void mousePressed(InstanceState state, MouseEvent e) {
      select(state, e);
    }

    @Override
    public void mouseReleased(InstanceState state, MouseEvent e) {
      final var attrs = state.getAttributeSet();
      final var loc = state.getInstance().getLocation();
      final int x = e.getX() - loc.getX();
      final int y = e.getY() - loc.getY();
      if (pageAction != 0) {
        final int action = pageAction;
        pageAction = 0;
        if (headerAction(attrs, x, y) == action) changePage(state, action);
        return;
      }
      if (!visible(state)) return;
      final var order = displayOrder(attrs);
      if (x >= 0 && x / CELL < order.size()
          && order.get(x / CELL) == col && rowAt(attrs, activeRow(state), y) == row) {
        // Every cell is directly editable with the mouse, including multi-bit
        // control fields. The width mask in set() provides wraparound.
        set(state, cell(attrs, row, col) + 1);
        fresh = true;
        // The attribute panel may have taken focus on the first poke.
        e.getComponent().requestFocusInWindow();
      }
    }

    private void set(InstanceState state, long value) {
      final var attrs = state.getAttributeSet();
      if (!visible(state)) return;
      final var proj = state.getProject();
      if (proj == null || !(state instanceof InstanceStateImpl impl)) return;
      final var circ = impl.getCircuitState().getCircuit();
      final var comp = state.getInstance().getComponent();
      final long v = value & mask(columns(attrs).get(col).bits());
      final var old = attrs.getValue(CONTENTS);
      final var next = old.with(row, col, v);
      if (old.equals(next)) return;
      final var mutation = new CircuitMutation(circ);
      mutation.set(comp, CONTENTS, next);
      proj.doAction(mutation.toAction(label("Edit control table", "编辑控制字表")));
      state.fireInvalidated();
      proj.repaintCanvas();
    }

    @Override
    public void keyTyped(InstanceState state, KeyEvent e) {
      final var attrs = state.getAttributeSet();
      if (!visible(state)) return;
      final int digit = Character.digit(e.getKeyChar(), 16);
      if (digit < 0) return;
      final long old = fresh ? 0 : cell(attrs, row, col);
      set(state, (old << 4) | digit);
      fresh = false;
    }

    @Override
    public void keyPressed(InstanceState state, KeyEvent e) {
      final var attrs = state.getAttributeSet();
      if (!visible(state)) return;
      final long old = cell(attrs, row, col);
      switch (e.getKeyCode()) {
        case KeyEvent.VK_UP -> set(state, old + 1);
        case KeyEvent.VK_DOWN -> set(state, old - 1);
        case KeyEvent.VK_BACK_SPACE -> set(state, old >>> 4);
        case KeyEvent.VK_DELETE -> set(state, 0);
        case KeyEvent.VK_ENTER -> {
          if (row + 1 < firstVisibleRow(attrs, activeRow(state)) + visibleRows(attrs)) row++;
        }
        case KeyEvent.VK_LEFT -> {
          final var order = displayOrder(attrs);
          for (int i = order.indexOf(col) - 1; i >= 0; i--) {
            if (!columns(attrs).get(order.get(i)).direct()) { col = order.get(i); break; }
          }
        }
        case KeyEvent.VK_RIGHT -> {
          final var order = displayOrder(attrs);
          for (int i = order.indexOf(col) + 1; i < order.size(); i++) {
            if (!columns(attrs).get(order.get(i)).direct()) { col = order.get(i); break; }
          }
        }
        default -> { return; }
      }
      fresh = true;
      state.fireInvalidated();
      e.consume();
    }

    @Override
    public void paint(InstancePainter painter) {
      final var attrs = painter.getAttributeSet();
      final int active = painter.getShowState() ? selected(attrs, painter.getPortValue(0)) : -1;
      final int first = firstVisibleRow(attrs, active);
      if (!valid(attrs) || row < first || row >= first + visibleRows(attrs)) return;
      final var loc = painter.getLocation();
      final var g = painter.getGraphics().create();
      try {
        g.setColor(new Color(0x5296b8));
        GraphicsUtil.switchToWidth(g, 1);
        final int slot = displayOrder(painter.getAttributeSet()).indexOf(col);
        g.drawRect(loc.getX() + slot * CELL + 1,
            loc.getY() + TOP + (row - first) * ROW + 1, CELL - 2, ROW - 2);
      } finally {
        g.dispose();
      }
    }
  }
}
