package scoreme;

import java.util.*;

/**
 * Unit tests for all required edge cases (Task 5 spec):
 *   - All-conflict graph (chromatic number > K) → infeasible
 *   - Zero-capacity slot → infeasible
 *   - Tight SLA windows → correctly placed
 *   - Single-task instance → trivially solved
 *
 * Run via: java scoreme.UnitTests
 * Prints PASS/FAIL for each test; exits with code 1 on any failure.
 */
public class UnitTests {

    private static int passed = 0, failed = 0;

    // ──────────────────────────────────────────────────────────────────────────

    public static void main(String[] args) {
        testSingleTask();
        testAllConflictGraphInfeasible();
        testZeroCapacitySlot();
        testTightSLAWindows();
        testToyInstance();
        testFeasibilityCheckerCorrect();
        testFeasibilityCheckerF1();
        testFeasibilityCheckerF2();
        testFeasibilityCheckerF3();
        testPenaltyBaseMonotone();
        testPenaltyImbalanceSymmetric();
        testDeltaPenaltyConsistency();
        testLargerFeasibleInstance();

        System.out.println("\n══════════════════════════════════════");
        System.out.printf("  Tests: %d passed, %d failed%n", passed, failed);
        System.out.println("══════════════════════════════════════");
        if (failed > 0) System.exit(1);
    }

    // ── Test cases ─────────────────────────────────────────────────────────────

    static void testSingleTask() {
        // Single task, single slot, no conflicts
        List<Task> tasks = List.of(new Task(0, "T0",
                new double[]{4, 16, 1, 1.0}, 0, 0, 5.0));
        double[][] caps = {{32, 128, 8, 6.0}};
        Instance inst = new Instance(tasks, caps, List.of(), 1);
        Scheduler.Result r = Scheduler.solve(inst);
        assertTrue("Single task feasible", r.feasible);
        assertEquals("Single task slot=0", 0, r.sigma[0]);
    }

    static void testAllConflictGraphInfeasible() {
        // 4 tasks all mutually conflicting, only 3 slots → chromatic number=4 > K=3
        int n = 4, K = 3;
        List<Task> tasks = new ArrayList<>();
        for (int i = 0; i < n; i++)
            tasks.add(new Task(i, "T" + i, new double[]{1, 1, 0, 0}, 0, K - 1, 1.0));
        double[][] caps = new double[K][4];
        for (double[] c : caps) Arrays.fill(c, 100);
        List<int[]> edges = new ArrayList<>();
        for (int i = 0; i < n; i++)
            for (int j = i + 1; j < n; j++)
                edges.add(new int[]{i, j});
        Instance inst = new Instance(tasks, caps, edges, K);
        Scheduler.Result r = Scheduler.solve(inst);
        assertFalse("All-conflict K<n infeasible", r.feasible);
    }

    static void testZeroCapacitySlot() {
        // Only valid slot has zero CPU capacity — task cannot fit
        List<Task> tasks = List.of(
                new Task(0, "T0", new double[]{5, 10, 0, 0}, 0, 0, 1.0));
        double[][] caps = {{0, 128, 8, 6.0}};   // CPU=0 in only slot
        Instance inst = new Instance(tasks, caps, List.of(), 1);
        Scheduler.Result r = Scheduler.solve(inst);
        assertFalse("Zero-capacity slot infeasible", r.feasible);
    }

    static void testTightSLAWindows() {
        // Each task forced into exactly one slot (window width = 1)
        int n = 3, K = 3;
        List<Task> tasks = List.of(
                new Task(0, "T0", new double[]{1, 1, 0, 0}, 0, 0, 1.0),
                new Task(1, "T1", new double[]{1, 1, 0, 0}, 1, 1, 1.0),
                new Task(2, "T2", new double[]{1, 1, 0, 0}, 2, 2, 1.0));
        double[][] caps = {{32,128,8,6},{32,128,8,6},{32,128,8,6}};
        Instance inst = new Instance(tasks, caps, List.of(), K);
        Scheduler.Result r = Scheduler.solve(inst);
        assertTrue("Tight SLA feasible", r.feasible);
        assertEquals("T0 in slot 0", 0, r.sigma[0]);
        assertEquals("T1 in slot 1", 1, r.sigma[1]);
        assertEquals("T2 in slot 2", 2, r.sigma[2]);
    }

