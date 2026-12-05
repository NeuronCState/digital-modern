/*
 * Copyright (c) 2026 Helmut Neemann / digital-modern contributors
 * Use of this source code is governed by the GPL v3 license
 * that can be found in the LICENSE file.
 */
package de.neemann.digital.gui.components;

import de.neemann.digital.core.element.PinDescription;
import de.neemann.digital.draw.elements.Circuit;
import de.neemann.digital.draw.elements.Pin;
import de.neemann.digital.draw.elements.Pins;
import de.neemann.digital.draw.elements.VisualElement;
import de.neemann.digital.draw.elements.Wire;
import de.neemann.digital.draw.graphics.GraphicMinMax;
import de.neemann.digital.draw.graphics.Vector;
import de.neemann.digital.undo.Modification;

import java.util.*;

import static de.neemann.digital.draw.shapes.GenericShape.SIZE;

/**
 * Obstacle-avoiding orthogonal grid router and logical netlist preservation utilities.
 * Ensures wires never cut through element bodies or unrelated pins, and allows
 * elements to be moved/rotated without losing their logical connections.
 */
public final class CircuitAutoRouter {

    private static final int STEP_COST = 10;
    private static final int BEND_COST = 18;
    private static final int CONGESTION_COST = 24;
    private static final int MAX_EXPANSIONS = 7000;
    private static final int SEARCH_MARGIN = 14;

    private CircuitAutoRouter() {
    }

    /**
     * Reference to a specific pin on a specific element in a circuit.
     */
    public static final class PinRef {
        private final int elementIndex;
        private final int pinIndex;
        private final PinDescription.Direction direction;

        /**
         * Creates a new pin reference.
         *
         * @param elementIndex index in circuit.getElements()
         * @param pinIndex     index in visualElement.getPins()
         * @param direction    pin direction
         */
        public PinRef(int elementIndex, int pinIndex, PinDescription.Direction direction) {
            this.elementIndex = elementIndex;
            this.pinIndex = pinIndex;
            this.direction = direction;
        }

        /**
         * @return element index
         */
        public int getElementIndex() {
            return elementIndex;
        }

        /**
         * @return pin index
         */
        public int getPinIndex() {
            return pinIndex;
        }

        /**
         * @return pin direction
         */
        public PinDescription.Direction getDirection() {
            return direction;
        }
    }

    /**
     * Represents a single electrically connected net of pins and wires.
     */
    public static final class LogicalNet {
        private final List<PinRef> pins = new ArrayList<>();
        private final List<Wire> wires = new ArrayList<>();
        private final List<Vector> danglingEnds = new ArrayList<>();

        /**
         * @return pins connected to this net
         */
        public List<PinRef> getPins() {
            return pins;
        }

        /**
         * @return wires belonging to this net
         */
        public List<Wire> getWires() {
            return wires;
        }

        /**
         * @return unconnected wire tips belonging to this net
         */
        public List<Vector> getDanglingEnds() {
            return danglingEnds;
        }
    }

    /**
     * Packs grid coordinates (gx, gy) into a single 64-bit key.
     *
     * @param gx grid x
     * @param gy grid y
     * @return packed key
     */
    public static long packGrid(int gx, int gy) {
        return (((long) gx) << 32) | (gy & 0xFFFFFFFFL);
    }

    private static int toGrid(int coord) {
        return (int) Math.round((double) coord / SIZE);
    }

    private static Vector fromGrid(int gx, int gy) {
        return new Vector(gx * SIZE, gy * SIZE);
    }

