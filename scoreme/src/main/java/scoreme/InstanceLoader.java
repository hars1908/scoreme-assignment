package scoreme;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Minimal hand-written JSON parser for the instance format produced by the
 * ScoreMe instance generator.  No external libraries used (forbidden by spec).
 *
 * Design decision: rather than implementing a general JSON parser (complex and
 * error-prone without libraries), we exploit the known fixed schema of the
 * generator output and parse field-by-field using simple string splitting.
 * This is robust for machine-generated JSON where whitespace is predictable.
 */
public class InstanceLoader {

    /**
     * Load an Instance from a JSON file produced by generate_instance().
     *
     * Expected top-level keys (in any order):
     *   tasks      : ["T0","T1",...]
     *   conflicts  : [[i,j],...]
     *   resources  : [[cpu,ram,gpu,net],...]
     *   capacities : [[cpu,ram,gpu,net],...]   (K entries)
     *   windows    : [[lo,hi],...]
     *   weights    : [w0,w1,...]
     *   K          : int
     */
    public static Instance load(String filepath) throws IOException {
        String raw = Files.readString(Path.of(filepath));
        // Normalise to single line for simpler parsing
        raw = raw.replaceAll("\\s+", " ");

        int K         = extractInt(raw, "\"K\"");
        List<String> taskNames = extractStringArray(raw, "\"tasks\"");
        List<int[]>  conflicts = extractIntPairArray(raw, "\"conflicts\"");
        List<double[]> resources  = extractDoubleArrayArray(raw, "\"resources\"");
        List<double[]> capacities = extractDoubleArrayArray(raw, "\"capacities\"");
        List<int[]>  windows   = extractIntPairArray(raw, "\"windows\"");
        List<Double> weights   = extractDoubleArray(raw, "\"weights\"");

        int n = taskNames.size();
        List<Task> tasks = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            tasks.add(new Task(
                i,
                taskNames.get(i),
                resources.get(i),
                windows.get(i)[0],
                windows.get(i)[1],
                weights.get(i)
            ));
        }

        double[][] caps = new double[K][];
        for (int s = 0; s < K; s++) caps[s] = capacities.get(s);

