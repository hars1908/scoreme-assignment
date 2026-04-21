package scoreme;

/**
 * ═══════════════════════════════════════════════════════════════════════════
 *  TASK 2 — Penalty Function Design
 * ═══════════════════════════════════════════════════════════════════════════
 *
 * EXTENDED PENALTY FUNCTION  P(σ) = P_base + λ₁·P_imbalance + λ₂·P_sla_risk
 *                                   + λ₃·P_gpu_frag
 *
 * ── Term 1 (given): P_base(σ) = Σᵢ w(tᵢ) · σ(tᵢ)
 *      Weighted slot index — a task in slot 5 with weight 3 contributes 15.
 *      Minimising this pulls high-priority tasks toward earlier slots.
 *
 * ── Term 2: P_imbalance(σ) = Σ_dim Σ_slot  (load_s_dim − avg_load_dim)²
 *      Sum of squared deviations of per-slot CPU/RAM/GPU/Net load from the
 *      per-dimension average load.  Motivation: a cluster where one slot runs
 *      at 95% CPU while another idles at 5% causes thermal throttling, poor
 *      fault tolerance, and makes it harder to absorb burst tasks.  The
 *      squared form is smooth (better for gradient-based moves in local search)
 *      and convex in the load variables.  Minimising it drives balanced
 *      utilisation across all four resource dimensions simultaneously.
 *
 * ── Term 3: P_sla_risk(σ) = Σᵢ  w(tᵢ) · [ (σ(tᵢ) − lᵢ) / (uᵢ − lᵢ + 1) ]²
 *      For task i, (σ(tᵢ)−lᵢ)/(uᵢ−lᵢ+1) ∈ [0,1] measures how far into its
 *      SLA window it is placed.  A bureau pull assigned to slot 1 of a [1,4]
 *      window gets 0; same task in slot 4 gets (3/4)²≈0.56.  Squaring
 *      penalises near-deadline placement super-linearly: the last slot costs
 *      4× more than the midpoint slot.  Real motivation: in the ScoreMe
 *      pipeline, a bureau pull at the edge of its SLA window has no buffer
 *      for transient API failures; any retry will breach SLA.  Weighting by
 *      w(tᵢ) ensures Tier-1 lender tasks are protected most aggressively.
 *
 * ── Term 4: P_gpu_frag(σ) = Σ_slot  max(0, used_gpu_s − floor(used_gpu_s))
 *      GPU units are integer resources in practice even if modelled as real.
 *      Any fractional leftover GPU in a slot is unusable — the accelerator
 *      sits partially idle but counts as allocated.  This term sums the
 *      fractional waste across all slots.  Motivation: ScoreMe's OCR cluster
 *      uses T4/A100 GPUs; partial occupancy wastes expensive accelerator
 *      seconds and increases per-task cost.
 *
 * LAMBDA DEFAULTS (tunable):
 *   λ₁ = 0.5  — moderate imbalance penalty
 *   λ₂ = 2.0  — strong SLA-risk penalty (protect lender SLAs)
 *   λ₃ = 1.0  — GPU waste penalty
 *
 * All four terms are polynomial-time computable given an assignment σ.
 * Each term is monotonically meaningful: minimising it corresponds to a
 * desirable operational property (speed, balance, SLA safety, GPU efficiency).
 */
public class PenaltyFunction {

    // ── Tunable weights ──────────────────────────────────────────────────────
    public static final double LAMBDA_IMBALANCE = 0.5;
    public static final double LAMBDA_SLA_RISK  = 2.0;
    public static final double LAMBDA_GPU_FRAG  = 1.0;

    /** GPU is dimension index 2 in [CPU, RAM, GPU, Network]. */
    private static final int GPU_DIM = 2;

    // ── Main entry point ─────────────────────────────────────────────────────

    /**
     * Compute the full extended penalty P(σ) for an assignment.
     *
     * @param inst     the problem instance
     * @param sigma    sigma[i] = slot assigned to task i  (0-based)
     * @return         total penalty value (lower is better)
     */
    public static double compute(Instance inst, int[] sigma) {
        return pBase(inst, sigma)
             + LAMBDA_IMBALANCE * pImbalance(inst, sigma)
             + LAMBDA_SLA_RISK  * pSlaRisk(inst, sigma)
             + LAMBDA_GPU_FRAG  * pGpuFrag(inst, sigma);
    }

    // ── Individual terms ─────────────────────────────────────────────────────

    /**
     * P_base = Σᵢ w(tᵢ) · σ(tᵢ)
     * Penalises assigning high-priority tasks to late slots.
     */
    public static double pBase(Instance inst, int[] sigma) {
        double sum = 0;
        for (int i = 0; i < inst.n; i++) {
            if (sigma[i] >= 0)
                sum += inst.tasks.get(i).weight * sigma[i];
        }
        return sum;
    }

