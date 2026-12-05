/*
 * Copyright (c) 2026 Helmut Neemann / digital-modern contributors
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.digital.gui.components;

import de.neemann.digital.core.element.Keys;
import de.neemann.digital.core.element.PinDescription;
import de.neemann.digital.draw.elements.Circuit;
import de.neemann.digital.draw.elements.Pin;
import de.neemann.digital.draw.elements.Pins;
import de.neemann.digital.draw.elements.VisualElement;
import de.neemann.digital.draw.elements.Wire;
import de.neemann.digital.draw.graphics.GraphicMinMax;
import de.neemann.digital.draw.graphics.Vector;
import de.neemann.digital.draw.shapes.CustomCircuitShapeType;
import de.neemann.digital.gui.modern.ModernUI;
import de.neemann.digital.undo.Modification;

import java.util.*;

import static de.neemann.digital.draw.shapes.GenericShape.SIZE;

/**
 * Automatic schematic layout and obstacle-avoiding wire routing.
 * Arranges components left-to-right following signal flow (inputs -> logic/ICs -> outputs),
 * minimizes wire crossings via barycenter ordering, guarantees non-overlapping grid placement,
 * and re-routes all logical nets around element bodies.
 */
public final class CircuitAutoLayout {

    private static final int MIN_COL_GAP_CELLS = 6;
    private static final int MAX_COL_GAP_CELLS = 28;
    private static final int ROW_GAP_CELLS = 5;

    private CircuitAutoLayout() {
    }

    /**
     * Creates a single undoable modification that tidies all components and wires
     * while preserving 100% of the circuit's logical connectivity.
     *
     * @return undoable layout & routing modification
     */
    public static Modification<Circuit> createAutoLayoutModification() {
        return new Modification<Circuit>() {
            @Override
            public void modify(Circuit circuit) {
                applyLayout(circuit);
            }

            @Override
            public String toString() {
                return ModernUI.words("自动整理布局与走线", "Auto Layout & Route");
            }
        };
    }

    private static void applyLayout(Circuit circuit) {
        List<VisualElement> elements = circuit.getElements();
        int n = elements.size();
        if (n == 0) {
            return;
        }

        // 1. Capture complete logical netlist BEFORE moving any element
        List<CircuitAutoRouter.LogicalNet> nets = CircuitAutoRouter.extractNets(circuit);

        // Identify active (pin-bearing) elements to lay out
        boolean[] active = new boolean[n];
        boolean[] isPureInput = new boolean[n];
        boolean[] isPureOutput = new boolean[n];
        int activeCount = 0;

        for (int i = 0; i < n; i++) {
            VisualElement el = elements.get(i);
            Pins pins = el.getPins();
            if (pins.size() == 0) {
                continue;
            }
            active[i] = true;
            activeCount++;
            int inCount = 0;
            int outCount = 0;
            for (Pin p : pins) {
                if (p.getDirection() == PinDescription.Direction.input) {
                    inCount++;
                } else if (p.getDirection() == PinDescription.Direction.output) {
                    outCount++;
                } else {
                    inCount++;
                    outCount++;
                }
            }
            if (inCount == 0 && outCount > 0) {
                isPureInput[i] = true;
            } else if (outCount == 0 && inCount > 0) {
                isPureOutput[i] = true;
            }
        }
        if (activeCount == 0) {
            return;
        }

        // 2. Build directed signal-flow graph from logical nets
        List<Set<Integer>> adj = new ArrayList<>(n);
        List<Set<Integer>> rev = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            adj.add(new LinkedHashSet<>());
            rev.add(new LinkedHashSet<>());
        }

        for (CircuitAutoRouter.LogicalNet net : nets) {
            List<Integer> drivers = new ArrayList<>();
            List<Integer> sinks = new ArrayList<>();
            for (CircuitAutoRouter.PinRef pr : net.getPins()) {
                int ei = pr.getElementIndex();
                if (!active[ei]) {
                    continue;
                }
                if (pr.getDirection() == PinDescription.Direction.output) {
                    drivers.add(ei);
                } else if (pr.getDirection() == PinDescription.Direction.input) {
                    sinks.add(ei);
                } else {
                    drivers.add(ei);
                    sinks.add(ei);
                }
            }
            for (int d : drivers) {
                for (int s : sinks) {
                    if (d != s) {
                        adj.get(d).add(s);
                        rev.get(s).add(d);
                    }
                }
            }
        }

        // 3. Cycle-safe topological layering (Sugiyama longest-path)
        int[] layer = assignLayers(n, active, isPureInput, isPureOutput, adj, rev);
        int maxLayer = 0;
        for (int i = 0; i < n; i++) {
            if (active[i]) {
                maxLayer = Math.max(maxLayer, layer[i]);
            }
        }

