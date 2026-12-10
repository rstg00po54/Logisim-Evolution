/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.gui.main;

import static com.cburch.logisim.gui.Strings.S;

import com.cburch.contracts.BaseDocumentListenerContract;
import com.cburch.draw.toolbar.Toolbar;
import com.cburch.logisim.gui.generic.ProjectExplorer;
import com.cburch.logisim.gui.generic.ProjectExplorerLibraryNode;
import com.cburch.logisim.gui.generic.ProjectExplorerToolNode;
import com.cburch.logisim.gui.icons.ClearIcon;
import com.cburch.logisim.gui.menu.MenuListener;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.proj.Project;
import com.cburch.logisim.tools.Tool;
import com.cburch.logisim.util.LocaleListener;
import com.cburch.logisim.util.LocaleManager;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.GridLayout;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Locale;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.ButtonGroup;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;

class Toolbox extends JPanel {
  private static final long serialVersionUID = 1L;
  private final ProjectExplorer toolbox;
  private final ProjectExplorer libraries;
  private final JPanel libraryPanel = new JPanel(new BorderLayout());
  private final GridLayout categoryLayout = new GridLayout(0, 3, 2, 2);
  private final JPanel categories = new JPanel(categoryLayout);
  private final CardLayout paletteLayout = new CardLayout();
  private final JPanel paletteCards = new JPanel(paletteLayout);
  private final ArrayList<JToggleButton> categoryButtons = new ArrayList<>();
  private int selectedCategory = -1;
  private final ToolboxManip libraryManip;
  private final ArrayList<ProjectExplorerLibraryNode> categoryNodes = new ArrayList<>();
  private final ArrayList<JList<ProjectExplorerToolNode>> palettes = new ArrayList<>();
  private String filterText = "";
  private boolean refreshPending;

  Toolbox(Project proj, Frame frame, MenuListener menu) {
    super(new BorderLayout());

    final var toolbarModel = new ToolboxToolbarModel(frame, menu);
    final var toolbar = new Toolbar(toolbarModel);
    add(toolbar, BorderLayout.NORTH);

    toolbox = new ProjectExplorer(proj, false, ProjectExplorer.View.CIRCUITS);
    toolbox.setListener(new ToolboxManip(proj, toolbox));
    add(new JScrollPane(toolbox), BorderLayout.CENTER);

    libraries = new ProjectExplorer(proj, false, ProjectExplorer.View.LIBRARIES);
    libraryManip = new ToolboxManip(proj, libraries);
    libraries.setListener(libraryManip);
    categories.setMinimumSize(new Dimension(0, 0));
    categories.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
    categories.setFont(categories.getFont().deriveFont(
        (float) AppPreferences.getScaled(11)));
    paletteCards.setMinimumSize(new Dimension(0, 0));
    libraryPanel.add(categories, BorderLayout.NORTH);
    libraryPanel.add(paletteCards, BorderLayout.CENTER);
    categories.addComponentListener(new ComponentAdapter() {
      @Override public void componentResized(ComponentEvent e) { updateCategoryColumns(); }
    });
    libraryPanel.add(new FilterPanel(), BorderLayout.SOUTH);
    libraryPanel.setMinimumSize(new Dimension(0, 0));
    libraries.getModel().addTreeModelListener(new TreeModelListener() {
      @Override public void treeNodesChanged(TreeModelEvent e) {
        for (final var list : palettes) list.repaint();
      }
      @Override public void treeNodesInserted(TreeModelEvent e) { schedulePaletteRefresh(); }
      @Override public void treeNodesRemoved(TreeModelEvent e) { schedulePaletteRefresh(); }
      @Override public void treeStructureChanged(TreeModelEvent e) { schedulePaletteRefresh(); }
    });
    refreshPalettes();

    toolbarModel.menuEnableChanged(menu);
  }

  JPanel getLibraryPanel() {
    return libraryPanel;
  }

  void setHaloedTool(Tool value) {
    toolbox.setHaloedTool(value);
    libraries.setHaloedTool(value);
    for (final var list : palettes) list.repaint();
  }

  public void updateStructure() {
    toolbox.updateStructure();
    libraries.updateStructure();
    schedulePaletteRefresh();
  }

  private void schedulePaletteRefresh() {
    if (refreshPending) return;
    refreshPending = true;
    SwingUtilities.invokeLater(() -> {
      refreshPending = false;
      refreshPalettes();
    });
  }

  private void collectTools(TreeNode parent, DefaultListModel<ProjectExplorerToolNode> model) {
    for (int i = 0; i < parent.getChildCount(); i++) {
      final var child = parent.getChildAt(i);
      if (child instanceof ProjectExplorerToolNode node) {
        final var tool = node.getValue();
        if (tool == null) continue;
        final var name = (tool.getDisplayName() + " " + tool.getName()).toLowerCase(Locale.ROOT);
        boolean matches = true;
        for (final var word : filterText.split("\\s+")) {
          if (!name.contains(word)) { matches = false; break; }
        }
        if (matches) model.addElement(node);
      } else {
        collectTools(child, model);
      }
    }
  }

