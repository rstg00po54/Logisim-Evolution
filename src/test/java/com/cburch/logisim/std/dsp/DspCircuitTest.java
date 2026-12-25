/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.file.Loader;
import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.proj.Project;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import org.junit.jupiter.api.Test;

class DspCircuitTest {
  @Test
  void mixingUsesBothQuadratureOutputsAndRoundTrips() throws Exception {
    var loader = new Loader(null);
    var file = loader.openLogisimFile(new File("examples/dsp/rf-mixing.circ"));
    assertNotNull(file);
    assertEquals(14, file.getLibrary(DspLibrary._ID).getTools().size());
    var circuit = file.getMainCircuit();
    var project = new Project(file);
    try {
      var state = run(project, file, 10000);
      var xy = capture(state, 740, 350, 2048);
      assertTrue(xy.dual());
      assertEquals(2048, xy.a().length);
      double i2 = 0, q2 = 0, cross = 0;
      for (int j = 0; j < xy.a().length; j++) {
        assertTrue(Double.isFinite(xy.a()[j]));
        assertTrue(Double.isFinite(xy.b()[j]));
        i2 += xy.a()[j] * xy.a()[j];
        q2 += xy.b()[j] * xy.b()[j];
        cross += xy.a()[j] * xy.b()[j];
      }
      assertTrue(i2 > 100 && q2 > 100);
      assertTrue(Math.abs(cross) / Math.sqrt(i2 * q2) < .15);
      assertTrue(i2 / q2 > .8 && i2 / q2 < 1.2);
      var fft = capture(state, 160, 740, 2048);
      assertNotNull(fft.spectrum());
      var clone = state.cloneAsNewRootState(Thread.currentThread());
      var copy = capture(clone, 740, 350, 2048);
      assertEquals(xy.a()[2047], copy.a()[2047], 0);
      var output = new ByteArrayOutputStream();
      file.write(output, loader);
      var reloaded = LogisimFile.load(
          new ByteArrayInputStream(output.toByteArray()), new Loader(null));
      assertEquals(circuit.getNonWires().size(), reloaded.getMainCircuit().getNonWires().size());
      assertNotNull(reloaded.getLibrary(DspLibrary._ID));
    } finally {
      project.getSimulator().shutDown();
    }
  }

  @Test
  void playResumesScopeAndFftAfterSteppingWithTicksEnabled() throws Exception {
    var file = new Loader(null).openLogisimFile(new File("examples/dsp/data-switch.circ"));
    var project = new Project(file);
    var sim = project.getSimulator();
    try {
      var circuit = file.getMainCircuit();
      circuit.setProject(project);
      var state = CircuitState.createRootState(project, circuit);
      sim.setCircuitState(state);
      sim.setTickFrequency(32000);
      sim.step();
      sim.setAutoTicking(true);
      assertTrue(sim.isAutoTicking() && !sim.isAutoPropagating());
      assertTrue(!sim.isRunning());
      sim.toggleRun();
      assertTrue(sim.isRunning());
      long deadline = System.nanoTime() + 5_000_000_000L;
      while (sim.getCompletedTicks() < 2200 && System.nanoTime() < deadline) {
        Thread.sleep(10);
      }
      sim.toggleRun();
      assertTrue(!sim.isAutoTicking() && sim.isAutoPropagating());
      assertTrue(capture(state, 160, 360, 2048).a().length >= 512);
      assertNotNull(capture(state, 850, 360, 512).spectrum());
    } finally {
      sim.shutDown();
    }
  }

  @Test
  void timeAxisZoomPanAndHomeSurviveBufferWrap() throws Exception {
    var file = new Loader(null).openLogisimFile(new File("examples/dsp/data-switch.circ"));
    var project = new Project(file);
    try {
      var state = run(project, file, 1024);
      var scope = state.getCircuit().getNonWires().stream()
          .filter(c -> c.getLocation().equals(Location.create(160, 360, true)))
          .findFirst().orElseThrow();
      var instance = state.getInstanceState(scope);
      var data = (DspInstrument.Data) instance.getData();
      var bounds = scope.getBounds();
      int x = bounds.getX() + bounds.getWidth() / 2;
      int y = bounds.getY() + bounds.getHeight() * 189 / 230;
      assertTrue(!DspInstrument.hitScope(instance, x, bounds.getY() + 10, true));
      assertTrue(DspInstrument.zoomAt(instance, x, y, -0.5));
      int width = instance.getAttributeValue(DspInstrument.TIMEBASE);
      assertTrue(width > 16 && width < data.count);
      var poker = new DspInstrument.ScopePoker();
      var canvas = new java.awt.Canvas();
      poker.mousePressed(instance, new java.awt.event.MouseEvent(canvas,
          java.awt.event.MouseEvent.MOUSE_PRESSED, 0, 0, x, y, 1, false));
      poker.mouseDragged(instance, new java.awt.event.MouseEvent(canvas,
          java.awt.event.MouseEvent.MOUSE_DRAGGED, 0, 0, x + 800, y, 1, false));
      poker.mouseReleased(instance, new java.awt.event.MouseEvent(canvas,
          java.awt.event.MouseEvent.MOUSE_RELEASED, 0, 0, x + 800, y, 1, false));
      assertTrue(data.browse(width).firstSample() == 0);
      var more = new double[6];
      double firstBit = data.snapshot(data.count).a()[10];
      for (int i = 0; i < 66000; i++) data.add(42, 42, more, DspInstrument.Mode.SCOPE);
      assertTrue(data.snapshot(data.count).firstSample() > 0);
      data.home(width);
      assertTrue(data.browse(width).firstSample() == 0);
      assertEquals(firstBit, data.browse(width).a()[10], 0);
      data.clear();
      assertTrue(data.startCapture == null && data.browseCapture == null);
    } finally {
      project.getSimulator().shutDown();
    }
  }

