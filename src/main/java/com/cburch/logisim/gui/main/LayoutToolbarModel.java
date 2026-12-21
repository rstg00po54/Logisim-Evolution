/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.main;

import com.cburch.draw.toolbar.AbstractToolbarModel;
import com.cburch.draw.toolbar.ToolbarItem;
import com.cburch.draw.toolbar.ToolbarSeparator;
import com.cburch.logisim.comp.ComponentDrawContext;
import com.cburch.logisim.data.AttributeEvent;
import com.cburch.logisim.data.AttributeListener;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.file.ToolbarData;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.std.wiring.Pin;
import com.cburch.logisim.std.wiring.Probe;
import com.cburch.logisim.std.wiring.WiringLibrary;
import com.cburch.logisim.proj.Project;
import com.cburch.logisim.proj.ProjectEvent;
import com.cburch.logisim.proj.ProjectListener;
import com.cburch.logisim.tools.EditTool;
import com.cburch.logisim.tools.PokeTool;
import com.cburch.logisim.tools.Tool;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

class LayoutToolbarModel extends AbstractToolbarModel {
  private final Project proj;
  private final MyListener myListener;
  private List<ToolbarItem> items;
  private Tool haloedTool;

  public LayoutToolbarModel(Project proj) {
    this.proj = proj;
    myListener = new MyListener();
    items = Collections.emptyList();
    haloedTool = null;
    ensureWiringShortcuts(proj.getLogisimFile());
    buildContents();

    // set up listeners
    final var data = proj.getOptions().getToolbarData();
    data.addToolbarListener(myListener);
    data.addToolAttributeListener(myListener);
    AppPreferences.GATE_SHAPE.addPropertyChangeListener(myListener);
    proj.addProjectListener(myListener);
  }

  private static ToolbarItem findItem(List<ToolbarItem> items, Tool tool) {
    for (final var item : items) {
      if (item instanceof ToolItem toolItem) {
        if (tool == toolItem.tool) {
          return item;
        }
      }
    }
    return null;
  }

  // The toolbar is stored per project, so updating the default template alone
  // would leave already saved projects without the new shortcuts.
  private static void ensureWiringShortcuts(LogisimFile file) {
    if (file == null) return;
    final var base = file.getLibrary(com.cburch.logisim.std.base.BaseLibrary._ID);
    final var toolbar = file.getOptions().getToolbarData();
    final var baseTools = base == null ? new com.cburch.logisim.std.base.BaseLibrary() : base;
    int index = 0;
    for (String id : new String[] {PokeTool._ID, EditTool._ID}) {
      final var candidate = baseTools.getTool(id);
      if (candidate != null && toolbar.getContents().stream().noneMatch(t -> t != null && id.equals(t.getName()))) {
        toolbar.addTool(index, candidate.cloneTool());
      }
      index++;
    }
    final var library = file.getLibrary(WiringLibrary._ID);
    if (library == null) return;
    final var data = file.getOptions().getToolbarData();
    final var pin = library.getTool(Pin._ID);
    final var probe = library.getTool(Probe._ID);
    boolean hasInput = false, hasOutput = false, hasProbe = false;
    int insert = data.size();
    for (int i = 0; i < data.size(); i++) {
      final var tool = data.getContents().get(i);
      if (tool == null) continue;
      if (pin != null && tool.sharesSource(pin)) {
        final var type = tool.getAttributeSet().getValue(Pin.ATTR_TYPE);
        hasInput |= type == Pin.INPUT;
        hasOutput |= type == Pin.OUTPUT;
        insert = i + 1;
      }
      if (probe != null && tool.sharesSource(probe)) hasProbe = true;
    }
    if (pin != null && !hasInput) {
      final var tool = pin.cloneTool();
      final var attrs = tool.getAttributeSet();
      attrs.setValue(Pin.ATTR_TYPE, Pin.INPUT);
      attrs.setValue(StdAttr.FACING, Direction.EAST);
      data.addTool(insert++, tool);
    }
    if (pin != null && !hasOutput) {
      final var tool = pin.cloneTool();
      final var attrs = tool.getAttributeSet();
      attrs.setValue(Pin.ATTR_TYPE, Pin.OUTPUT);
      attrs.setValue(StdAttr.FACING, Direction.WEST);
      data.addTool(insert++, tool);
    }
    if (probe != null && !hasProbe) {
      data.addTool(insert, probe.cloneTool());
    }
  }

  private void buildContents() {
    final var oldItems = items;
    final var newItems = new ArrayList<ToolbarItem>();
    final var data = proj.getLogisimFile().getOptions().getToolbarData();
    for (final var tool : data.getContents()) {
      if (tool == null) {
        newItems.add(new ToolbarSeparator(4));
      } else {
        final var i = findItem(oldItems, tool);
        newItems.add(Objects.requireNonNullElseGet(i, () -> new ToolItem(tool)));
      }
    }
    items = Collections.unmodifiableList(newItems);
    fireToolbarContentsChanged();
  }

