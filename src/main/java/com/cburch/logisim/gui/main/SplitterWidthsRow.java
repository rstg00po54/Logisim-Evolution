/*
 * Logisim-evolution - digital logic design tool and simulator
 * This is free software released under GNU GPLv3 license
 */
package com.cburch.logisim.gui.main;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitMutation;
import com.cburch.logisim.circuit.Splitter;
import com.cburch.logisim.circuit.SplitterAttributes;
import com.cburch.logisim.gui.generic.AttrTableModelRow;
import com.cburch.logisim.gui.generic.AttrTableSetException;
import com.cburch.logisim.proj.Project;
import java.awt.Component;
import java.awt.Window;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import javax.swing.JTextField;

final class SplitterWidthsRow implements AttrTableModelRow {
  private final Project project;
  private final Circuit circuit;
  private final Splitter splitter;
  private final BooleanSupplier current;

  SplitterWidthsRow(Project project, Circuit circuit, Splitter splitter, BooleanSupplier current) {
    this.project = project;
    this.circuit = circuit;
    this.splitter = splitter;
    this.current = current;
  }

  @Override
  public String getLabel() {
    return "Branch widths";
  }

  @Override
  public String getValue() {
    final var attrs = (SplitterAttributes) splitter.getAttributeSet();
    final var widths = new int[attrs.getValue(SplitterAttributes.ATTR_FANOUT)];
    for (final byte end : splitter.getEndpoints()) {
      if (end > 0) widths[end - 1]++;
    }
    return Arrays.stream(widths).mapToObj(Integer::toString).collect(Collectors.joining(","));
  }

  @Override
  public Component getEditor(Window parent) {
    final var field = new JTextField(getValue());
    field.setToolTipText("Low-to-high contiguous widths, e.g. 8,4,4,16");
    field.setEnabled(isValueEditable());
    return field;
  }

  @Override
  public boolean isValueEditable() {
    return current.getAsBoolean() && circuit != null
        && project.getLogisimFile().contains(circuit) && circuit.contains(splitter);
  }

  @Override
  public boolean multiEditCompatible(AttrTableModelRow other) {
    return false;
  }

  @Override
  public void setValue(Window parent, Object value) throws AttrTableSetException {
    if (!isValueEditable() || value == null) return;
    final String input = value.toString().trim();
    if (input.equals(getValue())) return;
    try {
      final int[] widths = Arrays.stream(input.split(",", -1))
          .map(String::trim).mapToInt(Integer::parseInt).toArray();
      final var oldAttrs = (SplitterAttributes) splitter.getAttributeSet();
      final var nextAttrs = oldAttrs.withBranchWidths(widths);
      final var next = new Splitter(splitter.getLocation(), nextAttrs);
      final var mutation = new CircuitMutation(circuit);
      mutation.replace(splitter, next);
      project.doAction(mutation.toAction(com.cburch.logisim.util.StringUtil.constantGetter("Set splitter branch widths")));
      project.repaintCanvas();
    } catch (IllegalArgumentException e) {
      throw new AttrTableSetException("Invalid branch widths: " + e.getMessage());
    }
  }
}
