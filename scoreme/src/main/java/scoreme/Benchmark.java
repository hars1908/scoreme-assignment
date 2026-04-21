package scoreme;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Task 6 — Empirical Benchmarking.
 *
 * Runs the 9 benchmark configurations from the spec and:
 *   - Records penalty, runtime, feasibility
 *   - For small instances (n ≤ 12), also runs brute-force to get optimal
 *     penalty and computes empirical approximation ratio
 *   - Saves results to CSV and a Markdown table
 *
 * Run: java scoreme.Benchmark [results_dir]
 */
public class Benchmark {

    record Config(int n, int K, double density, long seed) {}

    static final Config[] CONFIGS = {
        // Small (compare vs brute force)
        new Config(8,   3, 0.30, 1),
        new Config(10,  4, 0.40, 2),
        new Config(12,  4, 0.50, 3),
        // Medium
        new Config(50,  8, 0.25, 10),
        new Config(100,10, 0.30, 11),
        new Config(150,12, 0.35, 12),
        // Stress
        new Config(200,15, 0.40, 20),
        new Config(200, 5, 0.60, 21),   // tight K
        new Config(200,20, 0.10, 22),   // sparse conflicts
    };

    public static void main(String[] args) throws IOException {
        String outDir = args.length > 0 ? args[0] : "results";
        Files.createDirectories(Path.of(outDir));

        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"n","K","density","seed",
                "feasible","penalty","runtime_ms","opt_penalty","approx_ratio","notes"});

        System.out.println("\n╔══════════════════════════════════════════════════════════════════════════╗");
        System.out.println("║            PW-DSATUR-TLS  Benchmark Suite                               ║");
        System.out.println("╚══════════════════════════════════════════════════════════════════════════╝\n");
        System.out.printf("%-5s %-4s %-7s %-5s %-9s %-12s %-10s %-10s %-6s%n",
                "n","K","density","seed","feasible","penalty","ms","opt_pen","ratio");
        System.out.println("─".repeat(80));

        for (Config cfg : CONFIGS) {
            Instance inst = InstanceGenerator.generate(
                    cfg.n(), cfg.K(), cfg.density(), cfg.seed());

            // Run heuristic
            Scheduler.Result hResult = Scheduler.solve(inst);

            // Brute force for small instances (n ≤ 12, time limit 30s)
            double optPenalty  = Double.NaN;
            double approxRatio = Double.NaN;
            String notes       = "";

            if (cfg.n() <= 12) {
                BruteForce bf = new BruteForce(inst);
                Scheduler.Result bfResult = bf.solve(30_000);
                if (bfResult.feasible) {
                    optPenalty = bfResult.penalty;
                    if (hResult.feasible && hResult.penalty > 0)
                        approxRatio = hResult.penalty / optPenalty;
                    else if (!hResult.feasible)
                        notes = "heuristic infeasible";
                } else {
                    notes = "brute-force infeasible";
                }
            }

            String penStr   = hResult.feasible ? String.format("%.4f", hResult.penalty) : "—";
            String optStr   = Double.isNaN(optPenalty) ? "—" : String.format("%.4f", optPenalty);
            String ratioStr = Double.isNaN(approxRatio) ? "—" : String.format("%.4f", approxRatio);

            System.out.printf("%-5d %-4d %-7.2f %-5d %-9s %-12s %-10d %-10s %-6s %s%n",
                    cfg.n(), cfg.K(), cfg.density(), cfg.seed(),
                    hResult.feasible, penStr, hResult.runtimeMs,
                    optStr, ratioStr, notes);

            rows.add(new String[]{
                String.valueOf(cfg.n()), String.valueOf(cfg.K()),
                String.valueOf(cfg.density()), String.valueOf(cfg.seed()),
                String.valueOf(hResult.feasible),
                penStr, String.valueOf(hResult.runtimeMs),
                optStr, ratioStr, notes
            });

            // Save individual result JSON
            String jsonPath = outDir + "/result_n" + cfg.n()
                    + "_K" + cfg.K() + "_s" + cfg.seed() + ".json";
            ResultWriter.write(inst, hResult, jsonPath);
        }

        // Save CSV
        saveCsv(rows, outDir + "/benchmark_results.csv");

        // Save Markdown table
        saveMarkdown(rows, outDir + "/benchmark_results.md");

        System.out.println("\n  Results saved to: " + outDir + "/");
    }

    private static void saveCsv(List<String[]> rows, String path) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String[] row : rows) {
            sb.append(String.join(",", row)).append("\n");
        }
        Files.writeString(Path.of(path), sb.toString());
    }

    private static void saveMarkdown(List<String[]> rows, String path) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("# PW-DSATUR-TLS Benchmark Results\n\n");
        String[] header = rows.get(0);
        sb.append("| ").append(String.join(" | ", header)).append(" |\n");
        sb.append("|").append("---|".repeat(header.length)).append("\n");
        for (int i = 1; i < rows.size(); i++) {
            sb.append("| ").append(String.join(" | ", rows.get(i))).append(" |\n");
        }
        Files.writeString(Path.of(path), sb.toString());
    }
}