  private void refreshPalettes() {
    final int oldIndex = selectedCategory;
    final var oldCategory = oldIndex >= 0 && oldIndex < categoryNodes.size()
        ? categoryNodes.get(oldIndex).getValue() : null;
    categories.removeAll();
    paletteCards.removeAll();
    categoryButtons.clear();
    selectedCategory = -1;
    categoryNodes.clear();
    palettes.clear();
    final var group = new ButtonGroup();
    if (!(libraries.getModel().getRoot() instanceof TreeNode root)) return;
    int restored = -1;
    int firstMatch = -1;
    for (int i = 0; i < root.getChildCount(); i++) {
      if (!(root.getChildAt(i) instanceof ProjectExplorerLibraryNode node)) continue;
      final var model = new DefaultListModel<ProjectExplorerToolNode>();
      collectTools(node, model);
      final var list = createPalette(model);
      final var scroll = new JScrollPane(list);
      scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
      scroll.setBorder(BorderFactory.createEmptyBorder());
      scroll.setMinimumSize(new Dimension(0, 0));
      final int index = categoryNodes.size();
      categoryNodes.add(node);
      palettes.add(list);
      final var name = node.getValue().getDisplayName();
      final var button = new JToggleButton(name);
      button.setFont(categories.getFont());
      button.setMargin(new Insets(3, 3, 3, 3));
      button.setHorizontalAlignment(SwingConstants.CENTER);
      button.setToolTipText(name);
      button.setFocusable(false);
      group.add(button);
      categoryButtons.add(button);
      categories.add(button);
      paletteCards.add(scroll, Integer.toString(index));
      button.addActionListener(e -> selectCategory(index));
      button.addMouseListener(new MouseAdapter() {
        @Override public void mousePressed(MouseEvent e) { categoryPopup(e, index); }
        @Override public void mouseReleased(MouseEvent e) { categoryPopup(e, index); }
      });
      if (node.getValue() == oldCategory) restored = index;
      if (firstMatch < 0 && !model.isEmpty()) firstMatch = index;
    }
    if (restored >= 0 && (filterText.isEmpty() || palettes.get(restored).getModel().getSize() > 0)) {
      selectCategory(restored);
    } else if (firstMatch >= 0) {
      selectCategory(firstMatch);
    } else if (!categoryButtons.isEmpty()) {
      selectCategory(0);
    }
    updateCategoryColumns();
    categories.revalidate();
    categories.repaint();
    paletteCards.revalidate();
    paletteCards.repaint();
  }

