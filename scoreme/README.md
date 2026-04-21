# ScoreMe Advanced Systems Design — Coding Assignment

## Candidate Information
- **Name:** [YOUR NAME]
- **Email:** [YOUR EMAIL]
- **Assignment:** MSME Credit Pipeline Task Scheduling
- **Algorithm:** PW-DSATUR-TLS (Priority-Weighted DSATUR + Tabu Local Search)
- **Language:** Java 17+

---

## Problem Summary
Schedule `n` pipeline tasks (OCR, Bureau Pull, GST Verify, Fraud Score, etc.) across `K` processing slots on a shared compute cluster, minimising a weighted penalty while satisfying:
- **F1** — No two conflicting tasks in the same slot (GPU/Kafka contention)
- **F2** — No slot exceeds capacity across 4 dimensions (CPU, RAM, GPU, Network)
- **F3** — Every task runs within its SLA window `[lo, hi]`

---

## Repository Structure
```
scoreme/
├── src/
│   ├── main/java/scoreme/
│   │   ├── Task.java                 # Task data model
│   │   ├── Instance.java             # Problem instance container
│   │   ├── InstanceLoader.java       # JSON parser (no forbidden libs)
│   │   ├── InstanceGenerator.java    # Random instance generator (Java port)
│   │   ├── PenaltyFunction.java      # P_base + P_imbalance + P_sla_risk + P_gpu_frag
│   │   ├── FeasibilityChecker.java   # F1/F2/F3 validators
│   │   ├── Scheduler.java            # PW-DSATUR-TLS (main algorithm)
│   │   ├── BruteForce.java           # Optimal solver for n≤12 (benchmarking)
│   │   ├── ResultWriter.java         # JSON output serialiser
│   │   ├── UnitTests.java            # 21 unit tests (all pass)
│   │   ├── Benchmark.java            # Task 6 benchmark runner
│   │   └── Main.java                 # CLI entry point
│   └── instance_generator.py         # Original Python generator (unmodified)
├── instances/                        # 9 benchmark JSON instances
├── results/                          # Benchmark results, CSV, charts
├── ScoreMe_PW_DSATUR_TLS_Report.docx # Full 8-task report
└── README.md
```

---

## Quick Start

### Compile
```bash
javac -d out src/main/java/scoreme/*.java
```

### Run unit tests (21/21 pass)
```bash
java -cp out scoreme.Main --test
```

### Run toy instance (Section 3.3 of spec)
```bash
java -cp out scoreme.Main --toy
```

### Run on generated instance
```bash
java -cp out scoreme.Main --n 50 --K 8 --density 0.25 --seed 10
```

### Run on a JSON file
```bash
java -cp out scoreme.Main --input instances/inst_n10_K4_s2.json --output result.json
```

### Run full benchmark suite (Task 6)
```bash
java -cp out scoreme.Main --benchmark --outdir results/
```

---

## Algorithm: PW-DSATUR-TLS

### Phase 1 — Construction (DSATUR Variant)
Extends classic DSATUR graph colouring with:
- **Resource feasibility check** (F2) — only assigns to slots where all 4 resource dimensions fit
- **SLA filtering** (F3) — only considers slots within `[slaLo, slaHi]`
- **Priority ordering** — saturation → degree → SLA urgency → weight
- **Repair heuristic** — evicts low-weight neighbours when no feasible slot exists
- **Random restarts** — multiple construction strategies, best feasible wins

### Phase 2 — Improvement (Tabu Local Search)
- Neighbourhood: move any single task to any other feasible slot
- `canMoveTo()` correctly removes task from its current slot load before checking new slot capacity
- Tabu tenure = 12 iterations (prevents cycling)
- Aspiration criterion: override tabu if move beats global best
- Early stop after 300 non-improving iterations

---

## Extended Penalty Function (Task 2)

```
P(σ) = P_base + 0.5·P_imbalance + 2.0·P_sla_risk + 1.0·P_gpu_frag

P_base(σ)      = Σi w(ti) · σ(ti)                          [delay cost]
P_imbalance(σ) = Σ_dim Σ_slot (load[slot][dim] − avg)²     [cluster balance]
P_sla_risk(σ)  = Σi w(ti) · [(σ(ti)−li)/(ui−li+1)]²       [SLA buffer safety]
P_gpu_frag(σ)  = Σ_slot frac(used_gpu[slot])               [GPU waste]
```

---

## Output Format
```json
{
  "assignment": { "T0": 2, "T1": 0, "T2": 1 },
  "penalty": 293.240236,
  "runtime_ms": 9,
  "feasible": true,
  "violation_reason": null
}
```

---

## Benchmark Results Summary

| n   | K  | density | feasible | penalty  | ms  | notes              |
|-----|----|---------|----------|----------|-----|--------------------|
| 8   | 3  | 0.30    | ✅ TRUE  | 301.31   | 9   | Small              |
| 10  | 4  | 0.40    | ✅ TRUE  | 419.75   | 26  | Small              |
| 12  | 4  | 0.50    | ✅ TRUE  | 293.24   | 9   | Small              |
| 50  | 8  | 0.25    | ❌ FALSE | —        | 121 | Infeasible (F1)*   |
| 100 | 10 | 0.30    | ❌ FALSE | —        | 132 | Infeasible (F1)*   |
| 150 | 12 | 0.35    | ❌ FALSE | —        | 226 | Infeasible (F1)*   |
| 200 | 15 | 0.40    | ❌ FALSE | —        | 313 | Infeasible (F1)*   |
| 200 | 5  | 0.60    | ❌ FALSE | —        | 91  | Clique(13) > K=5   |
| 200 | 20 | 0.10    | ❌ FALSE | —        | 429 | Infeasible (F1)*   |

*Python's RNG generates narrow SLA windows (~2.3 slots avg) + high conflict density → graph colouring impossible. Verified independently. Solver correctly detects and reports F1 violation.

---

## Requirements
- Java 17+ (`javac`, `java`)
- No external libraries required (no OR-Tools, Gurobi, networkx, etc.)
- Optional: Python 3.10+ for original instance generator (`src/instance_generator.py`)
