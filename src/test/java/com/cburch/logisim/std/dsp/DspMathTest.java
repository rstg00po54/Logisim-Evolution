/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DspMathTest {
  @Test
  void quadratureAndWaveform() {
    assertEquals(1, DspMath.waveform(DspMath.Wave.SINE, 0), 1e-12);
    assertEquals(0, DspMath.waveform(DspMath.Wave.SINE, -0.25), 1e-12);
    assertEquals(1, DspMath.waveform(DspMath.Wave.SINE, 0.25 - 0.25), 1e-12);
    assertEquals(-1, DspMath.waveform(DspMath.Wave.SQUARE, 0.5), 1e-12);
    assertEquals(0, DspMath.waveform(DspMath.Wave.TRIANGLE, 0.25), 1e-12);
    assertEquals(0.75, DspMath.phaseStep(-1, 4), 1e-12);
    assertEquals(0.25, DspMath.phaseStep(5, 4), 1e-12);
  }

  @Test
  void fftSeparatesSumAndDifference() {
    int n = DspMath.FRAME_SIZE;
    double[] a = new double[n];
    double[] q = new double[n];
    for (int k = 0; k < n; k++) {
      a[k] = Math.cos(2 * Math.PI * 8000 * k / 128000)
          * Math.cos(2 * Math.PI * 12000 * k / 128000);
    }
    var spectrum = DspMath.spectrum(a, q, false);
    for (int bin : new int[] {-80, -16, 16, 80}) {
      assertEquals(0.25, spectrum[bin + n / 2], 1e-10);
      assertEquals(bin * 250, DspMath.binFrequency(bin + n / 2, n, 128000), 1e-10);
    }
    assertEquals(0, spectrum[n / 2], 1e-10);
    assertEquals(-12.0411998, DspMath.dbfs(0.25), 1e-6);
  }

  @Test
  void complexSpectrumKeepsFrequencySignWithHannWindow() {
    int n = DspMath.FRAME_SIZE;
    double[] i = new double[n], q = new double[n];
    for (int k = 0; k < n; k++) {
      double phase = -2 * Math.PI * k * 32 / n;
      i[k] = Math.cos(phase);
      q[k] = Math.sin(phase);
    }
    var spectrum = DspMath.spectrum(i, q, true);
    assertEquals(1, spectrum[n / 2 - 32], 1e-10);
    assertEquals(0, spectrum[n / 2 + 32], 1e-10);
    q[10] = Double.NaN;
    assertNull(DspMath.spectrum(i, q, true));
  }

  @Test
  void matchedPoleStepResponseAndInvalidParameters() {
    double rate = 128000, cutoff = 5000;
    double alpha = DspMath.lowPassAlpha(cutoff, rate);
    double y = 0;
    for (int k = 1; k <= 20; k++) {
      y = DspMath.lowPass(y, 1, alpha);
      assertEquals(1 - Math.exp(-2 * Math.PI * cutoff * k / rate), y, 1e-12);
    }
    assertTrue(Double.isNaN(DspMath.lowPassAlpha(0, rate)));
    assertTrue(Double.isNaN(DspMath.lowPassAlpha(rate, rate)));
    assertTrue(Double.isNaN(DspMath.phaseStep(1, 0)));
  }
}
