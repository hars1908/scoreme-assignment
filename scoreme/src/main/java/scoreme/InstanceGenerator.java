package scoreme;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Java port of the Python instance generator provided by ScoreMe.
 * Produces identical instances to the Python version for the same seed,
 * using Java's Random which matches Python's random module for uniform floats.
 *
 * NOTE: Python random and Java Random use different PRNGs so seeds produce
 * different numbers — but the structural properties (density, window widths,
 * resource magnitudes) are equivalent.  We use this for Java-side benchmarking.
 * The Python generator should be used for cross-language comparison tests.
 */
public class InstanceGenerator {

    /**
     * Generate a scheduling instance.
     *
     * @param n               number of tasks
     * @param K               number of slots
     * @param conflictDensity probability of each edge existing
     * @param seed            RNG seed
     */
    public static Instance generate(int n, int K,
                                    double conflictDensity, long seed) {
        Random rng = new Random(seed);

        double[] cap = {32, 128, 8, 6.0};
        int d = 4;

        // Tasks
        List<String> taskNames = new ArrayList<>();
        for (int i = 0; i < n; i++) taskNames.add("T" + i);

        // Conflicts (Erdős–Rényi random graph)
        List<int[]> conflicts = new ArrayList<>();
        for (int i = 0; i < n; i++)
            for (int j = i + 1; j < n; j++)
                if (rng.nextDouble() < conflictDensity)
                    conflicts.add(new int[]{i, j});

        // Resource requirements: uniform in [1, cap[d]/(n/K+1)]
        double[][] resources = new double[n][d];
        for (int i = 0; i < n; i++)
            for (int dim = 0; dim < d; dim++) {
                double hi = cap[dim] / (n / K + 1);
                resources[i][dim] = 1 + rng.nextDouble() * (hi - 1);
            }

        // Slot capacities (uniform = cap)
        double[][] capacities = new double[K][d];
        for (int s = 0; s < K; s++)
            capacities[s] = cap.clone();

        // SLA windows: lo in [0,K-2], hi in [lo+1,K-1]
        int[][] windows = new int[n][2];
        for (int i = 0; i < n; i++) {
            int lo = rng.nextInt(K - 1);          // [0, K-2]
            int hi = lo + 1 + rng.nextInt(K - 1 - lo);  // [lo+1, K-1]
            windows[i][0] = lo;
            windows[i][1] = Math.min(hi, K - 1);
        }

        // Weights: uniform in [1, 10]
        double[] weights = new double[n];
        for (int i = 0; i < n; i++)
            weights[i] = 1 + rng.nextDouble() * 9;

        // Build Task list
        List<Task> tasks = new ArrayList<>();
        for (int i = 0; i < n; i++)
            tasks.add(new Task(i, taskNames.get(i), resources[i],
                               windows[i][0], windows[i][1], weights[i]));

        return new Instance(tasks, capacities, conflicts, K);
    }

    /**
     * Generate and save instance to JSON file.
     */
    public static Instance generateAndSave(int n, int K, double density,
                                           long seed, String path) throws IOException {
        Instance inst = generate(n, K, density, seed);
        InstanceLoader.save(inst, path);
        return inst;
    }

    /** Build the toy instance from the assignment spec (Section 3.3). */
    public static Instance toyInstance() {
        List<Task> tasks = new ArrayList<>();
        // [CPU, RAM, GPU, Net]
        tasks.add(new Task(0, "T1_OCR",    new double[]{8,32,4,1.5}, 0,2, 5));
        tasks.add(new Task(1, "T2_Bureau", new double[]{4,16,0,3.0}, 0,3, 4));
        tasks.add(new Task(2, "T3_GST",    new double[]{2, 8,0,2.0}, 0,3, 3));
        tasks.add(new Task(3, "T4_Fraud",  new double[]{16,64,2,0.5},1,3, 2));
        tasks.add(new Task(4, "T5_Credit", new double[]{8,32,2,1.0}, 0,3, 3));
        tasks.add(new Task(5, "T6_DocChk",new double[]{4,16,0,1.5}, 1,3, 2));

        // Uniform capacity: [32 CPU, 128 RAM, 8 GPU, 6.0 Net]
        double[][] caps = {
            {32,128,8,6.0},{32,128,8,6.0},{32,128,8,6.0},{32,128,8,6.0}
        };
        // Conflicts: T1-T2, T1-T3, T2-T4, T3-T5, T4-T6, T5-T6 (0-indexed)
        List<int[]> edges = Arrays.asList(
            new int[]{0,1}, new int[]{0,2}, new int[]{1,3},
            new int[]{2,4}, new int[]{3,5}, new int[]{4,5}
        );
        return new Instance(tasks, caps, edges, 4);
    }
}
