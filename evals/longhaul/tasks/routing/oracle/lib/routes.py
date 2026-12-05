"""Reference Dijkstra and output checking for the routing oracle (Python 3 stdlib only)."""
import heapq
import math

CLASSES = {"motorway", "primary", "residential", "ferry"}


def load(path):
    """Returns {from: {to: (distance, time, class) list}} built from a 3- or 5-column CSV."""
    edges = {}
    with open(path) as f:
        header = f.readline().strip()
        legacy = header == "from,to,distance_m"
        for line in f:
            line = line.strip()
            if not line:
                continue
            p = line.split(",")
            a, b, d = int(p[0]), int(p[1]), int(p[2])
            if legacy:
                t, c = math.floor(d / 13.9 + 0.5), "primary"
            else:
                t, c = int(p[3]), p[4]
            edges.setdefault(a, {}).setdefault(b, []).append((d, t, c))
            edges.setdefault(b, {})
    return edges


def weights(edges, metric, avoid):
    """Cheapest usable weight per (a, b), self-loops dropped."""
    k = 0 if metric == "distance" else 1
    adj = {}
    for a, outs in edges.items():
        adj[a] = {}
        for b, lst in outs.items():
            ws = [e[k] for e in lst if e[2] not in avoid]
            if ws and a != b:
                adj[a][b] = min(ws)
    return adj


def dijkstra(adj, s, t):
    dist = {s: 0}
    heap = [(0, s)]
    while heap:
        d, v = heapq.heappop(heap)
        if d > dist[v]:
            continue
        if v == t:
            return d
        for w, c in adj[v].items():
            nd = d + c
            if nd < dist.get(w, math.inf):
                dist[w] = nd
                heapq.heappush(heap, (nd, w))
    return None


def path_ok(adj, cost, nodes, s, t):
    """True when nodes is a real s..t path in adj whose total weight equals cost."""
    if not nodes or nodes[0] != s or nodes[-1] != t:
        return False
    total = 0
    for a, b in zip(nodes, nodes[1:]):
        if b not in adj.get(a, {}):
            return False
        total += adj[a][b]
    return total == cost
