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
  void visibleReadoutAndCursorPriority() {
    var d = new LogicAnalyzer.Data();
    assertEquals(-1L, d.focus());
    d.next = 13922;
    d.count = LogicAnalyzer.DEPTH;
    d.span = 8;
    d.view(13908);
    assertEquals(13915L, d.focus());
    d.a = 13909;
    d.b = 13913;
    assertEquals(d.b, d.focus());
    d.view(13904);
    assertEquals(d.a, d.focus());
    d.view(13900);
    assertEquals(13907L, d.focus());
  }

  @Test
  void digitalWaveScaleAndUnits() {
    assertEquals("1 MHz", LogicAnalyzer.rateText(1e6));
    assertEquals("44.1 kHz", LogicAnalyzer.rateText(44100));
    assertEquals("cycles", LogicAnalyzer.rateText(0));
    assertEquals(0.0, LogicAnalyzer.level(Value.createKnown(12, 0x800L), false));
    assertEquals(1.0, LogicAnalyzer.level(Value.createKnown(12, 0x7ffL), false));
    assertEquals(1.0, LogicAnalyzer.level(Value.createKnown(12, 0xfffL), true));
    assertEquals(1369.0 / 4095, LogicAnalyzer.level(Value.createKnown(12, 0xd59L), false));
    assertTrue(Double.isNaN(LogicAnalyzer.level(Value.UNKNOWN, false)));
  }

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
