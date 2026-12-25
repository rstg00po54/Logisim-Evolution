/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import static com.cburch.logisim.util.StringUtil.constantGetter;

import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;

/** Instantaneous or windowed signal decisions with a held digital output. */
public final class DspThreshold extends DspComponent implements com.cburch.logisim.circuit.TickAware {
  public static final String _ID = "DspThreshold";
  static final Attribute<Double> THRESHOLD =
      Attributes.forDouble("threshold", constantGetter("判决阈值"));

  enum Detection { LEVEL, ABS, PEAK, RMS, FREQ, FSK }
  static final Attribute<Detection> DETECTION =
      Attributes.forOption("detection", constantGetter("检测模式"), Detection.values());
  static final Attribute<Integer> LENGTH =
      Attributes.forIntegerRange("decisionSamples", constantGetter("检测窗口 (采样点)"), 2, 65536);
  static final Attribute<Double> SPLIT =
      Attributes.forDouble("frequencyThreshold", constantGetter("FREQ 分界频率 (Hz)"));
  static final Attribute<Double> F0 =
      Attributes.forDouble("toneZero", constantGetter("FSK 数字 0 频率 (Hz)"));
  static final Attribute<Double> F1 =
      Attributes.forDouble("toneOne", constantGetter("FSK 数字 1 频率 (Hz)"));

  public static boolean changesPanel(Attribute<?> attr) {
    return attr == DETECTION;
  }

  // Only filter the editor. All settings stay available to XML, undo and simulation.
  public static boolean hideSetting(AttributeSet attrs, Attribute<?> attr) {
    if (attr != THRESHOLD && attr != LENGTH && attr != SPLIT && attr != F0 && attr != F1) {
      return false;
    }
    if (!attrs.containsAttribute(DETECTION)) return false;
    var mode = attrs.getValue(DETECTION);
    if (mode == null) return true;
    if (attr == THRESHOLD) return mode == Detection.FSK;
    if (attr == LENGTH) return mode == Detection.LEVEL || mode == Detection.ABS;
    if (attr == SPLIT) return mode != Detection.FREQ;
    return mode != Detection.FSK;
  }

  public static String settingName(AttributeSet attrs, Attribute<?> attr) {
    if (attr == THRESHOLD && attrs.containsAttribute(DETECTION)
        && attrs.getValue(DETECTION) == Detection.FREQ) return "过阈值检测电平";
    return attr.getDisplayName();
  }

  private static final class Data extends ClockedData {
    Detection mode;
    boolean pending;
    Value result = Value.UNKNOWN;
    int count, length, crossings;
    double rate, threshold, f0, f1, split, previous, peak, sum;
    double coeff0, coeff1, a0, b0, a1, b1;

    void clearWindow() {
      count = crossings = 0;
      peak = sum = a0 = b0 = a1 = b1 = 0;
    }

    void accept(double x) {
      switch (mode) {
        case PEAK -> peak = Math.max(peak, Math.abs(x));
        case RMS -> sum += x * x;
        case FREQ -> {
          if (count > 0 && (previous >= threshold) != (x >= threshold)) crossings++;
          previous = x;
        }
        case FSK -> {
          // Two Goertzel filters, one per configurable tone. Compare phase-independent energy.
          double next0 = x + coeff0 * a0 - b0;
          double next1 = x + coeff1 * a1 - b1;
          b0 = a0;
          a0 = next0;
          b1 = a1;
          a1 = next1;
        }
        default -> throw new IllegalStateException();
      }
      if (++count < length) return;
      boolean high = switch (mode) {
        case PEAK -> peak >= threshold;
        case RMS -> Math.sqrt(sum / length) >= threshold;
        case FREQ -> crossings * rate / (2.0 * (length - 1)) >= split;
        case FSK -> a1 * a1 + b1 * b1 - coeff1 * a1 * b1
            > a0 * a0 + b0 * b0 - coeff0 * a0 * b0;
        default -> throw new IllegalStateException();
      };
      result = high ? Value.TRUE : Value.FALSE;
      clearWindow();
    }
  }

  public DspThreshold() {
    super(_ID, "信号阈值比较器", "CMP", 100, 50);
    setAttributes(new Attribute<?>[] {DETECTION, THRESHOLD, LENGTH, SPLIT, F0, F1},
        new Object[] {Detection.LEVEL, 0.0, 512, 210000.0, 20000.0, 400000.0});
    setPorts(new Port[] {
        input(0, 20, "Input sample (float32)"),
        port(100, 10, Port.OUTPUT, BitWidth.ONE, "Digital output"),
        output(100, 30, "Output as float32 (0 or 1)")
    });
  }

