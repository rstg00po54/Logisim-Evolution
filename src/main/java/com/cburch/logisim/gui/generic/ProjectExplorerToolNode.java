/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.generic;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitEvent;
import com.cburch.logisim.circuit.CircuitListener;
import com.cburch.logisim.circuit.SubcircuitFactory;
import com.cburch.logisim.tools.AddTool;
import com.cburch.logisim.tools.Tool;
import com.cburch.logisim.vhdl.base.HdlModel;
import com.cburch.logisim.vhdl.base.HdlModelListener;
import com.cburch.logisim.vhdl.base.VhdlContent;
import com.cburch.logisim.vhdl.base.VhdlEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.swing.SwingUtilities;

/**
 * Code taken from Cornell's version of Logisim: http://www.cs.cornell.edu/courses/cs3410/2015sp/
 */
public class ProjectExplorerToolNode extends ProjectExplorerModel.Node<Tool> implements CircuitListener, HdlModelListener {

  private static final long serialVersionUID = 1L;
  private Circuit circuit;
  private VhdlContent vhdl;
  private final Set<Circuit> ancestors;
  private final boolean reference;
  private int instanceCount;
  private boolean disposed;
  private boolean refreshQueued;

  public ProjectExplorerToolNode(ProjectExplorerModel model, Tool tool) {
    this(model, tool, Set.of(), false, 0);
  }

  private ProjectExplorerToolNode(ProjectExplorerModel model, Tool tool,
      Set<Circuit> ancestors, boolean reference, int count) {
    super(model, tool);
    this.ancestors = Set.copyOf(ancestors);
    this.reference = reference;
    this.instanceCount = count;
    if (tool instanceof AddTool) {
      final var factory = ((AddTool) tool).getFactory();

      if (factory instanceof SubcircuitFactory sub) {
        circuit = sub.getSubcircuit();
        circuit.addCircuitListener(this);
        refreshChildren(false);
      } else if (factory instanceof VhdlEntity vhdlEntity) {
        vhdl = vhdlEntity.getContent();
        vhdl.addHdlModelListener(this);
      }
    }
  }

  public boolean isReference() {
    return reference;
  }

  public int getInstanceCount() {
    return instanceCount;
  }

  static Map<Circuit, Integer> dependencies(Circuit circuit) {
    final var counts = new HashMap<Circuit, Integer>();
    for (final var component : circuit.getNonWires()) {
      if (component.getFactory() instanceof SubcircuitFactory sub) {
        counts.merge(sub.getSubcircuit(), 1, Integer::sum);
      }
    }
    return counts;
  }

  void scheduleRefresh() {
    if (disposed || refreshQueued || circuit == null) return;
    refreshQueued = true;
    SwingUtilities.invokeLater(() -> {
      refreshQueued = false;
      if (!disposed) refreshChildren(true);
    });
  }

  private void refreshChildren(boolean notify) {
    final var file = getModel().projectFile();
    if (disposed || circuit == null || file == null || !file.contains(circuit)
        || getModel().getView() == ProjectExplorer.View.LIBRARIES
        || ancestors.contains(circuit)) return;

    final var counts = dependencies(circuit);
    final var lineage = new HashSet<>(ancestors);
    lineage.add(circuit);
    final var desired = new ArrayList<ProjectExplorerToolNode>();
    final var existing = new HashMap<Tool, ProjectExplorerToolNode>();
    final var previous = new ArrayList<ProjectExplorerToolNode>();
    for (int i = 0; i < getChildCount(); i++) {
      final var node = (ProjectExplorerToolNode) getChildAt(i);
      existing.put(node.getValue(), node);
      previous.add(node);
    }
    boolean countChanged = false;
    for (final var tool : file.getTools()) {
      if (!(tool.getFactory() instanceof SubcircuitFactory sub)) continue;
      final var target = sub.getSubcircuit();
      final int count = counts.getOrDefault(target, 0);
      if (count == 0 || lineage.contains(target)) continue;
      var node = existing.remove(tool);
      if (node == null) {
        node = new ProjectExplorerToolNode(getModel(), tool, lineage, true, count);
      } else if (node.instanceCount != count) {
        node.instanceCount = count;
        countChanged = true;
      }
      desired.add(node);
    }
    if (!previous.equals(desired)) {
      for (final var node : existing.values()) node.decommission();
      removeAllChildren();
      for (final var node : desired) add(node);
      if (notify) {
        if (getModel().isFiltering()) getModel().fireStructureChanged();
        else getModel().nodeStructureChanged(this);
      }
    } else if (notify && countChanged) {
      for (final var node : desired) node.fireNodeChanged();
    }
  }

  @Override
  public void contentSet(HdlModel model) {
    // fireStructureChanged();
    fireNodeChanged();
  }

  @Override
  public void aboutToSave(HdlModel source) {}

  @Override
  public void displayChanged(HdlModel source) {
    fireNodeChanged();
  }

  @Override
  public void appearanceChanged(HdlModel source) {}

  @Override
  public void circuitChanged(CircuitEvent event) {
    final var act = event.getAction();
    if (act == CircuitEvent.ACTION_SET_NAME || act == CircuitEvent.ACTION_DISPLAY_CHANGE) {
      fireNodeChanged();
    } else if (act == CircuitEvent.ACTION_ADD || act == CircuitEvent.ACTION_REMOVE
        || act == CircuitEvent.ACTION_CLEAR || act == CircuitEvent.TRANSACTION_DONE) {
      scheduleRefresh();
    }
  }

  @Override
  ProjectExplorerToolNode create(Tool userObject) {
    return new ProjectExplorerToolNode(getModel(), userObject);
  }

  @Override
  void decommission() {
    disposed = true;
    for (int i = 0; i < getChildCount(); i++) {
      ((ProjectExplorerToolNode) getChildAt(i)).decommission();
    }
    if (circuit != null) {
      circuit.removeCircuitListener(this);
    }
    if (vhdl != null) {
      vhdl.removeHdlModelListener(this);
    }
  }
}