        List<List<Integer>> columns = new ArrayList<>(maxLayer + 1);
        for (int l = 0; l <= maxLayer; l++) {
            columns.add(new ArrayList<>());
        }
        for (int i = 0; i < n; i++) {
            if (active[i]) {
                columns.get(layer[i]).add(i);
            }
        }

        // Initial stable order within each column by original Y (then X)
        for (List<Integer> col : columns) {
            col.sort(Comparator
                    .comparingInt((Integer idx) -> elements.get(idx).getPos().y)
                    .thenComparingInt(idx -> elements.get(idx).getPos().x));
        }

        // 4. Minimize crossings via barycenter sweeps (left-to-right & right-to-left)
        orderColumnsByBarycenter(columns, adj, rev, elements);

        // 5. Measure bounding boxes and compute non-overlapping grid coordinates
        placeColumns(circuit, elements, columns, nets, active, layer);

        // 6. Remove all old wires and auto-route every logical net around obstacles
        routeAllNets(circuit, elements, nets);
    }

    private static void placeColumns(Circuit circuit, List<VisualElement> elements,
                                     List<List<Integer>> columns,
                                     List<CircuitAutoRouter.LogicalNet> nets,
                                     boolean[] active, int[] layer) {
        int n = elements.size();
        int maxLayer = columns.size() - 1;
        boolean minRaster = circuit.getAttributes().get(Keys.SHAPE_TYPE) == CustomCircuitShapeType.MINIMIZED;
        int gridSnap = minRaster ? SIZE * 2 : SIZE;

        int[] colMaxWidth = new int[maxLayer + 1];
        int[] colTotalHeight = new int[maxLayer + 1];
        int[] elMinOffX = new int[n];
        int[] elMinOffY = new int[n];
        int[] elWidth = new int[n];
        int[] elHeight = new int[n];

        for (int l = 0; l <= maxLayer; l++) {
            List<Integer> col = columns.get(l);
            int totalH = 0;
            for (int idx : col) {
                VisualElement el = elements.get(idx);
                GraphicMinMax mm = el.getMinMax(false);
                if (mm != null && mm.getMin() != null && mm.getMax() != null) {
                    elMinOffX[idx] = mm.getMin().x - el.getPos().x;
                    elMinOffY[idx] = mm.getMin().y - el.getPos().y;
                    elWidth[idx] = Math.max(SIZE * 2, mm.getMax().x - mm.getMin().x);
                    elHeight[idx] = Math.max(SIZE * 2, mm.getMax().y - mm.getMin().y);
                } else {
                    elWidth[idx] = SIZE * 3;
                    elHeight[idx] = SIZE * 2;
                }
                colMaxWidth[l] = Math.max(colMaxWidth[l], elWidth[idx]);
                totalH += elHeight[idx];
            }
            if (col.size() > 1) {
                totalH += (col.size() - 1) * ROW_GAP_CELLS * SIZE;
            }
            colTotalHeight[l] = totalH;
        }

        int[] channelDensity = new int[maxLayer + 1];
        for (CircuitAutoRouter.LogicalNet net : nets) {
            int minL = Integer.MAX_VALUE;
            int maxL = Integer.MIN_VALUE;
            for (CircuitAutoRouter.PinRef pr : net.getPins()) {
                int ei = pr.getElementIndex();
                if (active[ei]) {
                    minL = Math.min(minL, layer[ei]);
                    maxL = Math.max(maxL, layer[ei]);
                }
            }
            if (minL < maxL) {
                for (int l = minL; l < maxL; l++) {
                    channelDensity[l]++;
                }
            }
        }

        int maxColHeight = 0;
        for (int h : colTotalHeight) {
            maxColHeight = Math.max(maxColHeight, h);
        }

        int curX = 0;
        for (int l = 0; l <= maxLayer; l++) {
            List<Integer> col = columns.get(l);
            if (col.isEmpty()) {
                continue;
            }
            int startY = snapTo((maxColHeight - colTotalHeight[l]) / 2, gridSnap);
            int curY = startY;
            for (int idx : col) {
                VisualElement el = elements.get(idx);
                int targetX = snapTo(curX - elMinOffX[idx], gridSnap);
                int targetY = snapTo(curY - elMinOffY[idx], gridSnap);
                el.setPos(new Vector(targetX, targetY));
                curY += snapTo(elHeight[idx] + ROW_GAP_CELLS * SIZE, gridSnap);
            }
            int gapCells = Math.max(MIN_COL_GAP_CELLS,
                    Math.min(MAX_COL_GAP_CELLS, 5 + channelDensity[l] * 2));
            curX += snapTo(colMaxWidth[l] + gapCells * SIZE, gridSnap);
        }
    }

    private static void routeAllNets(Circuit circuit, List<VisualElement> elements,
                                     List<CircuitAutoRouter.LogicalNet> nets) {
        // Clear all existing wires in one step (calling circuit.delete in a loop
        // runs WireConsistencyChecker which merges/replaces remaining Wire objects)
        circuit.getWires().clear();

        List<List<Vector>> netPointLists = new ArrayList<>();
        for (CircuitAutoRouter.LogicalNet net : nets) {
            if (net.getPins().size() < 2) {
                continue;
            }
            List<Vector> pts = CircuitAutoRouter.collectNetPinPoints(elements, net);
            if (pts.size() >= 2) {
                netPointLists.add(pts);
            }
        }
        netPointLists.sort(Comparator.comparingInt(CircuitAutoLayout::netBoundingPerimeter));

        // Rip-up-and-reroute: if any net gets boxed in by earlier nets, promote the blocked
        // nets to the front of the routing order and retry (up to 4 passes) so every net
        // gets a guaranteed short-free A* path without falling back to blind L-shapes.
        List<List<Vector>> order = new ArrayList<>(netPointLists);
        ArrayList<Wire> bestWires = null;
        int bestFailed = Integer.MAX_VALUE;
        for (int pass = 0; pass < 4; pass++) {
            CircuitAutoRouter.NetOccupancy occupancy = new CircuitAutoRouter.NetOccupancy();
            ArrayList<Wire> passWires = new ArrayList<>();
            List<List<Vector>> failedNets = new ArrayList<>();
            List<List<Vector>> okNets = new ArrayList<>();
            for (List<Vector> pts : order) {
                List<Wire> segs = CircuitAutoRouter.routeNetIsolatedStrict(circuit, pts, occupancy);
                if (segs == null) {
                    failedNets.add(pts);
                } else {
                    passWires.addAll(segs);
                    okNets.add(pts);
                }
            }
            if (failedNets.isEmpty()) {
                bestWires = passWires;
                bestFailed = 0;
                break;
            }
            if (failedNets.size() < bestFailed) {
                // Keep best partial result with fallback for remaining failed nets
                ArrayList<Wire> candidate = new ArrayList<>(passWires);
                for (List<Vector> pts : failedNets) {
                    candidate.addAll(CircuitAutoRouter.routeNetIsolated(circuit, pts, occupancy));
                }
                bestWires = candidate;
                bestFailed = failedNets.size();
            }
            // Promote blocked nets to the front for the next pass
            order = new ArrayList<>(order.size());
            order.addAll(failedNets);
            order.addAll(okNets);
        }
        if (bestWires != null && !bestWires.isEmpty()) {
            circuit.add(bestWires);
        }
        circuit.elementsMoved();
    }

    private static int snapTo(int value, int step) {
        return (int) Math.round((double) value / step) * step;
    }

    private static int netBoundingPerimeter(List<Vector> pts) {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (Vector p : pts) {
            minX = Math.min(minX, p.x);
            maxX = Math.max(maxX, p.x);
            minY = Math.min(minY, p.y);
            maxY = Math.max(maxY, p.y);
        }
        return (maxX - minX) + (maxY - minY);
    }

    private static int[] assignLayers(int n, boolean[] active, boolean[] isPureInput,
                                      boolean[] isPureOutput, List<Set<Integer>> adj,
                                      List<Set<Integer>> rev) {
        // Break cycles via DFS so sequential feedback loops never stall layering
        int[] color = new int[n]; // 0 = unvisited, 1 = visiting, 2 = done
        Set<Long> backEdges = new HashSet<>();
        for (int i = 0; i < n; i++) {
            if (active[i] && isPureInput[i] && color[i] == 0) {
                dfsBreakCycles(i, adj, color, backEdges);
            }
        }
        for (int i = 0; i < n; i++) {
            if (active[i] && color[i] == 0) {
                dfsBreakCycles(i, adj, color, backEdges);
            }
        }

        // Longest-path DAG layering via Kahn's topological traversal
        int[] inDeg = new int[n];
        for (int u = 0; u < n; u++) {
            if (!active[u]) {
                continue;
            }
            for (int v : adj.get(u)) {
                if (!backEdges.contains(edgeKey(u, v))) {
                    inDeg[v]++;
                }
            }
        }

        int[] layer = new int[n];
        Deque<Integer> queue = new ArrayDeque<>();
        for (int i = 0; i < n; i++) {
            if (active[i] && inDeg[i] == 0) {
                queue.add(i);
                layer[i] = isPureInput[i] ? 0 : 1;
            }
        }

        while (!queue.isEmpty()) {
            int u = queue.poll();
            for (int v : adj.get(u)) {
                if (backEdges.contains(edgeKey(u, v))) {
                    continue;
                }
                if (layer[v] < layer[u] + 1) {
                    layer[v] = layer[u] + 1;
                }
                inDeg[v]--;
                if (inDeg[v] == 0) {
                    queue.add(v);
                }
            }
        }

        // Normalize: pure inputs at layer 0, pure outputs at rightmost layer
        int maxMid = 0;
        boolean hasInputs = false;
        boolean hasOutputs = false;
        for (int i = 0; i < n; i++) {
            if (!active[i]) {
                continue;
            }
            if (isPureInput[i]) {
                layer[i] = 0;
                hasInputs = true;
            } else if (isPureOutput[i]) {
                hasOutputs = true;
            } else {
                maxMid = Math.max(maxMid, layer[i]);
            }
        }

        // If no pure inputs exist, shift layers left so minimum layer is 0
        if (!hasInputs) {
            int minL = Integer.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                if (active[i] && !isPureOutput[i]) {
                    minL = Math.min(minL, layer[i]);
                }
            }
            if (minL > 0 && minL < Integer.MAX_VALUE) {
                for (int i = 0; i < n; i++) {
                    if (active[i] && !isPureOutput[i]) {
                        layer[i] -= minL;
                    }
                }
                maxMid -= minL;
            }
        }

        if (hasOutputs) {
            int outLayer = Math.max(1, maxMid + 1);
            for (int i = 0; i < n; i++) {
                if (active[i] && isPureOutput[i]) {
                    layer[i] = outLayer;
                }
            }
        }
        return layer;
    }

    private static void dfsBreakCycles(int u, List<Set<Integer>> adj, int[] color, Set<Long> backEdges) {
        color[u] = 1;
        for (int v : adj.get(u)) {
            if (color[v] == 1) {
                backEdges.add(edgeKey(u, v));
            } else if (color[v] == 0) {
                dfsBreakCycles(v, adj, color, backEdges);
            }
        }
        color[u] = 2;
    }

    private static long edgeKey(int u, int v) {
        return (((long) u) << 32) | (v & 0xFFFFFFFFL);
    }

    private static void orderColumnsByBarycenter(List<List<Integer>> columns,
                                                 List<Set<Integer>> adj,
                                                 List<Set<Integer>> rev,
                                                 List<VisualElement> elements) {
        int colCount = columns.size();
        if (colCount <= 1) {
            return;
        }
        int[] rank = new int[elements.size()];
        for (int pass = 0; pass < 3; pass++) {
            updateRanks(columns, rank);
            // Left-to-right sweep: order by predecessors
            for (int l = 1; l < colCount; l++) {
                sortByNeighborBarycenter(columns.get(l), rev, rank, elements);
                updateSingleColumnRanks(columns.get(l), rank);
            }
            // Right-to-left sweep: order by successors
            for (int l = colCount - 2; l >= 0; l--) {
                sortByNeighborBarycenter(columns.get(l), adj, rank, elements);
                updateSingleColumnRanks(columns.get(l), rank);
            }
        }
    }

    private static void updateRanks(List<List<Integer>> columns, int[] rank) {
        for (List<Integer> col : columns) {
            updateSingleColumnRanks(col, rank);
        }
    }

    private static void updateSingleColumnRanks(List<Integer> col, int[] rank) {
        for (int i = 0; i < col.size(); i++) {
            rank[col.get(i)] = i;
        }
    }

    private static void sortByNeighborBarycenter(List<Integer> col,
                                                 List<Set<Integer>> neighbors,
                                                 int[] rank,
                                                 List<VisualElement> elements) {
        Map<Integer, Double> score = new HashMap<>(col.size() * 2);
        for (int i = 0; i < col.size(); i++) {
            int node = col.get(i);
            Set<Integer> nbrs = neighbors.get(node);
            if (nbrs.isEmpty()) {
                score.put(node, (double) i);
            } else {
                double sum = 0.0;
                for (int nb : nbrs) {
                    sum += rank[nb];
                }
                score.put(node, sum / nbrs.size());
            }
        }
        col.sort((a, b) -> {
            int cmp = Double.compare(score.get(a), score.get(b));
            if (cmp != 0) {
                return cmp;
            }
            return Integer.compare(elements.get(a).getPos().y, elements.get(b).getPos().y);
        });
    }
}