  @Override
  public boolean tick(com.cburch.logisim.circuit.CircuitState circuit, int ticks,
      com.cburch.logisim.comp.Component component) {
    if ((ticks & 1) == 0) return false;
    var mode = component.getAttributeSet().getValue(DETECTION);
    if (mode == Detection.LEVEL || mode == Detection.ABS) return false;
    var state = circuit.getReusableInstanceState(component);
    var data = (Data) state.getData();
    if (data == null) {
      data = new Data();
      state.setData(data);
    }
    data.pending = true;
    return true;
  }

  private static void output(InstanceState state, Value bit) {
    state.setPort(1, bit, 1);
    state.setPort(2, bit == Value.TRUE ? encode(1) : bit == Value.FALSE ? encode(0)
        : bit.isErrorValue() ? ERROR : UNKNOWN, 1);
  }

  @Override
  public void propagate(InstanceState state) {
    var mode = state.getAttributeValue(DETECTION);
    var input = state.getPortValue(0);
    double x = number(input);
    double threshold = state.getAttributeValue(THRESHOLD);
    var data = (Data) state.getData();
    if (mode == Detection.LEVEL || mode == Detection.ABS) {
      if (data != null) {
        data.mode = null;
        data.pending = false;
      }
      if (!Double.isFinite(threshold) || !Double.isFinite(x)) {
        output(state, !Double.isFinite(threshold) || invalid(input) == ERROR
            ? Value.createError(BitWidth.ONE) : Value.UNKNOWN);
      } else {
        output(state, (mode == Detection.ABS ? Math.abs(x) : x) >= threshold
            ? Value.TRUE : Value.FALSE);
      }
      return;
    }
    if (data == null) {
      data = new Data();
      state.setData(data);
    }
    boolean edge = data.pending;
    data.pending = false;
    int length = state.getAttributeValue(LENGTH);
    double rate = sampleRate(state);
    double f0 = state.getAttributeValue(F0);
    double f1 = state.getAttributeValue(F1);
    double split = state.getAttributeValue(SPLIT);
    if (!DspMath.validRate(rate) || (mode != Detection.FSK && !Double.isFinite(threshold))
        || (mode == Detection.FREQ && !(split > 0 && split < rate / 2))
        || (mode == Detection.FSK && !(f0 > 0 && f0 < rate / 2 && f1 > 0 && f1 < rate / 2 && f0 != f1))) {
      data.mode = null;
      output(state, Value.createError(BitWidth.ONE));
      return;
    }
    if (data.mode != mode || data.length != length || data.rate != rate
        || (mode != Detection.FSK && data.threshold != threshold)
        || (mode == Detection.FREQ && data.split != split)
        || (mode == Detection.FSK && (data.f0 != f0 || data.f1 != f1))) {
      data.clearWindow();
      data.result = Value.UNKNOWN;
      data.mode = mode;
      data.length = length;
      data.rate = rate;
      data.threshold = threshold;
      data.split = split;
      data.f0 = f0;
      data.f1 = f1;
      data.coeff0 = 2 * Math.cos(2 * Math.PI * f0 / rate);
      data.coeff1 = 2 * Math.cos(2 * Math.PI * f1 / rate);
    }
    if (edge) {
      if (Double.isFinite(x)) data.accept(x);
      else {
        data.clearWindow();
        data.result = invalid(input) == ERROR ? Value.createError(BitWidth.ONE) : Value.UNKNOWN;
      }
    }
    output(state, data.result);
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    var mode = painter.getAttributeValue(DETECTION);
    String detail = switch (mode) {
      case FSK, FREQ -> "N=" + painter.getAttributeValue(LENGTH);
      default -> String.format(java.util.Locale.ROOT, ">= %.3g", painter.getAttributeValue(THRESHOLD));
    };
    block(painter, mode == Detection.LEVEL ? "CMP" : mode.name(), detail);
    labelPort(painter, 0, "IN", Direction.EAST);
    labelPort(painter, 1, "BIT", Direction.WEST);
    labelPort(painter, 2, "MON", Direction.WEST);
  }
}