  @Test
  void genericBitSourceMuxMappingAndThresholdRunInCircuit() throws Exception {
    var file = new Loader(null).openLogisimFile(new File("examples/dsp/data-switch.circ"));
    var project = new Project(file);
    try {
      var state = run(project, file, 10000);
      var scope = capture(state, 160, 360, 4096);
      assertEquals(4096, scope.a().length);
      int zeros = 0, ones = 0, checked = 0;
      for (int j = 2; j < scope.a().length; j++) {
        double bit = scope.a()[j];
        assertTrue(bit == 0 || bit == 1);
        if (bit == 0) zeros++; else ones++;
        // Ignore the transition sample: port events may cross one sample boundary.
        if (bit != scope.a()[j - 1] || bit != scope.a()[j - 2]) continue;
        double w0 = scope.b()[j];
        double w1 = scope.extra()[0][j];
        double selected = scope.extra()[1][j];
        double level = scope.extra()[2][j];
        double comparator = scope.extra()[3][j];
        assertEquals(bit == 0 ? w0 : w1, selected, 1e-6);
        assertEquals(bit == 0 ? -.75 : .75, level, 1e-6);
        if (Math.abs(selected) > 1e-6) {
          assertEquals(selected >= 0 ? 1 : 0, comparator, 1e-6);
        }
        checked++;
      }
      assertTrue(zeros > 1000 && ones > 1000 && checked > 4000);
      assertNotNull(capture(state, 850, 360, 512).spectrum());
      var output = new ByteArrayOutputStream();
      file.write(output, file.getLoader());
      assertNotNull(LogisimFile.load(new ByteArrayInputStream(output.toByteArray()), new Loader(null)));
    } finally {
      project.getSimulator().shutDown();
    }
  }

  @Test
  void bipolarConversionAndClipping() {
    assertEquals(-2048L, DspConverter.quantize(-1.1, 12, 1.0));
    assertEquals(2047L, DspConverter.quantize(1.0, 12, 1.0));
    assertEquals(0L, DspConverter.quantize(0, 12, 1.0));
    for (int code = -2048; code < 2048; code++) {
      double volts = DspConverter.reconstruct(code & 4095, 12, 2.5);
      assertEquals(code, DspConverter.quantize(volts, 12, 2.5));
    }
  }

  @Test
  void adcDacLoopbackTracksSource() throws Exception {
    var file = new Loader(null).openLogisimFile(new File("examples/dsp/adc-dac.circ"));
    var project = new Project(file);
    try {
      var scope = capture(run(project, file, 2048), 680, 40, 512);
      assertTrue(scope.dual());
      double power = 0;
      for (int i = 0; i < 512; i++) {
        double x = scope.a()[i], y = scope.b()[i];
        assertTrue(Double.isFinite(x) && Double.isFinite(y));
        assertEquals(Math.rint(y * 2048), y * 2048, 1e-6);
        assertEquals(x, y, 0.25);
        power += y * y;
      }
      assertTrue(power > 150);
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

  private static CircuitState run(Project project, LogisimFile file, int ticks) {
    var state = CircuitState.createRootState(project, file.getMainCircuit(), Thread.currentThread());
    var propagator = state.getPropagator();
    propagator.propagate();
    for (int n = 0; n < ticks; n++) {
      propagator.toggleClocks();
      propagator.propagate();
    }
    return state;
  }

  private static DspInstrument.Capture capture(CircuitState state, int x, int y, int length) {
    var component = state.getCircuit().getNonWires().stream()
        .filter(c -> c.getLocation().equals(Location.create(x, y, true))
            && c.getFactory() instanceof DspInstrument)
        .findFirst().orElseThrow();
    var data = (DspInstrument.Data) state.getData(component);
    assertNotNull(data);
    return data.snapshot(length);
  }
}
