/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.main;

import com.cburch.logisim.circuit.CircuitEvent;
import com.cburch.logisim.circuit.CircuitListener;
import com.cburch.logisim.circuit.Wire;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.comp.ComponentDrawContext;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.proj.Action;
import com.cburch.logisim.proj.Project;
import com.cburch.logisim.proj.ProjectEvent;
import com.cburch.logisim.proj.ProjectListener;
import com.cburch.logisim.tools.CustomHandles;
import com.cburch.logisim.util.GraphicsUtil;

import java.awt.Color;
import java.awt.Graphics;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Selection extends SelectionBase {

  static final Logger logger = LoggerFactory.getLogger(Selection.class);
  private final MyListener myListener;
  private final boolean isVisible = true;
  private final SelectionAttributes attrs;

  public Selection(Project proj, Canvas canvas) {
    super(proj);

    myListener = new MyListener();
    attrs = new SelectionAttributes(canvas, this);
    proj.addProjectListener(myListener);
    proj.addCircuitListener(myListener);
  }

  public boolean contains(Component comp) {
    return unionSet.contains(comp);
  }

  //
  // graphics methods
  //
  public void draw(ComponentDrawContext context, Set<Component> hidden) {
    Graphics g = context.getGraphics();

    for (final var c : lifted) {
      if (!hidden.contains(c)) {
        final var loc = c.getLocation();
        final var gfxNew = g.create();
        context.setGraphics(gfxNew);
        c.getFactory().drawGhost(context, new Color(AppPreferences.COMPONENT_GHOST_COLOR.get()), loc.getX(), loc.getY(), c.getAttributeSet());
        gfxNew.dispose();
      }
    }

    for (Component comp : unionSet) {
      if (!suppressHandles.contains(comp) && !hidden.contains(comp)) {
        final var gfxNew = g.create();
        context.setGraphics(gfxNew);
        // Highlight unconnected terminals above the cached circuit layer.
        // Keep driven terminals in their original logic-state colors.
        if (!(comp instanceof Wire) && selected.contains(comp) && context.getShowState()
            && context.getCircuitState() != null) {
          gfxNew.setColor(Value.nilColor.brighter());
          for (final var end : comp.getEnds()) {
            final var pt = end.getLocation();
            if (Value.NIL.equals(context.getCircuitState().getValue(pt))) {
              GraphicsUtil.fillConnectionDot(gfxNew, pt.getX(), pt.getY(), 6.0, 8.0);
            }
          }
        }
        // Standard corner handles are intentionally hidden: selected components
        // are indicated by the shape-following halo painted by CanvasPainter.
        // Keep component-specific handles where a tool explicitly provides them.
        CustomHandles handler = (CustomHandles) comp.getFeature(CustomHandles.class);
        if (handler != null) {
          handler.drawHandles(context);
        }
        gfxNew.dispose();
      }
    }

    context.setGraphics(g);
  }

  public void drawGhostsShifted(ComponentDrawContext context, int dx, int dy) {
    if (shouldSnap()) {
      dx = Canvas.snapXToGrid(dx);
      dy = Canvas.snapYToGrid(dy);
    }
    final var g = context.getGraphics();
    for (final var comp : unionSet) {
      final var preview = g.create();
      try {
        context.setGraphics(preview);
        if (selected.contains(comp)) {
          // Paint the original instance at its prospective position. Keeping
          // its actual circuit coordinates preserves access to its current
          // state, labels, and ports without moving anything in the model.
          preview.translate(dx, dy);
          comp.draw(context);
        } else {
          // Newly pasted instances are not yet part of the circuit state.
          // Keep their safe factory preview, with explicit alignment points.
          final var loc = comp.getLocation();
          final var color = new Color(AppPreferences.COMPONENT_GHOST_COLOR.get());
          comp.getFactory().drawGhost(context, color, loc.getX() + dx,
              loc.getY() + dy, comp.getAttributeSet());
          preview.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
          for (final var end : comp.getEnds()) {
            final var pt = end.getLocation();
            preview.fillOval(pt.getX() + dx - 2, pt.getY() + dy - 2, 4, 4);
          }
        }
      } finally {
        context.setGraphics(g);
        preview.dispose();
      }
    }
  }

  @Override
  public boolean equals(Object other) {
    return (other instanceof Selection otherSelection)
           ? this.selected.equals(otherSelection.selected) && this.lifted.equals(otherSelection.lifted)
           : false;
  }

  public Collection<Component> getAnchoredComponents() {
    return selected;
  }

  public AttributeSet getAttributeSet() {
    return attrs;
  }

  public Set<Component> getComponents() {
    return unionSet;
  }

  public Collection<Component> getComponentsContaining(Location query) {
    final var ret = new HashSet<Component>();
    for (final var comp : unionSet) {
      if (comp.contains(query)) ret.add(comp);
    }
    return ret;
  }

  public Collection<Component> getComponentsContaining(Location query, Graphics g) {
    final var ret = new HashSet<Component>();
    for (final var comp : unionSet) {
      if (comp.contains(query, g)) ret.add(comp);
    }
    return ret;
  }

  public Collection<Component> getComponentsWithin(Bounds bds) {
    final var ret = new HashSet<Component>();
    for (final var comp : unionSet) {
      if (bds.contains(comp.getBounds())) ret.add(comp);
    }
    return ret;
  }

  public Collection<Component> getComponentsWithin(Bounds bds, Graphics g) {
    final var ret = new HashSet<Component>();
    for (final var comp : unionSet) {
      if (bds.contains(comp.getBounds(g))) ret.add(comp);
    }
    return ret;
  }

  public Collection<Component> getFloatingComponents() {
    return lifted;
  }

  //
  // query methods
  //
  public boolean isEmpty() {
    return selected.isEmpty() && lifted.isEmpty();
  }

  @Override
  public void print() {
    logger.error("isVisible: {}", isVisible);
    super.print();
  }

  public interface Listener {
    void selectionChanged(Selection.Event event);
  }

  public static class Event {
    final Object source;

    Event(Object source) {
      this.source = source;
    }

    public Object getSource() {
      return source;
    }
  }

  private class MyListener implements ProjectListener, CircuitListener {
    private final WeakHashMap<Action, SelectionSave> savedSelections;

    MyListener() {
      savedSelections = new WeakHashMap<>();
    }

    @Override
    public void circuitChanged(CircuitEvent event) {
      if (event.getAction() == CircuitEvent.TRANSACTION_DONE) {
        final var circuit = event.getCircuit();
        final var repl = event.getResult().getReplacementMap(circuit);
        var change = false;

        final var oldAnchored = new ArrayList<Component>(getComponents());
        for (final var comp : oldAnchored) {
          final var replacedBy = repl.getReplacementsFor(comp);
          if (replacedBy != null) {
            change = true;
            selected.remove(comp);
            lifted.remove(comp);
            for (final var add : replacedBy) {
              if (circuit.contains(add)) {
                selected.add(add);
              } else {
                lifted.add(add);
              }
            }
          }
        }

        if (change) {
          fireSelectionChanged();
        }
      }
    }

    @Override
    public void projectChanged(ProjectEvent event) {
      final var type = event.getAction();
      if (type == ProjectEvent.ACTION_START) {
        final var save = SelectionSave.create(Selection.this);
        savedSelections.put((Action) event.getData(), save);
      } else if (type == ProjectEvent.ACTION_COMPLETE) {
        final var save = savedSelections.get(event.getData());
        if (save != null && save.isSame(Selection.this)) {
          savedSelections.remove(event.getData());
        }
      } else if (type == ProjectEvent.ACTION_MERGE) {
        final var save = savedSelections.get(event.getOldData());
        savedSelections.put((Action) event.getData(), save);
      } else if (type == ProjectEvent.UNDO_COMPLETE) {
        final var circ = event.getProject().getCurrentCircuit();
        final var act = (Action) event.getData();
        final var save = savedSelections.get(act);
        if (save != null) {
          lifted.clear();
          selected.clear();
          for (int i = 0; i < 2; i++) {
            Component[] cs;
            if (i == 0) cs = save.getFloatingComponents();
            else cs = save.getAnchoredComponents();

            if (cs != null) {
              for (final var c : cs) {
                if (circ.contains(c)) {
                  selected.add(c);
                } else {
                  lifted.add(c);
                }
              }
            }
          }
          fireSelectionChanged();
        }
      }
    }
  }
}
