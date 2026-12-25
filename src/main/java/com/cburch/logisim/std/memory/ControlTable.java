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
  private static final int OP_COL = 57;
  private static final int TYPE_COL = 22;
  private static final int SEM_COL = 110;
  private static final int DEBUG_W = 180;
  private static final int SIDE = 108;
  private static final int PAD = 8;
  private static final int UI_ROW = 14;
  private static final int OUTPUT_H = 62;
  private static final String[] TYPES = {"R","I","M","J","S","O","U","L","Q","C","K","P"};

  private static String formatButtonLabel(String format) {
    return switch (format) {
      case "R" -> "寄存器运算";
      case "I" -> "立即数运算";
      case "M" -> "访存";
      case "J" -> "相对跳转";
      case "S" -> "系统寄存器";
      case "O" -> "无操作数";
      case "U" -> "一元运算";
      case "L" -> "装入立即数";
      case "Q" -> "立即数移位";
      case "C" -> "寄存器比较";
      case "K" -> "立即数比较";
      case "P" -> "寄存器跳转";
      default -> format;
    };
  }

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

  static final Attribute<Boolean> ISA_VIEW = Attributes.forBoolean(
      "isaView", label("CPU ISA V0.1 display", "CPU ISA V0.1 显示"));
  static final Attribute<Integer> PREVIEW_OPCODE = Attributes.forIntegerRange(
      "previewOpcode", label("Preview opcode (-1 = default)", "预览操作码（-1 默认）"), -1, 255);
  static final Attribute<Boolean> DEBUG_ENABLED = Attributes.forBoolean(
      "debugEnabled", label("Debug instruction override", "调试指令覆盖"));
  static final Attribute<Long> DEBUG_WORD = Attributes.forHexLong(
      "debugInstruction", label("Debug instruction (hex)", "调试指令（十六进制）"));
  static final Attribute<Boolean> EDIT_ENABLED = Attributes.forBoolean(
      "editEnabled", label("Edit control table", "允许修改控制字表"));
  static final Attribute<String> IMPLEMENTED_OPCODES = Attributes.forString(
      "implementedOpcodes",
      label("Implemented opcodes (hex, comma separated)", "已实现指令（十六进制，逗号分隔）"));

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

  private static final List<Column> EXTENDED_CONTROL_FIELDS = List.of(
      new Column("RF_A_ADDR_SEL", 2, -1),
      new Column("RF_B_ADDR_SEL", 2, -1),
      new Column("ALU_A_SEL", 2, -1),
      new Column("ALU_B_SEL", 2, -1),
      new Column("IMM_MODE", 2, -1),
      new Column("REG_DST", 1, -1),
      new Column("WB_SEL", 3, -1),
      new Column("FLAGS_MASK", 4, -1),
      new Column("MEM_CMD", 2, -1),
      new Column("MEM_SIZE", 2, -1),
      new Column("LOAD_UNSIGNED", 1, -1),
      new Column("BRANCH_COND", 4, -1),
      new Column("PC_SEL", 2, -1),
      new Column("SYS_CMD", 3, -1),
      new Column("SPECIAL", 3, -1),
      new Column("VALID", 1, -1));

  /** Frozen CPU Decoder V1.0 columns. The first six slots retain the legacy pin positions. */
  static Columns cpuV1Columns() {
    final var fields = new ArrayList<Column>();
    fields.add(new Column("ALU_OP", 5, -1));
    fields.add(new Column("REG_WE", 1, -1));
    fields.add(new Column("IR_31_16", 16, 16));
    fields.add(new Column("IR_19_16", 4, 16));
    fields.add(new Column("IR_15_12", 4, 12));
    fields.add(new Column("IR_11_8", 4, 8));
    fields.addAll(EXTENDED_CONTROL_FIELDS);
    return new Columns(fields);
  }

  static int controlWordWidth(AttributeSet attrs) {
    return controlOrder(attrs).stream().mapToInt(i -> columns(attrs).get(i).bits()).sum();
  }

  private static int validColumn(Columns columns) {
    for (int i = 0; i < columns.items().size(); i++) {
      if (columns.items().get(i).name().equals("VALID")) return i;
    }
    return -1;
  }

  private static Contents withValidRows(Contents previous, int validCol) {
    if (validCol < 0) return previous;
    final var entries = new HashMap<>(previous.entries());
    for (final var entry : ISA.entrySet()) {
      if (!entry.getValue().reserved()) {
        entries.put(entry.getKey() * MAX_COLUMNS + validCol, 1L);
      }
    }
    return new Contents(entries);
  }

  private static Contents initialCpuContents() {
    final var cols = cpuV1Columns();
    return withValidRows(new Contents(Map.of()), validColumn(cols));
  }

  private static boolean isLegacyCpuColumns(Columns old) {
    if (old.items().size() != 6) return false;
    boolean alu = false, we = false, hi16 = false, rb = false, ra = false, wa = false;
    for (final var col : old.items()) {
      if (!col.direct() && col.name().equalsIgnoreCase("ALU") && col.bits() == 3) alu = true;
      if (!col.direct() && col.name().equalsIgnoreCase("WE") && col.bits() == 1) we = true;
      if (col.direct() && col.sourceLsb() == 16 && col.bits() == 16) hi16 = true;
      if (col.direct() && col.sourceLsb() == 16 && col.bits() == 4) rb = true;
      if (col.direct() && col.sourceLsb() == 12 && col.bits() == 4) ra = true;
      if (col.direct() && col.sourceLsb() == 8 && col.bits() == 4) wa = true;
    }
    return alu && we && hi16 && rb && ra && wa;
  }

  static Columns upgradeLegacyCpuColumns(Columns old) {
    if (!isLegacyCpuColumns(old)) return old;
    final var upgraded = new ArrayList<Column>();
    for (final var col : old.items()) {
      if (!col.direct() && col.name().equalsIgnoreCase("ALU") && col.bits() == 3) {
        upgraded.add(new Column("ALU_OP", 5, -1));
      } else if (!col.direct() && col.name().equalsIgnoreCase("WE") && col.bits() == 1) {
        upgraded.add(new Column("REG_WE", 1, -1));
      } else if (col.direct() && col.sourceLsb() == 16 && col.bits() == 16) {
        upgraded.add(new Column("IR_31_16", 16, 16));
      } else if (col.direct() && col.sourceLsb() == 16 && col.bits() == 4) {
        upgraded.add(new Column("IR_19_16", 4, 16));
      } else if (col.direct() && col.sourceLsb() == 12 && col.bits() == 4) {
        upgraded.add(new Column("IR_15_12", 4, 12));
      } else if (col.direct() && col.sourceLsb() == 8 && col.bits() == 4) {
        upgraded.add(new Column("IR_11_8", 4, 8));
      } else {
        upgraded.add(col);
      }
    }
    upgraded.addAll(EXTENDED_CONTROL_FIELDS);
    return new Columns(upgraded);
  }

  private static void migrateLegacyCpuInstance(Instance instance) {
    final var attrs = instance.getAttributeSet();
    if (!attrs.getValue(ISA_VIEW)
        || attrs.getValue(CTRL_WIDTH).getWidth() != 32
        || attrs.getValue(OPCODE_WIDTH).getWidth() != 8
        || attrs.getValue(OPCODE_LSB) != 0) return;
    final var old = attrs.getValue(COLUMNS);
    final var upgraded = upgradeLegacyCpuColumns(old);
    if (upgraded == old || upgraded.equals(old)) return;
    attrs.setValue(COLUMNS, upgraded);
    attrs.setValue(CONTENTS, withValidRows(attrs.getValue(CONTENTS), validColumn(upgraded)));
  }

  public ControlTable() {
    super(_ID, DISPLAY);
    final var cpuColumns = cpuV1Columns();
    setAttributes(new Attribute<?>[] {CTRL_WIDTH, OPCODE_WIDTH, OPCODE_LSB,
        COLUMNS, ROW_NAMES, SHOW_WIDTH, HIGHLIGHT, CONTENTS, DISPLAY_PAGE, ISA_VIEW, PREVIEW_OPCODE,
        DEBUG_ENABLED, DEBUG_WORD, EDIT_ENABLED, IMPLEMENTED_OPCODES},
        new Object[] {BitWidth.create(32), BitWidth.create(8), 0,
            cpuColumns, "", true, true, initialCpuContents(), -1, true, -1, false,
            0x00642111L, false, "80"});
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

  private static int columnIndex(List<Column> cols, String name) {
    for (int i = 0; i < cols.size(); i++) {
      if (cols.get(i).name().equals(name)) return i;
    }
    return -1;
  }

  static boolean isCpuV1Interface(AttributeSet attrs) {
    if (attrs.getValue(CTRL_WIDTH).getWidth() != 32
        || attrs.getValue(OPCODE_WIDTH).getWidth() != 8
        || attrs.getValue(OPCODE_LSB) != 0) return false;
    final var cols = columns(attrs);

    // Identify the CPU layout by its stable core outputs and four raw instruction
    // slices, not by an exact column count. Additional control outputs such as
    // C_IN_EN must not make the component fall back to the generic controls-first
    // layout and move the raw instruction pins to the far right.
    final var required = List.of(
        new Column("ALU_OP", 5, -1),
        new Column("REG_WE", 1, -1),
        new Column("IR_31_16", 16, 16),
        new Column("IR_19_16", 4, 16),
        new Column("IR_15_12", 4, 12),
        new Column("IR_11_8", 4, 8));
    for (final var field : required) {
      final int index = columnIndex(cols, field.name());
      if (index < 0) return false;
      final var actual = cols.get(index);
      if (actual.bits() != field.bits() || actual.sourceLsb() != field.sourceLsb()) return false;
    }

    // OFFSET24 is the J-format raw field (IR[31:8]); it is part of the
    // CPU V1 raw-field group, not a generic control output.
    for (final var field : cols) {
      if (field.name().equals("OFFSET24")
          && (!field.direct() || field.bits() != 24 || field.sourceLsb() != 8)) return false;
      if (field.direct() && !isRawInstructionField(field)) return false;
    }
    return true;
  }

  private static boolean isRawInstructionField(Column field) {
    return field.name().startsWith("IR_") || field.name().equals("OFFSET24");
  }

  // Order overlapping raw instruction slices by their covered bit range, not
  // merely by the least-significant source bit. Wider fields win when the
  // most-significant bit is equal; the original column order breaks remaining ties.
  private static int compareDirectFields(List<Column> cols, int a, int b) {
    final var first = cols.get(a);
    final var second = cols.get(b);
    final int firstHigh = first.sourceLsb() + first.bits() - 1;
    final int secondHigh = second.sourceLsb() + second.bits() - 1;
    final int byHigh = Integer.compare(secondHigh, firstHigh);
    if (byHigh != 0) return byHigh;
    final int byWidth = Integer.compare(second.bits(), first.bits());
    return byWidth != 0 ? byWidth : Integer.compare(a, b);
  }

  // CPU V1 keeps the six legacy output slots in place, then appends new controls.
  // Generic tables retain the original controls-first ordering.
  static List<Integer> displayOrder(AttributeSet attrs) {
    final var cols = columns(attrs);
    final var order = new ArrayList<Integer>();
    if (isCpuV1Interface(attrs)) {
      for (int i = 0; i < cols.size(); i++) {
        final var name = cols.get(i).name();
        if (name.equals("ALU_OP") || name.equals("REG_WE")) order.add(i);
      }
      final var raw = new ArrayList<Integer>();
      for (int i = 0; i < cols.size(); i++) {
        if (isRawInstructionField(cols.get(i))) raw.add(i);
      }
      raw.sort((a, b) -> compareDirectFields(cols, a, b));
      order.addAll(raw);
      for (int i = 0; i < cols.size(); i++) {
        final var col = cols.get(i);
        if (!col.direct() && !col.name().equals("ALU_OP") && !col.name().equals("REG_WE")) {
          order.add(i);
        }
      }
      for (int i = 0; i < cols.size(); i++) {
        if (cols.get(i).direct() && !isRawInstructionField(cols.get(i))) order.add(i);
      }
      return order;
    }
    for (int i = 0; i < cols.size(); i++) order.add(i);
    order.sort((a, b) -> {
      final var first = cols.get(a);
      final var second = cols.get(b);
      if (first.direct() != second.direct()) return first.direct() ? 1 : -1;
      if (!first.direct()) return Integer.compare(a, b);
      return compareDirectFields(cols, a, b);
    });
    return order;
  }

  private static List<Integer> controlOrder(AttributeSet attrs) {
    return displayOrder(attrs).stream().filter(i -> !columns(attrs).get(i).direct()).toList();
  }

  private static int tableEnd(AttributeSet attrs) {
    // The table's output columns share the exact slots used by the physical output pins.
    return controlX() + displayOrder(attrs).size() * CELL;
  }

  private static int left(AttributeSet attrs) {
    // Keep the relocated input on the circuit's 10-unit wiring grid.
    return Math.floorDiv(tableX() - SIDE - PAD, 10) * 10;
  }

  private static int width(AttributeSet attrs) {
    // Keep every existing port at its old coordinate; the descriptive area grows left.
    return Math.max(LEFT + CELL * columns(attrs).size(), tableEnd(attrs) + DEBUG_W + PAD * 2);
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

  // ISA metadata is presentation-only. The decoder remains fully configurable.
  // Synced with docs/CPU-ISA-v0.1.md, section 4.2.
  record IsaInstruction(String name, String format, boolean reserved) {}

  private static final Map<Integer, IsaInstruction> ISA = Map.ofEntries(
      Map.entry(0x00, new IsaInstruction("NOP", "O", false)),
      Map.entry(0x01, new IsaInstruction("MOV", "U", false)),
      Map.entry(0x02, new IsaInstruction("MOVL", "L", false)),
      Map.entry(0x03, new IsaInstruction("MOVH", "L", false)),
      Map.entry(0x10, new IsaInstruction("ADD", "R", false)),
      Map.entry(0x11, new IsaInstruction("ADDI", "I", false)),
      Map.entry(0x12, new IsaInstruction("SUB", "R", false)),
      Map.entry(0x13, new IsaInstruction("SUBI", "I", false)),
      Map.entry(0x14, new IsaInstruction("ADDC", "R", false)),
      Map.entry(0x15, new IsaInstruction("ADDCI", "I", false)),
      Map.entry(0x16, new IsaInstruction("SUBC", "R", false)),
      Map.entry(0x17, new IsaInstruction("SUBCI", "I", false)),
      Map.entry(0x18, new IsaInstruction("NEG", "U", false)),
      Map.entry(0x30, new IsaInstruction("AND", "R", false)),
      Map.entry(0x31, new IsaInstruction("ANDI", "I", false)),
      Map.entry(0x32, new IsaInstruction("OR", "R", false)),
      Map.entry(0x33, new IsaInstruction("ORI", "I", false)),
      Map.entry(0x34, new IsaInstruction("XOR", "R", false)),
      Map.entry(0x35, new IsaInstruction("XORI", "I", false)),
      Map.entry(0x36, new IsaInstruction("NOT", "U", false)),
      Map.entry(0x40, new IsaInstruction("SHL", "R", false)),
      Map.entry(0x41, new IsaInstruction("SHLI", "Q", false)),
      Map.entry(0x42, new IsaInstruction("SHR", "R", false)),
      Map.entry(0x43, new IsaInstruction("SHRI", "Q", false)),
      Map.entry(0x44, new IsaInstruction("SAR", "R", false)),
      Map.entry(0x45, new IsaInstruction("SARI", "Q", false)),
      Map.entry(0x46, new IsaInstruction("ROL", "R", true)),
      Map.entry(0x47, new IsaInstruction("ROLI", "Q", true)),
      Map.entry(0x48, new IsaInstruction("ROR", "R", true)),
      Map.entry(0x49, new IsaInstruction("RORI", "Q", true)),
      Map.entry(0x50, new IsaInstruction("CMP", "C", false)),
      Map.entry(0x51, new IsaInstruction("CMPI", "K", false)),
      Map.entry(0x52, new IsaInstruction("TEST", "C", false)),
      Map.entry(0x53, new IsaInstruction("TESTI", "K", false)),
      Map.entry(0x60, new IsaInstruction("LDW", "M", false)),
      Map.entry(0x61, new IsaInstruction("LDH", "M", false)),
      Map.entry(0x62, new IsaInstruction("LDB", "M", false)),
      Map.entry(0x63, new IsaInstruction("LDHU", "M", false)),
      Map.entry(0x64, new IsaInstruction("LDBU", "M", false)),
      Map.entry(0x70, new IsaInstruction("STW", "M", false)),
      Map.entry(0x71, new IsaInstruction("STH", "M", false)),
      Map.entry(0x72, new IsaInstruction("STB", "M", false)),
      Map.entry(0x80, new IsaInstruction("JMP", "J", false)),
      Map.entry(0x81, new IsaInstruction("JMPR", "P", false)),
      Map.entry(0x82, new IsaInstruction("JE", "J", false)),
      Map.entry(0x83, new IsaInstruction("JNE", "J", false)),
      Map.entry(0x84, new IsaInstruction("JLT", "J", false)),
      Map.entry(0x85, new IsaInstruction("JGE", "J", false)),
      Map.entry(0x86, new IsaInstruction("JGT", "J", false)),
      Map.entry(0x87, new IsaInstruction("JLE", "J", false)),
      Map.entry(0x88, new IsaInstruction("JLTU", "J", false)),
      Map.entry(0x89, new IsaInstruction("JGEU", "J", false)),
      Map.entry(0x8A, new IsaInstruction("JGTU", "J", false)),
      Map.entry(0x8B, new IsaInstruction("JLEU", "J", false)),
      Map.entry(0x8C, new IsaInstruction("JC", "J", false)),
      Map.entry(0x8D, new IsaInstruction("JNC", "J", false)),
      Map.entry(0x90, new IsaInstruction("CALL", "J", false)),
      Map.entry(0x91, new IsaInstruction("CALLR", "P", false)),
      Map.entry(0x92, new IsaInstruction("RET", "O", false)),
      Map.entry(0xA0, new IsaInstruction("MUL", "R", true)),
      Map.entry(0xA1, new IsaInstruction("MULH", "R", true)),
      Map.entry(0xA2, new IsaInstruction("MULHU", "R", true)),
      Map.entry(0xA3, new IsaInstruction("MULHSU", "R", true)),
      Map.entry(0xA4, new IsaInstruction("DIV", "R", true)),
      Map.entry(0xA5, new IsaInstruction("DIVU", "R", true)),
      Map.entry(0xA6, new IsaInstruction("REM", "R", true)),
      Map.entry(0xA7, new IsaInstruction("REMU", "R", true)),
      Map.entry(0xD0, new IsaInstruction("MRS", "S", false)),
      Map.entry(0xD1, new IsaInstruction("MSR", "S", false)),
      Map.entry(0xE0, new IsaInstruction("HALT", "O", false)),
      Map.entry(0xE1, new IsaInstruction("IRET", "O", false)),
      Map.entry(0xE2, new IsaInstruction("SYSCALL", "O", false)),
      Map.entry(0xE3, new IsaInstruction("WFI", "O", true)));

  // Display-only instruction semantics from the ISA specification; never assign ALU codes.
  private static final Map<Integer, String> SEMANTICS = Map.ofEntries(
      Map.entry(0x00, "空操作"),
      Map.entry(0x01, "复制寄存器A"),
      Map.entry(0x02, "立即数零扩展"),
      Map.entry(0x03, "写高16位，保留低16位"),
      Map.entry(0x10, "寄存器相加"),
      Map.entry(0x11, "加符号扩展立即数"),
      Map.entry(0x12, "寄存器相减"),
      Map.entry(0x13, "减符号扩展立即数"),
      Map.entry(0x14, "带进位加法"),
      Map.entry(0x15, "带进位加符号扩展立即数"),
      Map.entry(0x16, "带借位减法"),
      Map.entry(0x17, "带借位减符号扩展立即数"),
      Map.entry(0x18, "对A取相反数"),
      Map.entry(0x30, "按位与"),
      Map.entry(0x31, "与零扩展立即数按位与"),
      Map.entry(0x32, "按位或"),
      Map.entry(0x33, "与零扩展立即数按位或"),
      Map.entry(0x34, "按位异或"),
      Map.entry(0x35, "与零扩展立即数按位异或"),
      Map.entry(0x36, "按位取反"),
      Map.entry(0x40, "逻辑左移，补零（B低5位）"),
      Map.entry(0x41, "逻辑左移，补零（立即数0～31位）"),
      Map.entry(0x42, "逻辑右移，补零（B低5位）"),
      Map.entry(0x43, "逻辑右移，补零（立即数0～31位）"),
      Map.entry(0x44, "算术右移，补符号位（B低5位）"),
      Map.entry(0x45, "算术右移，补符号位（立即数0～31位）"),
      Map.entry(0x46, "循环左移（B低5位）"),
      Map.entry(0x47, "循环左移（立即数0～31位）"),
      Map.entry(0x48, "循环右移（B低5位）"),
      Map.entry(0x49, "循环右移（立即数0～31位）"),
      Map.entry(0x50, "相减更新标志"),
      Map.entry(0x51, "减符号扩展立即数置标志"),
      Map.entry(0x52, "按位与更新标志"),
      Map.entry(0x53, "按位与零扩展立即数置标志"),
      Map.entry(0x60, "读32位"),
      Map.entry(0x61, "读16位并符号扩展"),
      Map.entry(0x62, "读8位并符号扩展"),
      Map.entry(0x63, "读16位并零扩展"),
      Map.entry(0x64, "读8位并零扩展"),
      Map.entry(0x70, "写低32位"),
      Map.entry(0x71, "写低16位"),
      Map.entry(0x72, "写低8位"),
      Map.entry(0x80, "无条件相对跳转"),
      Map.entry(0x81, "跳转到寄存器A指定地址"),
      Map.entry(0x82, "相等则跳转"),
      Map.entry(0x83, "不相等则跳转"),
      Map.entry(0x84, "有符号小于则跳转"),
      Map.entry(0x85, "有符号大于等于则跳转"),
      Map.entry(0x86, "有符号大于则跳转"),
      Map.entry(0x87, "有符号小于等于则跳转"),
      Map.entry(0x88, "无符号小于则跳转"),
      Map.entry(0x89, "无符号大于等于则跳转"),
      Map.entry(0x8A, "无符号大于则跳转"),
      Map.entry(0x8B, "无符号小于等于则跳转"),
      Map.entry(0x8C, "有进位则跳转"),
      Map.entry(0x8D, "无进位则跳转"),
      Map.entry(0x90, "相对调用，保存返回地址"),
      Map.entry(0x91, "寄存器调用，保存返回地址"),
      Map.entry(0x92, "从子程序返回"),
      Map.entry(0xA0, "乘积低32位"),
      Map.entry(0xA1, "有符号乘积高32位"),
      Map.entry(0xA2, "无符号乘积高32位"),
      Map.entry(0xA3, "有符号A乘无符号B的高32位"),
      Map.entry(0xA4, "有符号除法"),
      Map.entry(0xA5, "无符号除法"),
      Map.entry(0xA6, "有符号取余"),
      Map.entry(0xA7, "无符号取余"),
      Map.entry(0xD0, "读取系统寄存器"),
      Map.entry(0xD1, "写入系统寄存器"),
      Map.entry(0xE0, "停机等待复位"),
      Map.entry(0xE1, "异常返回并恢复标志和状态"),
      Map.entry(0xE2, "主动触发同步异常"),
      Map.entry(0xE3, "等待中断（预留）"));

  // The two M pages share a reference. The editable control rows remain paged.
  static String referenceFormula(int op) {
    return switch (op) {
      case 0x60 -> "D=MEM32[EA]";
      case 0x61 -> "D=SEXT(MEM16[EA])";
      case 0x62 -> "D=SEXT(MEM8[EA])";
      case 0x63 -> "D=ZEXT(MEM16[EA])";
      case 0x64 -> "D=ZEXT(MEM8[EA])";
      case 0x70 -> "MEM32[EA]=D";
      case 0x71 -> "MEM16[EA]=D[15:0]";
      case 0x72 -> "MEM8[EA]=D[7:0]";
      case 0x80 -> "PC=T";
      case 0x82 -> "Z=1";
      case 0x83 -> "Z=0";
      case 0x84 -> "N!=V";
      case 0x85 -> "N=V";
      case 0x86 -> "!Z & (N=V)";
      case 0x87 -> "Z | (N!=V)";
      case 0x88, 0x8D -> "C=0";
      case 0x89, 0x8C -> "C=1";
      case 0x8A -> "C & !Z";
      case 0x8B -> "!C | Z";
      default -> semantics(op);
    };
  }

  static String semantics(int op) {
    return SEMANTICS.getOrDefault(op, "");
  }

  static boolean isaView(AttributeSet attrs) {
    return attrs.getValue(ISA_VIEW)
        && attrs.getValue(CTRL_WIDTH).getWidth() == 32
        && attrs.getValue(OPCODE_WIDTH).getWidth() == 8
        && attrs.getValue(OPCODE_LSB) == 0;
  }

  // Track optional instructions without changing default VALID bits.
  private static boolean canMarkImplemented(int opcode) {
    final var instruction = ISA.get(opcode);
    return instruction != null
        && (!instruction.reserved()
            || (opcode >= 0x46 && opcode <= 0x49)
            || (opcode >= 0xA0 && opcode <= 0xA7)
            || opcode == 0xE3);
  }

  static String isaName(int opcode) {
    final var instruction = ISA.get(opcode);
    return instruction == null ? "" : instruction.name();
  }

  /** Presentation-only completion marker; it never changes decoding or control outputs. */
  static boolean isImplemented(AttributeSet attrs, int opcode) {
    if (!isaView(attrs) || !canMarkImplemented(opcode)) return false;
    final String configured = attrs.getValue(IMPLEMENTED_OPCODES);
    if (configured == null || configured.isBlank()) return false;
    for (final var item : configured.split("[,;\\s]+")) {
      var token = item.trim();
      if (token.regionMatches(true, 0, "0x", 0, 2)) token = token.substring(2);
      try {
        if (Integer.parseInt(token, 16) == opcode) return true;
      } catch (NumberFormatException ignored) {
        // Ignore malformed entries so a typo cannot break the circuit display.
      }
    }
    return false;
  }

  static boolean isRowLocked(AttributeSet attrs, int opcode) {
    return isImplemented(attrs, opcode);
  }

  /** Toggle one known instruction in the comma-separated implementation list. */
  static String toggleImplementedOpcode(String configured, int opcode) {
    if (!canMarkImplemented(opcode)) return configured == null ? "" : configured;
    final var opcodes = new java.util.TreeSet<Integer>();
    if (configured != null && !configured.isBlank()) {
      for (final var item : configured.split("[,;\\s]+")) {
        var token = item.trim();
        if (token.regionMatches(true, 0, "0x", 0, 2)) token = token.substring(2);
        try {
          final int value = Integer.parseInt(token, 16);
          if (value >= 0 && value <= 0xff) opcodes.add(value);
        } catch (NumberFormatException ignored) {
          // Ignore malformed entries so a typo cannot break the circuit display.
        }
      }
    }
    if (!opcodes.remove(opcode)) opcodes.add(opcode);
    final var result = new StringBuilder();
    for (final int value : opcodes) {
      if (!result.isEmpty()) result.append(',');
      result.append(String.format(Locale.ROOT, "%02X", value));
    }
    return result.toString();
  }

  static String category(int page) {
    return switch (page) {
      case 0 -> label("Data transfer", "数据传送").toString();
      case 1, 2 -> label("Arithmetic", "算术运算").toString();
      case 3 -> label("Logic", "逻辑运算").toString();
      case 4 -> label("Shift", "移位运算").toString();
      case 5 -> label("Compare", "比较指令").toString();
      case 6 -> label("Load", "内存读取").toString();
      case 7 -> label("Store", "内存写入").toString();
      case 8 -> label("Branch / jump", "条件跳转").toString();
      case 9 -> label("Call / return", "函数调用").toString();
      case 10 -> label("Mul / div (reserved)", "乘除法（预留）").toString();
      case 13 -> label("System registers", "系统寄存器").toString();
      case 14 -> label("System control", "系统控制").toString();
      default -> label("Reserved", "保留扩展").toString();
    };
  }

  static int previewOpcode(AttributeSet attrs, int active) {
    final int first = firstVisibleRow(attrs, active);
    final int end = first + visibleRows(attrs);
    final int pinned = attrs.getValue(PREVIEW_OPCODE);
    if (attrs.getValue(DISPLAY_PAGE) >= 0 && pinned >= first && pinned < end) return pinned;
    if (active >= first && active < end) return active;
    for (int i = first; i < end; i++) if (ISA.containsKey(i)) return i;
    return first;
  }

  static List<FormatField> isaFields(int opcode) {
    final var ins = ISA.get(opcode);
    final String format = ins == null ? "?" : ins.format();
    final var op = new FormatField(7, 0, "OP");
    final var rd = new FormatField(11, 8, "RD");
    final var ra = new FormatField(15, 12, "RA");
    final var rb = new FormatField(19, 16, "RB");
    final var rsv12 = new FormatField(31, 20, "RSV");
    final var rsv4 = new FormatField(11, 8, "RSV");
    final var imm = new FormatField(31, 16, "IMM16");
    return switch (format) {
      case "R" -> List.of(rsv12, rb, ra, rd, op);
      case "I" -> List.of(imm, ra, rd, op);
      case "M" -> List.of(new FormatField(31, 16, "OFFSET16"),
          new FormatField(15, 12, "BASE"), new FormatField(11, 8, "REG"), op);
      case "J" -> List.of(new FormatField(31, 8, "OFFSET24"), op);
      case "S" -> List.of(rsv12, new FormatField(19, 12, "SYS"),
          new FormatField(11, 8, "REG"), op);
      case "O" -> List.of(new FormatField(31, 8, "RSV"), op);
      case "U" -> List.of(new FormatField(31, 16, "RSV"), ra, rd, op);
      case "L" -> List.of(imm, new FormatField(15, 12, "RSV"), rd, op);
      case "Q" -> List.of(new FormatField(31, 21, "RSV"),
          new FormatField(20, 16, "SHAMT"), ra, rd, op);
      case "C" -> List.of(rsv12, rb, ra, rsv4, op);
      case "K" -> List.of(imm, ra, rsv4, op);
      case "P" -> List.of(new FormatField(31, 16, "RSV"), ra, rsv4, op);
      default -> List.of(new FormatField(31, 8, "UNDEF"), op);
    };
  }

  private static int formatColumns(AttributeSet attrs) {
    return Math.max(1, width(attrs) / FORMAT_MIN_CELL);
  }

  private static int formatTop(AttributeSet attrs) {
    return uiRowsTop(attrs) - 158;
  }

  private static int bottom(AttributeSet attrs) {
    // Retain the connection points of existing circuit files.
    return TOP + ROW * visibleRows(attrs) + FOOTER;
  }

  /** Shared x-coordinate for an output's on-canvas label and its physical port. */
  static int outputCenterX(int slot) {
    return slot * CELL + CELL / 2;
  }

  private static int uiRowsTop(AttributeSet attrs) {
    return bottom(attrs) - OUTPUT_H - UI_ROW * visibleRows(attrs);
  }

  static int uiRowAt(AttributeSet attrs, int active, int y) {
    final int offset = y - uiRowsTop(attrs);
    return offset < 0 || offset >= UI_ROW * visibleRows(attrs) ? -1
        : firstVisibleRow(attrs, active) + offset / UI_ROW;
  }

  // Keep the three descriptive columns to the left of output slot 0. Control columns
  // then begin at x=0 and line up with the corresponding bottom output pins.
  private static int tableX() { return -(OP_COL + TYPE_COL + SEM_COL); }

  private static int controlX() { return 0; }

  private static int debugX(AttributeSet attrs) { return tableEnd(attrs) + PAD; }

  private static int pageY(AttributeSet attrs) { return uiRowsTop(attrs) - 29; }

  private static int editToggleX(AttributeSet attrs) { return tableEnd(attrs) - 68; }
  private static int editToggleY(AttributeSet attrs) { return pageY(attrs) - 8; }

  private static boolean editToggleAt(AttributeSet attrs, int x, int y) {
    final int tx = editToggleX(attrs), ty = editToggleY(attrs);
    return x >= tx && x < tx + 46 && y >= ty && y < ty + 16;
  }

  private static int debugButtonY(AttributeSet attrs, int button) {
    return uiRowsTop(attrs) + 6 + button * 19;
  }

  private static int debugToggleX(AttributeSet attrs) { return width(attrs) - PAD - 48; }
  private static int debugToggleY(AttributeSet attrs) { return formatTop(attrs) + 42; }
  private static int debugInputX(AttributeSet attrs) { return debugX(attrs) + 7; }
  private static int debugInputY(AttributeSet attrs) { return formatTop(attrs) + 86; }
  private static int debugInputW(AttributeSet attrs) {
    return width(attrs) - debugX(attrs) - 68;
  }

  // 1 = toggle override, 2 = edit the complete instruction, 3 = reload the live CPU word.
  private static int debugHeaderAction(AttributeSet attrs, int x, int y) {
    final int tx = debugToggleX(attrs), ty = debugToggleY(attrs);
    if (x >= tx && x < tx + 43 && y >= ty && y < ty + 20) return 1;
    final int iy = debugInputY(attrs);
    if (y >= iy && y < iy + 27) {
      if (x >= debugInputX(attrs) && x < debugInputX(attrs) + debugInputW(attrs)) return 2;
      if (x >= width(attrs) - PAD - 49 && x < width(attrs) - PAD - 7) return 3;
    }
    return 0;
  }

  /** Hit-test the operand cards above the table. OP and reserved bits are not editable here. */
  private static FormatField formatFieldAt(AttributeSet attrs, int active, int x, int y) {
    if (!attrs.getValue(DEBUG_ENABLED) || !isaView(attrs) || active < 0) return null;
    final int tx = tableX();
    final int tw = tableEnd(attrs) - tx;
    final int fw = attrs.getValue(CTRL_WIDTH).getWidth();
    final int fy = formatTop(attrs) + 47;
    if (y < fy || y >= fy + 41) return null;
    for (final var field : isaFields(active)) {
      if (field.name().equals("OP") || field.name().equals("RSV")
          || field.name().equals("UNDEF")) continue;
      final int left = tx + (fw - 1 - field.high()) * tw / fw;
      final int right = tx + (fw - field.low()) * tw / fw;
      if (x >= left && x < right) return field;
    }
    return null;
  }

  private static int typeAt(AttributeSet attrs, int x, int y) {
    if (!isaView(attrs) || y < uiRowsTop(attrs) - 63 || y >= uiRowsTop(attrs) - 46
        || x < tableX() || x >= tableEnd(attrs)) return -1;
    return Math.min(TYPES.length - 1, (x - tableX()) * TYPES.length
        / (tableEnd(attrs) - tableX()));
  }

  private static int firstOpcodeOfType(String type) {
    return ISA.entrySet().stream().filter(e -> e.getValue().format().equals(type))
        .mapToInt(Map.Entry::getKey).min().orElse(-1);
  }

  private static long mask(int bits) {
    return (1L << bits) - 1;
  }

  /** Replace one instruction field while leaving every other bit unchanged. */
  static long replaceField(long word, int high, int low, long value) {
    final int bits = high - low + 1;
    final long fieldMask = mask(bits) << low;
    return (word & ~fieldMask) | ((value & mask(bits)) << low);
  }

  /** Build a clean debug instruction with only its opcode bits initially set. */
  static long instructionForOpcode(int opcode, int opcodeWidth, int opcodeLsb) {
    return (opcode & mask(opcodeWidth)) << opcodeLsb;
  }

  /** Selects either the real CPU input or the editable debug instruction. */
  static Value effectiveInput(AttributeSet attrs, Value live) {
    if (!attrs.getValue(DEBUG_ENABLED)) return live;
    final int width = attrs.getValue(CTRL_WIDTH).getWidth();
    return Value.createKnown(BitWidth.create(width), attrs.getValue(DEBUG_WORD) & mask(width));
  }

  static String formatInstruction(long value, int width) {
    final String digits = hex(value & mask(width), width);
    final var grouped = new StringBuilder(digits.length() + digits.length() / 4);
    for (int i = 0; i < digits.length(); i++) {
      if (i > 0 && (digits.length() - i) % 4 == 0) grouped.append('_');
      grouped.append(digits.charAt(i));
    }
    return "0x" + grouped;
  }

  private static String displayInstruction(Value value, int width) {
    if (value.isFullyDefined()) return formatInstruction(value.toLongValue(), width);
    final String digits = value.isErrorValue() ? "!".repeat((width + 3) / 4) : value.toHexString();
    final var grouped = new StringBuilder(digits.length() + digits.length() / 4);
    for (int i = 0; i < digits.length(); i++) {
      if (i > 0 && (digits.length() - i) % 4 == 0) grouped.append('_');
      grouped.append(digits.charAt(i));
    }
    return "0x" + grouped;
  }

  static long cell(AttributeSet attrs, int row, int col) {
    return attrs.getValue(CONTENTS).get(row, col) & mask(columns(attrs).get(col).bits());
  }

  static boolean shouldIncrementOnClick(int previousRow, int previousCol, int row, int col) {
    return row >= 0 && col >= 0 && previousRow == row && previousCol == col;
  }

  static long incrementCellValue(long value, int bits) {
    return (value + 1) & mask(bits);
  }

  @Override
  public Bounds getOffsetBounds(AttributeSet attrs) {
    final int top = formatTop(attrs);
    return Bounds.create(left(attrs), top, width(attrs) - left(attrs),
        bottom(attrs) - top);
  }

  @Override
  protected void configureNewInstance(Instance instance) {
    // Upgrade the known 32-bit CPU decoder once, before listeners/ports are installed.
    // Existing output port indices and x-coordinates are retained; new outputs are appended.
    migrateLegacyCpuInstance(instance);
    instance.addAttributeListener();
    updatePorts(instance);
  }

  private void updatePorts(Instance instance) {
    final var attrs = instance.getAttributeSet();
    final var cols = columns(attrs);
    final var ports = new Port[cols.size() + 1];
    ports[0] = new Port(left(attrs), 0, Port.INPUT, CTRL_WIDTH);
    ports[0].setToolTip(label("CTRL instruction word", "CTRL 完整指令"));
    final var order = displayOrder(attrs);
    for (int slot = 0; slot < order.size(); slot++) {
      final int col = order.get(slot);
      final var field = cols.get(col);
      ports[col + 1] = new Port(outputCenterX(slot), bottom(attrs),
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
    } else if (attr == OPCODE_LSB || attr == ISA_VIEW) {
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

  // A fixed physical output is valid only when the live instruction owns that field.
  // Known aliases retain the existing pin naming convention. Arbitrary custom slices
  // continue to work when contained wholly in an active field.
  static boolean fieldActive(int op, Column column) {
    final var name = column.name().toUpperCase(Locale.ROOT);
    // These are literal instruction slices, not format-dependent semantic operands.
    if (name.startsWith("IR_") || name.equals("OFFSET24")) return true;
    for (final var f : isaFields(op)) {
      if (f.name().equals("RSV") || f.name().equals("UNDEF")
          || column.sourceLsb() < f.low()
          || column.sourceLsb() + column.bits() - 1 > f.high()) continue;
      final boolean matches = switch (name) {
        case "RA", "BASE" -> f.name().equals("RA") || f.name().equals("BASE");
        case "RB" -> f.name().equals("RB");
        case "WA", "RD" -> f.name().equals("RD")
            || (f.name().equals("REG") && (op >= 0x60 && op <= 0x64 || op == 0xd0));
        case "REG" -> f.name().equals("REG") || f.name().equals("RD");
        case "IMM", "IMM16" -> f.name().equals("IMM16");
        case "OFFSET", "OFF", "OFFSET16", "OFFSET24" ->
            f.name().equals("OFFSET16") || f.name().equals("OFFSET24");
        case "SHAMT", "SYS", "OP" -> f.name().equals(name);
        default -> true;
      };
      if (matches) return true;
    }
    return false;
  }

  static Value output(AttributeSet attrs, Value ctrl, int col) {
    final var field = columns(attrs).get(col);
    if (field.direct()) {
      final var value = slice(ctrl, field.sourceLsb(), field.bits(),
          attrs.getValue(CTRL_WIDTH).getWidth());
      // Literal instruction slices remain observable even when the opcode is unknown
      // or the active format assigns those bits a reserved/unused semantic role.
      if (!isaView(attrs) || isRawInstructionField(field)
          || field.name().equalsIgnoreCase("OP")) return value;
      final var op = opcode(attrs, ctrl);
      final var bits = BitWidth.create(field.bits());
      if (!op.isFullyDefined()) {
        return op.isErrorValue() ? Value.createError(bits) : Value.createUnknown(bits);
      }
      return fieldActive((int) op.toLongValue(), field) ? value : Value.createKnown(bits, 0);
    }
    final var bits = BitWidth.create(field.bits());
    final var op = opcode(attrs, ctrl);
    if (op.isFullyDefined()) return Value.createKnown(bits, cell(attrs, (int) op.toLongValue(), col));
    return op.isErrorValue() ? Value.createError(bits) : Value.createUnknown(bits);
  }

  @Override
  public void propagate(InstanceState state) {
    final var attrs = state.getAttributeSet();
    final var ctrl = effectiveInput(attrs, state.getPortValue(0));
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

  private static String columnDisplayName(Column column) {
    return switch (column.name()) {
      case "OFFSET24" -> "IR[31:8]";
      case "IR_31_16" -> "IR[31:16]";
      case "IR_19_16" -> "IR[19:16]";
      case "IR_15_12" -> "IR[15:12]";
      case "IR_11_8" -> "IR[11:8]";
      case "RF_A_ADDR_SEL" -> "RF_A";
      case "RF_B_ADDR_SEL" -> "RF_B";
      case "ALU_A_SEL" -> "A_SEL";
      case "ALU_B_SEL" -> "B_SEL";
      case "IMM_MODE" -> "IMM";
      case "REG_DST" -> "DST";
      case "WB_SEL" -> "WB";
      case "FLAGS_MASK" -> "FLAGS";
      case "MEM_CMD" -> "MEM";
      case "MEM_SIZE" -> "SIZE";
      case "LOAD_UNSIGNED" -> "UNSGN";
      case "BRANCH_COND" -> "BR";
      case "PC_SEL" -> "PC";
      case "SYS_CMD" -> "SYS";
      case "SPECIAL" -> "SPEC";
      case "VALID" -> "VALID";
      default -> column.name();
    };
  }

  // All raw instruction-field labels share one font size. Per-label auto-shrinking
  // made OFFSET24 visibly smaller than neighboring IR[x:y] labels.
  private static Font rawFieldLabelFont(Graphics g, List<Column> cols) {
    final var base = new Font("SansSerif", Font.PLAIN, 8);
    final var metrics = g.getFontMetrics(base);
    int maxWidth = 0;
    for (final var column : cols) {
      if (isRawInstructionField(column)) {
        maxWidth = Math.max(maxWidth, metrics.stringWidth(columnDisplayName(column)));
      }
    }
    final float scale = maxWidth <= 0 ? 1.0f
        : Math.min(1.0f, (CELL - 4.0f) / maxWidth);
    return base.deriveFont(Math.max(4.0f, base.getSize2D() * scale));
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

  private static void panel(Graphics g, int x, int y, int w, int h, Color bg, Color border) {
    if (w <= 0 || h <= 0) return;
    g.setColor(bg);
    g.fillRoundRect(x, y, w, h, 6, 6);
    g.setColor(border);
    g.drawRoundRect(x, y, w, h, 6, 6);
  }

  private static void text(Graphics g, String value, int x, int y, int w,
      int size, Color color, boolean bold) {
    g.setFont(new Font("SansSerif", bold ? Font.BOLD : Font.PLAIN, size));
    g.setColor(color);
    centered(g, value, x + w / 2, y, Math.max(4, w - 4));
  }

  private static void leftText(Graphics g, String value, int x, int baseline,
      int size, Color color, boolean bold) {
    g.setFont(new Font("SansSerif", bold ? Font.BOLD : Font.PLAIN, size));
    g.setColor(color);
    g.drawString(value, x, baseline);
  }

  // ISA rows reserve a fixed status slot for every implemented-capable instruction.
  // A hollow circle means editable/not yet implemented; a green check means locked.
  private static void alignedOpcodeName(Graphics g, String opcode, String name,
      int x, int centerY, int width, int size, Color color, boolean bold,
      boolean markerAvailable, boolean implemented) {
    final var base = new Font("SansSerif", bold ? Font.BOLD : Font.PLAIN, size);
    g.setFont(base);
    g.setColor(color);
    var metrics = g.getFontMetrics();
    final int baseline = centerY + (metrics.getAscent() - metrics.getDescent()) / 2;
    final int opcodeRight = x + 18;
    final int nameX = x + 22;
    final int markerX = x + width - 9;
    final int nameMaxWidth = (markerAvailable ? markerX - 3 : x + width - 3) - nameX;

    g.drawString(opcode, opcodeRight - metrics.stringWidth(opcode), baseline);

    final int nameWidth = metrics.stringWidth(name);
    if (nameWidth > nameMaxWidth) {
      final float scale = (float) nameMaxWidth / nameWidth;
      g.setFont(base.deriveFont(Math.max(6.0f, base.getSize2D() * scale)));
      metrics = g.getFontMetrics();
    }
    final int nameBaseline = centerY + (metrics.getAscent() - metrics.getDescent()) / 2;
    g.drawString(name, nameX, nameBaseline);
    if (markerAvailable) drawImplementedMark(g, markerX, centerY, implemented);
  }

  private static void drawImplementedMark(Graphics g, int x, int centerY, boolean implemented) {
    if (!implemented) {
      g.setColor(new Color(0x718096));
      g.drawOval(x + 1, centerY - 3, 6, 6);
      return;
    }
    g.setColor(new Color(0x20a66a));
    g.fillOval(x, centerY - 4, 8, 8);
    g.setColor(Color.WHITE);
    g.drawLine(x + 2, centerY, x + 3, centerY + 2);
    g.drawLine(x + 3, centerY + 2, x + 6, centerY - 2);
  }

  private static void paintBugIcon(Graphics g, int x, int y, Color color) {
    g.setColor(color);
    GraphicsUtil.switchToWidth(g, 2);
    g.drawOval(x + 6, y - 7, 7, 7);
    g.drawOval(x + 4, y, 11, 11);
    g.drawLine(x + 9, y - 7, x + 6, y - 11);
    g.drawLine(x + 11, y - 7, x + 14, y - 11);
    g.drawLine(x + 4, y + 2, x, y - 1);
    g.drawLine(x + 4, y + 6, x, y + 7);
    g.drawLine(x + 15, y + 2, x + 19, y - 1);
    g.drawLine(x + 15, y + 6, x + 19, y + 7);
    g.drawLine(x + 6, y + 10, x + 3, y + 14);
    g.drawLine(x + 13, y + 10, x + 16, y + 14);
    GraphicsUtil.switchToWidth(g, 1);
  }

  private static void paintBody(Graphics g, AttributeSet attrs, Value ctrl, boolean live,
      boolean dark, Color outline) {
    if (g instanceof java.awt.Graphics2D g2) {
      g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
          java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
          java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }
    GraphicsUtil.switchToWidth(g, 1);
    final int active = live ? selected(attrs, ctrl) : -1;
    final boolean isa = isaView(attrs);
    final boolean debugOn = attrs.getValue(DEBUG_ENABLED);
    final int preview = isa
        ? debugOn && active >= 0 ? active : previewOpcode(attrs, active)
        : active;
    final var ins = ISA.get(preview);
    final var liveIns = ISA.get(active);
    final int top = formatTop(attrs), end = bottom(attrs), w = width(attrs);
    final int leftEdge = left(attrs);
    final int rowsY = uiRowsTop(attrs), footerY = end - OUTPUT_H;
    final int tx = tableX(), tw = tableEnd(attrs) - tx;
    final int dx = debugX(attrs), dw = w - dx - PAD;
    final int first = firstVisibleRow(attrs, active), count = visibleRows(attrs);
    final var cols = columns(attrs);
    final var rawLabelFont = rawFieldLabelFont(g, cols);
    final var controls = controlOrder(attrs);
    final var order = displayOrder(attrs);
    final var fg = dark ? new Color(0xe2e9f3) : new Color(0x182b43);
    final var muted = dark ? new Color(0x92a6c1) : new Color(0x526780);
    final var grid = dark ? new Color(0x344b68) : new Color(0xb1c2d8);
    final var base = dark ? new Color(0x0b1322) : new Color(0xf3f7fd);
    final var surface = dark ? new Color(0x101d30) : Color.WHITE;
    final var header = dark ? new Color(0x1b304b) : new Color(0xe0ebfa);
    final var accent = dark ? new Color(0x77cdfa) : new Color(0x225ba0);
    final var selection = dark ? new Color(0x204d80) : new Color(0xcce1ff);
    final var border = dark ? new Color(0x638ab9) : new Color(0x6082aa);
    final var names = attrs.getValue(ROW_NAMES).split(";", -1);
    final int bits = attrs.getValue(OPCODE_WIDTH).getWidth();
    panel(g, leftEdge, top, w - leftEdge, end - top, base, border);
    // Full-width title bar spans the expanded left side and the output/debug area.
    final int titleX = leftEdge + PAD;
    final int titleW = w - titleX - PAD;
    panel(g, titleX, top + 6, titleW, 23, header, border);
    text(g, label("Instruction Decoder / Control Table", "指令译码器 / 控制字表").toString(),
        titleX + 4, top + 17, titleW - 105, 12, fg, true);
    panel(g, w - 91, top + 10, 75, 15, surface, grid);
    text(g, "IDC  /  CPU", w - 91, top + 17, 75, 8, accent, true);
    // Left navigation-style labels and the reference formulas (not ALU encodings).
    final int sx = tableX() - SIDE, sw = SIDE - PAD * 2;
    panel(g, sx, top + 35, sw, 33, header, border);
    text(g, label("Instruction", "指令预览").toString(), sx, top + 46, sw, 10, fg, true);
    text(g, label("Format / fields", "格式 / 位域").toString(), sx, top + 59, sw, 8, muted, false);
    panel(g, sx, rowsY - 30, sw, 23, header, grid);
    text(g, label("Control table", "控制字表").toString(), sx, rowsY - 19, sw, 10, fg, true);
    final int page = isa ? first / PAGE_ROWS : 1;
    final boolean memory = page == 6 || page == 7;
    final boolean branch = page == 8;
    final int startOp = memory ? 0x60 : page * PAGE_ROWS;
    final int endOp = memory ? 0x80 : startOp + PAGE_ROWS;
    final int formulaHeight = footerY - rowsY - 3;
    panel(g, sx, rowsY, sw, formulaHeight, surface, grid);
    final String heading = memory ? label("Memory access", "访存指令定义").toString()
        : page == 1 ? label("ALU semantics", "ALU 运算定义").toString() : category(page);
    text(g, heading, sx, rowsY + 10, sw, 9, accent, true);
    int refY = rowsY + 23;
    if (memory || branch) {
      text(g, memory ? "EA=A+SEXT(i16)" : "T=PC+(SEXT(i24)<<2)",
          sx, refY, sw, 8, muted, false);
      refY += 13;
    }
    if (branch) {
      text(g, label("True: PC=T, else PC+4", "成立跳至 T，否则 PC+4").toString(),
          sx, refY, sw, 7, muted, false);
      refY += 12;
    }
    final int step = branch ? 12 : page == 4 ? 20 : 22;
    for (int op = startOp; op < endOp; op++) {
      final var entry = ISA.get(op);
      if (entry == null) continue;
      if (refY + step - 6 >= footerY - 3) break;
      final boolean marked = isa && preview == op;
      if (marked) {
        g.setColor(selection);
        g.fillRect(sx + 2, refY - 5, sw - 4, step - 1);
      }
      final String name = hex(op, 8) + " " + entry.name();
      text(g, name, sx + 2, refY, branch ? 40 : sw - 4, 8, marked ? accent : muted, true);
      text(g, referenceFormula(op), branch ? sx + 42 : sx + 2, branch ? refY : refY + 10,
          branch ? sw - 44 : sw - 4, 8, fg, false);
      refY += step;
    }
    // Draw the CTRL connector at the actual left-edge input port.
    g.setColor(border);
    g.drawLine(leftEdge, 0, leftEdge + 5, 0);

    // Preview heading and proportionally sized bit fields, including a distinct live value row.
    final int previewY = top + 35;
    final String detail = !isa ? "CTRL" : ins == null ? "UNDEF" : ins.name() + " / " + ins.format();
    text(g, label("Current / preview: ", "当前 / 预览：").toString() + detail
        + (debugOn && isa ? "  ·  点击字段修改 HEX" : ""),
        tx, previewY + 4, tw, 11, fg, true);
    final var fields = isa ? isaFields(preview) : formatFields(attrs);
    final int fw = attrs.getValue(CTRL_WIDTH).getWidth();
    final boolean previewLive = live && (!isa || active == preview);
    final int fy = top + 47;
    for (final var f : fields) {
      final int x = tx + (fw - 1 - f.high()) * tw / fw;
      final int right = tx + (fw - f.low()) * tw / fw;
      final int cw = right - x;
      if (cw <= 0) continue;
      g.setColor(f.name().equals("OP") ? selection : surface);
      g.fillRect(x, fy, cw, 27);
      g.setColor(header);
      g.fillRect(x, fy + 27, cw, 14);
      g.setColor(grid);
      g.drawRect(x, fy, cw, 41);
      g.drawLine(x, fy + 27, right, fy + 27);
      text(g, f.range(), x, fy + 7, cw, 8, muted, false);
      text(g, f.name(), x, fy + 19, cw, 10, fg, true);
      final int n = f.high() - f.low() + 1;
      final String val = previewLive ? displayValue(slice(ctrl, f.low(), n, fw), n)
          : isa && f.name().equals("OP") && preview >= 0 ? hex(preview, n) : "-";
      g.setFont(new Font("Monospaced", Font.PLAIN, 9));
      g.setColor(previewLive ? accent : muted);
      centered(g, val, x + cw / 2, fy + 34, Math.max(4, cw - 3));
    }
    // Format buttons are manual preview controls only.
    if (isa) {
      for (int i = 0; i < TYPES.length; i++) {
        final int x = tx + i * tw / TYPES.length;
        final int right = tx + (i + 1) * tw / TYPES.length;
        final boolean on = ins != null && TYPES[i].equals(ins.format());
        panel(g, x + 2, rowsY - 63, right - x - 4, 16, on ? selection : surface, on ? accent : grid);
        text(g, formatButtonLabel(TYPES[i]), x, rowsY - 55, right - x, 9, on ? accent : muted, on);
      }
    }
    // Control table toolbar.
    final int py = pageY(attrs);
    panel(g, tx, py - 9, tw, 18, header, grid);
    text(g, "<", tx, py, 18, 11, accent, true);
    text(g, ">", tx + tw - 18, py, 18, 11, accent, true);
    final boolean editEnabled = attrs.getValue(EDIT_ENABLED);
    final int editX = editToggleX(attrs);
    panel(g, editX, py - 8, 46, 16,
        editEnabled ? selection : surface, editEnabled ? accent : grid);
    text(g, editEnabled ? "修改" : "锁定",
        editX + (editEnabled ? 1 : 12), py, 30, 8,
        editEnabled ? accent : muted, true);
    g.setColor(Color.WHITE);
    g.fillOval(editX + (editEnabled ? 35 : 3), py - 4, 8, 8);
    final String range = hex(first, bits) + "-" + hex(first + count - 1, bits);
    text(g, (isa ? category(first / PAGE_ROWS) : "Control Table") + "  " + range
        + (attrs.getValue(DISPLAY_PAGE) < 0 ? "  AUTO" : "  PREVIEW"),
        tx + 18, py, tw - 36 - 52, 9, fg, true);
    // OP / NAME / TYPE / OPERATION occupy the prefix; output columns follow in pin order.
    final int opX = tx, typeX = tx + OP_COL, semX = typeX + TYPE_COL, cx0 = controlX();
    g.setColor(header);
    g.fillRect(tx, rowsY - 17, tw, 17);
    text(g, "OP / NAME", opX, rowsY - 9, OP_COL, 8, fg, true);
    text(g, "TYPE", typeX, rowsY - 9, TYPE_COL, 8, fg, true);
    text(g, "操作说明", semX, rowsY - 9, SEM_COL, 9, fg, true);
    for (int slot = 0; slot < order.size(); slot++) {
      final var c = cols.get(order.get(slot));
      text(g, columnDisplayName(c) + (attrs.getValue(SHOW_WIDTH) ? ":" + c.bits() : ""),
          cx0 + slot * CELL, rowsY - 9, CELL, 9, fg, true);
    }
    for (int i = 0; i < count; i++) {
      final int op = first + i, y = rowsY + i * UI_ROW;
      final boolean on = active == op && attrs.getValue(HIGHLIGHT);
      final boolean selectedPreview = isa && preview == op && active != op;
      g.setColor(on ? selection : selectedPreview ? header : (i % 2 == 0 ? surface : base));
      g.fillRect(tx, y, tw, UI_ROW);
      g.setColor(grid);
      g.drawLine(tx, y, tx + tw, y);
      final var inst = isa ? ISA.get(op) : null;
      final var custom = op < names.length ? names[op].trim() : "";
      final String name = !custom.isEmpty() ? custom : inst == null ? "" : inst.name()
          + (canMarkImplemented(op) ? "" : "*");
      final boolean rowLocked = isa && isRowLocked(attrs, op);
      final var rowColor = rowLocked ? muted : on ? accent : fg;
      if (isa) {
        final boolean markerAvailable = isa && canMarkImplemented(op);
        alignedOpcodeName(g, hex(op, bits), name, opX, y + UI_ROW / 2,
            OP_COL, 8, rowColor, on, markerAvailable, rowLocked);
      } else {
        text(g, hex(op, bits) + " " + name, opX, y + UI_ROW / 2, OP_COL, 8, rowColor, on);
      }
      text(g, inst == null ? "-" : inst.format(), typeX, y + UI_ROW / 2, TYPE_COL, 8, rowColor, false);
      g.setFont(new Font("Monospaced", Font.PLAIN, 8));
      g.setColor(rowColor);
      centered(g, isa ? semantics(op) : "", semX + SEM_COL / 2, y + UI_ROW / 2, SEM_COL - 4);
      for (int slot = 0; slot < order.size(); slot++) {
        final int col = order.get(slot);
        final var field = cols.get(col);
        g.setColor(field.direct() ? muted : rowColor);
        centered(g, field.direct() ? "—" : hex(cell(attrs, op, col), field.bits()),
            cx0 + slot * CELL + CELL / 2, y + UI_ROW / 2, CELL - 4);
      }
      g.setColor(rowColor);
    }
    g.setColor(grid);
    for (int x : new int[] {tx, typeX, semX, cx0}) g.drawLine(x, rowsY - 17, x, footerY);
    for (int i = 1; i <= order.size(); i++) {
      final int x = cx0 + i * CELL;
      g.drawLine(x, rowsY - 17, x, footerY);
    }
    g.drawRect(tx, rowsY - 17, tw, footerY - rowsY + 17);
    // Debug panel: a switch enables a real decoder-input override.
    panel(g, dx, top + 35, dw, footerY - top - 38, surface, border);
    panel(g, dx + 4, top + 39, dw - 8, 25, header, grid);
    paintBugIcon(g, dx + 9, top + 48, accent);
    leftText(g, "调试 / Debug", dx + 34, top + 55, 12, fg, true);
    final int toggleX = debugToggleX(attrs), toggleY = debugToggleY(attrs);
    if (g instanceof java.awt.Graphics2D g2) {
      g2.setPaint(debugOn
          ? new java.awt.GradientPaint(toggleX, toggleY, new Color(0x168cff),
              toggleX, toggleY + 18, new Color(0x0751bd))
          : new java.awt.GradientPaint(toggleX, toggleY, new Color(0x45546a),
              toggleX, toggleY + 18, new Color(0x26364c)));
    } else {
      g.setColor(debugOn ? new Color(0x0878e8) : new Color(0x35465d));
    }
    g.fillRoundRect(toggleX, toggleY, 43, 18, 18, 18);
    g.setColor(debugOn ? new Color(0x83caff) : grid);
    g.drawRoundRect(toggleX, toggleY, 43, 18, 18, 18);
    g.setColor(Color.WHITE);
    g.fillOval(debugOn ? toggleX + 25 : toggleX + 3, toggleY + 2, 14, 14);
    leftText(g, label("Instruction input", "指令输入").toString()
        + " (" + fw + " " + label("bit", "位").toString() + ")",
        dx + 9, top + 79, 9, muted, true);
    final int inputX = debugInputX(attrs), inputY = debugInputY(attrs);
    final int inputW = debugInputW(attrs);
    panel(g, inputX, inputY, inputW, 27, base, debugOn ? accent : grid);
    leftText(g, live ? displayInstruction(ctrl, fw) : "-",
        inputX + 9, inputY + 18, 12, debugOn ? accent : muted, true);
    panel(g, width(attrs) - PAD - 49, inputY, 42, 27, header, grid);
    text(g, "⇄", width(attrs) - PAD - 49, inputY + 14, 42, 15, accent, true);
    text(g, label("Decoded instruction", "当前译码").toString(), dx + 7, top + 124,
        dw - 14, 8, muted, false);
    text(g, active < 0 ? "OP: ?" : "OP: " + hex(active, bits)
        + (isa && liveIns != null ? " " + liveIns.name() : ""), dx + 7, top + 137, dw - 14, 9, fg, true);
    text(g, isa && liveIns != null ? "TYPE: " + liveIns.format() : "TYPE: -",
        dx + 7, top + 149, dw - 14, 8, muted, false);
    final String[] buttons = {label("Decode details", "译码详情").toString(),
        label("Run clock", "运行时钟").toString(), label("Pause clock", "暂停时钟").toString(),
        label("Tick once", "单次时钟跳变").toString()};
    for (int i = 0; i < buttons.length; i++) {
      final int y = debugButtonY(attrs, i);
      if (y + 15 >= footerY) break;
      panel(g, dx + 7, y, dw - 14, 15, i == 0 ? selection : header, grid);
      text(g, buttons[i], dx + 7, y + 7, dw - 14, 9, fg, true);
    }
    if (debugButtonY(attrs, 3) + 36 < footerY) {
      text(g, debugOn ? label("Override drives outputs", "覆盖模式直接驱动输出").toString()
          : label("Live CPU input", "使用 CPU 实时输入").toString(),
          dx + 5, debugButtonY(attrs, 3) + 27, dw - 10, 8, muted, false);
    }
    // Output cards align to their physical pins. CPU V1 deliberately keeps the original
    // two control pins and four raw-field pins in slots 0..5; new controls follow them.
    final int n = order.size(), nCtrl = controls.size();
    if (isCpuV1Interface(attrs)) {
      final int rawCount = (int) order.stream()
          .filter(i -> isRawInstructionField(cols.get(i))).count();
      final int coreW = 2 * CELL, rawW = rawCount * CELL;
      final int extraW = (n - 2 - rawCount) * CELL;
      panel(g, 0, footerY + 4, coreW, 35, surface, grid);
      text(g, label("Core control", "核心控制输出").toString(),
          0, footerY + 11, coreW, 9, fg, true);
      panel(g, coreW, footerY + 4, rawW, 35, surface, grid);
      text(g, label("Instruction field outputs", "指令字段输出").toString(),
          coreW, footerY + 11, rawW, 9, accent, true);
      panel(g, coreW + rawW, footerY + 4, extraW, 35, surface, grid);
      text(g, label("Extended control", "扩展控制信号").toString(),
          coreW + rawW, footerY + 11, extraW, 9, fg, true);
    } else {
      final int controlW = nCtrl * CELL;
      final int fieldsW = (n - nCtrl) * CELL;
      if (nCtrl > 0) {
        panel(g, 0, footerY + 4, controlW, 35, surface, grid);
        text(g, label("Control outputs", "控制信号输出").toString(),
            0, footerY + 11, controlW, 9, fg, true);
      }
      if (n > nCtrl) {
        panel(g, controlW, footerY + 4, fieldsW, 35, surface, grid);
        text(g, label("Instruction fields", "指令字段输出").toString(),
            controlW, footerY + 11, fieldsW, 9, accent, true);
      }
    }
    for (int slot = 0; slot < n; slot++) {
      final int col = order.get(slot);
      final var f = cols.get(col);
      final int cellX = slot * CELL;
      final int cx = outputCenterX(slot);
      final boolean used = !f.direct() || !isa || active < 0 || fieldActive(active, f);
      final String outputLabel = isRawInstructionField(f)
          ? columnDisplayName(f) : columnDisplayName(f) + ":" + f.bits();
      if (isRawInstructionField(f)) {
        g.setFont(rawLabelFont);
        g.setColor(used ? fg : muted);
        GraphicsUtil.drawVisualCenteredText(g, outputLabel, cx, footerY + 23);
      } else {
        text(g, outputLabel, cellX, footerY + 23, CELL, 8, used ? fg : muted, false);
      }
      final var out = live ? output(attrs, ctrl, col) : Value.createUnknown(BitWidth.create(f.bits()));
      g.setFont(new Font("Monospaced", Font.PLAIN, 9));
      g.setColor(used ? accent : muted);
      centered(g, displayValue(out, f.bits()), cx, footerY + 33, CELL - 4);
      g.setColor(grid);
      // The display center and the physical pin share exactly the same x-coordinate.
      g.drawLine(cx, footerY + 39, cx, end);
    }
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    final var g = painter.getGraphics().create();
    try {
      final var loc = painter.getLocation();
      g.translate(loc.getX(), loc.getY());
      final var attrs = painter.getAttributeSet();
      final boolean debug = attrs.getValue(DEBUG_ENABLED);
      final boolean live = painter.getShowState() || debug;
      final var ctrl = debug ? effectiveInput(attrs, painter.getPortValue(0))
          : live ? painter.getPortValue(0) : Value.UNKNOWN;
      paintBody(g, attrs, ctrl, live,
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
      final int leftEdge = left(attrs), rightEdge = width(attrs);
      g.drawRect(leftEdge, top, rightEdge - leftEdge, bottom(attrs) - top);
      GraphicsUtil.drawCenteredText(g, "Control Table", (leftEdge + rightEdge) / 2, 0);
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

  /** Click once to select a cell, click it again to increment; type hex to replace it. */
  public static final class Poker extends InstancePoker {
    private int row = -1;
    private int col = -1;
    private int lastClickRow = -1;
    private int lastClickCol = -1;
    private boolean fresh = true;
    private int pageAction = 0;
    private boolean previewAction = false;
    private boolean editTogglePressed = false;
    private int implementedToggleRow = -1;
    private int debugAction = -1;
    private int typeAction = -1;
    private int debugHeader = 0;
    private boolean instructionEditing = false;
    private boolean instructionFresh = true;
    private FormatField fieldAction;
    private FormatField editingField;
    private boolean fieldEditing = false;
    private boolean fieldFresh = true;

    private boolean valid(AttributeSet attrs) {
      return row >= 0 && row < rows(attrs) && col >= 0 && col < columns(attrs).size()
          && !columns(attrs).get(col).direct();
    }

    private static int activeRow(InstanceState state) {
      final var attrs = state.getAttributeSet();
      return selected(attrs, effectiveInput(attrs, state.getPortValue(0)));
    }

    private boolean visible(InstanceState state) {
      final var attrs = state.getAttributeSet();
      final int first = firstVisibleRow(attrs, activeRow(state));
      return valid(attrs) && row >= first && row < first + visibleRows(attrs);
    }

    // Header arrows pin the previous/next page. Clicking the range restores AUTO.
    private static int headerAction(AttributeSet attrs, int x, int y) {
      if (editToggleAt(attrs, x, y)) return 0;
      if (pageCount(attrs) <= 1 || y < pageY(attrs) - 9 || y >= pageY(attrs) + 9
          || x < tableX() || x >= tableEnd(attrs)) return 0;
      if (x < tableX() + 18) return -1;
      if (x >= tableEnd(attrs) - 18) return 1;
      return 2;
    }

    private static void changePage(InstanceState state, int action) {
      final var attrs = state.getAttributeSet();
      final int count = pageCount(attrs);
      final int current = displayPage(attrs, activeRow(state));
      final int next = action == 2 ? -1 : Math.floorMod(current + action, count);
      if (attrs.getValue(DISPLAY_PAGE) == next
          && attrs.getValue(PREVIEW_OPCODE) == -1) return;
      final var proj = state.getProject();
      if (proj == null || !(state instanceof InstanceStateImpl impl)) return;
      final var mutation = new CircuitMutation(impl.getCircuitState().getCircuit());
      mutation.set(state.getInstance().getComponent(), DISPLAY_PAGE, next);
      mutation.set(state.getInstance().getComponent(), PREVIEW_OPCODE, -1);
      proj.doAction(mutation.toAction(label("Change control table page", "切换控制字表页")));
      state.fireInvalidated();
      proj.repaintCanvas();
    }

    private static void selectPreview(InstanceState state, int row) {
      final var proj = state.getProject();
      if (proj == null || !(state instanceof InstanceStateImpl impl)) return;
      final var mutation = new CircuitMutation(impl.getCircuitState().getCircuit());
      final var comp = state.getInstance().getComponent();
      mutation.set(comp, DISPLAY_PAGE, row / PAGE_ROWS);
      mutation.set(comp, PREVIEW_OPCODE, row);
      proj.doAction(mutation.toAction(label("Preview instruction", "预览指令格式")));
      state.fireInvalidated();
      proj.repaintCanvas();
    }

    private boolean select(InstanceState state, MouseEvent e) {
      final var loc = state.getInstance().getLocation();
      final int x = e.getX() - loc.getX();
      final int y = e.getY() - loc.getY();
      final var attrs = state.getAttributeSet();
      final var order = displayOrder(attrs);
      debugHeader = debugHeaderAction(attrs, x, y);
      editTogglePressed = editToggleAt(attrs, x, y);
      debugAction = debugAction(attrs, x, y);
      typeAction = typeAt(attrs, x, y);
      pageAction = headerAction(attrs, x, y);
      row = uiRowAt(attrs, activeRow(state), y);
      implementedToggleRow = row >= 0 && implementedMarkerAt(attrs, row, x) ? row : -1;
      previewAction = isaView(attrs) && row >= 0 && x >= tableX() && x < controlX()
          && implementedToggleRow < 0;
      fieldAction = formatFieldAt(attrs, activeRow(state), x, y);
      final int slot = x < controlX() ? -1 : (x - controlX()) / CELL;
      col = slot < 0 || slot >= order.size() ? -1 : order.get(slot);
      if (!valid(attrs) || !attrs.getValue(EDIT_ENABLED) || isRowLocked(attrs, row)) {
        lastClickRow = -1;
        lastClickCol = -1;
      }
      fresh = true;
      if (debugHeader != 2) instructionEditing = false;
      if (fieldAction == null) {
        fieldEditing = false;
        editingField = null;
      }
      return debugHeader != 0 || editTogglePressed || implementedToggleRow >= 0
          || fieldAction != null || typeAction >= 0 || debugAction >= 0
          || pageAction != 0 || previewAction || valid(attrs);
    }

    @Override
    public boolean init(InstanceState state, MouseEvent e) {
      return select(state, e);
    }

    @Override
    public void stopEditing(InstanceState state) {
      lastClickRow = -1;
      lastClickCol = -1;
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
      if (implementedToggleRow >= 0) {
        final int opcode = implementedToggleRow;
        implementedToggleRow = -1;
        if (uiRowAt(attrs, activeRow(state), y) == opcode
            && implementedMarkerAt(attrs, opcode, x)) {
          toggleImplemented(state, opcode);
        }
        e.getComponent().requestFocusInWindow();
        return;
      }
      if (editTogglePressed) {
        editTogglePressed = false;
        if (editToggleAt(attrs, x, y)) {
          setEditEnabled(state, !attrs.getValue(EDIT_ENABLED));
        }
        e.getComponent().requestFocusInWindow();
        return;
      }
      if (debugHeader != 0) {
        final int action = debugHeader;
        debugHeader = 0;
        if (debugHeaderAction(attrs, x, y) == action) {
          if (action == 1) {
            final boolean enable = !attrs.getValue(DEBUG_ENABLED);
            final var live = state.getPortValue(0);
            final long current = live.isFullyDefined() ? live.toLongValue() : attrs.getValue(DEBUG_WORD);
            setDebugOverride(state, enable, current);
            instructionEditing = enable;
            instructionFresh = true;
          } else if (action == 2) {
            if (!attrs.getValue(DEBUG_ENABLED)) {
              final var live = state.getPortValue(0);
              final long current = live.isFullyDefined() ? live.toLongValue() : attrs.getValue(DEBUG_WORD);
              setDebugOverride(state, true, current);
            }
            instructionEditing = true;
            instructionFresh = true;
          } else if (action == 3) {
            final var live = state.getPortValue(0);
            if (live.isFullyDefined()) setDebugOverride(state, true, live.toLongValue());
            else if (!attrs.getValue(DEBUG_ENABLED)) setDebugOverride(state, true, attrs.getValue(DEBUG_WORD));
            instructionEditing = true;
            instructionFresh = true;
          }
        }
        fieldEditing = false;
        editingField = null;
        e.getComponent().requestFocusInWindow();
        return;
      }
      if (fieldAction != null) {
        final var action = fieldAction;
        fieldAction = null;
        if (action.equals(formatFieldAt(attrs, activeRow(state), x, y))) {
          editingField = action;
          fieldEditing = true;
          fieldFresh = true;
          instructionEditing = false;
          state.fireInvalidated();
          final var project = state.getProject();
          if (project != null) project.repaintCanvas();
        }
        e.getComponent().requestFocusInWindow();
        return;
      }
      if (typeAction >= 0) {
        final int action = typeAction;
        typeAction = -1;
        if (typeAt(attrs, x, y) == action) {
          final int op = firstOpcodeOfType(TYPES[action]);
          if (op >= 0) {
            if (attrs.getValue(DEBUG_ENABLED)) selectDebugOpcode(state, op);
            else selectPreview(state, op);
          }
        }
        return;
      }
      if (debugAction >= 0) {
        final int action = debugAction;
        debugAction = -1;
        if (debugAction(attrs, x, y) == action) doDebug(state, action);
        return;
      }
      if (pageAction != 0) {
        final int action = pageAction;
        pageAction = 0;
        if (headerAction(attrs, x, y) == action) changePage(state, action);
        return;
      }
      if (previewAction) {
        previewAction = false;
        if (x >= tableX() && x < controlX()
            && uiRowAt(attrs, activeRow(state), y) == row) {
          if (attrs.getValue(DEBUG_ENABLED)) selectDebugOpcode(state, row);
          else selectPreview(state, row);
        }
        return;
      }
      if (!attrs.getValue(EDIT_ENABLED) || !visible(state) || isRowLocked(attrs, row)) {
        lastClickRow = -1;
        lastClickCol = -1;
        return;
      }
      final var order = displayOrder(attrs);
      final int slot = x < controlX() ? -1 : (x - controlX()) / CELL;
      if (slot >= 0 && slot < order.size()
          && order.get(slot) == col && uiRowAt(attrs, activeRow(state), y) == row) {
        if (shouldIncrementOnClick(lastClickRow, lastClickCol, row, col)) {
          final int bits = columns(attrs).get(col).bits();
          set(state, incrementCellValue(cell(attrs, row, col), bits));
        } else {
          // First click only selects the cell. Keep the highlight visible without
          // changing the control word; the next click on this same cell increments it.
          lastClickRow = row;
          lastClickCol = col;
          state.fireInvalidated();
          final var project = state.getProject();
          if (project != null) project.repaintCanvas();
        }
        fresh = true;
        e.getComponent().requestFocusInWindow();
      } else {
        lastClickRow = -1;
        lastClickCol = -1;
      }
    }

    private static boolean implementedMarkerAt(AttributeSet attrs, int opcode, int x) {
      if (!isaView(attrs) || !canMarkImplemented(opcode)) return false;
      final int markerX = tableX() + OP_COL - 9;
      return x >= markerX - 3 && x < markerX + 9;
    }

    private static void toggleImplemented(InstanceState state, int opcode) {
      final var project = state.getProject();
      if (project == null || !(state instanceof InstanceStateImpl impl)) return;
      final var attrs = state.getAttributeSet();
      final String oldValue = attrs.getValue(IMPLEMENTED_OPCODES);
      final String nextValue = toggleImplementedOpcode(oldValue, opcode);
      if (oldValue.equals(nextValue)) return;
      final var mutation = new CircuitMutation(impl.getCircuitState().getCircuit());
      mutation.set(state.getInstance().getComponent(), IMPLEMENTED_OPCODES, nextValue);
      project.doAction(mutation.toAction(label(
          "Toggle implemented instruction", "切换指令实现状态")));
      state.fireInvalidated();
      project.repaintCanvas();
    }

    private static int debugAction(AttributeSet attrs, int x, int y) {
      if (x < debugX(attrs) + 7 || x >= width(attrs) - PAD - 7) return -1;
      for (int i = 0; i < 4; i++) {
        final int by = debugButtonY(attrs, i);
        if (by + 15 < bottom(attrs) - OUTPUT_H && y >= by && y < by + 15) return i;
      }
      return -1;
    }

    private static void setEditEnabled(InstanceState state, boolean enabled) {
      final var project = state.getProject();
      if (project == null || !(state instanceof InstanceStateImpl impl)) return;
      final var attrs = state.getAttributeSet();
      if (attrs.getValue(EDIT_ENABLED) == enabled) return;
      final var mutation = new CircuitMutation(impl.getCircuitState().getCircuit());
      mutation.set(state.getInstance().getComponent(), EDIT_ENABLED, enabled);
      project.doAction(mutation.toAction(label(
          "Toggle control-table editing", "切换控制字表修改模式")));
      state.fireInvalidated();
      project.repaintCanvas();
    }

    private static void setDebugOverride(InstanceState state, boolean enabled, long word) {
      final var project = state.getProject();
      if (project == null || !(state instanceof InstanceStateImpl impl)) return;
      final var attrs = state.getAttributeSet();
      final int width = attrs.getValue(CTRL_WIDTH).getWidth();
      final var mutation = new CircuitMutation(impl.getCircuitState().getCircuit());
      final var comp = state.getInstance().getComponent();
      mutation.set(comp, DEBUG_ENABLED, enabled);
      mutation.set(comp, DEBUG_WORD, word & mask(width));
      if (enabled) {
        mutation.set(comp, DISPLAY_PAGE, -1);
        mutation.set(comp, PREVIEW_OPCODE, -1);
      }
      project.doAction(mutation.toAction(label("Toggle instruction debug", "切换指令调试模式")));
      project.getSimulator().nudge();
      state.fireInvalidated();
      project.repaintCanvas();
    }

    private static void setDebugWord(InstanceState state, long word) {
      final var project = state.getProject();
      if (project == null || !(state instanceof InstanceStateImpl impl)) return;
      final var attrs = state.getAttributeSet();
      final int width = attrs.getValue(CTRL_WIDTH).getWidth();
      final long value = word & mask(width);
      if (attrs.getValue(DEBUG_WORD) == value) return;
      final var mutation = new CircuitMutation(impl.getCircuitState().getCircuit());
      final var comp = state.getInstance().getComponent();
      mutation.set(comp, DEBUG_WORD, value);
      mutation.set(comp, DISPLAY_PAGE, -1);
      mutation.set(comp, PREVIEW_OPCODE, -1);
      project.doAction(mutation.toAction(label("Edit debug instruction", "编辑调试指令")));
      project.getSimulator().nudge();
      state.fireInvalidated();
      project.repaintCanvas();
    }

    /** Selecting a different instruction starts with clean operand/reserved bits. */
    private static void selectDebugOpcode(InstanceState state, int opcode) {
      final var attrs = state.getAttributeSet();
      final int opcodeWidth = attrs.getValue(OPCODE_WIDTH).getWidth();
      final int opcodeLsb = attrs.getValue(OPCODE_LSB);
      final long opcodeMask = mask(opcodeWidth) << opcodeLsb;
      final long selected = ((long) opcode & mask(opcodeWidth)) << opcodeLsb;
      final long current = attrs.getValue(DEBUG_WORD);
      if ((current & opcodeMask) == selected) return;
      setDebugWord(state, instructionForOpcode(opcode, opcodeWidth, opcodeLsb));
    }

    private static void setDebugField(InstanceState state, FormatField field, long value) {
      final long current = state.getAttributeSet().getValue(DEBUG_WORD);
      setDebugWord(state, replaceField(current, field.high(), field.low(), value));
    }

    private static void doDebug(InstanceState state, int action) {
      final var project = state.getProject();
      if (project == null) return;
      final var sim = project.getSimulator();
      if (action == 1) {
        sim.setAutoPropagation(true);
        sim.setAutoTicking(true);
      } else if (action == 2) {
        sim.setAutoTicking(false);
      } else if (action == 3) {
        sim.setAutoTicking(false);
        sim.setAutoPropagation(true);
        sim.tick(1);
      } else {
        final var attrs = state.getAttributeSet();
        final int width = attrs.getValue(CTRL_WIDTH).getWidth();
        final var value = effectiveInput(attrs, state.getPortValue(0));
        final int op = selected(attrs, value);
        final var result = new StringBuilder("IR = ").append(displayInstruction(value, width));
        if (isaView(attrs)) {
          final var ins = ISA.get(op);
          result.append("\\n").append(ins == null ? "UNDEFINED" : ins.name() + " / " + ins.format());
          result.append("\\n").append(semantics(op)).append("\\n");
          for (final var f : isaFields(op)) {
            final int n = f.high() - f.low() + 1;
            result.append("\\n").append(f.name()).append(" [").append(f.range()).append("] = ")
                .append(displayValue(slice(value, f.low(), n, width), n));
          }
        }
        result.append("\\n\\nControl outputs:");
        for (final int col : displayOrder(attrs)) {
          final var f = columns(attrs).get(col);
          result.append("\\n").append(f.name()).append(" = ")
              .append(displayValue(output(attrs, value, col), f.bits()));
          if (isaView(attrs) && f.direct() && !fieldActive(op, f)) result.append(" (unused)");
        }
        final var area = new javax.swing.JTextArea(result.toString(), 18, 36);
        area.setEditable(false);
        area.setFont(new Font("Monospaced", Font.PLAIN, 12));
        javax.swing.JOptionPane.showMessageDialog(project.getFrame(),
            new javax.swing.JScrollPane(area), "Decoder details", javax.swing.JOptionPane.INFORMATION_MESSAGE);
      }
      project.repaintCanvas();
    }

    private void set(InstanceState state, long value) {
      final var attrs = state.getAttributeSet();
      if (!attrs.getValue(EDIT_ENABLED) || !visible(state) || isRowLocked(attrs, row)) return;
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
      if (fieldEditing && editingField != null) {
        if (attrs.getValue(DEBUG_ENABLED)) {
          final int digit = Character.digit(e.getKeyChar(), 16);
          if (digit >= 0) {
            final int bits = editingField.high() - editingField.low() + 1;
            final long old = fieldFresh ? 0
                : (attrs.getValue(DEBUG_WORD) >>> editingField.low()) & mask(bits);
            setDebugField(state, editingField, (old << 4) | digit);
            fieldFresh = false;
            e.consume();
          }
        }
        return;
      }
      if (instructionEditing && attrs.getValue(DEBUG_ENABLED)) {
        final int digit = Character.digit(e.getKeyChar(), 16);
        if (digit >= 0) {
          final long old = instructionFresh ? 0 : attrs.getValue(DEBUG_WORD);
          setDebugWord(state, (old << 4) | digit);
          instructionFresh = false;
          e.consume();
        }
        return;
      }
      if (!attrs.getValue(EDIT_ENABLED) || !visible(state) || isRowLocked(attrs, row)) return;
      final int digit = Character.digit(e.getKeyChar(), 16);
      if (digit < 0) return;
      final long old = fresh ? 0 : cell(attrs, row, col);
      set(state, (old << 4) | digit);
      fresh = false;
      lastClickRow = -1;
      lastClickCol = -1;
    }

    @Override
    public void keyPressed(InstanceState state, KeyEvent e) {
      final var attrs = state.getAttributeSet();
      if (fieldEditing && editingField != null) {
        if (!attrs.getValue(DEBUG_ENABLED)) return;
        final int bits = editingField.high() - editingField.low() + 1;
        final long old = fieldFresh ? 0
            : (attrs.getValue(DEBUG_WORD) >>> editingField.low()) & mask(bits);
        switch (e.getKeyCode()) {
          case KeyEvent.VK_BACK_SPACE -> {
            setDebugField(state, editingField, old >>> 4);
            fieldFresh = false;
          }
          case KeyEvent.VK_DELETE -> {
            setDebugField(state, editingField, 0);
            fieldFresh = true;
          }
          case KeyEvent.VK_ENTER, KeyEvent.VK_ESCAPE -> {
            fieldEditing = false;
            editingField = null;
          }
          default -> { return; }
        }
        state.fireInvalidated();
        e.consume();
        return;
      }
      if (instructionEditing && attrs.getValue(DEBUG_ENABLED)) {
        switch (e.getKeyCode()) {
          case KeyEvent.VK_BACK_SPACE -> {
            setDebugWord(state, instructionFresh ? 0 : attrs.getValue(DEBUG_WORD) >>> 4);
            instructionFresh = false;
          }
          case KeyEvent.VK_DELETE -> {
            setDebugWord(state, 0);
            instructionFresh = true;
          }
          case KeyEvent.VK_ENTER, KeyEvent.VK_ESCAPE -> instructionEditing = false;
          default -> { return; }
        }
        state.fireInvalidated();
        e.consume();
        return;
      }
      if (!attrs.getValue(EDIT_ENABLED) || !visible(state) || isRowLocked(attrs, row)) return;
      lastClickRow = -1;
      lastClickCol = -1;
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
      final boolean debug = attrs.getValue(DEBUG_ENABLED);
      final int active = (painter.getShowState() || debug)
          ? selected(attrs, effectiveInput(attrs, painter.getPortValue(0))) : -1;
      final int first = firstVisibleRow(attrs, active);
      final boolean cellVisible = valid(attrs) && row >= first && row < first + visibleRows(attrs);
      if (!cellVisible && !fieldEditing) return;
      final var loc = painter.getLocation();
      final var g = painter.getGraphics().create();
      try {
        g.setColor(new Color(0x5296b8));
        GraphicsUtil.switchToWidth(g, 1);
        if (cellVisible) {
          final int slot = displayOrder(attrs).indexOf(col);
          g.drawRect(loc.getX() + controlX() + slot * CELL + 1,
              loc.getY() + uiRowsTop(attrs) + (row - first) * UI_ROW + 1, CELL - 2, UI_ROW - 2);
        }
        if (fieldEditing && editingField != null && debug && isaView(attrs)) {
          final int tx = tableX();
          final int tw = tableEnd(attrs) - tx;
          final int fw = attrs.getValue(CTRL_WIDTH).getWidth();
          for (final var field : isaFields(active)) {
            if (field.high() != editingField.high() || field.low() != editingField.low()) continue;
            final int left = tx + (fw - 1 - field.high()) * tw / fw;
            final int right = tx + (fw - field.low()) * tw / fw;
            g.drawRoundRect(loc.getX() + left + 1, loc.getY() + formatTop(attrs) + 48,
                Math.max(1, right - left - 2), 39, 4, 4);
            break;
          }
        }
      } finally {
        g.dispose();
      }
    }
  }
}
