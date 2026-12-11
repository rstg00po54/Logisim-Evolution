package com.cburch.logisim.gui.generic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitMutation;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.file.Loader;
import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.proj.Project;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ProjectExplorerHierarchyTest {
  @Test
  void sharedDefinitionsAppearUnderTheirParentsAndRefreshOnRemoval() throws Exception {
    final var file = LogisimFile.createNew(new Loader(null), null);
    try {
      final var cpu = file.getMainCircuit();
      final var regs = new Circuit("Regs", file, null);
      final var leaf = new Circuit("Reg32", file, null);
      file.addCircuit(regs);
      file.addCircuit(leaf);
      final var factory = regs.getSubcircuitFactory();
      final var first = factory.createComponent(Location.create(100, 100, true),
          factory.createAttributeSet());
      final var second = factory.createComponent(Location.create(200, 100, true),
          factory.createAttributeSet());
      final var cpuEdit = new CircuitMutation(cpu);
      cpuEdit.add(first);
      cpuEdit.add(second);
      cpuEdit.execute();
      final var leafFactory = leaf.getSubcircuitFactory();
      final var regsEdit = new CircuitMutation(regs);
      regsEdit.add(leafFactory.createComponent(Location.create(100, 100, true),
          leafFactory.createAttributeSet()));
      regsEdit.execute();
      final var project = new Project(file);
      final var explorer = new ProjectExplorer(project, false, ProjectExplorer.View.CIRCUITS);
      final var root = (ProjectExplorerLibraryNode) explorer.getModel().getRoot();
      final var cpuNode = (ProjectExplorerToolNode) root.getChildAt(0);
      final var regsNode = (ProjectExplorerToolNode) cpuNode.getChildAt(0);
      assertTrue(regsNode.isReference());
      assertEquals(2, regsNode.getInstanceCount());
      assertEquals(1, regsNode.getChildCount());
      assertSame(file.getTools().get(1), regsNode.getValue());
      assertEquals(3, root.getChildCount());
      final var remove = new CircuitMutation(cpu);
      remove.remove(first);
      remove.execute();
      SwingUtilities.invokeAndWait(() -> {});
      assertSame(regsNode, cpuNode.getChildAt(0));
      assertEquals(1, regsNode.getInstanceCount());
      final var removeLast = new CircuitMutation(cpu);
      removeLast.remove(second);
      removeLast.execute();
      SwingUtilities.invokeAndWait(() -> {});
      assertEquals(0, cpuNode.getChildCount());
    } finally {
      file.stopAutosaveThread(false);
    }
  }
}
