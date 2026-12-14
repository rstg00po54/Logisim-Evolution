/*
 * Logisim-evolution - digital logic design tool and simulator
 * This is free software released under GNU GPLv3 license.
 */
package com.cburch.logisim.std.memory;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.circuit.SubcircuitFactory;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.gui.hex.HexFile;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.proj.Project;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;

/** Register and memory data snapshots; not a complete simulator checkpoint. */
public final class MemorySnapshot {
  private static final String VERSION = "logisim-data-state-1";
  private static final String EXTENSION = ".lstate";

  private MemorySnapshot() {}

  private record Target(CircuitState state, Instance instance) {
    boolean register() {
      return instance.getFactory() instanceof Register;
    }

    String dimensions() {
      if (register()) return "reg:" + instance.getAttributeValue(StdAttr.WIDTH).getWidth();
      return (instance.getFactory() instanceof Rom ? "rom:" : "ram:")
          + instance.getAttributeValue(Mem.ADDR_ATTR).getWidth() + ":"
          + instance.getAttributeValue(Mem.DATA_ATTR).getWidth();
    }

    MemContents memory() {
      if (instance.getFactory() instanceof Rom) return Rom.getMemContents(instance);
      return ((Ram) instance.getFactory()).getState(instance, state).getContents();
    }

    RegisterData registerData() {
      var data = (RegisterData) instance.getData(state);
      if (data == null) {
        data = new RegisterData(instance.getAttributeValue(StdAttr.WIDTH));
        instance.setData(state, data);
      }
      return data;
    }
  }

  private record Restore(Target target, Value register, MemContents memory) {}

  private static String location(Component component) {
    final var loc = component.getLocation();
    return loc.getX() + "," + loc.getY();
  }

  private static void collect(CircuitState state, String prefix, Map<String, Target> targets)
      throws IOException {
    for (final var component : state.getCircuit().getNonWires()) {
      final var factory = component.getFactory();
      if (factory instanceof SubcircuitFactory sub) {
        collect(sub.getSubstate(state, component),
            prefix + "/sub@" + location(component) + ":" + sub.getSubcircuit().getName(), targets);
      } else if (factory instanceof Register || factory instanceof Ram || factory instanceof Rom) {
        final var target = new Target(state, Instance.getInstanceFor(component));
        final var key = prefix + "/" + location(component) + ":" + target.dimensions();
        if (targets.putIfAbsent(key, target) != null) {
          throw new IOException("Ambiguous component location: " + key);
        }
      }
    }
  }

  private static Map<String, Target> targets(CircuitState root) throws IOException {
    final Map<String, Target> targets = new LinkedHashMap<>();
    collect(root, "root:" + root.getCircuit().getName(), targets);
    return targets;
  }

  // Encode each bit explicitly, independent of the user's display-character preferences.
  static String encodeRegister(Value value) {
    final var text = new StringBuilder();
    for (var i = value.getWidth() - 1; i >= 0; i--) {
      final var bit = value.get(i);
      text.append(bit == Value.TRUE ? '1' : bit == Value.FALSE ? '0'
          : bit == Value.ERROR ? 'E' : 'X');
    }
    return text.toString();
  }

  static Value decodeRegister(String text, int width) throws IOException {
    if (text.length() != width) throw new IOException("Register width mismatch");
    final var bits = new Value[width];
    for (var i = 0; i < width; i++) {
      bits[i] = switch (text.charAt(width - 1 - i)) {
        case '1' -> Value.TRUE;
        case '0' -> Value.FALSE;
        case 'X' -> Value.UNKNOWN;
        case 'E' -> Value.ERROR;
        default -> throw new IOException("Invalid register bit");
      };
    }
    return Value.create(bits);
  }

