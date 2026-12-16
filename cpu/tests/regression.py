"""Independent architectural oracle for the implemented arithmetic/branch subset."""
import argparse
import pathlib
import subprocess
import sys

MASK = 0xFFFFFFFF
PC = "/570,620"
FLAGS = "/1545,1450"
ROM = "/895,770"
REGS = [
    f"/850,1230/-570,{bank}/{x},{y}"
    for bank in (-200, -70)
    for x, y in [(-1130, -730), (-1130, -630), (-1130, -530), (-1130, -430),
                 (-1125, -330), (-1125, -230), (-1125, -130), (-1125, -30)]
]

def signed(x, bits):
    return x - (1 << bits) if x & (1 << (bits - 1)) else x

def imm(op, rd, ra, value):
    return ((value & 0xFFFF) << 16) | (ra << 12) | (rd << 8) | op

def branch(op, offset):
    return ((offset & 0xFFFFFF) << 8) | op

def condition(op, flags):
    v, c, n, z = (bool(flags & (1 << i)) for i in (3, 2, 1, 0))
    lt = n != v
    return {
        0x80: True, 0x82: z, 0x83: not z, 0x84: lt, 0x85: not lt,
        0x86: not z and not lt, 0x87: z or lt, 0x88: not c, 0x89: c,
        0x8A: c and not z, 0x8B: not c or z, 0x8C: c, 0x8D: not c,
    }[op]