  private JList<ProjectExplorerToolNode> createPalette(DefaultListModel<ProjectExplorerToolNode> model) {
    final var list = new JList<ProjectExplorerToolNode>(model) {
      @Override public String getToolTipText(MouseEvent e) {
        final int index = locationToIndex(e.getPoint());
        if (index < 0 || !getCellBounds(index, index).contains(e.getPoint())) return null;
        final var tool = getModel().getElementAt(index).getValue();
        return tool.getDisplayName() + " — " + tool.getDescription();
      }
    };
    list.setToolTipText("");
    list.setLayoutOrientation(JList.HORIZONTAL_WRAP);
    list.setVisibleRowCount(-1);
    list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    list.setFixedCellWidth(AppPreferences.getScaled(82));
    list.setFixedCellHeight(AppPreferences.getScaled(52));
    final var renderer = new DefaultListCellRenderer();
    list.setCellRenderer((source, node, index, selected, focus) -> {
      final var label = (JLabel) renderer.getListCellRendererComponent(
          source, node.getValue().getDisplayName(), index, selected, focus);
      label.setIcon(libraries.getToolIcon(node.getValue()));
      label.setHorizontalAlignment(SwingConstants.CENTER);
      label.setVerticalAlignment(SwingConstants.CENTER);
      label.setHorizontalTextPosition(SwingConstants.CENTER);
      label.setVerticalTextPosition(SwingConstants.BOTTOM);
      label.setIconTextGap(4);
      label.setFont(source.getFont().deriveFont((float) AppPreferences.getScaled(11)));
      label.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
      return label;
    });
    list.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        final int index = list.locationToIndex(e.getPoint());
        if (index < 0 || !list.getCellBounds(index, index).contains(e.getPoint())) return;
        final var event = new ProjectExplorer.Event(new TreePath(model.get(index).getPath()));
        libraryManip.selectionChanged(event);
        if (e.getClickCount() == 2) libraryManip.doubleClicked(event);
      }
      @Override public void mousePressed(MouseEvent e) { toolPopup(e); }
      @Override public void mouseReleased(MouseEvent e) { toolPopup(e); }
      private void toolPopup(MouseEvent e) {
        if (!e.isPopupTrigger()) return;
        final int index = list.locationToIndex(e.getPoint());
        if (index < 0 || !list.getCellBounds(index, index).contains(e.getPoint())) return;
        final var popup = libraryManip.menuRequested(
            new ProjectExplorer.Event(new TreePath(model.get(index).getPath())));
        if (popup != null) popup.show(list, e.getX(), e.getY());
      }
    });
    list.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "chooseTool");
    list.getActionMap().put("chooseTool", new AbstractAction() {
      @Override public void actionPerformed(ActionEvent e) {
        final var node = list.getSelectedValue();
        if (node != null) libraryManip.selectionChanged(
            new ProjectExplorer.Event(new TreePath(node.getPath())));
      }
    });
    return list;
  }

  private void selectCategory(int index) {
    if (index < 0 || index >= categoryButtons.size()) return;
    selectedCategory = index;
    categoryButtons.get(index).setSelected(true);
    paletteLayout.show(paletteCards, Integer.toString(index));
  }

  private void updateCategoryColumns() {
    // Every row uses the same column width. Selection never changes the layout.
    final var in = categories.getInsets();
    final int width = categories.getWidth() - in.left - in.right;
    int cellWidth = AppPreferences.getScaled(80);
    for (final var button : categoryButtons) {
      cellWidth = Math.max(cellWidth, button.getPreferredSize().width);
    }
    final int count = Math.max(1, categoryButtons.size());
    final int columns = width > 0
        ? Math.max(1, Math.min(count, (width + 2) / (cellWidth + 2))) : 3;
    if (categoryLayout.getColumns() != columns) {
      categoryLayout.setColumns(columns);
      categories.revalidate();
      libraryPanel.revalidate();
    }
  }

  private void categoryPopup(MouseEvent e, int index) {
    if (!e.isPopupTrigger() || index < 0 || index >= categoryNodes.size()) return;
    final var popup = libraryManip.menuRequested(
        new ProjectExplorer.Event(new TreePath(categoryNodes.get(index).getPath())));
    if (popup != null) popup.show(e.getComponent(), e.getX(), e.getY());
  }

  /** Component filter input */
  private class FilterPanel extends JPanel implements BaseDocumentListenerContract, LocaleListener {
    private static final long serialVersionUID = 1L;
    private static final int GAP = 3;
    private static final String CLEAR_FILTER_ACTION = "clearFilter";

    private final JLabel label = new JLabel();
    private final JTextField field = new JTextField();
    private final JButton clearButton = new JButton(new ClearIcon());

    FilterPanel() {
      super(new BorderLayout(GAP, 0));
      setBorder(BorderFactory.createEmptyBorder(GAP, GAP, GAP, GAP));

      label.setFont(AppPreferences.getScaledFont(label.getFont()));
      field.setFont(AppPreferences.getScaledFont(field.getFont()));
      field.getDocument().addDocumentListener(this);

      // Pressing ECS whike input has focus clears the content of the input filter.
      final var clearAction = new ClearFilterAction();
      field.getInputMap(JComponent.WHEN_FOCUSED)
          .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), CLEAR_FILTER_ACTION);
      field.getActionMap().put(CLEAR_FILTER_ACTION, clearAction);
      clearButton.addActionListener(clearAction);
      clearButton.setBorderPainted(false);
      clearButton.setContentAreaFilled(false);
      clearButton.setFocusable(false);
      clearButton.setMargin(new Insets(0, 0, 0, 0));
      clearButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

      add(label, BorderLayout.WEST);
      add(field, BorderLayout.CENTER);
      add(clearButton, BorderLayout.EAST);

      LocaleManager.addLocaleListener(this);
      localeChanged();
    }

    private void filterChanged() {
      filterText = field.getText().trim().toLowerCase(Locale.ROOT);
      refreshPalettes();
    }

    @Override
    public void insertUpdate(DocumentEvent event) {
      filterChanged();
    }

    @Override
    public void removeUpdate(DocumentEvent event) {
      filterChanged();
    }

    @Override
    public void changedUpdate(DocumentEvent event) {
      filterChanged();
    }

    @Override
    public void localeChanged() {
      label.setText(S.get("toolboxFilterLabel"));
      final var tip = S.get("toolboxFilterTip");
      label.setToolTipText(tip);
      field.setToolTipText(tip);
      clearButton.setToolTipText(S.get("toolboxFilterClearTip"));
    }

    private class ClearFilterAction extends AbstractAction {
      private static final long serialVersionUID = 1L;

      @Override
      public void actionPerformed(ActionEvent event) {
        field.setText("");
      }
    }
  }
}
