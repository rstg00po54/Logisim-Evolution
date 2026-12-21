/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.comp.ComponentDrawContext;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.file.Loader;
import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.proj.Project;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import org.junit.jupiter.api.Test;

class DspCircuitTest {
  @Test
  void exampleRunsThroughRealCircuitPropagatorAndRoundTrips() throws Exception {
    var loader = new Loader(null);
    var file = loader.openLogisimFile(new File("examples/dsp/rf-mixing.circ"));
    assertNotNull(file);
    assertEquals(4, file.getLibrary(DspLibrary._ID).getTools().size());
    var circuit = file.getMainCircuit();
    var project = new Project(file);
    try {
      var state = CircuitState.createRootState(project, circuit, Thread.currentThread());
      var propagator = state.getPropagator();
      propagator.propagate();
      for (int n = 0; n < 2 * DspMath.FRAME_SIZE + 8; n++) {
        propagator.toggleClocks();
        propagator.propagate();
      }
      var raw = capture(state, 160, 350);
      var filtered = capture(state, 700, 350);
      var iq = capture(state, 700, 630);
      assertEquals(DspMath.FRAME_SIZE, raw.a().length);
      assertNotNull(raw.spectrum());
      assertNotNull(filtered.spectrum());
      int dc = DspMath.FRAME_SIZE / 2;
      assertEquals(0.25, raw.spectrum()[dc + 16], 1e-5);
      assertEquals(0.25, raw.spectrum()[dc + 80], 1e-5);
      assertTrue(filtered.spectrum()[dc + 16] > filtered.spectrum()[dc + 80] * 2.5);
      assertTrue(iq.dual());
      for (int j = 0; j < iq.a().length; j++) {
        assertEquals(1, Math.hypot(iq.a()[j], iq.b()[j]), 1e-5);
      }
      var image = new BufferedImage(1100, 900, BufferedImage.TYPE_INT_RGB);
      var graphics = image.createGraphics();
      try {
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        circuit.draw(new ComponentDrawContext(null, circuit, state, graphics, graphics), null);
      } finally {
        graphics.dispose();
      }
      assertEquals(new Color(11, 23, 29).getRGB(), image.getRGB(165, 355));
      var clone = state.cloneAsNewRootState(Thread.currentThread());
      var copy = capture(clone, 160, 350);
      assertEquals(raw.spectrum()[dc + 16], copy.spectrum()[dc + 16], 1e-10);
      var output = new ByteArrayOutputStream();
      file.write(output, loader);
      LogisimFile reloaded = LogisimFile.load(
          new ByteArrayInputStream(output.toByteArray()), new Loader(null));
      assertEquals(circuit.getNonWires().size(), reloaded.getMainCircuit().getNonWires().size());
      assertNotNull(reloaded.getLibrary(DspLibrary._ID));
    } finally {
      project.getSimulator().shutDown();
    }
  }

  @Test
  void originalCpuFileRemainsLoadable() throws Exception {
    var file = new Loader(null).openLogisimFile(new File("cpu/cpu.circ"));
    assertNotNull(file);
    assertNotNull(file.getMainCircuit());
    assertTrue(file.getMainCircuit().getNonWires().size() > 10);
  }

  private static DspInstrument.Capture capture(CircuitState state, int x, int y) {
    Component component = state.getCircuit().getNonWires()
        .stream().filter(c -> c.getLocation().equals(Location.create(x, y, true))
            && c.getFactory() instanceof DspInstrument)
        .findFirst().orElseThrow();
    var data = (DspInstrument.Data) state.getData(component);
    assertNotNull(data);
    return data.snapshot();
  }
}