  @Override
  public List<ToolbarItem> getItems() {
    return items;
  }

  @Override
  public boolean isSelected(ToolbarItem item) {
    return (item instanceof ToolItem toolItem)
           ? toolItem.tool == proj.getTool()
           : false;
  }

  @Override
  public void itemSelected(ToolbarItem item) {
    if (item instanceof ToolItem toolItem) {
      proj.setTool(toolItem.tool);
      final var frame = proj.getFrame();
      if (frame != null) frame.getCanvas().requestFocusInWindow();
    }
  }

  public void setHaloedTool(Tool t) {
    if (haloedTool != t) {
      haloedTool = t;
      fireToolbarAppearanceChanged();
    }
  }

  private class MyListener
      implements ProjectListener,
          AttributeListener,
          ToolbarData.ToolbarListener,
          PropertyChangeListener {
    //
    // AttributeListener methods
    //
    @Override
    public void attributeListChanged(AttributeEvent e) {
      // dummy
    }

    @Override
    public void attributeValueChanged(AttributeEvent e) {
      fireToolbarAppearanceChanged();
    }

    //
    // ProjectListener methods
    //
    @Override
    public void projectChanged(ProjectEvent e) {
      final var act = e.getAction();
      if (act == ProjectEvent.ACTION_SET_TOOL) {
        fireToolbarAppearanceChanged();
      } else if (act == ProjectEvent.ACTION_SET_FILE) {
        final var old = (LogisimFile) e.getOldData();
        if (old != null) {
          final var data = old.getOptions().getToolbarData();
          data.removeToolbarListener(this);
          data.removeToolAttributeListener(this);
        }
        final var file = (LogisimFile) e.getData();
        if (file != null) {
          ensureWiringShortcuts(file);
          final var data = file.getOptions().getToolbarData();
          data.addToolbarListener(this);
          data.addToolAttributeListener(this);
        }
        buildContents();
      }
    }

    //
    // PropertyChangeListener method
    //
    @Override
    public void propertyChange(PropertyChangeEvent event) {
      if (AppPreferences.GATE_SHAPE.isSource(event)) {
        fireToolbarAppearanceChanged();
      }
    }

    //
    // ToolbarListener methods
    //
    @Override
    public void toolbarChanged() {
      buildContents();
    }
  }

  private class ToolItem implements ToolbarItem {
    private final Tool tool;

    ToolItem(Tool tool) {
      this.tool = tool;
    }

    @Override
    public Dimension getDimension(Object orientation) {
      final var pad = 2 * AppPreferences.ICON_BORDER;
      return new Dimension(AppPreferences.getIconSize() + pad, AppPreferences.getIconSize() + pad);
    }

    @Override
    public String getToolTip() {
      var ret = tool.getDescription();
      var index = 1;
      for (final var item : items) {
        if (item == this) break;
        if (item instanceof ToolItem) ++index;
      }
      final var fixedHotkey = switch (tool.getName()) {
        case PokeTool._ID -> "1";
        case EditTool._ID -> "2";
        default -> "";
      };
      final var hotkeys = new ArrayList<String>();
      if (!fixedHotkey.isEmpty()) hotkeys.add(fixedHotkey);
      if (index <= KeyboardToolSelection.TOOL_SELECTION_COUNT) {
        final var configuredHotkey = KeyboardToolSelection.getHotkeyDisplayString(index - 1);
        if (!configuredHotkey.isEmpty() && !configuredHotkey.equals(fixedHotkey)) {
          hotkeys.add(configuredHotkey);
        }
      }
      if (!hotkeys.isEmpty()) ret += " (" + String.join(" / ", hotkeys) + ")";
      return ret;
    }

    @Override
    public boolean isSelectable() {
      return true;
    }

    @Override
    public void paintIcon(Component destination, Graphics gfx) {
      // draw halo
      if (tool == haloedTool && AppPreferences.ATTRIBUTE_HALO.getBoolean()) {
        gfx.setColor(Canvas.HALO_COLOR);
        gfx.fillRect(
            AppPreferences.ICON_BORDER,
            AppPreferences.ICON_BORDER,
            AppPreferences.getIconSize(),
            AppPreferences.getIconSize());
      }

      // draw tool icon
      gfx.setColor(new Color(AppPreferences.COMPONENT_ICON_COLOR.get()));
      final var gfxCopy = gfx.create();
      final var c = new ComponentDrawContext(destination, null, null, gfx, gfxCopy);
      tool.paintIcon(c, AppPreferences.ICON_BORDER, AppPreferences.ICON_BORDER);
      gfxCopy.dispose();
    }
  }
}