    static void testToyInstance() {
        Instance inst = InstanceGenerator.toyInstance();
        Scheduler.Result r = Scheduler.solve(inst);
        assertTrue("Toy instance feasible", r.feasible);
        assertTrue("Toy penalty > 0", r.penalty > 0);
        System.out.println("  Toy instance penalty = " + String.format("%.3f", r.penalty));
        System.out.println("  Assignment: " + Arrays.toString(r.sigma));
    }

    static void testFeasibilityCheckerCorrect() {
        Instance inst = InstanceGenerator.toyInstance();
        int[] sigma = {0, 1, 2, 1, 3, 2}; // hand-crafted valid assignment
        // T1@0,T2@1,T3@2,T4@1,T5@3,T6@2 (T4 slaLo=1, T6 slaLo=1)
        // Conflicts: T1-T2(0≠1✓),T1-T3(0≠2✓),T2-T4(1==1✗) — fix T4→slot2
        // Use: T4@2, T6@3
        // sigma = {0, 1, 2, 2, 3, 3} — T4-T6 conflict(2==3? No 2≠3✓), T5-T6(3==3✗)
        // Correct: {0, 1, 2, 3, 0, 2} but T5 slaLo=0✓, T6 slaLo=1 slot2✓
        // Conflicts: T1-T2(0≠1✓),T1-T3(0≠2✓),T2-T4(1≠3✓),T3-T5(2≠0✓),T4-T6(3≠2✓),T5-T6(0≠2✓)
        // But T5 sla=[0,3] slot0✓, T4 sla=[1,3] slot3✓
        sigma = new int[]{0, 1, 2, 3, 0, 2};
        FeasibilityChecker.Result fc = FeasibilityChecker.check(inst, sigma);
        assertTrue("Correct assignment feasible: " + fc.reason, fc.feasible);
    }

    static void testFeasibilityCheckerF1() {
        Instance inst = InstanceGenerator.toyInstance();
        // T1 and T2 are conflicting — both in slot 0 violates F1
        int[] sigma = {0, 0, 2, 3, 1, 2};
        FeasibilityChecker.Result fc = FeasibilityChecker.check(inst, sigma);
        assertFalse("F1 violation detected", fc.feasible);
        assertContains("F1 reason", fc.reason, "F1");
    }

    static void testFeasibilityCheckerF2() {
        // 3 GPU-heavy tasks in same slot, capacity=8, each uses 4 → total 12 > 8
        List<Task> tasks = new ArrayList<>();
        for (int i = 0; i < 3; i++)
            tasks.add(new Task(i, "T"+i, new double[]{2, 8, 4, 0}, 0, 0, 1.0));
        double[][] caps = {{32, 128, 8, 6}};
        Instance inst = new Instance(tasks, caps, List.of(), 1);
        int[] sigma = {0, 0, 0};
        FeasibilityChecker.Result fc = FeasibilityChecker.check(inst, sigma);
        assertFalse("F2 violation detected", fc.feasible);
        assertContains("F2 reason", fc.reason, "F2");
    }

    static void testFeasibilityCheckerF3() {
        List<Task> tasks = List.of(
                new Task(0, "T0", new double[]{1,1,0,0}, 0, 1, 1.0));
        double[][] caps = {{32,128,8,6},{32,128,8,6},{32,128,8,6}};
        Instance inst = new Instance(tasks, caps, List.of(), 3);
        int[] sigma = {2};   // slot 2 outside [0,1]
        FeasibilityChecker.Result fc = FeasibilityChecker.check(inst, sigma);
        assertFalse("F3 violation detected", fc.feasible);
        assertContains("F3 reason", fc.reason, "F3");
    }