        return new Instance(tasks, caps, conflicts, K);
    }

    // -----------------------------------------------------------------------
    // Private parsing helpers
    // -----------------------------------------------------------------------

    private static int extractInt(String json, String key) {
        int ki = json.indexOf(key);
        if (ki < 0) throw new RuntimeException("Key not found: " + key);
        int colon = json.indexOf(':', ki);
        int start = colon + 1;
        while (start < json.length() && json.charAt(start) == ' ') start++;
        int end = start;
        while (end < json.length() && (Character.isDigit(json.charAt(end))
               || json.charAt(end) == '-')) end++;
        return Integer.parseInt(json.substring(start, end).trim());
    }

    private static List<String> extractStringArray(String json, String key) {
        String inner = extractRawArray(json, key);
        List<String> result = new ArrayList<>();
        for (String tok : inner.split(",")) {
            String t = tok.trim().replaceAll("\"", "");
            if (!t.isEmpty()) result.add(t);
        }
        return result;
    }

    private static List<Double> extractDoubleArray(String json, String key) {
        String inner = extractRawArray(json, key);
        List<Double> result = new ArrayList<>();
        for (String tok : inner.split(",")) {
            String t = tok.trim();
            if (!t.isEmpty()) result.add(Double.parseDouble(t));
        }
        return result;
    }

    /**
     * Extracts an array-of-pairs: [[a,b],[c,d],...].
     * Handles both int and float pairs; returns int[] truncating decimals.
     */
    private static List<int[]> extractIntPairArray(String json, String key) {
        List<int[]> result = new ArrayList<>();
        String outer = extractRawArray(json, key).trim();
        if (outer.isEmpty()) return result;
        // Each element is [a, b]
        int i = 0;
        while (i < outer.length()) {
            int lb = outer.indexOf('[', i);
            if (lb < 0) break;
            int rb = outer.indexOf(']', lb);
            String pair = outer.substring(lb + 1, rb);
            String[] parts = pair.split(",");
            result.add(new int[]{
                (int) Double.parseDouble(parts[0].trim()),
                (int) Double.parseDouble(parts[1].trim())
            });
            i = rb + 1;
        }
        return result;
    }

    private static List<double[]> extractDoubleArrayArray(String json, String key) {
        List<double[]> result = new ArrayList<>();
        String outer = extractRawArray(json, key).trim();
        if (outer.isEmpty()) return result;
        int i = 0;
        while (i < outer.length()) {
            int lb = outer.indexOf('[', i);
            if (lb < 0) break;
            int rb = outer.indexOf(']', lb);
            String row = outer.substring(lb + 1, rb);
            String[] parts = row.split(",");
            double[] arr = new double[parts.length];
            for (int j = 0; j < parts.length; j++)
                arr[j] = Double.parseDouble(parts[j].trim());
            result.add(arr);
            i = rb + 1;
        }
        return result;
    }

    /**
     * Finds the JSON value array for a given key and returns its inner content
     * (between the outermost '[' and ']'), handling nested brackets.
     */
    private static String extractRawArray(String json, String key) {
        int ki = json.indexOf(key);
        if (ki < 0) throw new RuntimeException("Key not found: " + key);
        int colon = json.indexOf(':', ki);
        int lb = json.indexOf('[', colon);
        if (lb < 0) throw new RuntimeException("No array for key: " + key);
        // Find matching closing bracket (depth-aware)
        int depth = 0, end = lb;
        while (end < json.length()) {
            char c = json.charAt(end);
            if (c == '[') depth++;
            else if (c == ']') { depth--; if (depth == 0) break; }
            end++;
        }
        return json.substring(lb + 1, end);
    }

    // -----------------------------------------------------------------------
    // Serialise instance to JSON (for generated test instances)
    // -----------------------------------------------------------------------
    public static void save(Instance inst, String filepath) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        // tasks
        sb.append("  \"tasks\": [");
        for (int i = 0; i < inst.n; i++) {
            sb.append("\"").append(inst.tasks.get(i).name).append("\"");
            if (i < inst.n - 1) sb.append(", ");
        }
        sb.append("],\n");
        // conflicts
        sb.append("  \"conflicts\": [");
        boolean first = true;
        for (int i = 0; i < inst.n; i++) {
            for (int j : inst.adjSets[i]) {
                if (j > i) {
                    if (!first) sb.append(", ");
                    sb.append("[").append(i).append(", ").append(j).append("]");
                    first = false;
                }
            }
        }
        sb.append("],\n");
        // resources
        sb.append("  \"resources\": [");
        for (int i = 0; i < inst.n; i++) {
            sb.append(arrayToJson(inst.tasks.get(i).resources));
            if (i < inst.n - 1) sb.append(", ");
        }
        sb.append("],\n");
        // capacities
        sb.append("  \"capacities\": [");
        for (int s = 0; s < inst.K; s++) {
            sb.append(arrayToJson(inst.capacities[s]));
            if (s < inst.K - 1) sb.append(", ");
        }
        sb.append("],\n");
        // windows
        sb.append("  \"windows\": [");
        for (int i = 0; i < inst.n; i++) {
            Task t = inst.tasks.get(i);
            sb.append("[").append(t.slaLo).append(", ").append(t.slaHi).append("]");
            if (i < inst.n - 1) sb.append(", ");
        }
        sb.append("],\n");
        // weights
        sb.append("  \"weights\": [");
        for (int i = 0; i < inst.n; i++) {
            sb.append(String.format("%.4f", inst.tasks.get(i).weight));
            if (i < inst.n - 1) sb.append(", ");
        }
        sb.append("],\n");
        sb.append("  \"K\": ").append(inst.K).append("\n");
        sb.append("}\n");
        Files.writeString(Path.of(filepath), sb.toString());
    }

    private static String arrayToJson(double[] arr) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < arr.length; i++) {
            sb.append(String.format("%.4f", arr[i]));
            if (i < arr.length - 1) sb.append(", ");
        }
        sb.append("]");
        return sb.toString();
    }
}