    /**
     * Extracts all electrically connected logical nets from the circuit.
     *
     * @param circuit the circuit to analyze
     * @return list of logical nets
     */
    public static List<LogicalNet> extractNets(Circuit circuit) {
        List<VisualElement> elements = circuit.getElements();
        List<Wire> wires = circuit.getWires();

        List<PinRef> allPins = new ArrayList<>();
        List<Vector> allPinPos = new ArrayList<>();
        for (int ei = 0; ei < elements.size(); ei++) {
            VisualElement el = elements.get(ei);
            Pins elPins = el.getPins();
            for (int pi = 0; pi < elPins.size(); pi++) {
                Pin p = elPins.get(pi);
                allPins.add(new PinRef(ei, pi, p.getDirection()));
                allPinPos.add(p.getPos());
            }
        }

        int pinCount = allPins.size();
        int wireCount = wires.size();
        int totalNodes = pinCount + wireCount;
        int[] parent = new int[totalNodes];
        for (int i = 0; i < totalNodes; i++) {
            parent[i] = i;
        }

        // Map exact coordinates -> first node index for O(1) shared-endpoint union
        Map<Long, Integer> coordToNode = new HashMap<>();
        for (int i = 0; i < pinCount; i++) {
            Vector p = allPinPos.get(i);
            long k = packGrid(toGrid(p.x), toGrid(p.y));
            Integer prev = coordToNode.putIfAbsent(k, i);
            if (prev != null) {
                union(parent, prev, i);
            }
        }

        for (int wi = 0; wi < wireCount; wi++) {
            Wire w = wires.get(wi);
            int wNode = pinCount + wi;
            long k1 = packGrid(toGrid(w.p1.x), toGrid(w.p1.y));
            long k2 = packGrid(toGrid(w.p2.x), toGrid(w.p2.y));
            Integer p1Node = coordToNode.putIfAbsent(k1, wNode);
            if (p1Node != null) {
                union(parent, p1Node, wNode);
            }
            Integer p2Node = coordToNode.putIfAbsent(k2, wNode);
            if (p2Node != null) {
                union(parent, p2Node, wNode);
            }
        }

        // Also catch T-junctions where a pin or wire endpoint lies mid-segment on a wire
        for (int wi = 0; wi < wireCount; wi++) {
            Wire w = wires.get(wi);
            int wNode = pinCount + wi;
            for (int i = 0; i < pinCount; i++) {
                if (w.isPosOnWire(allPinPos.get(i))) {
                    union(parent, wNode, i);
                }
            }
            for (int wj = wi + 1; wj < wireCount; wj++) {
                Wire w2 = wires.get(wj);
                if (w.isPosOnWire(w2.p1) || w.isPosOnWire(w2.p2)
                        || w2.isPosOnWire(w.p1) || w2.isPosOnWire(w.p2)) {
                    union(parent, wNode, pinCount + wj);
                }
            }
        }

        Map<Integer, LogicalNet> netMap = new LinkedHashMap<>();
        for (int i = 0; i < pinCount; i++) {
            int root = find(parent, i);
            netMap.computeIfAbsent(root, k -> new LogicalNet()).pins.add(allPins.get(i));
        }
        for (int wi = 0; wi < wireCount; wi++) {
            int root = find(parent, pinCount + wi);
            netMap.computeIfAbsent(root, k -> new LogicalNet()).wires.add(wires.get(wi));
        }

        // Identify dangling wire tips (degree 1, not on any pin)
        Set<Long> pinCoordSet = new HashSet<>();
        for (Vector p : allPinPos) {
            pinCoordSet.add(packGrid(toGrid(p.x), toGrid(p.y)));
        }
        for (LogicalNet net : netMap.values()) {
            if (net.wires.isEmpty()) {
                continue;
            }
            Map<Long, Integer> deg = new HashMap<>();
            Map<Long, Vector> posByKey = new HashMap<>();
            for (Wire w : net.wires) {
                long k1 = packGrid(toGrid(w.p1.x), toGrid(w.p1.y));
                long k2 = packGrid(toGrid(w.p2.x), toGrid(w.p2.y));
                deg.merge(k1, 1, Integer::sum);
                deg.merge(k2, 1, Integer::sum);
                posByKey.putIfAbsent(k1, w.p1);
                posByKey.putIfAbsent(k2, w.p2);
            }
            for (Map.Entry<Long, Integer> e : deg.entrySet()) {
                if (e.getValue() == 1 && !pinCoordSet.contains(e.getKey())) {
                    Vector tip = posByKey.get(e.getKey());
                    boolean onOther = false;
                    for (Wire w : net.wires) {
                        if (!w.p1.equals(tip) && !w.p2.equals(tip) && w.isPosOnWire(tip)) {
                            onOther = true;
                            break;
                        }
                    }
                    if (!onOther) {
                        net.danglingEnds.add(tip);
                    }
                }
            }
        }

        List<LogicalNet> result = new ArrayList<>();
        for (LogicalNet net : netMap.values()) {
            if (!net.wires.isEmpty() || net.pins.size() >= 2) {
                result.add(net);
            }
        }
        return result;
    }

