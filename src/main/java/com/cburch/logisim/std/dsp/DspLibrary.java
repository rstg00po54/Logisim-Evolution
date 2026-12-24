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

  @Override
  public List<Tool> getTools() {
    if (tools == null) {
      tools = List.of(new AddTool(new DspWaveSource()), new AddTool(new DspSource()),
          new AddTool(new DspNco()),
          new AddTool(new DspMixer()), new AddTool(new DspAdd()), new AddTool(new DspSubtract()),
          new AddTool(new DspLowPass()), new AddTool(new DspBitSource()),
          new AddTool(new DspSampleMux()), new AddTool(new DspBitToSample()),
          new AddTool(new DspThreshold()), new AddTool(new DspInstrument()),
          new AddTool(new DspAdc()), new AddTool(new DspDac()));
    }
    return tools;
  }
}
