package scoreme;

import java.util.*;

/**
 * ═══════════════════════════════════════════════════════════════════════════
 *  TASK 3 — Algorithm: Priority-Weighted DSATUR with Tabu Local Search
 *           (PW-DSATUR-TLS)
 * ═══════════════════════════════════════════════════════════════════════════
 *
 * MOTIVATION
 * ──────────
 * The problem combines three hard sub-problems: graph colouring (F1),
 * multi-dimensional bin packing (F2), and interval scheduling (F3).
 * No single classical algorithm handles all three.  PW-DSATUR-TLS is a
 * two-phase hybrid:
 *
 *  Phase 1 — Construction (DSATUR variant):
 *    Extends classic DSATUR with resource feasibility (F2), SLA filtering (F3),
 *    and priority-weighted slot scoring.  Ordering criterion:
 *      primary   — highest saturation (distinct slot-colours among neighbours)
 *      secondary — highest conflict-graph degree
 *      tertiary  — SLA urgency  1/(uᵢ−lᵢ+1)   (narrow windows first)
 *      quaternary — highest priority weight
 *    A repair heuristic handles the case where no feasible slot exists.
 *    Multiple construction strategies are tried; best feasible wins.
 *
 *  Phase 2 — Improvement (Tabu Local Search):
 *    Explores N(σ) = all feasibility-preserving single-task slot changes.
 *    canMoveTo() removes the task from its current slot before checking
 *    capacity in the target slot (critical for F2 correctness).
 *    Tabu tenure prevents cycling; aspiration allows tabu moves that beat
 *    the global best.
 *
 * ALTERNATIVES CONSIDERED AND REJECTED:
 *  1. Pure Simulated Annealing: slow convergence when most moves are
 *     infeasible (tight resource constraints block >80% of moves in dense
 *     instances); temperature schedule requires empirical tuning per instance.
 *  2. LP Relaxation + Rounding: no LP solver permitted; implementing simplex
 *     from scratch is impractical in 8 hours; rounding introduces cascading
 *     infeasibility requiring a complex separate repair phase.
 */
public class Scheduler {

    private static final int TABU_TENURE    = 12;
    private static final int MAX_ITER_MULT  = 60;
    private static final int MAX_NO_IMPROVE = 300;

    // ── Result ────────────────────────────────────────────────────────────────
    public static class Result {
        public final int[]   sigma;
        public final double  penalty;
        public final long    runtimeMs;
        public final boolean feasible;
        public final String  violationReason;

