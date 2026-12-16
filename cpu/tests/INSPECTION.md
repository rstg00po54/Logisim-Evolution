# Circuit inspection commands

Run the existing CircuitDebug entry point against a .circ file and a command script.

- NET selector port bit [limit]: same-circuit electrical net, including splitter bit mapping and tunnels.
- TRACE selector port bit [limit]: same-circuit nets plus exact subcircuit instance pin mappings in both directions. TRACE rows contain the instance path, port, bit, port direction, component type, label and resolved port value. BRIDGE rows identify hierarchy crossings. TRACE_STOP reports invalid or absent nets. TRACE_TOTAL reports visited count and truncation.
- PNG scope x y width height filename: native Logisim image of a selected region.
- PNG_AUTO scope filename: image of the full selected circuit with a 40-unit margin; the existing image size limit applies.

Scope / means the main circuit. Other scopes are hierarchical subcircuit instance paths. Coordinates are Logisim world coordinates. These are inspection-only operations. TRACE does not follow functional dependencies through gates, ALUs, multiplexers or registers and does not by itself prove the cause of a CPU mismatch. Use the actual port values and instruction trace to narrow the fault.

Example for the current CPU baseline:
    TRACE /1515,830 7 0 100
    TRACE /850,1230/-680,-30 0 0 100
    PNG_AUTO /850,1230 circuit-debug-regs16-full.png

The first two commands inspect REG_WE across the decoder, register-file instance boundary and its internal circuitry. Coordinate-based selectors must be revalidated if the circuit layout changes.
