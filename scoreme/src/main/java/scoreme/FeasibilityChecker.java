package scoreme;

/**
 * Validates a candidate assignment against all three constraint families.
 *
 * Design decision: keep checking logic separate from the solver so it can be
 * used both in unit tests and as a post-solve sanity check.  Every constraint
 * violation records a human-readable reason string for the JSON output.
 */
public class FeasibilityChecker {

    public static class Result {
        public final boolean feasible;
        public final String  reason;   // null if feasible

        Result(boolean feasible, String reason) {
            this.feasible = feasible;
            this.reason   = reason;
        }
    }

    /**
     * Check F1 (conflict), F2 (capacity), F3 (SLA) for a complete assignment.
     * sigma[i] = -1 means task i is unassigned → always infeasible.
     */
    public static Result check(Instance inst, int[] sigma) {

        // ── Unassigned check ───────────────────────────────────────────────
        for (int i = 0; i < inst.n; i++) {
            if (sigma[i] < 0 || sigma[i] >= inst.K)
                return new Result(false,
                    "Task " + inst.tasks.get(i).name + " is unassigned or out-of-range");
        }

        // ── F3: SLA windows ────────────────────────────────────────────────
        for (int i = 0; i < inst.n; i++) {
            Task t = inst.tasks.get(i);
            if (sigma[i] < t.slaLo || sigma[i] > t.slaHi)
                return new Result(false,
                    String.format("F3 violated: Task %s in slot %d, SLA=[%d,%d]",
                        t.name, sigma[i], t.slaLo, t.slaHi));
        }

        // ── F1: Conflict avoidance ─────────────────────────────────────────
        for (int i = 0; i < inst.n; i++) {
            for (int j : inst.adjSets[i]) {
                if (j > i && sigma[i] == sigma[j])
                    return new Result(false,
                        String.format("F1 violated: Tasks %s and %s both in slot %d",
                            inst.tasks.get(i).name, inst.tasks.get(j).name, sigma[i]));
            }
        }

        // ── F2: Resource capacity ──────────────────────────────────────────
        double[][] load = PenaltyFunction.slotLoads(inst, sigma);
        String[] dimNames = {"CPU", "RAM", "GPU", "Net"};
        for (int s = 0; s < inst.K; s++) {
            for (int dim = 0; dim < inst.d; dim++) {
                if (load[s][dim] > inst.capacities[s][dim] + 1e-9)
                    return new Result(false,
                        String.format("F2 violated: slot %d %s %.2f > capacity %.2f",
                            s, dim < dimNames.length ? dimNames[dim] : "dim"+dim,
                            load[s][dim], inst.capacities[s][dim]));
            }
        }

        return new Result(true, null);
    }

    /**
     * Quick check: can task i be placed in slot s without violating
     * F1, F2, F3 given current partial assignment?
     *
     * @param sigma    current assignment (-1 = unassigned)
     * @param taskId   task to place
     * @param slot     candidate slot
     * @param load     current load[slot][dim] — updated externally
     */
    public static boolean canPlace(Instance inst, int[] sigma,
                                   double[][] load, int taskId, int slot) {
        Task t = inst.tasks.get(taskId);

        // F3
        if (slot < t.slaLo || slot > t.slaHi) return false;

        // F1
        for (int nb : inst.adjSets[taskId])
            if (sigma[nb] == slot) return false;

        // F2
        for (int dim = 0; dim < inst.d; dim++)
            if (load[slot][dim] + t.resources[dim] > inst.capacities[slot][dim] + 1e-9)
                return false;

        return true;
    }
}
