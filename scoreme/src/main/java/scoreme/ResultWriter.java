package scoreme;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Serialises solver results to the required JSON output format.
 *
 * Required keys per spec:
 *   assignment       : dict mapping task_name → slot (0-based)
 *   penalty          : float
 *   runtime_ms       : int
 *   feasible         : bool
 *   violation_reason : string (null/absent if feasible)
 */
public class ResultWriter {

    /**
     * Write result JSON to filepath and also return the JSON string.
     */
    public static String write(Instance inst, Scheduler.Result result,
                               String filepath) throws IOException {
        String json = toJson(inst, result);
        if (filepath != null)
            Files.writeString(Path.of(filepath), json);
        return json;
    }

    public static String toJson(Instance inst, Scheduler.Result result) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");

        // assignment
        sb.append("  \"assignment\": {\n");
        for (int i = 0; i < inst.n; i++) {
            sb.append("    \"").append(inst.tasks.get(i).name)
              .append("\": ").append(result.sigma[i]);
            if (i < inst.n - 1) sb.append(",");
            sb.append("\n");
        }
        sb.append("  },\n");

        // penalty
        sb.append("  \"penalty\": ")
          .append(result.feasible
                ? String.format("%.6f", result.penalty)
                : "null")
          .append(",\n");

        // runtime_ms
        sb.append("  \"runtime_ms\": ").append(result.runtimeMs).append(",\n");

        // feasible
        sb.append("  \"feasible\": ").append(result.feasible).append(",\n");

        // violation_reason
        if (result.violationReason != null)
            sb.append("  \"violation_reason\": \"")
              .append(result.violationReason.replace("\"", "'"))
              .append("\"\n");
        else
            sb.append("  \"violation_reason\": null\n");

        sb.append("}\n");
        return sb.toString();
    }
}