def model(words, cycles):
    regs = [0] * 16
    pc = flags = 0
    for _ in range(cycles):
        assert pc % 4 == 0 and 0 <= pc // 4 < len(words), f"Oracle PC out of program: {pc:x}"
        word = words[pc // 4]
        op, rd, ra, rb = word & 255, (word >> 8) & 15, (word >> 12) & 15, (word >> 16) & 15
        nxt = (pc + 4) & MASK
        if op in (0x10, 0x11, 0x12, 0x13):
            a = regs[ra]
            b = regs[rb] if op in (0x10, 0x12) else signed(word >> 16, 16) & MASK
            subtract = op in (0x12, 0x13)
            raw = a - b if subtract else a + b
            result = raw & MASK
            carry = a >= b if subtract else raw > MASK
            signed_raw = signed(a, 32) - signed(b, 32) if subtract else signed(a, 32) + signed(b, 32)
            overflow = not -(1 << 31) <= signed_raw < (1 << 31)
            flags = (int(overflow) << 3) | (int(carry) << 2) | ((result >> 31) << 1) | int(result == 0)
            regs[rd] = result
        elif op == 0x81:
            nxt = regs[ra]
        elif 0x80 <= op <= 0x8D:
            if condition(op, flags):
                nxt = (pc + 4 * signed(word >> 8, 24)) & MASK
        else:
            raise ValueError(f"Unsupported opcode {op:02x}")
        pc = nxt
        yield pc, tuple(regs), flags

# Machine code transcribed from cpu/README.md (manual v0.2 baseline).
MANUAL = [
    ("je", "00051111 00000282 00032211 00051113 00000282 00073311 00000080", 6, 0x18, {1:0, 2:3, 3:0}),
    ("jlt-jge", "00011113 00000285 00000284 00072211 00000080", 5, 0x10, {1:MASK, 2:0}),
    ("jgt-jle", "00051111 00000487 00000286 00073311 00032211 00000080", 5, 0x14, {1:5, 2:3, 3:0}),
    ("jltu-jgeu", "00011113 00000489 00000288 00073311 00032211 00000080", 5, 0x14, {1:MASK, 2:3, 3:0}),
    ("jgtu-jleu", "00051111 00011113 0000048B 0000028A 00073311 00032211 00000080", 6, 0x18, {1:4, 2:3, 3:0}),
    ("jc-jnc", "00011113 0000088C 0000028D 00073311 00011113 0000048D 0000028C 00074411 00032211 00000080", 8, 0x24, {1:MASK-1, 2:3, 3:0, 4:0}),
    ("jmpr", "000C1111 00001081 00072211 00033311 00000080", 4, 0x10, {1:12, 2:0, 3:3}),
    ("equal", "00001113 00000786 0000068A 00000287 00073311 0000028B 00074411 00032211 00000080", 7, 0x20, {1:0, 2:3, 3:0, 4:0}),
]

def cases():
    for name, code, cycles, final_pc, final_regs in MANUAL:
        words = [int(w, 16) for w in code.split()]
        pc, regs, _ = list(model(words, cycles))[-1]
        assert pc == final_pc and all(regs[i] == v for i, v in final_regs.items()), name
        yield name, words, cycles
    for op in range(0x82, 0x8E):
        for start in (0, 1, 2):
            # 0-1: borrow/negative, 1-1: zero, 2-1: positive/no borrow.
            words = [imm(0x11, 1, 1, start), imm(0x13, 1, 1, 1), branch(op, 2),
                     imm(0x11, 2, 2, 7), branch(0x80, 0)]
            yield f"branch-{op:02x}-input-{start}", words, 5
    # R0 is writable in this ISA. Write unique values to all 16 registers.
    words = [imm(0x11, i, i, i+1) for i in range(16)]
    # ADD R3,R1,R9 and SUB R10,R3,R1 exercise both banks in both directions.
    words += [(9<<16)|(1<<12)|(3<<8)|0x10, (1<<16)|(3<<12)|(10<<8)|0x12, branch(0x80,0)]
    yield "all-registers-cross-bank", words, len(words)
    yield "negative-jmp", [0x00011111, 0x00012211, 0x00012211, 0xFFFFFE80], 13
    # Reach signed minimum using only ADDI and ADD (no direct injection).
    words = [imm(0x11, 1, 1, -32768)] + [(1<<16)|(1<<12)|(1<<8)|0x10]*16
    words += [imm(0x13, 1, 1, 1), branch(0x84,2), imm(0x11,2,2,7), branch(0x80,0)]
    yield "signed-overflow-branch", words, len(words)

def commands(words, cycles):
    out = ["RESET"]
    out += [f"MEM_WRITE {ROM} {i:x} {w:08x}" for i,w in enumerate(words)]
    out += [f"MEM_EXPECT {ROM} {i:x} {w:08x}" for i,w in enumerate(words)]
    def check(pc, regs, flags):
        out.append(f"EXPECT {PC} 0 {pc:08x}")
        out.extend(f"EXPECT {r} 0 {v:08x}" for r,v in zip(REGS,regs))
        out.append(f"EXPECT {FLAGS} 0 {flags:02x}")
    check(0, [0]*16, 0)
    for pc, regs, flags in model(words, cycles):
        out.append("TICK 1")
        check(pc, regs, flags)
        out.append("TICK 1")
        check(pc, regs, flags)
    return "\n".join(out) + "\n"

def diagnose(words, cycles, lines):
    """Describe the earliest failed observation in architectural terms."""
    snapshots = [(0, tuple([0]*16), 0), *model(words, cycles)]
    names = {PC: "PC", FLAGS: "FLAGS", **{r: f"R{i}" for i,r in enumerate(REGS)}}
    failures = []
    for line in lines:
        parts = line.split("\t")
        if len(parts) != 5 or parts[0] != "FAIL":
            continue
        tick = int(parts[1])
        target = parts[2]
        name = names.get(target.rsplit(":", 1)[0], target)
        failures.append((tick, name, parts[3], parts[4], target))
    if not failures:
        return
    tick = min(f[0] for f in failures)
    cycle = (tick + 1) // 2
    if cycle and cycle <= cycles:
        pc = snapshots[cycle-1][0]
        word = words[pc//4] if pc % 4 == 0 and pc//4 < len(words) else None
        print(f"FIRST_MISMATCH tick={tick} cycle={cycle} edge={'rising' if tick%2 else 'falling'} prior_expected_pc={pc:08x} instruction={word:08x}" if word is not None else f"FIRST_MISMATCH tick={tick} cycle={cycle} prior_expected_pc={pc:08x}", flush=True)
    else:
        print(f"FIRST_MISMATCH tick={tick} before instruction execution", flush=True)
    for _, name, expected, actual, target in [f for f in failures if f[0] == tick][:8]:
        print(f"  {name}: expected={expected} actual={actual} selector={target}", flush=True)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("jar")
    parser.add_argument("--out", default="cpu-regression")
    args = parser.parse_args()
    out = pathlib.Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    failed = total = passed_asserts = 0
    for name, words, cycles in cases():
        total += 1
        cmd = out / f"{name}.txt"
        log = out / f"{name}.tsv"
        cmd.write_text(commands(words, cycles), encoding="utf-8")
        try:
            proc = subprocess.run(["java", "-Djava.awt.headless=true", "-cp", args.jar,
                "com.cburch.logisim.gui.start.CircuitDebug", "cpu/cpu.circ", str(cmd)],
                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=40)
            report, code = proc.stdout, proc.returncode
        except subprocess.TimeoutExpired as exc:
            report, code = (exc.stdout or b"").decode(errors="replace"), 124
        log.write_text(report, encoding="utf-8")
        lines = report.splitlines()
        passes = sum(x.startswith("PASS\t") for x in lines)
        passed_asserts += passes
        expected = sum(x.startswith(("EXPECT ", "MEM_EXPECT ")) for x in cmd.read_text().splitlines())
        ok = code == 0 and passes == expected and any(x.startswith("SUMMARY\tfailed=0\t") for x in lines)
        print(f"{'PASS' if ok else 'FAIL'} {name}: {passes}/{expected} assertions, exit={code}", flush=True)
        if not ok:
            failed += 1
            diagnose(words, cycles, lines)
            errors = [x for x in lines if x.startswith(("FAIL\t", "ERROR\t"))]
            print("\n".join(errors[:4] or lines[-4:]), flush=True)
    print(f"REGRESSION_SUMMARY cases={total} failed={failed} passed_assertions={passed_asserts}")
    return int(failed != 0)

if __name__ == "__main__":
    sys.exit(main())
