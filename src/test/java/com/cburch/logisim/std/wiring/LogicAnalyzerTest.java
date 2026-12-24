/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.wiring;

import static org.junit.jupiter.api.Assertions.*;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.file.Loader;
import com.cburch.logisim.proj.Project;
import java.io.File;
import org.junit.jupiter.api.Test;

class LogicAnalyzerTest {
  @Test
  void formatsAndTriggers() {
    var code = Value.createKnown(12, 0xd59L);
    assertEquals("D59", LogicAnalyzer.format(code, LogicAnalyzer.Format.HEX));
    assertEquals("-679", LogicAnalyzer.format(code, LogicAnalyzer.Format.SIGNED));
    assertEquals("110101011001", LogicAnalyzer.format(code, LogicAnalyzer.Format.BIN));
    assertTrue(LogicAnalyzer.matches(LogicAnalyzer.Trigger.VALUE, 0,
        LogicAnalyzer.parse("0xd59"), null, code));
    assertTrue(LogicAnalyzer.matches(LogicAnalyzer.Trigger.RISING, 0, 0, Value.FALSE, code));
    assertTrue(LogicAnalyzer.matches(LogicAnalyzer.Trigger.FALLING, 0, 0, code, Value.FALSE));
    assertFalse(LogicAnalyzer.matches(LogicAnalyzer.Trigger.RISING, 0, 0, Value.UNKNOWN, code));
  }

  @Test
  void ringCanWrapFreezeCloneAndExport() {
    var d = new LogicAnalyzer.Data();
    for (int i = 0; i <= LogicAnalyzer.DEPTH; i++) {
      d.add(new Value[] {Value.FALSE, null, null, null});
    }
    var copy = d.clone();
    assertNull(d.at(0));
    d.armed = true;
    for (int i = 0; i < 20; i++) d.add(new Value[] {Value.TRUE, null, null, null});
    assertTrue(d.paused);
    assertEquals(LogicAnalyzer.DEPTH + 1L, d.trigger);
    assertEquals(d.trigger + d.span / 2, d.next);
    assertEquals(Value.FALSE, copy.get(1, 0));
    assertEquals(LogicAnalyzer.DEPTH + 1L, d.csv().lines().count());
    d.zoom(0.5, -1);
    d.view(-100);
    assertEquals(d.next - d.count, d.start());
  }

  @Test
  void loopbackCapturesTwelveBitBus() throws Exception {
    var file = new Loader(null).openLogisimFile(new File("examples/dsp/adc-dac.circ"));
    var circuit = file.getMainCircuit();
    var monitor = circuit.getNonWires().stream()
        .filter(c -> c.getFactory() instanceof LogicAnalyzer).findFirst().orElseThrow();
    var project = new Project(file);
    try {
      var state = CircuitState.createRootState(project, circuit, Thread.currentThread());
      var sim = state.getPropagator();
      sim.propagate();
      for (int i = 0; i < 256; i++) {
        sim.toggleClocks();
        sim.propagate();
      }
      var d = (LogicAnalyzer.Data) state.getData(monitor);
      assertEquals(128, d.count);
      assertEquals(12, d.get(127, 0).getWidth());
      assertNotEquals(d.get(126, 0), d.get(127, 0));
      assertNull(d.get(127, 1));
    } finally {
      project.getSimulator().shutDown();
    }
  }
}