  static int save(CircuitState root, Path path) throws IOException {
    final var targets = targets(root);
    final var properties = new Properties();
    properties.setProperty("format", VERSION);
    properties.setProperty("root", root.getCircuit().getName());
    for (final var entry : targets.entrySet()) {
      final var target = entry.getValue();
      final String data;
      if (target.register()) {
        data = encodeRegister(target.registerData().getValue());
      } else {
        data = HexFile.saveToString(target.memory());
      }
      properties.setProperty(entry.getKey(), data);
    }
    // Write next to the destination, then replace it only after successful serialization.
    final var destination = path.toAbsolutePath();
    final var temp = Files.createTempFile(destination.getParent(), ".logisim-state-", ".tmp");
    try {
      try (var out = Files.newOutputStream(temp)) {
        properties.storeToXML(out, "Logisim register, RAM and ROM data");
      }
      try {
        Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(temp);
    }
    return targets.size();
  }

  static int load(CircuitState root, Path path) throws IOException {
    final var properties = new Properties();
    try (var in = Files.newInputStream(path)) {
      properties.loadFromXML(in);
    }
    if (!VERSION.equals(properties.remove("format"))
        || !root.getCircuit().getName().equals(properties.remove("root"))) {
      throw new IOException("State format or root circuit does not match");
    }
    final var targets = targets(root);
    if (!targets.keySet().equals(properties.stringPropertyNames())) {
      throw new IOException("Component locations, hierarchy or bit widths do not match");
    }

    // Parse and validate every entry before changing any stored register or memory data.
    final var restores = new ArrayList<Restore>();
    for (final var entry : targets.entrySet()) {
      final var target = entry.getValue();
      final var data = properties.getProperty(entry.getKey());
      if (target.register()) {
        final var width = target.instance().getAttributeValue(StdAttr.WIDTH).getWidth();
        restores.add(new Restore(target, decodeRegister(data, width), null));
      } else {
        final var addr = target.instance().getAttributeValue(Mem.ADDR_ATTR).getWidth();
        final var width = target.instance().getAttributeValue(Mem.DATA_ATTR).getWidth();
        restores.add(new Restore(target, null, HexFile.parseFromCircFile(data, addr, width)));
      }
    }

    for (final var restore : restores) {
      final var target = restore.target();
      if (target.register()) {
        final var data = target.registerData();
        final var instState = target.state().getInstanceState(target.instance());
        data.updateClock(instState.getPortValue(Register.CK),
            target.instance().getAttributeValue(StdAttr.TRIGGER));
        data.setValue(restore.register());
      } else {
        final var dst = target.memory();
        dst.copyFrom(0, restore.memory(), 0, Math.toIntExact(dst.getLastOffset() + 1));
      }
      target.instance().fireInvalidated();
    }
    return restores.size();
  }

  public static void choose(Project project, boolean saving) {
    final var chinese = com.cburch.logisim.util.LocaleManager.getLocale().getLanguage().equals("zh");
    final var title = saving
        ? (chinese ? "保存数据状态" : "Save Data State")
        : (chinese ? "加载数据状态" : "Load Data State");
    final var simulator = project.getSimulator();
    final var root = simulator.getCircuitState();
    if (root == null) return;
    final var chooser = project.getLogisimFile().getLoader().createChooser();
    chooser.setDialogTitle(title);
    chooser.setFileFilter(new FileNameExtensionFilter("Logisim data state (*.lstate)", "lstate"));
    final var choice = saving ? chooser.showSaveDialog(project.getFrame())
        : chooser.showOpenDialog(project.getFrame());
    if (choice != JFileChooser.APPROVE_OPTION) return;
    var file = chooser.getSelectedFile().toPath();
    if (saving && !file.getFileName().toString().toLowerCase(java.util.Locale.ROOT)
        .endsWith(EXTENSION)) {
      file = file.resolveSibling(file.getFileName() + EXTENSION);
    }
    if ((!saving || Files.exists(file))
        && JOptionPane.showConfirmDialog(project.getFrame(),
            saving ? (chinese ? "覆盖已有状态文件？" : "Overwrite existing state file?")
                : (chinese ? "覆盖当前寄存器、RAM 和 ROM 数据？自动时钟将暂停。"
                    : "Replace current register, RAM and ROM data? Automatic ticks will pause."),
            title, JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;

    final var path = file;
    simulator.setAutoTicking(false);
    final var progress = new JDialog(project.getFrame(), title, true);
    progress.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
    progress.add(new JLabel(chinese ? "  正在处理数据状态...  " : "  Processing data state...  "));
    progress.pack();
    progress.setLocationRelativeTo(project.getFrame());
    try {
      simulator.runStateTask(() -> {
        int count = 0;
        Exception failure = null;
        try {
          if (simulator.getCircuitState() != root) throw new IOException("Active circuit changed");
          count = saving ? save(root, path) : load(root, path);
          if (!saving) simulator.nudge();
        } catch (Exception ex) {
          failure = ex;
        }
        final var result = count;
        final var error = failure;
        SwingUtilities.invokeLater(() -> {
          progress.dispose();
          if (error == null) {
            if (!saving) project.getLogisimFile().setDirty(true);
            project.getFrame().repaint();
            JOptionPane.showMessageDialog(project.getFrame(),
                (chinese ? "处理的存储元件数：" : "Memory components processed: ") + result, title,
                JOptionPane.INFORMATION_MESSAGE);
          } else {
            JOptionPane.showMessageDialog(project.getFrame(), error.getMessage(), title,
                JOptionPane.ERROR_MESSAGE);
          }
        });
      });
      progress.setVisible(true);
    } catch (RuntimeException ex) {
      progress.dispose();
      JOptionPane.showMessageDialog(project.getFrame(), ex.getMessage(), title, JOptionPane.ERROR_MESSAGE);
    }
  }
}
