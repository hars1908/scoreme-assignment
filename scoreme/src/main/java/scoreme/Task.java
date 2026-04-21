package scoreme;

/**
 * Represents a single pipeline task in the MSME Credit Scheduling problem.
 *
 * Design decision: immutable record-like class — tasks never mutate after
 * parsing; only the assignment (slot) changes, held externally in the solver.
 */
public class Task {
    public final int    id;          // 0-based index
    public final String name;        // e.g. "T0", "T1"
    public final double[] resources; // [CPU, RAM, GPU, Network]
    public final int    slaLo;       // earliest allowed slot (0-based)
    public final int    slaHi;       // latest  allowed slot (0-based)
    public final double weight;      // priority weight w(i)

    public Task(int id, String name, double[] resources,
                int slaLo, int slaHi, double weight) {
        this.id        = id;
        this.name      = name;
        this.resources = resources;
        this.slaLo     = slaLo;
        this.slaHi     = slaHi;
        this.weight    = weight;
    }

    /** Number of resource dimensions. */
    public int dims() { return resources.length; }

    @Override
    public String toString() {
        return String.format("Task{%s w=%.2f sla=[%d,%d]}", name, weight, slaLo, slaHi);
    }
}
