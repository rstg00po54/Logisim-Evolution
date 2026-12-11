/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.appear;

import static com.cburch.logisim.gui.Strings.S;

import com.cburch.draw.actions.ModelAddAction;
import com.cburch.draw.actions.ModelRemoveAction;
import com.cburch.draw.model.CanvasObject;
import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.SubcircuitFactory;
import com.cburch.logisim.circuit.appear.AppearanceAnchor;
import com.cburch.logisim.circuit.appear.DynamicElement;
import com.cburch.logisim.circuit.appear.DynamicElementProvider;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.instance.InstanceComponent;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.std.wiring.PinTextShape;
import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.scijava.swing.checkboxtree.CheckBoxNodeData;

public class ShowStateDialog extends JDialog implements ActionListener {
  private static final long serialVersionUID = 1L;
  final JButton ok;
  final JButton cancel;
  RefTreeNode root;
  final CheckBoxTree tree;
  final AppearanceCanvas canvas;

  public ShowStateDialog(JFrame parent, AppearanceCanvas canvas) {
    super(parent, true);
    this.canvas = canvas;
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);

    final var circuit = canvas.getCircuit();
    setTitle(S.get("showStateDialogTitle", circuit.getName()));

    root = enumerate(circuit, null);
    if (root == null) {
      root = new RefTreeNode(S.get("showStateDialogEmptyNode", circuit.getName()));
    }
    tree = new CheckBoxTree(root);
    tree.setCheckingPaths(getPaths());
    final var infoPane = new JScrollPane(tree);

    ok = new JButton(S.get("showStateDialogOkButton"));
    cancel = new JButton(S.get("showStateDialogCancelButton"));
    ok.addActionListener(this);
    cancel.addActionListener(this);
    final var buttonPanel = new JPanel();
    buttonPanel.add(ok);
    buttonPanel.add(cancel);

    final var contents = this.getContentPane();
    contents.setLayout(new BorderLayout());
    contents.add(infoPane, BorderLayout.CENTER);
    contents.add(buttonPanel, BorderLayout.PAGE_END);
    this.pack();

