/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.circuit;

import com.cburch.logisim.data.Location;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read-only inspection of the simulator's electrical connectivity, including splitter bits. */
public final class DebugConnectivity {
  private DebugConnectivity() {}

  public static Map<Location, List<Integer>> connectedBit(Circuit circuit, Location point, int bit) {
    var bundle = circuit.wires.getWireBundle(point);
    if (bundle == null || !bundle.isValid() || bundle.threads == null)
      throw new IllegalArgumentException("No valid electrical bundle at " + point);
    if (bit < 0 || bit >= bundle.threads.length)
      throw new IllegalArgumentException("Bit index outside bundle width");
    var thread = bundle.threads[bit].getRepresentative();
    var result = new HashMap<Location, List<Integer>>();
    for (int i = 0; i < thread.steps; i++) {
      for (var loc : thread.bundle[i].xpoints) {
        var bits = result.computeIfAbsent(loc, k -> new ArrayList<>());
        int index = thread.position[i];
        if (!bits.contains(index)) bits.add(index);
      }
    }
    result.values().forEach(bits -> bits.sort(Integer::compareTo));
    return result;
  }
}