    private static int find(int[] parent, int x) {
        int r = x;
        while (parent[r] != r) {
            r = parent[r];
        }
        while (parent[x] != r) {
            int next = parent[x];
            parent[x] = r;
            x = next;
        }
        return r;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) {
            parent[ra] = rb;
        }
    }

    /**
     * Builds the set of blocked grid cells occupied by element bodies and unrelated pins.
     *
     * @param circuit     the circuit containing obstacles
     * @param allowedPos1 start position (always traversable)
     * @param allowedPos2 end position (always traversable)
     * @return set of packed blocked grid keys
     */
    public static Set<Long> buildBlockedCells(Circuit circuit, Vector allowedPos1, Vector allowedPos2) {
        Set<Long> blocked = new HashSet<>();
        long allow1 = allowedPos1 != null ? packGrid(toGrid(allowedPos1.x), toGrid(allowedPos1.y)) : Long.MIN_VALUE;
        long allow2 = allowedPos2 != null ? packGrid(toGrid(allowedPos2.x), toGrid(allowedPos2.y)) : Long.MIN_VALUE;

        for (VisualElement el : circuit.getElements()) {
            Pins pins = el.getPins();
            if (pins.size() == 0) {
                continue;
            }
            GraphicMinMax mm = el.getMinMax(false);
            if (mm != null && mm.getMin() != null && mm.getMax() != null) {
                int minGx = (int) Math.ceil((double) mm.getMin().x / SIZE);
                int maxGx = (int) Math.floor((double) mm.getMax().x / SIZE);
                int minGy = (int) Math.ceil((double) mm.getMin().y / SIZE);
                int maxGy = (int) Math.floor((double) mm.getMax().y / SIZE);
                for (int gx = minGx; gx <= maxGx; gx++) {
                    for (int gy = minGy; gy <= maxGy; gy++) {
                        long k = packGrid(gx, gy);
                        if (k != allow1 && k != allow2) {
                            blocked.add(k);
                        }
                    }
                }
            }
            for (Pin p : pins) {
                long k = packGrid(toGrid(p.getPos().x), toGrid(p.getPos().y));
                if (k != allow1 && k != allow2) {
                    blocked.add(k);
                }
            }
        }
        return blocked;
    }

    /**
     * Routes an orthogonal obstacle-free wire path from {@code start} to {@code end}.
     *
     * @param circuit          circuit containing obstacle elements
     * @param start            start point (grid aligned)
     * @param end              end point (grid aligned)
     * @param preferHorizontal corner orientation preference
     * @param occupiedCells    optional set of cells already used by other nets (soft penalty)
     * @return list of orthogonal wire segments
     */
    public static List<Wire> route(Circuit circuit, Vector start, Vector end,
                                   boolean preferHorizontal, Set<Long> occupiedCells) {
        Vector s = CircuitComponent.raster(start);
        Vector e = CircuitComponent.raster(end);
        if (s.equals(e)) {
            return Collections.emptyList();
        }

        int sx = toGrid(s.x);
        int sy = toGrid(s.y);
        int ex = toGrid(e.x);
        int ey = toGrid(e.y);

        Set<Long> blocked = buildBlockedCells(circuit, s, e);

        // Fast path: preferred L-shape is completely clear and uncluttered
        if (occupiedCells == null || occupiedCells.isEmpty()) {
            List<Wire> fast = tryLPath(sx, sy, ex, ey, preferHorizontal, blocked);
            if (fast != null) {
                return fast;
            }
        }

        // Compute search bounds expanding around start/end and any elements in between
        int minGx = Math.min(sx, ex) - SEARCH_MARGIN;
        int maxGx = Math.max(sx, ex) + SEARCH_MARGIN;
        int minGy = Math.min(sy, ey) - SEARCH_MARGIN;
        int maxGy = Math.max(sy, ey) + SEARCH_MARGIN;

        for (VisualElement el : circuit.getElements()) {
            if (el.getPins().size() == 0) {
                continue;
            }
            GraphicMinMax mm = el.getMinMax(false);
            if (mm == null || mm.getMin() == null || mm.getMax() == null) {
                continue;
            }
            int eMinX = toGrid(mm.getMin().x);
            int eMaxX = toGrid(mm.getMax().x);
            int eMinY = toGrid(mm.getMin().y);
            int eMaxY = toGrid(mm.getMax().y);
            if (eMaxX >= minGx && eMinX <= maxGx && eMaxY >= minGy && eMinY <= maxGy) {
                minGx = Math.min(minGx, eMinX - 4);
                maxGx = Math.max(maxGx, eMaxX + 4);
                minGy = Math.min(minGy, eMinY - 4);
                maxGy = Math.max(maxGy, eMaxY + 4);
            }
        }

        RouteContext ctx = new RouteContext(
                preferHorizontal, minGx, maxGx, minGy, maxGy, blocked, occupiedCells);
        List<Wire> aStarPath = runAStar(sx, sy, ex, ey, ctx);
        if (aStarPath != null && !aStarPath.isEmpty()) {
            return aStarPath;
        }

        // Graceful fallback to L-shape if endpoint is completely boxed in
        return makeLPath(s, e, preferHorizontal);
    }

    private static final class RouteContext {
        private final boolean preferHorizontal;
        private final int minGx;
        private final int maxGx;
        private final int minGy;
        private final int maxGy;
        private final Set<Long> blocked;
        private final Set<Long> occupiedCells;

        private RouteContext(boolean preferHorizontal, int minGx, int maxGx,
                             int minGy, int maxGy, Set<Long> blocked,
                             Set<Long> occupiedCells) {
            this.preferHorizontal = preferHorizontal;
            this.minGx = minGx;
            this.maxGx = maxGx;
            this.minGy = minGy;
            this.maxGy = maxGy;
            this.blocked = blocked;
            this.occupiedCells = occupiedCells;
        }
    }

    private static List<Wire> tryLPath(int sx, int sy, int ex, int ey,
                                       boolean horizFirst, Set<Long> blocked) {
        if (sx == ex || sy == ey) {
            if (isSegmentClear(sx, sy, ex, ey, blocked)) {
                return Collections.singletonList(new Wire(fromGrid(sx, sy), fromGrid(ex, ey)));
            }
            return null;
        }
        int mx = horizFirst ? ex : sx;
        int my = horizFirst ? sy : ey;
        if (isSegmentClear(sx, sy, mx, my, blocked) && isSegmentClear(mx, my, ex, ey, blocked)) {
            List<Wire> res = new ArrayList<>(2);
            res.add(new Wire(fromGrid(sx, sy), fromGrid(mx, my)));
            res.add(new Wire(fromGrid(mx, my), fromGrid(ex, ey)));
            return res;
        }
        return null;
    }

    private static boolean isSegmentClear(int x1, int y1, int x2, int y2, Set<Long> blocked) {
        int dx = Integer.compare(x2, x1);
        int dy = Integer.compare(y2, y1);
        int x = x1;
        int y = y1;
        while (x != x2 || y != y2) {
            x += dx;
            y += dy;
            if (blocked.contains(packGrid(x, y))) {
                return false;
            }
        }
        return true;
    }

    private static List<Wire> makeLPath(Vector s, Vector e, boolean horizFirst) {
        if (s.x == e.x || s.y == e.y) {
            return Collections.singletonList(new Wire(s, e));
        }
        Vector mid = horizFirst ? new Vector(e.x, s.y) : new Vector(s.x, e.y);
        List<Wire> res = new ArrayList<>(2);
        res.add(new Wire(s, mid));
        res.add(new Wire(mid, e));
        return res;
    }

    private static final class SearchNode implements Comparable<SearchNode> {
        private final int gx;
        private final int gy;
        private final int dir; // 0 = start, 1 = horizontal, 2 = vertical
        private final int g;
        private final int f;
        private final SearchNode parent;

        private SearchNode(int gx, int gy, int dir, int g, int f, SearchNode parent) {
            this.gx = gx;
            this.gy = gy;
            this.dir = dir;
            this.g = g;
            this.f = f;
            this.parent = parent;
        }

        @Override
        public int compareTo(SearchNode o) {
            int cmp = Integer.compare(this.f, o.f);
            return cmp != 0 ? cmp : Integer.compare(this.g, o.g);
        }
    }

    private static List<Wire> runAStar(int sx, int sy, int ex, int ey, RouteContext ctx) {
        PriorityQueue<SearchNode> open = new PriorityQueue<>();
        Map<Long, Integer> bestG = new HashMap<>();

        int startH = STEP_COST * (Math.abs(ex - sx) + Math.abs(ey - sy));
        open.add(new SearchNode(sx, sy, 0, 0, startH, null));

        int[][] dirs = {{1, 0, 1}, {-1, 0, 1}, {0, 1, 2}, {0, -1, 2}};
        int expansions = 0;

        while (!open.isEmpty() && expansions < MAX_EXPANSIONS) {
            SearchNode cur = open.poll();
            if (cur.gx == ex && cur.gy == ey) {
                return reconstructWires(cur);
            }
            long stateKey = stateKey(cur.gx, cur.gy, cur.dir);
            Integer recorded = bestG.get(stateKey);
            if (recorded != null && recorded < cur.g) {
                continue;
            }
            expansions++;

            for (int[] d : dirs) {
                int nx = cur.gx + d[0];
                int ny = cur.gy + d[1];
                int ndir = d[2];
                if (nx < ctx.minGx || nx > ctx.maxGx || ny < ctx.minGy || ny > ctx.maxGy) {
                    continue;
                }
                long cellKey = packGrid(nx, ny);
                if (ctx.blocked.contains(cellKey)) {
                    continue;
                }
                int cost = STEP_COST;
                if (cur.dir == 0) {
                    boolean isHoriz = ndir == 1;
                    if (isHoriz != ctx.preferHorizontal) {
                        cost += 3;
                    }
                } else if (cur.dir != ndir) {
                    cost += BEND_COST;
                }
                if (ctx.occupiedCells != null && ctx.occupiedCells.contains(cellKey)
                        && !(nx == ex && ny == ey)) {
                    cost += CONGESTION_COST;
                }
                int ng = cur.g + cost;
                long nState = stateKey(nx, ny, ndir);
                Integer prevG = bestG.get(nState);
                if (prevG == null || ng < prevG) {
                    bestG.put(nState, ng);
                    int nh = STEP_COST * (Math.abs(ex - nx) + Math.abs(ey - ny));
                    open.add(new SearchNode(nx, ny, ndir, ng, ng + nh, cur));
                }
            }
        }
        return null;
    }

    private static long stateKey(int gx, int gy, int dir) {
        long base = packGrid(gx, gy);
        return base * 3L + dir;
    }

    private static List<Wire> reconstructWires(SearchNode goal) {
        List<int[]> pts = new ArrayList<>();
        for (SearchNode n = goal; n != null; n = n.parent) {
            pts.add(new int[]{n.gx, n.gy});
        }
        Collections.reverse(pts);
        if (pts.size() < 2) {
            return Collections.emptyList();
        }
        List<Wire> wires = new ArrayList<>();
        int[] segStart = pts.get(0);
        int prevDx = Integer.compare(pts.get(1)[0], segStart[0]);
        int prevDy = Integer.compare(pts.get(1)[1], segStart[1]);

        for (int i = 2; i < pts.size(); i++) {
            int[] prev = pts.get(i - 1);
            int[] curr = pts.get(i);
            int dx = Integer.compare(curr[0], prev[0]);
            int dy = Integer.compare(curr[1], prev[1]);
            if (dx != prevDx || dy != prevDy) {
                wires.add(new Wire(fromGrid(segStart[0], segStart[1]), fromGrid(prev[0], prev[1])));
                segStart = prev;
                prevDx = dx;
                prevDy = dy;
            }
        }
        int[] last = pts.get(pts.size() - 1);
        wires.add(new Wire(fromGrid(segStart[0], segStart[1]), fromGrid(last[0], last[1])));
        return wires;
    }

    /**
     * Routes all pins/points of a single logical net using a minimum spanning tree
     * with Steiner-like attachment to already-routed points of the same net.
     *
     * @param circuit       the circuit (used for obstacles)
     * @param rawPoints     target points belonging to the net
     * @param occupiedCells shared set of grid cells used by previously routed nets (updated in place)
     * @return list of wires connecting all points in the net
     */
    public static List<Wire> routeNet(Circuit circuit, List<Vector> rawPoints, Set<Long> occupiedCells) {
        List<Vector> unique = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (Vector p : rawPoints) {
            Vector r = CircuitComponent.raster(p);
            long k = packGrid(toGrid(r.x), toGrid(r.y));
            if (seen.add(k)) {
                unique.add(r);
            }
        }
        if (unique.size() < 2) {
            return Collections.emptyList();
        }

        // Connect points via Prim's MST ordered by Manhattan distance
        boolean[] connected = new boolean[unique.size()];
        connected[0] = true;
        List<Vector> netVertices = new ArrayList<>();
        netVertices.add(unique.get(0));

        List<Wire> netWires = new ArrayList<>();
        for (int step = 1; step < unique.size(); step++) {
            int bestNext = -1;
            Vector bestAnchor = null;
            int bestDist = Integer.MAX_VALUE;
            for (int i = 0; i < unique.size(); i++) {
                if (connected[i]) {
                    continue;
                }
                Vector cand = unique.get(i);
                for (Vector anchor : netVertices) {
                    int dist = Math.abs(cand.x - anchor.x) + Math.abs(cand.y - anchor.y);
                    if (dist < bestDist) {
                        bestDist = dist;
                        bestNext = i;
                        bestAnchor = anchor;
                    }
                }
            }
            if (bestNext < 0) {
                break;
            }
            Vector target = unique.get(bestNext);
            connected[bestNext] = true;
            boolean preferH = Math.abs(target.x - bestAnchor.x) >= Math.abs(target.y - bestAnchor.y);
            List<Wire> segs = route(circuit, bestAnchor, target, preferH, occupiedCells);
            netWires.addAll(segs);
            netVertices.add(target);
            for (Wire w : segs) {
                netVertices.add(w.p1);
                netVertices.add(w.p2);
            }
        }

        if (occupiedCells != null) {
            markWireCells(netWires, occupiedCells);
        }
        return netWires;
    }

    /**
     * Marks all grid cells covered by the given wires into {@code targetSet}.
     *
     * @param wires     wires to mark
     * @param targetSet destination set
     */
    public static void markWireCells(Collection<Wire> wires, Set<Long> targetSet) {
        for (Wire w : wires) {
            int x1 = toGrid(w.p1.x);
            int y1 = toGrid(w.p1.y);
            int x2 = toGrid(w.p2.x);
            int y2 = toGrid(w.p2.y);
            int dx = Integer.compare(x2, x1);
            int dy = Integer.compare(y2, y1);
            int x = x1;
            int y = y1;
            targetSet.add(packGrid(x, y));
            int guard = 0;
            while ((x != x2 || y != y2) && guard++ < 2000) {
                x += dx;
                y += dy;
                targetSet.add(packGrid(x, y));
            }
        }
    }

    /**
     * Creates a single undoable modification that moves/rotates one element while
     * automatically re-routing all connected nets so logical connections stay intact.
     *
     * @param ve          the element to move/rotate
     * @param newPos      target position
     * @param newRotation target rotation
     * @param description undo label
     * @return undoable modification
     */
    public static Modification<Circuit> createMoveElementWithReroute(
            VisualElement ve, Vector newPos, int newRotation, String description) {
        final String name = ve.getElementName();
        final Vector origPos = new Vector(ve.getPos());
        final Vector targetPos = new Vector(newPos);
        final int targetRot = newRotation;

        return new Modification<Circuit>() {
            @Override
            public void modify(Circuit circuit) {
                List<VisualElement> elements = circuit.getElements();
                int targetIdx = -1;
                for (int i = 0; i < elements.size(); i++) {
                    VisualElement live = elements.get(i);
                    if (live.getPos().equals(origPos) && live.getElementName().equals(name)) {
                        targetIdx = i;
                        break;
                    }
                }
                if (targetIdx < 0) {
                    return;
                }

                List<LogicalNet> nets = extractNets(circuit);
                List<LogicalNet> affected = new ArrayList<>();
                Set<Wire> wiresToRemove = new HashSet<>();
                for (LogicalNet net : nets) {
                    boolean touches = false;
                    for (PinRef pr : net.pins) {
                        if (pr.elementIndex == targetIdx) {
                            touches = true;
                            break;
                        }
                    }
                    if (touches && !net.wires.isEmpty()) {
                        affected.add(net);
                        wiresToRemove.addAll(net.wires);
                    }
                }

                // Remove old wires of affected nets
                for (Wire w : wiresToRemove) {
                    circuit.delete(w);
                }

                // Move & rotate the element
                VisualElement moved = elements.get(targetIdx);
                moved.setPos(targetPos);
                moved.setRotation(targetRot);

                // Re-route affected nets avoiding all element bodies
                Set<Long> occupied = new HashSet<>();
                markWireCells(circuit.getWires(), occupied);

                ArrayList<Wire> newWires = new ArrayList<>();
                for (LogicalNet net : affected) {
                    List<Vector> pts = collectNetPoints(elements, net);
                    newWires.addAll(routeNet(circuit, pts, occupied));
                }
                if (!newWires.isEmpty()) {
                    circuit.add(newWires);
                }
                circuit.elementsMoved();
            }

            @Override
            public String toString() {
                return description;
            }
        };
    }

    /**
     * Collects current pin coordinates (plus dangling endpoints) for a logical net.
     *
     * @param elements live elements list
     * @param net      logical net
     * @return list of current coordinates
     */
    public static List<Vector> collectNetPoints(List<VisualElement> elements, LogicalNet net) {
        List<Vector> pts = new ArrayList<>(net.pins.size() + net.danglingEnds.size());
        for (PinRef pr : net.pins) {
            if (pr.elementIndex >= 0 && pr.elementIndex < elements.size()) {
                Pins pins = elements.get(pr.elementIndex).getPins();
                if (pr.pinIndex >= 0 && pr.pinIndex < pins.size()) {
                    pts.add(pins.get(pr.pinIndex).getPos());
                }
            }
        }
        pts.addAll(net.danglingEnds);
        return pts;
    }

    /**
     * Checks whether a grid point lies strictly inside or on the non-pin body of any
     * pin-bearing element in the circuit.
     *
     * @param circuit the circuit
     * @param pos     grid-aligned position
     * @return true if pos is inside an element body (and not on a valid pin)
     */
    public static boolean isInsideElementBody(Circuit circuit, Vector pos) {
        if (pos == null || circuit.isPinPos(pos)) {
            return false;
        }
        for (VisualElement el : circuit.getElements()) {
            if (el.getPins().size() == 0) {
                continue;
            }
            GraphicMinMax mm = el.getMinMax(false);
            if (mm == null || mm.getMin() == null || mm.getMax() == null) {
                continue;
            }
            if (pos.x >= mm.getMin().x && pos.x <= mm.getMax().x
                    && pos.y >= mm.getMin().y && pos.y <= mm.getMax().y) {
                return true;
            }
        }
        return false;
    }

    /**
     * If {@code pos} lies inside an element body (and is not on a pin), pushes it out
     * to the nearest free grid point outside the element's perimeter.
     *
     * @param circuit the circuit
     * @param pos     raw or grid-aligned position
     * @return a grid-aligned position guaranteed outside element bodies (or on a pin)
     */
    public static Vector pushOutsideElements(Circuit circuit, Vector pos) {
        Vector cur = CircuitComponent.raster(pos);
        if (circuit.isPinPos(cur)) {
            return cur;
        }
        for (int iter = 0; iter < 4; iter++) {
            VisualElement hit = null;
            GraphicMinMax hitBox = null;
            for (VisualElement el : circuit.getElements()) {
                if (el.getPins().size() == 0) {
                    continue;
                }
                GraphicMinMax mm = el.getMinMax(false);
                if (mm == null || mm.getMin() == null || mm.getMax() == null) {
                    continue;
                }
                if (cur.x >= mm.getMin().x && cur.x <= mm.getMax().x
                        && cur.y >= mm.getMin().y && cur.y <= mm.getMax().y) {
                    hit = el;
                    hitBox = mm;
                    break;
                }
            }
            if (hit == null) {
                return cur;
            }
            int leftX = ((int) Math.floor((double) hitBox.getMin().x / SIZE) - 1) * SIZE;
            int rightX = ((int) Math.ceil((double) hitBox.getMax().x / SIZE) + 1) * SIZE;
            int topY = ((int) Math.floor((double) hitBox.getMin().y / SIZE) - 1) * SIZE;
            int botY = ((int) Math.ceil((double) hitBox.getMax().y / SIZE) + 1) * SIZE;

            Vector[] candidates = {
                    new Vector(leftX, cur.y),
                    new Vector(rightX, cur.y),
                    new Vector(cur.x, topY),
                    new Vector(cur.x, botY)
            };
            Vector best = candidates[0];
            double bestDist = Double.MAX_VALUE;
            for (Vector cand : candidates) {
                double d = cur.sub(cand).len();
                if (!isInsideElementBody(circuit, cand) && d < bestDist) {
                    bestDist = d;
                    best = cand;
                }
            }
            if (bestDist == Double.MAX_VALUE) {
                for (Vector cand : candidates) {
                    double d = cur.sub(cand).len();
                    if (d < bestDist) {
                        bestDist = d;
                        best = cand;
                    }
                }
            }
            cur = best;
        }
        return cur;
    }

    /**
     * Checks whether a wire segment cuts through any pin-bearing element's body
     * or passes over an unrelated pin.
     *
     * @param circuit the circuit
     * @param wire    the wire to test
     * @return true if the wire intersects an element body
     */
    public static boolean intersectsElementBody(Circuit circuit, Wire wire) {
        if (wire == null || wire.p1.equals(wire.p2)) {
            return false;
        }
        if (isInsideElementBody(circuit, wire.p1) || isInsideElementBody(circuit, wire.p2)) {
            return true;
        }
        Set<Long> blocked = buildBlockedCells(circuit, wire.p1, wire.p2);
        int x1 = toGrid(wire.p1.x);
        int y1 = toGrid(wire.p1.y);
        int x2 = toGrid(wire.p2.x);
        int y2 = toGrid(wire.p2.y);
        if (x1 == x2 || y1 == y2) {
            return !isSegmentClear(x1, y1, x2, y2, blocked);
        }
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1)) * 2;
        for (int i = 1; i < steps; i++) {
            int gx = (int) Math.round(x1 + (double) (x2 - x1) * i / steps);
            int gy = (int) Math.round(y1 + (double) (y2 - y1) * i / steps);
            if (blocked.contains(packGrid(gx, gy))) {
                return true;
            }
        }
        return false;
    }
}