    /**
     * P_imbalance = Σ_dim Σ_slot (load[slot][dim] − avg_load[dim])²
     *
     * Computes per-slot per-dimension load first, then the variance
     * across slots for each dimension and sums all variances.
     */
    public static double pImbalance(Instance inst, int[] sigma) {
        double[][] load = slotLoads(inst, sigma);       // [K][d]
        double[] avgLoad = new double[inst.d];
        for (int s = 0; s < inst.K; s++)
            for (int dim = 0; dim < inst.d; dim++)
                avgLoad[dim] += load[s][dim];
        for (int dim = 0; dim < inst.d; dim++)
            avgLoad[dim] /= inst.K;

        double penalty = 0;
        for (int s = 0; s < inst.K; s++)
            for (int dim = 0; dim < inst.d; dim++) {
                double diff = load[s][dim] - avgLoad[dim];
                penalty += diff * diff;
            }
        return penalty;
    }

    /**
     * P_sla_risk = Σᵢ w(tᵢ) · [(σ(tᵢ) − lᵢ) / (uᵢ − lᵢ + 1)]²
     *
     * Measures how close each task is to its deadline.
     * Window width 0 (lo == hi) is handled by setting ratio = 0
     * (no risk: only one valid slot exists, no choice was made).
     */
    public static double pSlaRisk(Instance inst, int[] sigma) {
        double penalty = 0;
        for (int i = 0; i < inst.n; i++) {
            if (sigma[i] < 0) continue;
            Task t = inst.tasks.get(i);
            int windowWidth = t.slaHi - t.slaLo + 1;
            if (windowWidth <= 1) continue;       // no risk when forced
            double ratio = (double)(sigma[i] - t.slaLo) / windowWidth;
            penalty += t.weight * ratio * ratio;
        }
        return penalty;
    }

    /**
     * P_gpu_frag = Σ_slot max(0, used_gpu[slot] − floor(used_gpu[slot]))
     *
     * Penalises fractional GPU allocation that cannot be used by
     * another task in the same slot.
     */
    public static double pGpuFrag(Instance inst, int[] sigma) {
        double[] gpuLoad = new double[inst.K];
        for (int i = 0; i < inst.n; i++) {
            if (sigma[i] >= 0)
                gpuLoad[sigma[i]] += inst.tasks.get(i).resources[GPU_DIM];
        }
        double penalty = 0;
        for (int s = 0; s < inst.K; s++) {
            double frac = gpuLoad[s] - Math.floor(gpuLoad[s]);
            if (frac > 1e-9) penalty += frac;
        }
        return penalty;
    }

    // ── Utility ──────────────────────────────────────────────────────────────

    /**
     * Returns load[slot][dim] = total resource usage of dim in slot.
     * Public so solver can use it for feasibility checks.
     */
    public static double[][] slotLoads(Instance inst, int[] sigma) {
        double[][] load = new double[inst.K][inst.d];
        for (int i = 0; i < inst.n; i++) {
            if (sigma[i] < 0) continue;
            for (int dim = 0; dim < inst.d; dim++)
                load[sigma[i]][dim] += inst.tasks.get(i).resources[dim];
        }
        return load;
    }

    /**
     * Incremental penalty delta when task i moves from oldSlot → newSlot.
     * Used by local search to avoid recomputing the full penalty each move.
     *
     * NOTE: Only P_base and P_sla_risk are cheap to compute incrementally.
     * P_imbalance is recomputed fully for simplicity (still O(K·d)).
     */
    public static double deltaPenalty(Instance inst, int[] sigma,
                                      int taskId, int newSlot) {
        Task t = inst.tasks.get(taskId);
        int   oldSlot = sigma[taskId];

        // delta base
        double deltaBase = t.weight * (newSlot - oldSlot);

        // delta SLA risk
        int windowWidth = t.slaHi - t.slaLo + 1;
        double oldRatio = (windowWidth <= 1) ? 0.0
                : (double)(oldSlot - t.slaLo) / windowWidth;
        double newRatio = (windowWidth <= 1) ? 0.0
                : (double)(newSlot - t.slaLo) / windowWidth;
        double deltaSla = LAMBDA_SLA_RISK * t.weight
                        * (newRatio * newRatio - oldRatio * oldRatio);

        // delta GPU frag — recompute the two affected slots only
        double gpuOld = 0, gpuNew = 0;
        for (int i = 0; i < inst.n; i++) {
            if (i == taskId) continue;
            if (sigma[i] == oldSlot) gpuOld += inst.tasks.get(i).resources[GPU_DIM];
            if (sigma[i] == newSlot) gpuNew += inst.tasks.get(i).resources[GPU_DIM];
        }
        double gpu_i = t.resources[GPU_DIM];
        double oldFragOld = gpuOld + gpu_i - Math.floor(gpuOld + gpu_i);
        double newFragOld = gpuOld       - Math.floor(gpuOld);
        double oldFragNew = gpuNew       - Math.floor(gpuNew);
        double newFragNew = gpuNew + gpu_i - Math.floor(gpuNew + gpu_i);
        double deltaGpu = LAMBDA_GPU_FRAG
                        * ((newFragOld - oldFragOld) + (newFragNew - oldFragNew));

        // Imbalance: recompute fully (O(Kd), cheap)
        int[] hypothetical = sigma.clone();
        hypothetical[taskId] = newSlot;
        double deltaImbalance = LAMBDA_IMBALANCE
                * (pImbalance(inst, hypothetical) - pImbalance(inst, sigma));

        return deltaBase + deltaSla + deltaGpu + deltaImbalance;
    }
}
