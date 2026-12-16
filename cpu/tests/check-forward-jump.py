import sys

# Regs8 is instantiated twice, so its local R1 label is not globally unique.
# This initial test checks that exactly one bank's local R1 changed from zero to 3.
# It deliberately does not claim to have verified which physical bank is R0..R7.
ids = (
    "/850,1230/-570,-200/-1130,-630",
    "/850,1230/-570,-70/-1130,-630",
)
observed = {}
for line in open(sys.argv[1], encoding="utf-8"):
    cols = line.rstrip("\n").split("\t")
    if len(cols) == 5 and cols[0] == "READ" and cols[1] == "8" and cols[2] in ids and cols[3] == "0":
        observed[cols[2]] = cols[4]
assert set(observed) == set(ids), f"Missing final register observations: {observed}"
assert sorted(int(v, 16) for v in observed.values()) == [0, 3], f"Unexpected two-bank R1 values: {observed}"
print(f"PASS provisional register-bank check: {observed}")