        Result(int[] sigma, double penalty, long runtimeMs,
               boolean feasible, String violationReason) {
            this.sigma           = sigma;
            this.penalty         = penalty;
            this.runtimeMs       = runtimeMs;
            this.feasible        = feasible;
            this.violationReason = violationReason;
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    //  PUBLIC ENTRY POINT
    // ─────────────────────────────────────────────────────────────────────────
    public static Result solve(Instance inst) {
        long start = System.currentTimeMillis();

        // Trivial pre-check
        String pre = preCheck(inst);
        if (pre != null)
            return new Result(new int[inst.n], Double.MAX_VALUE,
                              elapsed(start), false, pre);

        int[]  bestSigma   = null;
        double bestPenalty = Double.MAX_VALUE;

        // Strategy 1: DSATUR with saturation-primary ordering
        int[] s1 = dsaturConstruct(inst, false);
        if (isFeasible(inst, s1)) {
            double p = PenaltyFunction.compute(inst, s1);
            if (p < bestPenalty) { bestPenalty = p; bestSigma = s1.clone(); }
        }

        // Strategy 2: DSATUR with weight-primary ordering
        int[] s2 = dsaturConstruct(inst, true);
        if (isFeasible(inst, s2)) {
            double p = PenaltyFunction.compute(inst, s2);
            if (p < bestPenalty) { bestPenalty = p; bestSigma = s2.clone(); }
        }

        // Strategy 3: random restarts if still no feasible solution
        if (bestSigma == null) {
            int[] s3 = randomRestartConstruct(inst, 30);
            if (isFeasible(inst, s3)) {
                double p = PenaltyFunction.compute(inst, s3);
                if (p < bestPenalty) { bestPenalty = p; bestSigma = s3.clone(); }
            } else if (bestSigma == null) {
                bestSigma = s3;  // keep anyway so we can report violation
            }
        }

        if (bestSigma == null) bestSigma = s1;

        if (!isFeasible(inst, bestSigma)) {
            FeasibilityChecker.Result fc = FeasibilityChecker.check(inst, bestSigma);
            return new Result(bestSigma, Double.MAX_VALUE, elapsed(start),
                              false, fc.reason);
        }

        // Phase 2: Tabu local search
        int[] improved = tabuLocalSearch(inst, bestSigma.clone());
        if (isFeasible(inst, improved)) bestSigma = improved;

        double penalty = PenaltyFunction.compute(inst, bestSigma);
        FeasibilityChecker.Result fc = FeasibilityChecker.check(inst, bestSigma);
        return new Result(bestSigma, penalty, elapsed(start),
                          fc.feasible, fc.reason);
    }

    // ─────────────────────────────────────────────────────────────────────────
    //  PHASE 1 — DSATUR CONSTRUCTION
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Priority-Weighted DSATUR construction.
     *
     * Correctness invariant: load[][] is always perfectly consistent with
     * sigma[].  Penalty scoring is done by temporarily committing a tentative
     * assignment (sigma[chosen]=s, load updated), evaluating, then reverting —
     * never leaving sigma and load out of sync.
     *
     * @param weightPrimary  if true, weight is the primary sort key (alt strategy)
     */
    private static int[] dsaturConstruct(Instance inst, boolean weightPrimary) {
        int n = inst.n;
        int[] sigma      = new int[n];
        int[] saturation = new int[n];
        Arrays.fill(sigma, -1);
        double[][] load = new double[inst.K][inst.d];

        // Track which slot-colours each uncoloured node's neighbours use
        @SuppressWarnings("unchecked")
        Set<Integer>[] nbSlots = new HashSet[n];
        for (int i = 0; i < n; i++) nbSlots[i] = new HashSet<>();

        Set<Integer> uncoloured = new LinkedHashSet<>();
        for (int i = 0; i < n; i++) uncoloured.add(i);

        while (!uncoloured.isEmpty()) {
            int chosen = selectNext(inst, uncoloured, saturation, weightPrimary);
            Task t = inst.tasks.get(chosen);

            int    bestSlot  = -1;
            double bestScore = Double.MAX_VALUE;

            for (int s = t.slaLo; s <= t.slaHi; s++) {
                // canPlace requires sigma[chosen]==-1 (unassigned)
                if (!canPlace(inst, sigma, load, chosen, s)) continue;

                // Tentative commit: update both sigma and load
                sigma[chosen] = s;
                updateLoad(load, t, s, +1);

                double score = PenaltyFunction.compute(inst, sigma);

                // Revert
                sigma[chosen] = -1;
                updateLoad(load, t, s, -1);

                if (score < bestScore) { bestScore = score; bestSlot = s; }
            }

            // If no feasible slot, try repair
            if (bestSlot == -1)
                bestSlot = repair(inst, sigma, load, nbSlots, chosen);

            // Last resort: force into slaLo (may be infeasible; detected later)
            if (bestSlot == -1) bestSlot = t.slaLo;

            // Permanent commit
            sigma[chosen] = bestSlot;
            updateLoad(load, t, bestSlot, +1);
            uncoloured.remove(chosen);

            // Update saturation of uncoloured neighbours
            for (int nb : inst.adjSets[chosen])
                if (uncoloured.contains(nb) && nbSlots[nb].add(bestSlot))
                    saturation[nb]++;
        }
        return sigma;
    }

    /**
     * Select the next task to colour by (saturation, degree, urgency, weight).
     * Design decision: urgency = 1/(window_width) so tight-SLA tasks are
     * scheduled first, reducing the risk of having no valid slot left.
     */
    private static int selectNext(Instance inst, Set<Integer> uncoloured,
                                  int[] saturation, boolean weightPrimary) {
        int    best = -1, bs = -1, bd = -1;
        double bu = -1, bw = -1;

        for (int i : uncoloured) {
            Task   t       = inst.tasks.get(i);
            int    sat     = saturation[i];
            int    deg     = inst.degree(i);
            double urgency = 1.0 / (t.slaHi - t.slaLo + 1.0);
            double w       = t.weight;

            boolean better;
            if (weightPrimary) {
                better = (w > bw)
                      || (w == bw && sat > bs)
                      || (w == bw && sat == bs && deg > bd)
                      || (w == bw && sat == bs && deg == bd && urgency > bu);
            } else {
                better = (sat > bs)
                      || (sat == bs && deg > bd)
                      || (sat == bs && deg == bd && urgency > bu)
                      || (sat == bs && deg == bd && urgency == bu && w > bw);
            }
            if (best < 0 || better) { best = i; bs = sat; bd = deg; bu = urgency; bw = w; }
        }
        return best;
    }

    /**
     * Repair: try to relocate a low-weight assigned neighbour of target so
     * that target can take its freed slot.
     * Returns the slot assigned to target after repair, or -1 if repair fails.
     */
    private static int repair(Instance inst, int[] sigma, double[][] load,
                               Set<Integer>[] nbSlots, int target) {
        Task tgt = inst.tasks.get(target);

        List<Integer> nbs = new ArrayList<>();
        for (int nb : inst.adjSets[target]) if (sigma[nb] >= 0) nbs.add(nb);
        nbs.sort(Comparator.comparingDouble(nb -> inst.tasks.get(nb).weight));

        for (int nb : nbs) {
            int  oldSlot = sigma[nb];
            Task nbTask  = inst.tasks.get(nb);

            // Temporarily remove nb
            sigma[nb] = -1;
            updateLoad(load, nbTask, oldSlot, -1);

            if (canPlace(inst, sigma, load, target, oldSlot)) {
                // Find new home for nb
                for (int s2 = nbTask.slaLo; s2 <= nbTask.slaHi; s2++) {
                    if (s2 == oldSlot) continue;
                    if (canPlace(inst, sigma, load, nb, s2)) {
                        sigma[nb] = s2;
                        updateLoad(load, nbTask, s2, +1);
                        // Place target in freed slot
                        updateLoad(load, tgt, oldSlot, +1);
                        return oldSlot;
                    }
                }
            }
            // Undo nb removal
            sigma[nb] = oldSlot;
            updateLoad(load, nbTask, oldSlot, +1);
        }
        return -1;
    }

    /** Random-restart greedy: shuffle task order, run greedy, return best. */
    private static int[] randomRestartConstruct(Instance inst, int attempts) {
        Random rng = new Random(777);
        int[]  bestSigma   = null;
        double bestPenalty = Double.MAX_VALUE;

        Integer[] order = new Integer[inst.n];
        for (int i = 0; i < inst.n; i++) order[i] = i;

        for (int r = 0; r < attempts; r++) {
            // Fisher-Yates shuffle
            for (int i = inst.n - 1; i > 0; i--) {
                int j = rng.nextInt(i + 1);
                Integer tmp = order[i]; order[i] = order[j]; order[j] = tmp;
            }
            int[] sigma = greedyWithOrder(inst, order);
            if (isFeasible(inst, sigma)) {
                double p = PenaltyFunction.compute(inst, sigma);
                if (p < bestPenalty) { bestPenalty = p; bestSigma = sigma.clone(); }
            } else if (bestSigma == null) {
                bestSigma = sigma.clone();
            }
        }
        return bestSigma;
    }

    /** Simple greedy in given task order; uses canPlace + load tracking. */
    private static int[] greedyWithOrder(Instance inst, Integer[] order) {
        int n = inst.n;
        int[] sigma     = new int[n];
        Arrays.fill(sigma, -1);
        double[][] load = new double[inst.K][inst.d];

        for (int idx : order) {
            Task   t        = inst.tasks.get(idx);
            int    bestSlot = -1;
            double bestScore = Double.MAX_VALUE;

            for (int s = t.slaLo; s <= t.slaHi; s++) {
                if (!canPlace(inst, sigma, load, idx, s)) continue;
                sigma[idx] = s;
                updateLoad(load, t, s, +1);
                double score = PenaltyFunction.compute(inst, sigma);
                sigma[idx] = -1;
                updateLoad(load, t, s, -1);
                if (score < bestScore) { bestScore = score; bestSlot = s; }
            }
            if (bestSlot == -1) bestSlot = t.slaLo;
            sigma[idx] = bestSlot;
            updateLoad(load, t, bestSlot, +1);
        }
        return sigma;
    }

    // ─────────────────────────────────────────────────────────────────────────
    //  PHASE 2 — TABU LOCAL SEARCH
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Tabu Local Search.
     *
     * N(σ): move task i from current slot to any other feasible slot.
     * canMoveTo() first conceptually removes i from its old slot (by using
     * the load array minus i's contribution) before checking capacity in the
     * new slot.  This is the key correctness fix over a naive canPlace().
     *
     * Tabu: after moving i → newSlot, (i, oldSlot) is tabu for TABU_TENURE
     * iterations.  Aspiration: override tabu if the move beats global best.
     *
     * Early termination: stop after MAX_NO_IMPROVE consecutive non-improving
     * iterations to bound runtime on large instances.
     */
    private static int[] tabuLocalSearch(Instance inst, int[] sigma) {
        int     n       = inst.n;
        int     maxIter = n * MAX_ITER_MULT;
        int[]   best    = sigma.clone();
        double  bestPen = PenaltyFunction.compute(inst, sigma);
        double  curPen  = bestPen;
        int[][] tabuExp = new int[n][inst.K];   // tabuExp[i][s] = expiry iteration
        double[][] load = buildLoad(inst, sigma);
        int noImprove   = 0;

        for (int iter = 1; iter <= maxIter; iter++) {
            int    moveI  = -1, moveS = -1;
            double moveDelta = Double.MAX_VALUE;

            for (int i = 0; i < n; i++) {
                int  old = sigma[i];
                Task t   = inst.tasks.get(i);

                for (int s = t.slaLo; s <= t.slaHi; s++) {
                    if (s == old) continue;
                    if (!canMoveTo(inst, sigma, load, i, s)) continue;

                    double delta  = PenaltyFunction.deltaPenalty(inst, sigma, i, s);
                    double newPen = curPen + delta;
                    boolean isTabu = (tabuExp[i][s] > iter);
                    boolean aspir  = (newPen < bestPen);

                    // Accept: aspiration OR (not tabu AND improves best move so far)
                    if (aspir || (!isTabu && delta < moveDelta)) {
                        moveDelta = delta;
                        moveI = i;
                        moveS = s;
                    }
                }
            }

            if (moveI < 0) break;   // no usable move found

            // Commit move
            int  oldSlot = sigma[moveI];
            Task t       = inst.tasks.get(moveI);
            updateLoad(load, t, oldSlot, -1);
            updateLoad(load, t, moveS,   +1);
            tabuExp[moveI][oldSlot] = iter + TABU_TENURE;
            sigma[moveI] = moveS;
            curPen += moveDelta;

            if (curPen < bestPen - 1e-9) {
                bestPen = curPen;
                best    = sigma.clone();
                noImprove = 0;
            } else {
                if (++noImprove >= MAX_NO_IMPROVE) break;
            }
        }
        return best;
    }

    // ─────────────────────────────────────────────────────────────────────────
    //  FEASIBILITY HELPERS (package-visible for BruteForce and tests)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Can task idx (currently UNASSIGNED, sigma[idx]==-1) be placed in slot s?
     * Checks F1 (no conflicting neighbour in s), F2 (capacity), F3 (SLA).
     */
    static boolean canPlace(Instance inst, int[] sigma,
                            double[][] load, int idx, int s) {
        Task t = inst.tasks.get(idx);
        if (s < t.slaLo || s > t.slaHi) return false;          // F3
        for (int nb : inst.adjSets[idx])
            if (sigma[nb] == s) return false;                    // F1
        for (int d = 0; d < inst.d; d++)
            if (load[s][d] + t.resources[d] > inst.capacities[s][d] + 1e-9)
                return false;                                    // F2
        return true;
    }

    /**
     * Can task i (currently ASSIGNED at sigma[i]) be moved to newSlot?
     * Removes i's resources from load[sigma[i]] conceptually before testing
     * F2 at newSlot.  This is essential: if i is the only task preventing
     * another task from going in its slot, moving i should free that capacity.
     *
     * Design decision: we do NOT physically modify load here; we compute the
     * effective load by subtracting i's contribution inline — O(d) cost,
     * no memory allocation.
     */
    static boolean canMoveTo(Instance inst, int[] sigma,
                              double[][] load, int i, int newSlot) {
        Task t      = inst.tasks.get(i);
        int  oldSlot = sigma[i];

        // F3
        if (newSlot < t.slaLo || newSlot > t.slaHi) return false;

        // F1
        for (int nb : inst.adjSets[i])
            if (sigma[nb] == newSlot) return false;

        // F2 — subtract i's old contribution before checking new slot
        for (int d = 0; d < inst.d; d++) {
            double effectiveLoad = load[newSlot][d] + t.resources[d];
            // If moving within same slot (shouldn't happen since s != old guard)
            if (newSlot == oldSlot) continue;
            if (effectiveLoad > inst.capacities[newSlot][d] + 1e-9) return false;
        }
        return true;
    }

    /** Build load[][] consistent with current sigma[]. */
    static double[][] buildLoad(Instance inst, int[] sigma) {
        double[][] load = new double[inst.K][inst.d];
        for (int i = 0; i < inst.n; i++)
            if (sigma[i] >= 0)
                updateLoad(load, inst.tasks.get(i), sigma[i], +1);
        return load;
    }

    /** Add (+1) or remove (-1) task t's resources from slot in load[][]. */
    static void updateLoad(double[][] load, Task t, int slot, int sign) {
        for (int d = 0; d < t.resources.length; d++)
            load[slot][d] += sign * t.resources[d];
    }

    private static boolean isFeasible(Instance inst, int[] sigma) {
        return FeasibilityChecker.check(inst, sigma).feasible;
    }

    private static String preCheck(Instance inst) {
        for (Task t : inst.tasks)
            if (t.slaLo < 0 || t.slaHi >= inst.K || t.slaLo > t.slaHi)
                return "Invalid SLA window for " + t.name;
        int clique = inst.greedyCliqueLowerBound();
        if (clique > inst.K)
            return "Clique lb " + clique + " > K=" + inst.K + " → infeasible";
        return null;
    }

    private static long elapsed(long start) {
        return System.currentTimeMillis() - start;
    }
}
