/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import com.cburch.logisim.tools.AddTool;
import com.cburch.logisim.tools.Library;
import com.cburch.logisim.tools.Tool;
import java.util.List;

/** Sampled RF/DSP blocks. This is not a continuous-time circuit solver. */
public final class DspLibrary extends Library {
  public static final String _ID = "RF-DSP";

  private List<Tool> tools;

  @Override
  public String getDisplayName() {
    return "RF / DSP";
  }

  // Keep full factory names for descriptions and on-canvas placement previews.
  private static AddTool palette(DspComponent factory, String caption) {
    return new AddTool(factory) {
      @Override
      public String getDisplayName() {
        return caption;
      }

      @Override
      public String getDescription() {
        return getFactory().getDisplayName();
      }
    };
  }

  @Override
  public List<Tool> getTools() {
    if (tools == null) {
      tools = List.of(
          palette(new DspWaveSource(), "波形源"),
          palette(new DspSource(), "IQ 信号源"),
          palette(new DspNco(), "NCO"),
          palette(new DspMixer(), "混频器"),
          palette(new DspAdd(), "加法器"),
          palette(new DspSubtract(), "减法器"),
          palette(new DspLowPass(), "低通滤波"),
          palette(new DspBitSource(), "数据源"),
          palette(new DspSampleMux(), "选择器"),
          palette(new DspBitToSample(), "位映射"),
          palette(new DspThreshold(), "比较器"),
          palette(new DspInstrument(), "示波器"),
          palette(new DspAdc(), "ADC"),
          palette(new DspDac(), "DAC"));
    }
    return tools;
  }
}
