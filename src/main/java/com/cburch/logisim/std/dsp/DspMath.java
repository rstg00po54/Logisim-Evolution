/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 * https://github.com/logisim-evolution/
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

/** Sample-domain reference algorithms, independent of the GUI and simulation engine. */
final class DspMath {
  static final int FRAME_SIZE = 512;

  enum Wave { SINE, SQUARE, TRIANGLE, CONSTANT }

  private DspMath() {}

  static double wrap(double cycles) {
    return cycles - Math.floor(cycles);
  }

  static double waveform(Wave wave, double cycles) {
    double p = wrap(cycles);
    return switch (wave) {
      case SINE -> Math.cos(2 * Math.PI * p);
      case SQUARE -> p < 0.25 || p >= 0.75 ? 1 : -1;
      case TRIANGLE -> 1 - 4 * Math.min(p, 1 - p);
      case CONSTANT -> 1;
    };
  }

  static boolean validRate(double sampleRate) {
    return Double.isFinite(sampleRate) && sampleRate > 0;
  }

  static double phaseStep(double frequency, double sampleRate) {
    if (!validRate(sampleRate) || !Double.isFinite(frequency)) return Double.NaN;
    return wrap(frequency % sampleRate / sampleRate);
  }

  static double lowPassAlpha(double cutoff, double sampleRate) {
    if (!validRate(sampleRate) || !Double.isFinite(cutoff)
        || cutoff <= 0 || cutoff >= sampleRate / 2) return Double.NaN;
    // Matched-pole discretization of a first-order continuous-time RC model.
    return -Math.expm1(-2 * Math.PI * cutoff / sampleRate);
  }

  static double lowPass(double previous, double input, double alpha) {
    return previous + alpha * (input - previous);
  }

  /** Two-sided, fftshifted amplitude spectrum with coherent-gain correction. */
  static double[] spectrum(double[] i, double[] q, boolean hann) {
    int n = i.length;
    if (n < 2 || (n & (n - 1)) != 0 || q.length != n) {
      throw new IllegalArgumentException("FFT length must be a power of two");
    }
    double[] re = new double[n];
    double[] im = new double[n];
    double gain = 0;
    for (int k = 0; k < n; k++) {
      double w = hann ? 0.5 - 0.5 * Math.cos(2 * Math.PI * k / n) : 1;
      if (!Double.isFinite(i[k]) || !Double.isFinite(q[k])) return null;
      int reversed = Integer.reverse(k) >>> (32 - Integer.numberOfTrailingZeros(n));
      re[reversed] = i[k] * w;
      im[reversed] = q[k] * w;
      gain += w;
    }
    for (int len = 2; len <= n; len *= 2) {
      int half = len / 2;
      for (int base = 0; base < n; base += len) {
        for (int j = 0; j < half; j++) {
          double angle = -2 * Math.PI * j / len;
          double c = Math.cos(angle);
          double s = Math.sin(angle);
          int a = base + j;
          int b = a + half;
          double r = re[b] * c - im[b] * s;
          double v = re[b] * s + im[b] * c;
          re[b] = re[a] - r;
          im[b] = im[a] - v;
          re[a] += r;
          im[a] += v;
        }
      }
    }
    double[] result = new double[n];
    for (int k = 0; k < n; k++) {
      int bin = (k + n / 2) % n;
      result[k] = Math.hypot(re[bin], im[bin]) / gain;
    }
    return result;
  }

  static double binFrequency(int shiftedBin, int length, double sampleRate) {
    return (shiftedBin - length / 2) * sampleRate / length;
  }

  static double dbfs(double amplitude) {
    return 20 * Math.log10(Math.max(1e-12, amplitude));
  }
}