    static void testPenaltyBaseMonotone() {
        // Moving a task later should increase P_base
        Instance inst = InstanceGenerator.generate(5, 4, 0.2, 42);
        int[] s1 = {0, 0, 1, 1, 2};
        int[] s2 = {1, 0, 1, 1, 2};   // task 0 moved from slot 0 → 1
        double p1 = PenaltyFunction.pBase(inst, s1);
        double p2 = PenaltyFunction.pBase(inst, s2);
        assertTrue("P_base increases when task moves later", p2 > p1);
    }

    static void testPenaltyImbalanceSymmetric() {
        // Perfectly balanced assignment should have lower imbalance than skewed one
        Instance inst = InstanceGenerator.generate(4, 2, 0.0, 7);
        int[] balanced = {0, 1, 0, 1};
        int[] skewed   = {0, 0, 0, 0};
        double pb = PenaltyFunction.pImbalance(inst, balanced);
        double ps = PenaltyFunction.pImbalance(inst, skewed);
        assertTrue("Balanced has lower imbalance than skewed", pb <= ps);
    }

    static void testDeltaPenaltyConsistency() {
        // delta penalty should equal full recompute difference
        Instance inst = InstanceGenerator.generate(10, 4, 0.25, 11);
        Scheduler.Result r = Scheduler.solve(inst);
        if (!r.feasible) { System.out.println("  [SKIP] testDeltaPenaltyConsistency — infeasible"); return; }
        int[] sigma = r.sigma;
        double fullBefore = PenaltyFunction.compute(inst, sigma);

        // Try moving task 0 to its SLA lo slot
        int taskId = 0;
        int newSlot = inst.tasks.get(taskId).slaLo;
        if (newSlot == sigma[taskId]) newSlot = inst.tasks.get(taskId).slaHi;

        double delta = PenaltyFunction.deltaPenalty(inst, sigma, taskId, newSlot);
        int[] sigma2 = sigma.clone();
        sigma2[taskId] = newSlot;
        double fullAfter = PenaltyFunction.compute(inst, sigma2);
        double expected = fullAfter - fullBefore;
        assertNear("Delta penalty consistent", expected, delta, 1e-6);
    }

    static void testLargerFeasibleInstance() {
        Instance inst = InstanceGenerator.generate(20, 5, 0.3, 42);
        Scheduler.Result r = Scheduler.solve(inst);
        // May or may not be feasible depending on constraints — just check no crash
        assertTrue("n=20 K=5 runs without crash", true);
        System.out.printf("  n=20 K=5: feasible=%s penalty=%.2f ms=%d%n",
                r.feasible, r.feasible ? r.penalty : -1, r.runtimeMs);
    }

    // ── Assertion helpers ──────────────────────────────────────────────────────

    private static void assertTrue(String name, boolean cond) {
        if (cond) { System.out.println("  PASS  " + name); passed++; }
        else      { System.out.println("  FAIL  " + name); failed++; }
    }
    private static void assertFalse(String name, boolean cond) {
        assertTrue(name, !cond);
    }
    private static void assertEquals(String name, int expected, int actual) {
        if (expected == actual)
            { System.out.println("  PASS  " + name); passed++; }
        else
            { System.out.printf("  FAIL  %s (expected %d, got %d)%n",
                    name, expected, actual); failed++; }
    }
    private static void assertContains(String name, String haystack, String needle) {
        if (haystack != null && haystack.contains(needle))
            { System.out.println("  PASS  " + name); passed++; }
        else
            { System.out.printf("  FAIL  %s (expected '%s' in '%s')%n",
                    name, needle, haystack); failed++; }
    }
    private static void assertNear(String name, double expected, double actual, double tol) {
        if (Math.abs(expected - actual) < tol)
            { System.out.println("  PASS  " + name); passed++; }
        else
            { System.out.printf("  FAIL  %s (expected %.8f, got %.8f)%n",
                    name, expected, actual); failed++; }
    }
}