    final var pref = contents.getPreferredSize();
    if (pref.width > 750 || pref.height > 550 || pref.width < 200 || pref.height < 150) {
      if (pref.width > 750) pref.width = 750;
      else if (pref.width < 200) pref.width = 200;
      if (pref.height > 550) pref.height = 550;
      else if (pref.height < 200) pref.height = 200;
      this.setSize(pref);
    }
  }

  private static void pickPlacement(List<CanvasObject> avoid, DynamicElement shape, Bounds bbox) {
    while (badPosition(avoid, shape)) {
      // move down
      shape.translate(0, 10);
      final var loc = shape.getLocation();
      if (loc.getX() < bbox.getX() + bbox.getWidth()
          && loc.getY() + shape.getBounds().getHeight() >= bbox.getY() + bbox.getHeight())
        // if we are below the bounding box, move right and up
        shape.translate(10, (bbox.getY() + 9) / 10 * 10 - loc.getY());
    }
  }

  private static boolean badPosition(List<CanvasObject> avoid, CanvasObject shape) {
    for (final var s : avoid) {
      if (shape.overlaps(s) || s.overlaps(shape)) return true;
    }
    return false;
  }

  private static DynamicElement.Path toComponentPath(TreePath p) {
    final var o = p.getPath();
    final var elt = new InstanceComponent[o.length - 1];
    for (var i = 1; i < o.length; i++) {
      final var r = ((RefTreeNode) o[i]).refData;
      elt[i - 1] = r.ic;
    }
    return new DynamicElement.Path(elt);
  }

  private static TreePath toTreePath(RefTreeNode root, DynamicElement.Path path) {
    final var objs = new Object[path.elt.length + 1];
    objs[0] = root;
    for (var i = 1; i < objs.length; i++) {
      objs[i] = findChild((RefTreeNode) objs[i - 1], path.elt[i - 1]);
      if (objs[i] == null) return null;
    }
    return new TreePath(objs);
  }

  private static RefTreeNode findChild(RefTreeNode node, InstanceComponent ic) {
    for (var i = 0; i < node.getChildCount(); i++) {
      final var child = (RefTreeNode) node.getChildAt(i);
      final var r = child.refData;
      if (r.ic.getLocation().equals(ic.getLocation())
          && r.ic.getFactory().getName().equals(ic.getFactory().getName())) return child;
    }
    return null;
  }

  private TreePath[] getPaths() {
    final var root = (RefTreeNode) tree.getModel().getRoot();
    final var paths = new ArrayList<TreePath>();
    for (final var shape : canvas.getModel().getObjectsFromBottom()) {
      if (!(shape instanceof DynamicElement dynEl)) continue;
      final var path = toTreePath(root, dynEl.getPath());
      paths.add(path);
    }
    return paths.toArray(new TreePath[0]);
  }

  private void apply() {
    final var model = canvas.getModel();
    final var root = (RefTreeNode) tree.getModel().getRoot();

    var boundingBox = Bounds.EMPTY_BOUNDS;
    for (final var shape : model.getObjectsFromBottom()) {
      boundingBox = boundingBox.add(shape.getBounds());
    }
    var loc = Location.create(boundingBox.getX(), boundingBox.getY(), true);

    // TreePath[] roots = tree.getCheckingRoots();
    final var checked = tree.getCheckingPaths();
    final var toAdd = new ArrayList<>(Arrays.asList(checked));

    // Remove existing dynamic objects that are no longer checked.
    final var toRemove = new ArrayList<CanvasObject>();
    for (final var shape : model.getObjectsFromBottom()) {
      if (!(shape instanceof DynamicElement dynEl)) continue;
      final var path = toTreePath(root, dynEl.getPath());
      if (path != null && tree.isPathChecked(path)) {
        toAdd.remove(path); // already present, don't need to add it again
      } else {
        toRemove.add(shape); // no longer checked, or invalid
      }
    }

    var dirty = true;
    if (toRemove.size() > 0) {
      canvas.doAction(new ModelRemoveAction(model, toRemove));
      dirty = true;
    }

    // sort the remaining shapes
    toAdd.sort(new CompareByLocations());

    final var avoid = new ArrayList<>(model.getObjectsFromBottom());
    for (var i = avoid.size() - 1; i >= 0; i--) {
      if (avoid.get(i) instanceof AppearanceAnchor) avoid.remove(i);
    }
    final var newShapes = new ArrayList<CanvasObject>();

    for (final var path : toAdd) {
      final var node = (RefTreeNode) path.getLastPathComponent();
      final var ref = node.refData;
      if (ref instanceof CircuitRef) continue;
      final var factory = ref.ic.getFactory();
      if (factory instanceof DynamicElementProvider) {
        final var x = loc.getX();
        final var y = loc.getY();
        final var p = toComponentPath(path);
        final var shape = ((DynamicElementProvider) factory).createDynamicElement(x, y, p);
        if (shape instanceof PinTextShape text) {
          final var anchor = text.getTextAnchor();
          text.translate(canvas.snapX(anchor.getX()) - anchor.getX(),
              canvas.snapY(anchor.getY()) - anchor.getY());
        }
        pickPlacement(avoid, shape, boundingBox);
        loc = shape.getLocation();
        avoid.add(shape);
        newShapes.add(shape);
      }
    }
    if (newShapes.size() > 0) {
      canvas.doAction(new ModelAddAction(model, newShapes));
      dirty = true;
    }
    if (dirty) canvas.repaint();
  }

  @Override
  public void actionPerformed(ActionEvent e) {
    Object src = e.getSource();
    if (src == ok) {
      apply();
    }
    this.dispose();
  }

  private RefTreeNode enumerate(Circuit circuit, InstanceComponent ic) {
    return enumerate(circuit, ic, 0, 0);
  }

  private RefTreeNode enumerate(Circuit circuit, InstanceComponent ic, int index, int total) {
    final var root = new RefTreeNode(new CircuitRef(circuit, ic, index, total));
    final var components = new ArrayList<>(circuit.getNonWires());
    components.sort(Comparator
        .comparingInt((com.cburch.logisim.comp.Component c) -> c.getLocation().getY())
        .thenComparingInt(c -> c.getLocation().getX())
        .thenComparing(c -> c.getFactory().getName()));
    final var totals = new HashMap<Circuit, Integer>();
    final var seen = new HashMap<Circuit, Integer>();
    for (final var c : components) {
      if (c instanceof InstanceComponent child
          && child.getFactory() instanceof SubcircuitFactory sub) {
        totals.merge(sub.getSubcircuit(), 1, Integer::sum);
      }
    }
    for (final var c : components) {
      if (c instanceof InstanceComponent child) {
        final var factory = child.getFactory();
        if (factory instanceof DynamicElementProvider) {
          root.add(new RefTreeNode(new Ref(child)));
        } else if (factory instanceof SubcircuitFactory sub) {
          final var target = sub.getSubcircuit();
          final int ordinal = seen.merge(target, 1, Integer::sum);
          final var node = enumerate(target, child, ordinal, totals.get(target));
          if (node != null) root.add(node);
        }
      }
    }
    return (root.getChildCount() == 0) ? null : root;
  }

  private static class CompareByLocations implements Comparator<TreePath> {
    @Override
    public int compare(TreePath a, TreePath b) {
      final var aa = a.getPath();
      final var bb = b.getPath();
      for (var i = 1; i < aa.length && i < bb.length; i++) {
        final var refA = ((RefTreeNode) aa[i]).refData;
        final var refB = ((RefTreeNode) bb[i]).refData;
        final var locA = refA.ic.getLocation();
        final var locB = refB.ic.getLocation();
        int diff = locA.compareTo(locB);
        if (diff != 0) return diff;
      }
      return 0;
    }
  }

  private static class Ref {
    final InstanceComponent ic;

    Ref(InstanceComponent ic) {
      this.ic = ic;
    }

    @Override
    public String toString() {
      final var s = ic.getInstance().getAttributeValue(StdAttr.LABEL);
      final var loc = ic.getInstance().getLocation();
      var str = "";

      if (s != null && s.length() > 0) str += "\"" + s + "\" ";  // mind trailing space!
      str += String.format("%s @ (%d, %d)", ic.getFactory(), loc.getX(), loc.getY());

      return str;
    }
  }

  private static class CircuitRef extends Ref {
    final Circuit circuit;
    final int index;
    final int total;

    CircuitRef(Circuit c, InstanceComponent ic, int index, int total) {
      super(ic);
      this.circuit = c;
      this.index = index;
      this.total = total;
    }

    @Override
    public String toString() {
      if (ic == null) return S.get("showStateDialogNodeTitle", circuit.getName());
      final var label = ic.getAttributeSet().getValue(StdAttr.LABEL);
      final var loc = ic.getLocation();
      final var title = circuit.getName() + (total > 1 ? " #" + index : "");
      return (label == null || label.isBlank() ? title : label + " (" + title + ")")
          + " @ (" + loc.getX() + ", " + loc.getY() + ")";
    }
  }

  private static class RefTreeNode extends DefaultMutableTreeNode {
    final Ref refData;

    RefTreeNode(Object data) {
      super(new CheckBoxNodeData(data.toString(), false));
      refData = (data instanceof Ref ref) ? ref : null;
    }
  }
}
