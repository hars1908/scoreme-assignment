package scoreme;

import java.io.*;
import java.nio.file.*;

/**
 * Main CLI entry point — equivalent of the Python run.py required by Task 6.
 *
 * Usage (from project root):
 *   java -cp out scoreme.Main --n 50 --K 8 --density 0.25 --seed 10
 *   java -cp out scoreme.Main --input instance.json [--output result.json]
 *   java -cp out scoreme.Main --test          (run unit tests)
 *   java -cp out scoreme.Main --benchmark     (run Task 6 benchmark suite)
 *   java -cp out scoreme.Main --toy           (run toy instance from spec)
 */
public class Main {

    public static void main(String[] args) throws Exception {

        if (args.length == 0) { printHelp(); return; }

        switch (args[0]) {
            case "--test"      -> runTests();
            case "--benchmark" -> runBenchmark(args);
            case "--toy"       -> runToy();
            case "--input"     -> runFromFile(args);
            default            -> runGenerate(args);
        }
    }

    // ── Run on a JSON file ─────────────────────────────────────────────────────
    private static void runFromFile(String[] args) throws Exception {
        String inputPath  = null;
        String outputPath = null;
        for (int i = 0; i < args.length - 1; i++) {
            if (args[i].equals("--input"))  inputPath  = args[i + 1];
            if (args[i].equals("--output")) outputPath = args[i + 1];
        }
        if (inputPath == null) { System.err.println("--input required"); return; }

        Instance inst = InstanceLoader.load(inputPath);
        Scheduler.Result result = Scheduler.solve(inst);
        String json = ResultWriter.write(inst, result, outputPath);
        System.out.println(json);
    }

    // ── Generate instance from CLI params ──────────────────────────────────────
    private static void runGenerate(String[] args) throws Exception {
        int    n        = 10;
        int    K        = 4;
        double density  = 0.30;
        long   seed     = 42;
        String output   = null;

        for (int i = 0; i < args.length - 1; i++) {
            switch (args[i]) {
                case "--n"       -> n       = Integer.parseInt(args[i + 1]);
                case "--K"       -> K       = Integer.parseInt(args[i + 1]);
                case "--density" -> density = Double.parseDouble(args[i + 1]);
                case "--seed"    -> seed    = Long.parseLong(args[i + 1]);
                case "--output"  -> output  = args[i + 1];
            }
        }

        Instance inst = InstanceGenerator.generate(n, K, density, seed);
        System.out.printf("Generated instance: n=%d K=%d density=%.2f seed=%d%n",
                n, K, density, seed);

        Scheduler.Result result = Scheduler.solve(inst);
        String json = ResultWriter.write(inst, result, output);
        System.out.println(json);

        if (result.feasible) {
            System.out.printf("Penalty=%.4f  Runtime=%dms  Feasible=%s%n",
                    result.penalty, result.runtimeMs, result.feasible);
        } else {
            System.out.println("INFEASIBLE: " + result.violationReason);
        }
    }

    // ── Toy instance ────────────────────────────────────────────────────────────
    private static void runToy() throws Exception {
        Instance inst = InstanceGenerator.toyInstance();
        System.out.println("Running toy instance (Section 3.3 of spec)...\n");
        Scheduler.Result result = Scheduler.solve(inst);
        String json = ResultWriter.toJson(inst, result);
        System.out.println(json);

        if (result.feasible) {
            double base    = PenaltyFunction.pBase(inst, result.sigma);
            double imbal   = PenaltyFunction.pImbalance(inst, result.sigma);
            double slaRisk = PenaltyFunction.pSlaRisk(inst, result.sigma);
            double gpuFrag = PenaltyFunction.pGpuFrag(inst, result.sigma);
            System.out.printf("  P_base      = %.4f%n", base);
            System.out.printf("  P_imbalance = %.4f (λ=%.1f)%n",
                    imbal, PenaltyFunction.LAMBDA_IMBALANCE);
            System.out.printf("  P_sla_risk  = %.4f (λ=%.1f)%n",
                    slaRisk, PenaltyFunction.LAMBDA_SLA_RISK);
            System.out.printf("  P_gpu_frag  = %.4f (λ=%.1f)%n",
                    gpuFrag, PenaltyFunction.LAMBDA_GPU_FRAG);
            System.out.printf("  TOTAL       = %.4f%n", result.penalty);
        }
    }

    // ── Unit tests ──────────────────────────────────────────────────────────────
    private static void runTests() {
        System.out.println("Running unit tests...\n");
        UnitTests.main(new String[0]);
    }

    // ── Full benchmark ───────────────────────────────────────────────────────────
    private static void runBenchmark(String[] args) throws Exception {
        String dir = "results";
        for (int i = 0; i < args.length - 1; i++)
            if (args[i].equals("--outdir")) dir = args[i + 1];
        Benchmark.main(new String[]{dir});
    }

    private static void printHelp() {
        System.out.println("""
            ScoreMe PW-DSATUR-TLS Scheduler
            ════════════════════════════════
            Usage:
              java -cp out scoreme.Main --n 50 --K 8 --density 0.25 --seed 10
              java -cp out scoreme.Main --input instance.json [--output result.json]
              java -cp out scoreme.Main --test
              java -cp out scoreme.Main --benchmark [--outdir results/]
              java -cp out scoreme.Main --toy
            """);
    }
}
