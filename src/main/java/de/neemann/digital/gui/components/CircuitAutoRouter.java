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
import de.neemann.digital.draw.graphics.TransformRotate;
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
    private static final int SIDE_ENTRY_PENALTY = 120;
    private static final int MAX_EXPANSIONS = 25000;
    private static final int SEARCH_MARGIN = 18;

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

        // Also catch wire-to-wire T-junctions where a wire endpoint lies mid-segment on another wire.
        // Note: in Digital's NetList, pins ONLY connect to wire endpoints (already unioned above),
        // never to the interior of a wire passing over them.
        for (int wi = 0; wi < wireCount; wi++) {
            Wire w = wires.get(wi);
            int wNode = pinCount + wi;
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

        // Unblock the 1-cell outward doorway of allowedPos1/allowedPos2 on their own element
        // so sibling inverter bubbles (e.g. C/R on an SR flip-flop) never block an adjacent
        // uninverted pin's empty doorway cell (e.g. left of S).
        long door1 = computePinDoorwayKey(circuit, allowedPos1);
        long door2 = computePinDoorwayKey(circuit, allowedPos2);
        Set<Long> allPinKeys = new HashSet<>();
        for (VisualElement el : circuit.getElements()) {
            for (Pin p : el.getPins()) {
                allPinKeys.add(packGrid(toGrid(p.getPos().x), toGrid(p.getPos().y)));
            }
        }

        for (VisualElement el : circuit.getElements()) {
            Pins pins = el.getPins();
            if (pins.size() == 0) {
                continue;
            }
            boolean ownsAllow1 = false;
            boolean ownsAllow2 = false;
            for (Pin p : pins) {
                long pk = packGrid(toGrid(p.getPos().x), toGrid(p.getPos().y));
                if (pk == allow1) ownsAllow1 = true;
                if (pk == allow2) ownsAllow2 = true;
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
                        if (k == allow1 || k == allow2) {
                            continue;
                        }
                        if ((ownsAllow1 && k == door1 && !allPinKeys.contains(k))
                                || (ownsAllow2 && k == door2 && !allPinKeys.contains(k))) {
                            continue;
                        }
                        blocked.add(k);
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

    private static long computePinDoorwayKey(Circuit circuit, Vector pos) {
        if (pos == null) return Long.MIN_VALUE;
        int[] norm = findPinOutwardNormal(circuit, pos);
        if (norm == null) return Long.MIN_VALUE;
        return packGrid(toGrid(pos.x) + norm[0], toGrid(pos.y) + norm[1]);
    }

    /**
     * Computes the unit outward normal {@code {dx, dy}} of the pin at {@code pos},
     * pointing straight away from the element body (so wires enter/exit straight on
     * rather than grazing along the element border or inverter bubbles).
     *
     * @return {@code {dx, dy}} or {@code null} if {@code pos} is not on a pin
     */
    private static int[] findPinOutwardNormal(Circuit circuit, Vector pos) {
        if (pos == null) return null;
        long targetKey = packGrid(toGrid(pos.x), toGrid(pos.y));
        for (VisualElement el : circuit.getElements()) {
            Pins pins = el.getPins();
            if (pins.size() == 0) continue;
            for (Pin p : pins) {
                if (packGrid(toGrid(p.getPos().x), toGrid(p.getPos().y)) != targetKey) {
                    continue;
                }
                TransformRotate tr = new TransformRotate(new Vector(0, 0), el.getRotate());
                Vector base = p.getDirection() == PinDescription.Direction.input
                        ? new Vector(-1, 0) : new Vector(1, 0);
                Vector rot = tr.transform(base);
                int rx = Integer.compare(rot.x, 0);
                int ry = Integer.compare(rot.y, 0);

                GraphicMinMax mm = el.getMinMax(false);
                if (mm != null && mm.getMin() != null && mm.getMax() != null) {
                    int minX = mm.getMin().x;
                    int maxX = mm.getMax().x;
                    int minY = mm.getMin().y;
                    int maxY = mm.getMax().y;
                    int px = p.getPos().x;
                    int py = p.getPos().y;
                    int inX = px - rx * SIZE;
                    int inY = py - ry * SIZE;
                    int outX = px + rx * SIZE;
                    int outY = py + ry * SIZE;
                    boolean inwardInside = (inX > minX && inX < maxX && inY > minY && inY < maxY);
                    boolean outwardOutside = (outX < minX || outX > maxX || outY < minY || outY > maxY);
                    if (inwardInside || outwardOutside) {
                        return new int[]{rx, ry};
                    }
                    // Custom shapes / top-bottom pins (e.g. Mux sel, FullAdder A_i/S_i)
                    int[][] cands = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
                    for (int[] c : cands) {
                        int cInX = px - c[0] * SIZE;
                        int cInY = py - c[1] * SIZE;
                        int cOutX = px + c[0] * SIZE;
                        int cOutY = py + c[1] * SIZE;
                        if ((cOutX < minX || cOutX > maxX || cOutY < minY || cOutY > maxY)
                                && (cInX >= minX && cInX <= maxX && cInY >= minY && cInY <= maxY)) {
                            return c;
                        }
                    }
                }
                return new int[]{rx, ry};
            }
        }
        return null;
    }

    /**
     * Directional doorway guard around unrelated pins: prevents other nets from
     * turning corners OR running collinearly into an unrelated pin's doorway
     * (which would permanently seal that pin off from its own net), while still
     * allowing perpendicular straight-through bus tracks.
     */
    private static final class PinDoorways {
        private static final PinDoorways EMPTY = new PinDoorways(Collections.emptySet(), Collections.emptySet());
        private final Set<Long> horizDoorways;
        private final Set<Long> vertDoorways;

        private PinDoorways(Set<Long> horizDoorways, Set<Long> vertDoorways) {
            this.horizDoorways = horizDoorways;
            this.vertDoorways = vertDoorways;
        }

        private boolean isEmpty() {
            return horizDoorways.isEmpty() && vertDoorways.isEmpty();
        }

        private boolean isAny(long cellKey) {
            return horizDoorways.contains(cellKey) || vertDoorways.contains(cellKey);
        }

        private boolean blocksDir(long cellKey, int ndir) {
            return (ndir == 1 && horizDoorways.contains(cellKey))
                    || (ndir == 2 && vertDoorways.contains(cellKey));
        }
    }

    private static PinDoorways buildPinDoorways(Circuit circuit, Vector allowedPos1, Vector allowedPos2,
                                                Set<Long> blocked) {
        Set<Long> horiz = new HashSet<>();
        Set<Long> vert = new HashSet<>();
        long allow1 = allowedPos1 != null ? packGrid(toGrid(allowedPos1.x), toGrid(allowedPos1.y)) : Long.MIN_VALUE;
        long allow2 = allowedPos2 != null ? packGrid(toGrid(allowedPos2.x), toGrid(allowedPos2.y)) : Long.MIN_VALUE;
        Set<Long> ownCells = new HashSet<>();
        int[][] offs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        if (allowedPos1 != null) {
            int gx = toGrid(allowedPos1.x), gy = toGrid(allowedPos1.y);
            ownCells.add(allow1);
            for (int[] o : offs) ownCells.add(packGrid(gx + o[0], gy + o[1]));
        }
        if (allowedPos2 != null) {
            int gx = toGrid(allowedPos2.x), gy = toGrid(allowedPos2.y);
            ownCells.add(allow2);
            for (int[] o : offs) ownCells.add(packGrid(gx + o[0], gy + o[1]));
        }
        for (VisualElement el : circuit.getElements()) {
            for (Pin p : el.getPins()) {
                int gx = toGrid(p.getPos().x);
                int gy = toGrid(p.getPos().y);
                long pk = packGrid(gx, gy);
                if (pk == allow1 || pk == allow2) {
                    continue;
                }
                long left = packGrid(gx - 1, gy);
                long right = packGrid(gx + 1, gy);
                long up = packGrid(gx, gy - 1);
                long down = packGrid(gx, gy + 1);
                if (!blocked.contains(left) && !ownCells.contains(left)) horiz.add(left);
                if (!blocked.contains(right) && !ownCells.contains(right)) horiz.add(right);
                if (!blocked.contains(up) && !ownCells.contains(up)) vert.add(up);
                if (!blocked.contains(down) && !ownCells.contains(down)) vert.add(down);
            }
        }
        return new PinDoorways(horiz, vert);
    }

    /**
     * Tracks directional occupancy of previously routed nets so new nets can
     * cross them perpendicularly without creating collinear overlaps, corners,
     * or T-junctions that would electrically short-circuit distinct nets.
     */
    public static final class NetOccupancy {
        private final Set<Long> horiz = new HashSet<>();
        private final Set<Long> vert = new HashSet<>();
        private final Set<Long> junction = new HashSet<>();

        /**
         * @return true if no cells are occupied
         */
        public boolean isEmpty() {
            return horiz.isEmpty() && vert.isEmpty() && junction.isEmpty();
        }

        /**
         * @param cellKey packed grid key
         * @return true if another net has an endpoint, corner, or diagonal segment here
         */
        public boolean isJunction(long cellKey) {
            return junction.contains(cellKey);
        }

        /**
         * @param cellKey packed grid key
         * @param dir     1 for horizontal, 2 for vertical
         * @return true if another net already runs collinearly through this cell
         */
        public boolean isOccupiedInDir(long cellKey, int dir) {
            return dir == 1 ? horiz.contains(cellKey) : (dir == 2 && vert.contains(cellKey));
        }

        /**
         * @param cellKey packed grid key
         * @return true if any wire of another net touches this cell
         */
        public boolean isOccupiedAny(long cellKey) {
            return junction.contains(cellKey) || horiz.contains(cellKey) || vert.contains(cellKey);
        }

        /**
         * Records all cells covered by the given wires of a completed net.
         *
         * @param wires wires belonging to an already-routed net
         */
        public void addWires(Collection<Wire> wires) {
            if (wires == null || wires.isEmpty()) {
                return;
            }
            for (Wire w : wires) {
                int x1 = toGrid(w.p1.x);
                int y1 = toGrid(w.p1.y);
                int x2 = toGrid(w.p2.x);
                int y2 = toGrid(w.p2.y);
                junction.add(packGrid(x1, y1));
                junction.add(packGrid(x2, y2));
                if (x1 == x2 && y1 == y2) {
                    continue;
                }
                int dx = Integer.compare(x2, x1);
                int dy = Integer.compare(y2, y1);
                boolean isHoriz = (y1 == y2);
                boolean isVert = (x1 == x2);
                int x = x1 + dx;
                int y = y1 + dy;
                int guard = 0;
                while ((x != x2 || y != y2) && guard++ < 2000) {
                    long k = packGrid(x, y);
                    if (isHoriz) {
                        horiz.add(k);
                    } else if (isVert) {
                        vert.add(k);
                    } else {
                        junction.add(k);
                    }
                    x += dx;
                    y += dy;
                }
            }
        }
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
        return routeInternal(circuit, start, end, preferHorizontal, occupiedCells, null);
    }

    /**
     * Routes an orthogonal obstacle-free wire path that strictly avoids electrical
     * short-circuits (collinear overlaps, bends, and junctions) with other nets.
     *
     * @param circuit          circuit containing obstacle elements
     * @param start            start point (grid aligned)
     * @param end              end point (grid aligned)
     * @param preferHorizontal corner orientation preference
     * @param occupancy        directional occupancy of previously routed nets
     * @return list of orthogonal wire segments
     */
    public static List<Wire> routeIsolated(Circuit circuit, Vector start, Vector end,
                                           boolean preferHorizontal, NetOccupancy occupancy) {
        return routeInternal(circuit, start, end, preferHorizontal, null, occupancy);
    }

    private static List<Wire> routeInternal(Circuit circuit, Vector start, Vector end,
                                            boolean preferHorizontal,
                                            Set<Long> occupiedCells,
                                            NetOccupancy occupancy) {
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

        boolean noOtherNets = (occupiedCells == null || occupiedCells.isEmpty())
                && (occupancy == null || occupancy.isEmpty());
        int[] startNorm = findPinOutwardNormal(circuit, s);
        int[] endNorm = findPinOutwardNormal(circuit, e);
        // Fast path: preferred L-shape is completely clear and enters/exits pins straight on
        if (noOtherNets) {
            List<Wire> fast = tryLPath(sx, sy, ex, ey, preferHorizontal, blocked);
            if (fast != null && respectsPinNormals(fast, startNorm, endNorm)) {
                return fast;
            }
        }

        return routeInternalWithDir(circuit, s, e, sx, sy, ex, ey, preferHorizontal,
                blocked, occupiedCells, occupancy, 0, false);
    }

    private static boolean respectsPinNormals(List<Wire> wires, int[] startNorm, int[] endNorm) {
        if (wires.isEmpty()) return true;
        if (startNorm != null) {
            Wire first = wires.get(0);
            int dx = Integer.compare(first.p2.x, first.p1.x);
            int dy = Integer.compare(first.p2.y, first.p1.y);
            if (dx != startNorm[0] || dy != startNorm[1]) {
                return false;
            }
        }
        if (endNorm != null) {
            Wire last = wires.get(wires.size() - 1);
            int dx = Integer.compare(last.p2.x, last.p1.x);
            int dy = Integer.compare(last.p2.y, last.p1.y);
            if (dx != -endNorm[0] || dy != -endNorm[1]) {
                return false;
            }
        }
        return true;
    }

    private static List<Wire> routeInternalWithDir(Circuit circuit, Vector s, Vector e,
                                                   int sx, int sy, int ex, int ey,
                                                   boolean preferHorizontal,
                                                   Set<Long> blocked,
                                                   Set<Long> occupiedCells,
                                                   NetOccupancy occupancy,
                                                   int forbiddenStartDir,
                                                   boolean strictNoFallback) {
        int[] startNorm = findPinOutwardNormal(circuit, s);
        int[] endNorm = findPinOutwardNormal(circuit, e);
        int sNormX = startNorm != null ? startNorm[0] : 0;
        int sNormY = startNorm != null ? startNorm[1] : 0;
        int eNormX = endNorm != null ? endNorm[0] : 0;
        int eNormY = endNorm != null ? endNorm[1] : 0;

        // Compute search bounds expanding around start/end and any elements in between
        int minGx = Math.min(sx, ex) - SEARCH_MARGIN;
        int maxGx = Math.max(sx, ex) + SEARCH_MARGIN;
        int minGy = Math.min(sy, ey) - SEARCH_MARGIN;
        int maxGy = Math.max(sy, ey) + SEARCH_MARGIN;

        int circMinX = minGx;
        int circMaxX = maxGx;
        int circMinY = minGy;
        int circMaxY = maxGy;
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
            circMinX = Math.min(circMinX, eMinX);
            circMaxX = Math.max(circMaxX, eMaxX);
            circMinY = Math.min(circMinY, eMinY);
            circMaxY = Math.max(circMaxY, eMaxY);
            if (eMaxX >= minGx && eMinX <= maxGx && eMaxY >= minGy && eMinY <= maxGy) {
                minGx = Math.min(minGx, eMinX - 4);
                maxGx = Math.max(maxGx, eMaxX + 4);
                minGy = Math.min(minGy, eMinY - 4);
                maxGy = Math.max(maxGy, eMaxY + 4);
            }
        }

        PinDoorways pinDoorways = occupancy != null ? buildPinDoorways(circuit, s, e, blocked) : PinDoorways.EMPTY;
        RouteContext ctx = new RouteContext(
                preferHorizontal, minGx, maxGx, minGy, maxGy, blocked, pinDoorways, occupiedCells,
                occupancy, MAX_EXPANSIONS, forbiddenStartDir, 14, sNormX, sNormY, eNormX, eNormY);
        List<Wire> aStarPath = runAStar(sx, sy, ex, ey, ctx);
        if (aStarPath != null && !aStarPath.isEmpty()) {
            return aStarPath;
        }

        // Retry with weighted A* across full-circuit perimeter bounds (still protecting pin doorways)
        RouteContext wideCtx = new RouteContext(
                preferHorizontal,
                Math.min(minGx - 24, circMinX - 32),
                Math.max(maxGx + 24, circMaxX + 32),
                Math.min(minGy - 24, circMinY - 32),
                Math.max(maxGy + 24, circMaxY + 32),
                blocked, pinDoorways, occupiedCells, occupancy, MAX_EXPANSIONS * 4, forbiddenStartDir, 25,
                sNormX, sNormY, eNormX, eNormY);
        aStarPath = runAStar(sx, sy, ex, ey, wideCtx);
        if (aStarPath != null && !aStarPath.isEmpty()) {
            return aStarPath;
        }

        // Last-resort retry relaxing pinDoorways guard (still strictly preserving NetOccupancy isolation)
        if (!pinDoorways.isEmpty()) {
            RouteContext relaxedCtx = new RouteContext(
                    preferHorizontal,
                    Math.min(minGx - 32, circMinX - 48),
                    Math.max(maxGx + 32, circMaxX + 48),
                    Math.min(minGy - 32, circMinY - 48),
                    Math.max(maxGy + 32, circMaxY + 48),
                    blocked, PinDoorways.EMPTY, occupiedCells, occupancy, MAX_EXPANSIONS * 6, forbiddenStartDir, 30,
                    sNormX, sNormY, eNormX, eNormY);
            aStarPath = runAStar(sx, sy, ex, ey, relaxedCtx);
            if (aStarPath != null && !aStarPath.isEmpty()) {
                return aStarPath;
            }
        }

        // If forbiddenStartDir boxed in the start pin or strict mode is requested, return null
        if (forbiddenStartDir != 0 || strictNoFallback) {
            return null;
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
        private final PinDoorways pinDoorways;
        private final Set<Long> occupiedCells;
        private final NetOccupancy occupancy;
        private final int maxExpansions;
        private final int forbiddenStartDir;
        private final int heuristicWeightTenths;
        private final int startNormX;
        private final int startNormY;
        private final int endNormX;
        private final int endNormY;

        private RouteContext(boolean preferHorizontal, int minGx, int maxGx,
                             int minGy, int maxGy, Set<Long> blocked,
                             PinDoorways pinDoorways,
                             Set<Long> occupiedCells, NetOccupancy occupancy,
                             int maxExpansions, int forbiddenStartDir,
                             int heuristicWeightTenths,
                             int startNormX, int startNormY, int endNormX, int endNormY) {
            this.preferHorizontal = preferHorizontal;
            this.minGx = minGx;
            this.maxGx = maxGx;
            this.minGy = minGy;
            this.maxGy = maxGy;
            this.blocked = blocked;
            this.pinDoorways = pinDoorways;
            this.occupiedCells = occupiedCells;
            this.occupancy = occupancy;
            this.maxExpansions = maxExpansions;
            this.forbiddenStartDir = forbiddenStartDir;
            this.heuristicWeightTenths = heuristicWeightTenths;
            this.startNormX = startNormX;
            this.startNormY = startNormY;
            this.endNormX = endNormX;
            this.endNormY = endNormY;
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

        while (!open.isEmpty() && expansions < ctx.maxExpansions) {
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
            long curKey = packGrid(cur.gx, cur.gy);

            for (int[] d : dirs) {
                int nx = cur.gx + d[0];
                int ny = cur.gy + d[1];
                int ndir = d[2];
                if (nx < ctx.minGx || nx > ctx.maxGx || ny < ctx.minGy || ny > ctx.maxGy) {
                    continue;
                }
                if (cur.dir == 0 && ctx.forbiddenStartDir != 0 && ndir == ctx.forbiddenStartDir) {
                    // Prevent leaving a pin collinearly with its existing wire (WireConsistencyChecker would merge away the pin endpoint)
                    continue;
                }
                boolean isBend = (cur.dir != 0 && cur.dir != ndir);
                if (isBend && ctx.occupancy != null && ctx.occupancy.isOccupiedAny(curKey)) {
                    // Turning a corner on another net's wire would short-circuit the two nets
                    continue;
                }
                if (isBend && !ctx.pinDoorways.isEmpty() && ctx.pinDoorways.isAny(curKey)) {
                    // Never turn a corner right in front of an unrelated pin's doorway
                    continue;
                }
                long cellKey = packGrid(nx, ny);
                if (ctx.blocked.contains(cellKey)) {
                    continue;
                }
                boolean isGoal = (nx == ex && ny == ey);
                if (!isGoal && !ctx.pinDoorways.isEmpty() && ctx.pinDoorways.blocksDir(cellKey, ndir)) {
                    // Never run collinearly into an unrelated pin's doorway (would permanently seal it off)
                    continue;
                }
                int cost = STEP_COST;
                if (cur.dir == 0) {
                    if ((ctx.startNormX != 0 || ctx.startNormY != 0)
                            && (d[0] != ctx.startNormX || d[1] != ctx.startNormY)) {
                        cost += SIDE_ENTRY_PENALTY;
                    } else {
                        boolean isHoriz = ndir == 1;
                        if (isHoriz != ctx.preferHorizontal) {
                            cost += 3;
                        }
                    }
                } else if (isBend) {
                    cost += BEND_COST;
                }
                if (isGoal && (ctx.endNormX != 0 || ctx.endNormY != 0)
                        && (d[0] != -ctx.endNormX || d[1] != -ctx.endNormY)) {
                    cost += SIDE_ENTRY_PENALTY;
                }
                if (ctx.occupancy != null && !isGoal) {
                    if (ctx.occupancy.isJunction(cellKey) || ctx.occupancy.isOccupiedInDir(cellKey, ndir)) {
                        // Entering another net's endpoint/corner or running collinearly causes a short
                        continue;
                    }
                    if (ctx.occupancy.isOccupiedAny(cellKey)) {
                        // Clean perpendicular crossing is electrically isolated; prefer avoiding it
                        cost += CONGESTION_COST;
                    }
                } else if (ctx.occupiedCells != null && ctx.occupiedCells.contains(cellKey) && !isGoal) {
                    cost += CONGESTION_COST;
                }
                if (!isGoal && !ctx.pinDoorways.isEmpty() && ctx.pinDoorways.isAny(cellKey)) {
                    cost += 60;
                }
                int ng = cur.g + cost;
                long nState = stateKey(nx, ny, ndir);
                Integer prevG = bestG.get(nState);
                if (prevG == null || ng < prevG) {
                    bestG.put(nState, ng);
                    int nh = (STEP_COST * ctx.heuristicWeightTenths * (Math.abs(ex - nx) + Math.abs(ey - ny))) / 10;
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
        return routeNetInternal(circuit, rawPoints, occupiedCells, null, false);
    }

    /**
     * Routes all pins/points of a single logical net while strictly preventing
     * electrical short-circuits with previously routed nets in {@code occupancy}.
     *
     * @param circuit   the circuit (used for obstacles)
     * @param rawPoints target points belonging to the net
     * @param occupancy directional occupancy of previously routed nets (updated in place)
     * @return list of wires connecting all points in the net
     */
    public static List<Wire> routeNetIsolated(Circuit circuit, List<Vector> rawPoints, NetOccupancy occupancy) {
        return routeNetInternal(circuit, rawPoints, null, occupancy, false);
    }

    /**
     * Strict variant of {@link #routeNetIsolated} that returns {@code null} (without
     * mutating {@code occupancy}) if any branch cannot find a guaranteed short-free
     * A* path, enabling rip-up-and-reroute ordering retries.
     */
    public static List<Wire> routeNetIsolatedStrict(Circuit circuit, List<Vector> rawPoints, NetOccupancy occupancy) {
        return routeNetInternal(circuit, rawPoints, null, occupancy, true);
    }

    private static List<Wire> routeNetInternal(Circuit circuit, List<Vector> rawPoints,
                                               Set<Long> occupiedCells, NetOccupancy occupancy,
                                               boolean strictNoFallback) {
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

        // Track pin coordinates and their attached wire directions (1=H, 2=V, 3=both)
        // so we never create a degree-2 collinear pass-through at a pin (which
        // WireConsistencyChecker would merge into a single segment, disconnecting the pin).
        Set<Long> pinKeys = new HashSet<>(seen);
        Map<Long, Integer> pinDirMask = new HashMap<>();

        // Connect points via Prim's MST ordered by Manhattan distance
        boolean[] connected = new boolean[unique.size()];
        connected[0] = true;
        List<Vector> netVertices = new ArrayList<>();
        Set<Long> netVertexKeys = new HashSet<>();
        netVertices.add(unique.get(0));
        netVertexKeys.add(packGrid(toGrid(unique.get(0).x), toGrid(unique.get(0).y)));

        // Track interior wire cells already used as a T-junction so we never attach
        // a second branch to the same cell (which would form a 4-way '+' crossing that
        // WireConsistencyChecker merges into two unconnected crossing wires!).
        Set<Long> usedBranchCells = new HashSet<>();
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
                    long ak = packGrid(toGrid(anchor.x), toGrid(anchor.y));
                    if (!pinKeys.contains(ak) && usedBranchCells.contains(ak)) {
                        continue;
                    }
                    int dist = Math.abs(cand.x - anchor.x) + Math.abs(cand.y - anchor.y);
                    // Prefer branching from non-pin wire trunk cells over pins when distance is similar
                    int adjDist = dist + (pinKeys.contains(ak) && pinDirMask.getOrDefault(ak, 0) != 0 ? SIZE : 0);
                    if (adjDist < bestDist) {
                        bestDist = adjDist;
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
            List<Wire> segs = routeBranchSafely(circuit, bestAnchor, target, netVertices,
                    pinKeys, pinDirMask, usedBranchCells, occupiedCells, occupancy, strictNoFallback);
            if (segs == null) {
                return null;
            }
            netWires.addAll(segs);
            if (!segs.isEmpty()) {
                Vector actualStart = segs.get(0).p1;
                long sk = packGrid(toGrid(actualStart.x), toGrid(actualStart.y));
                if (!pinKeys.contains(sk)) {
                    usedBranchCells.add(sk);
                }
            }
            for (Wire w : segs) {
                int dirBit = (w.p1.y == w.p2.y) ? 1 : ((w.p1.x == w.p2.x) ? 2 : 3);
                long k1 = packGrid(toGrid(w.p1.x), toGrid(w.p1.y));
                long k2 = packGrid(toGrid(w.p2.x), toGrid(w.p2.y));
                if (pinKeys.contains(k1)) {
                    pinDirMask.merge(k1, dirBit, (a, b) -> a | b);
                }
                if (pinKeys.contains(k2)) {
                    pinDirMask.merge(k2, dirBit, (a, b) -> a | b);
                }
                addSteinerVertices(w, netVertices, netVertexKeys, occupancy);
            }
            long tk = packGrid(toGrid(target.x), toGrid(target.y));
            if (netVertexKeys.add(tk)) {
                netVertices.add(target);
            }
        }

        if (occupancy != null) {
            occupancy.addWires(netWires);
        }
        if (occupiedCells != null) {
            markWireCells(netWires, occupiedCells);
        }
        return netWires;
    }

    private static List<Wire> routeBranchSafely(Circuit circuit, Vector bestAnchor, Vector target,
                                                List<Vector> netVertices, Set<Long> pinKeys,
                                                Map<Long, Integer> pinDirMask,
                                                Set<Long> usedBranchCells,
                                                Set<Long> occupiedCells, NetOccupancy occupancy,
                                                boolean strictNoFallback) {
        Vector s = CircuitComponent.raster(bestAnchor);
        Vector e = CircuitComponent.raster(target);
        if (s.equals(e)) {
            return Collections.emptyList();
        }
        boolean preferH = Math.abs(e.x - s.x) >= Math.abs(e.y - s.y);
        long ak = packGrid(toGrid(s.x), toGrid(s.y));
        int mask = pinKeys.contains(ak) ? pinDirMask.getOrDefault(ak, 0) : 0;
        int forbiddenStartDir = (mask == 1 || mask == 2) ? mask : 0;

        Set<Long> blocked = buildBlockedCells(circuit, s, e);
        if (forbiddenStartDir == 0) {
            return routeInternalWithDir(circuit, s, e,
                    toGrid(s.x), toGrid(s.y), toGrid(e.x), toGrid(e.y),
                    preferH, blocked, occupiedCells, occupancy, 0, strictNoFallback);
        }

        List<Wire> segs = routeInternalWithDir(circuit, s, e,
                toGrid(s.x), toGrid(s.y), toGrid(e.x), toGrid(e.y),
                preferH, blocked, occupiedCells, occupancy, forbiddenStartDir, true);
        if (segs != null && !segs.isEmpty()) {
            return segs;
        }

        // Start pin's perpendicular exits were all blocked; try nearest unused non-pin trunk vertex
        Vector bestTrunk = null;
        int bestTrunkDist = Integer.MAX_VALUE;
        for (Vector v : netVertices) {
            long vk = packGrid(toGrid(v.x), toGrid(v.y));
            if (pinKeys.contains(vk) || usedBranchCells.contains(vk)) {
                continue;
            }
            int d = Math.abs(e.x - v.x) + Math.abs(e.y - v.y);
            if (d < bestTrunkDist) {
                bestTrunkDist = d;
                bestTrunk = v;
            }
        }
        if (bestTrunk != null) {
            boolean trunkPreferH = Math.abs(e.x - bestTrunk.x) >= Math.abs(e.y - bestTrunk.y);
            Set<Long> trunkBlocked = buildBlockedCells(circuit, bestTrunk, e);
            return routeInternalWithDir(circuit, bestTrunk, e,
                    toGrid(bestTrunk.x), toGrid(bestTrunk.y), toGrid(e.x), toGrid(e.y),
                    trunkPreferH, trunkBlocked, occupiedCells, occupancy, 0, strictNoFallback);
        }
        if (strictNoFallback) {
            return null;
        }
        return routeInternal(circuit, s, e, preferH, occupiedCells, occupancy);
    }

    private static void addSteinerVertices(Wire w, List<Vector> netVertices,
                                           Set<Long> netVertexKeys, NetOccupancy occupancy) {
        int x1 = toGrid(w.p1.x);
        int y1 = toGrid(w.p1.y);
        int x2 = toGrid(w.p2.x);
        int y2 = toGrid(w.p2.y);
        int dx = Integer.compare(x2, x1);
        int dy = Integer.compare(y2, y1);
        int x = x1;
        int y = y1;
        int guard = 0;
        while (guard++ < 2000) {
            long k = packGrid(x, y);
            // Never branch from a cell where this net crossed another net
            if ((occupancy == null || !occupancy.isOccupiedAny(k)) && netVertexKeys.add(k)) {
                netVertices.add(fromGrid(x, y));
            }
            if (x == x2 && y == y2) {
                break;
            }
            x += dx;
            y += dy;
        }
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
                    if (touches && (!net.wires.isEmpty() || net.pins.size() >= 2)) {
                        affected.add(net);
                        wiresToRemove.addAll(net.wires);
                    }
                }

                // Remove old wires of affected nets in batch (calling circuit.delete in a loop
                // triggers WireConsistencyChecker which replaces remaining Wire instances)
                circuit.getWires().removeAll(wiresToRemove);

                // Move & rotate the element
                VisualElement moved = elements.get(targetIdx);
                moved.setPos(targetPos);
                moved.setRotation(targetRot);

                // Re-route affected nets avoiding all element bodies and other nets
                NetOccupancy occupancy = new NetOccupancy();
                occupancy.addWires(circuit.getWires());

                ArrayList<Wire> newWires = new ArrayList<>();
                for (LogicalNet net : affected) {
                    List<Vector> pts = net.pins.size() >= 2
                            ? collectNetPinPoints(elements, net)
                            : collectNetPoints(elements, net);
                    newWires.addAll(routeNetIsolated(circuit, pts, occupancy));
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
        List<Vector> pts = collectNetPinPoints(elements, net);
        pts.addAll(net.danglingEnds);
        return pts;
    }

    /**
     * Collects only the current pin coordinates for a logical net (excluding stale dangling wire tips).
     *
     * @param elements live elements list
     * @param net      logical net
     * @return list of current pin coordinates
     */
    public static List<Vector> collectNetPinPoints(List<VisualElement> elements, LogicalNet net) {
        List<Vector> pts = new ArrayList<>(net.pins.size());
        for (PinRef pr : net.pins) {
            if (pr.elementIndex >= 0 && pr.elementIndex < elements.size()) {
                Pins pins = elements.get(pr.elementIndex).getPins();
                if (pr.pinIndex >= 0 && pr.pinIndex < pins.size()) {
                    pts.add(pins.get(pr.pinIndex).getPos());
                }
            }
        }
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
