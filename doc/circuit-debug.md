# Headless circuit debugger (V1)

This experimental interface uses the real Logisim simulation engine and does not modify or save the input .circ file. It works independently of the GUI.

## Build and run

```sh
bash gradlew shadowJar
JAR=$(find build/libs -name '*-all.jar' -print -quit)
java -Djava.awt.headless=true -cp "$JAR" com.cburch.logisim.gui.start.CircuitDebug src/test/resources/debug/passthrough.circ src/test/resources/debug/passthrough.txt
```

To test another circuit, replace the two file paths. An optional third argument selects a named circuit instead of the main circuit.

## Commands

One command per line; blank lines and # comments are ignored. Values and memory word addresses are hexadecimal (optional 0x prefix). Coordinates, port indices and tick counts are decimal.

| Command | Meaning |
|---|---|
| LIST [filter] [limit] | Discover components by type, label or hierarchical ID; default 100 rows, maximum 1000 |
| PORTS selector | Display port indices, positions, widths and values |
| READ selector port | Read a component port's resolved wire value |
| EXPECT selector port hex | Compare a known value; X/error fails |
| WIRE scope x y | Read wire at exact coordinate; / means top circuit, otherwise a subcircuit instance selector |
| SET selector hex | Drive a top-level input pin; settle the circuit |
| TICK n | Advance n simulator ticks, settling after each; not necessarily n CPU cycles |
| RESET | Start a fresh simulation state; ROM contents modified during this process may persist in memory |
| MEM_READ selector address | Read RAM/ROM word |
| MEM_WRITE selector address hex | Write RAM/ROM word and settle; never save to disk |
| MEM_EXPECT selector address hex | Assert memory word |

Selectors are exact labels if unique, or hierarchical coordinates such as /100,80/40,60. Duplicate labels or coordinate collisions fail instead of choosing arbitrarily. For labels containing spaces, use coordinates. The interface can read internal subcircuit ports without adding CPU output pins.

For a manual CPU clock connected to a root input, use SET CLK 0 then SET CLK 1 (adapt to the actual edge convention). For a Clock component, use TICK and confirm its configured high/low duration. RESET is a simulator-state reset, not necessarily the CPU's architectural reset sequence. If the design requires a reset pulse, explicitly drive its input pin. Memory addresses are Logisim word indices, not automatically CPU byte addresses.

Output is tab-separated. PASS and FAIL rows contain simulator tick, target, expected hex and actual hex. SUMMARY contains failure count and ticks. Exit 0 = no failed assertions, 1 = assertion failures, 2 = command/simulation error. No assertions means no verification of CPU behavior.

V1 limits output from discovery and caps commands and tick counts. For larger tests, redirect stdout to a report file, and share only SUMMARY, failures and targeted signal observations. Do not dump the whole circuit XML into chat.

## Current scope

The smoke test checks root-pin drive, port observation, wire observation, assertions and simulator reset. CPU-specific instruction encodings, register/PC/FLAGS mapping, edge sequencing, ROM/RAM and hierarchical/clock validation require additional fixtures and the actual circuit. Continuous waveform/VCD export and a reference ISA model are not part of V1.
