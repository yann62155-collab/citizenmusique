"""Génère le modèle 3D de la harpe : textures, OBJ (NeoForge), projet Blockbench, cordes.

Unités : pixels Minecraft (16 = 1 bloc). Plan des cordes = plan XY, épaisseur = Z, centre du bloc = (8, 0, 8).
Usage : python3 outils/harpe.py
"""
import base64, io, json, math, os, uuid
import numpy as np
from PIL import Image
import cairocffi as cairo

RACINE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(RACINE, "src/main/resources/assets/citizenmusique")
SOURCES = os.path.join(RACINE, "modele")
MATS = ["bois", "grave", "table", "or", "gemmes", "cordes"]
Z0 = 8.0

# ------------------------------------------------------------------ maillage

class Maillage:
    def __init__(self):
        self.parts = []          # (nom, [ (mat, [pts], [uvs]) ])

    def piece(self, nom, faces, ferme=True):
        """Ajoute une pièce. Pièce fermée : les faces sont orientées vers l'extérieur."""
        if ferme:
            c = np.mean([p for _, ps, _ in faces for p in ps], axis=0)
            vol = 0
            for _, ps, _ in faces:
                for i in range(1, len(ps) - 1):
                    vol += np.dot(ps[0] - c, np.cross(ps[i] - c, ps[i + 1] - c))
            if vol < 0:
                faces = [(m, ps[::-1], us[::-1]) for m, ps, us in faces]
        propres = []
        for m, ps, us in faces:     # retire les sommets confondus et les faces nulles
            P, U = [], []
            for p, u in zip(ps, us):
                if not P or np.linalg.norm(p - P[-1]) > 1e-4:
                    P.append(p); U.append(u)
            if len(P) > 1 and np.linalg.norm(P[0] - P[-1]) < 1e-4:
                P.pop(); U.pop()
            if len(P) >= 3 and np.linalg.norm(np.cross(P[1] - P[0], P[2] - P[0])) + \
                    np.linalg.norm(np.cross(P[-1] - P[0], P[-2] - P[0])) > 1e-5:
                propres.append((m, P, U))
        self.parts.append((nom, propres))

V = lambda *a: np.array(a, float)

def eventail(mat, pts, uvs):
    """Polygone convexe -> quads + triangles."""
    out, n, i = [], len(pts), 1
    while i < n - 1:
        k = [0, i, i + 1, i + 2] if i + 2 < n else [0, i, i + 1]
        out.append((mat, [pts[j] for j in k], [uvs[j] for j in k]))
        i += len(k) - 2
    return out

def nappe(mat, anneaux, zone, boucle=True, bouts=(True, True), mats=None, echelle_v=None):
    """Relie des anneaux successifs de points. zone = (u0, v0, u1, v1)."""
    u0, v0, u1, v1 = zone
    n, m = len(anneaux[0]), len(anneaux)
    lon = [0.0]
    for a, b in zip(anneaux, anneaux[1:]):
        lon.append(lon[-1] + np.linalg.norm(np.mean(b, 0) - np.mean(a, 0)) + 0.35 * abs(
            np.linalg.norm(b[0] - np.mean(b, 0)) - np.linalg.norm(a[0] - np.mean(a, 0))))
    tot = lon[-1] or 1
    faces = []
    for i in range(m - 1):
        va, vb = v0 + (v1 - v0) * lon[i] / tot, v0 + (v1 - v0) * lon[i + 1] / tot
        for j in range(n if boucle else n - 1):
            k = (j + 1) % n
            mt = mats[j] if mats else mat
            ua, ub = u0 + (u1 - u0) * j / n, u0 + (u1 - u0) * (j + 1) / n
            if mt == "table":
                ua, ub = 0.0, 0.42
            faces.append((mt, [anneaux[i][j], anneaux[i][k], anneaux[i + 1][k], anneaux[i + 1][j]],
                          [(ua, va), (ub, va), (ub, vb), (ua, vb)]))
    for bout, idx in zip(bouts, (0, -1)):
        if bout:
            pts = list(anneaux[idx])
            if idx == 0: pts = pts[::-1]
            c = np.mean(pts, 0); r = max(np.linalg.norm(p - c) for p in pts) or 1
            a = 2 * math.pi / n
            uvs = [(u0 + (u1 - u0) * (.5 + .45 * math.cos(q * a)), .5 + .06 * math.sin(q * a)) for q in range(n)]
            faces += eventail(mats[1] if mats else mat, pts, uvs)
    return faces

def tour(mat, x, z, profil, n=12, zone=(0, 0, 1, 1), cannelure=0.0, phase=0.5):
    ann = []
    for y, r in profil:
        ann.append([V(x + (r - (cannelure if j % 2 else 0)) * math.cos(2 * math.pi * (j + phase) / n), y,
                      z + (r - (cannelure if j % 2 else 0)) * math.sin(2 * math.pi * (j + phase) / n)) for j in range(n)])
    return nappe(mat, ann, zone)

def tube(mat, chemin, rayon, n=5, zone=(0, 0, 1, 1), haut=None):
    """Tube le long d'un chemin 3D ; rayon = nombre ou liste."""
    P = [np.asarray(p, float) for p in chemin]
    R = rayon if isinstance(rayon, (list, tuple, np.ndarray)) else [rayon] * len(P)
    ann = []
    N = None
    for i, p in enumerate(P):
        T = P[min(i + 1, len(P) - 1)] - P[max(i - 1, 0)]
        T /= np.linalg.norm(T)
        if N is None:
            N = np.cross(T, V(0, 0, 1))
            if np.linalg.norm(N) < .1: N = np.cross(T, V(0, 1, 0))
        N = N - T * np.dot(N, T); N /= np.linalg.norm(N)
        B = np.cross(T, N)
        ann.append([p + R[i] * (math.cos(2 * math.pi * (j + .5) / n) * N + math.sin(2 * math.pi * (j + .5) / n) * B)
                    for j in range(n)])
    return nappe(mat, ann, zone)

def boite(mat, a, b, zone=(.1, .1, .3, .3)):
    x0, y0, z0 = a; x1, y1, z1 = b
    q = lambda *c: [V(*p) for p in c]
    u0, v0, u1, v1 = zone
    uv = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
    return [(mat, q((x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)), uv),
            (mat, q((x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0)), uv),
            (mat, q((x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0)), uv),
            (mat, q((x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1)), uv),
            (mat, q((x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0)), uv),
            (mat, q((x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)), uv)]

GEMMES = {"rubis": (0, 0), "saphir": (.5, 0), "emeraude": (0, .5), "amethyste": (.5, .5)}

def gemme(m, nom, centre, normale, r, couleur, n=8, etire=1.0):
    """Pierre taillée sertie d'un anneau d'or, posée sur une surface (enfoncée de 0.25)."""
    c, w = np.asarray(centre, float), np.asarray(normale, float)
    w /= np.linalg.norm(w)
    a = np.cross(V(0, 1, 0), w); a /= np.linalg.norm(a)
    b = np.cross(w, a)
    cercle = lambda ray, h: [c + w * h + ray * (math.cos(2 * math.pi * (j + .5) / n) * a +
                                               etire * math.sin(2 * math.pi * (j + .5) / n) * b) for j in range(n)]
    m.piece(nom + "_sertissure", nappe("or", [cercle(r * 1.45, -.25), cercle(r * 1.45, .16), cercle(r * 1.2, .3), cercle(r * 1.0, .18)], (0, .1, 1, .3), bouts=(False, False)))
    gu, gv = GEMMES[couleur]
    A, B = cercle(r * 1.02, .12), cercle(r * .62, .12 + r * .55)
    f = []
    for j in range(n):
        k = (j + 1) % n
        e = .03 + .055 * j
        f.append(("gemmes", [A[j], A[k], B[k], B[j]], [(gu + e, gv + .02), (gu + e + .05, gv + .02), (gu + e + .05, gv + .24), (gu + e, gv + .24)]))
    uv = [(gu + .25 + .2 * math.cos(2 * math.pi * (j + .5) / n), gv + .375 + .11 * math.sin(2 * math.pi * (j + .5) / n)) for j in range(n)]
    f += eventail("gemmes", B, uv)
    m.piece(nom, f, ferme=False)

def feuille(m, nom, base, direction, normale, lon, lar, courbe=0.0):
    """Feuille d'acanthe : nervure en relief, pointe recourbée. Volume fermé."""
    d = np.asarray(direction, float); d /= np.linalg.norm(d)
    w = np.asarray(normale, float); w /= np.linalg.norm(w)
    s = np.cross(d, w)
    b = np.asarray(base, float)
    prof = [(0, .25), (.3, .85), (.6, 1), (.85, .55), (1, .04)]
    ann = []
    for t, l in prof:
        c = b + d * lon * t + w * (courbe * lon * t * t)
        L = lar * l * .5
        ann.append([c + s * L, c + w * .32 * max(l, .2), c - s * L, c - w * .12])
    m.piece(nom, nappe("or", ann, (.05, .35, .95, .95)))

def spline(pts, n):
    """Catmull-Rom passant par tous les points."""
    P = [np.asarray(p, float) for p in pts]
    P = [2 * P[0] - P[1]] + P + [2 * P[-1] - P[-2]]
    out = []
    segs = len(P) - 3
    for k in range(n + 1):
        t = k / n * segs
        i = min(int(t), segs - 1); t -= i
        a, b, c, d = P[i:i + 4]
        out.append(.5 * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t ** 3))
    return out

# ------------------------------------------------------------------ harpe

A_CAISSE, B_CAISSE = V(3.6, 2.6, Z0), V(17.0, 24.4, Z0)      # axe de la table d'harmonie
CONSOLE = spline([(17.7, 23.4, Z0), (17.35, 25.9, Z0), (15.2, 27.7, Z0), (12.2, 27.3, Z0), (9.2, 25.5, Z0),
                  (6.2, 24.9, Z0), (3.4, 25.8, Z0), (1.0, 27.0, Z0)], 30)
NB_CORDES = 22

def y_table(x):
    return A_CAISSE[1] + (x - A_CAISSE[0]) * (B_CAISSE[1] - A_CAISSE[1]) / (B_CAISSE[0] - A_CAISSE[0])

def y_console(x):
    xs = [p[0] for p in CONSOLE][3:][::-1]; ys = [p[1] for p in CONSOLE][3:][::-1]
    return float(np.interp(x, xs, ys))

def cordes():
    out = []
    for i in range(NB_CORDES):
        x = 4.5 + i * (15.3 - 4.5) / (NB_CORDES - 1)
        note = i % 7
        coul = 1 if note == 0 else 2 if note == 3 else 0        # do en rouge, fa en bleu
        out.append((x, y_table(x) + .1, y_console(x) - .55, coul, .085 - .035 * i / NB_CORDES))
    return out

def construire():
    m = Maillage()
    # --- Pieds en griffes et socle
    for i, (px, pz) in enumerate([(-.6, 4.9), (-.6, 11.1), (14.4, 4.9), (14.4, 11.1)]):
        m.piece(f"pied_{i}", tour("or", px, pz, [(0, .75), (.25, 1.1), (.7, 1.15), (1.15, .8), (1.6, .55)], 8, (0, .1, 1, .4)))
        s = 1 if pz > 8 else -1
        for k in (-1, 0, 1):
            m.piece(f"griffe_{i}_{k}", tube("or", [(px + k * .55, .75, pz + s * .7), (px + k * .62, .5, pz + s * 1.3), (px + k * .66, .06, pz + s * 1.6)], [.3, .27, .06], 4, (0, .1, 1, .3)))
    def contour(dx, dz, y, ch=1.6):
        cx, L, W = 6.9, 8.6 + dx, 3.7 + dz
        return [V(cx + a, y, Z0 + b) for a, b in [(L, -W + ch), (L, W - ch), (L - ch, W), (-L + ch, W), (-L, W - ch),
                                                  (-L, -W + ch), (-L + ch, -W), (L - ch, -W)]]
    m.piece("socle_filet_bas", nappe("or", [contour(0, 0, 1.0), contour(.3, .3, 1.25), contour(.3, .3, 1.5), contour(0, 0, 1.7)], (0, .1, 1, .3)))
    # flancs gravés : une bande de texture par face
    lo, hi = contour(-.1, -.1, 1.7), contour(-.35, -.35, 3.1)
    f = []
    for j in range(8):
        k = (j + 1) % 8
        L = np.linalg.norm(lo[j] - lo[k]); dv = min(1, L / 17.2) / 2
        f.append(("grave", [lo[j], lo[k], hi[k], hi[j]], [(.77, .5 - dv), (.77, .5 + dv), (.98, .5 + dv), (.98, .5 - dv)]))
    f += eventail("bois", lo[::-1], [(.5, .5)] * 8)
    f += eventail("bois", hi, [(.02 + (p[2] - 3) / 32, .1 + (p[0] + 3) / 32) for p in hi])
    m.piece("socle", f)
    m.piece("socle_filet_haut", nappe("or", [contour(-.3, -.3, 2.95), contour(-.05, -.05, 3.1), contour(-.2, -.2, 3.32), contour(-.6, -.6, 3.32), contour(-.75, -.75, 3.05)], (0, .4, 1, .6), bouts=(False, False)))
    for s in (-1, 1):
        z = Z0 + s * 3.45
        gemme(m, f"socle_rubis_{s}", (6.9, 2.35, z), (0, .16, s), .62, "rubis")
        for d in (-1, 1):
            gemme(m, f"socle_saphir_{s}_{d}", (6.9 + d * 5.6, 2.35, z), (0, .16, s), .38, "saphir")
            sp = [(6.9 + d * (2.9 + (.62 - .042 * k) * math.cos(k * .62)), 2.36 + (.62 - .042 * k) * math.sin(k * .62), z + s * .02) for k in range(13)]
            m.piece(f"socle_volute_{s}_{d}", tube("or", sp, [.17 - .006 * k for k in range(13)], 4, (0, .1, 1, .9)))
            feuille(m, f"socle_feuille_{s}_{d}", (6.9 + d * 1.0, 2.35, z), (d, 0, 0), (0, .16, s), 1.35, .8)

    # --- Colonne cannelée, vrille d'or, chapiteau et couronne
    cx = 1.0
    m.piece("colonne_base", tour("or", cx, Z0, [(3.1, 2.15), (3.7, 2.15), (4.0, 1.75), (4.5, 1.6), (4.8, 1.95), (5.15, 1.9), (5.4, 1.3)], 12, (0, .05, 1, .5)))
    m.piece("colonne_fut", tour("bois", cx, Z0, [(5.2, 1.32), (14, 1.24), (24.6, 1.12)], 16, (0, .02, .3, .8), .17))
    N = 60
    hel = [(cx + (1.36 - .16 * k / N) * math.cos(2 * math.pi * 3.5 * k / N + .6), 5.4 + 18.9 * k / N,
            Z0 + (1.36 - .16 * k / N) * math.sin(2 * math.pi * 3.5 * k / N + .6)) for k in range(N + 1)]
    m.piece("colonne_vrille", tube("or", hel, [.23] * (N + 1), 4, (0, .05, 1, .95)))
    for q in range(7):
        k = 5 + q * 8
        p = V(*hel[k]); rad = V(p[0] - cx, 0, p[2] - Z0); rad /= np.linalg.norm(rad)
        tan = V(-rad[2], .55, rad[0])
        feuille(m, f"colonne_feuille_{q}", p, V(0, 1, 0) - .35 * tan, rad, 1.7, .95, .1)
    m.piece("colonne_bague", tour("or", cx, Z0, [(14.0, 1.25), (14.2, 1.62), (14.7, 1.72), (15.2, 1.62), (15.4, 1.2)], 12, (0, .1, 1, .4)))
    for s in (-1, 1):
        gemme(m, f"colonne_emeraude_{s}", (cx, 14.7, Z0 + s * 1.62), (0, 0, s), .42, "emeraude")
    m.piece("chapiteau", tour("or", cx, Z0, [(24.3, 1.2), (24.6, 1.65), (25.0, 1.65), (25.3, 1.35), (26.2, 1.5), (27.4, 2.0), (28.2, 2.35), (28.7, 2.35), (28.95, 1.9)], 12, (0, .05, 1, .7)))
    for j in range(8):
        a = 2 * math.pi * (j + .5) / 8
        r = V(math.cos(a), 0, math.sin(a))
        feuille(m, f"chapiteau_feuille_{j}", V(cx, 25.1, Z0) + r * 1.38, V(0, 1, 0) + .28 * r, r, 2.5, 1.15, .12)
        feuille(m, f"couronne_feuille_{j}", V(cx, 28.6, Z0) + r * 1.75, V(0, 1, 0) + .12 * r, r, 3.0 if j % 2 else 2.3, 1.35, .26)
    m.piece("couronne_bulbe", tour("bois", cx, Z0, [(28.8, 1.55), (29.6, 1.6), (30.4, 1.25), (31.1, .7)], 10, (.3, .1, .6, .3)))
    m.piece("couronne_anneau", tour("or", cx, Z0, [(30.9, .8), (31.15, .95), (31.45, .85), (31.6, .55)], 10, (0, .1, 1, .3)))
    gu, gv = GEMMES["rubis"]
    g = tour("gemmes", cx, Z0, [(31.45, .5), (32.3, .95), (33.0, .72), (34.3, .02)], 8, (gu + .02, gv + .02, gu + .48, gv + .24))
    m.piece("couronne_rubis", g)
    for s in (-1, 1):
        gemme(m, f"chapiteau_saphir_{s}", (cx, 27.95, Z0 + s * 2.2), (0, -.25, s), .5, "saphir")

    # --- Caisse de résonance galbée
    T = B_CAISSE - A_CAISSE; T /= np.linalg.norm(T)
    Nn = V(T[1], -T[0], 0)                              # s'éloigne des cordes
    ann, S = [], 9
    larg = lambda t: 3.25 - 1.75 * t + .35 * math.sin(math.pi * t)
    prof = lambda t: 3.1 - 1.45 * t + .55 * math.sin(math.pi * t)
    for i in range(S + 1):
        t = i / S; w, d = larg(t), prof(t); c = A_CAISSE + (B_CAISSE - A_CAISSE) * t
        ann.append([c + Nn * a * d + V(0, 0, b * w) for a, b in
                    [(0, -1), (.42, -1.0), (.8, -.72), (1, -.28), (1, .28), (.8, .72), (.42, 1.0), (0, 1)]])
    faces = nappe("grave", ann, (.02, .02, .84, .98), mats=["grave"] * 7 + ["table"])
    m.piece("caisse", [(a, p, u if a != "grave" else [(min(x, .735), y) for x, y in u]) for a, p, u in faces])
    for s in (-1, 1):
        ch = [A_CAISSE + (B_CAISSE - A_CAISSE) * (i / S) + V(0, 0, s * larg(i / S)) for i in range(S + 1)]
        m.piece(f"caisse_filet_{s}", tube("or", ch, .24, 5, (0, .05, 1, .95)))
        ch = [A_CAISSE + (B_CAISSE - A_CAISSE) * (i / S) + V(0, 0, s * larg(i / S) * .72) - Nn * .02 for i in range(1, S)]
        m.piece(f"table_filet_{s}", tube("or", ch, .09, 4, (0, .05, 1, .95)))
    ch = [A_CAISSE + (B_CAISSE - A_CAISSE) * t for t in np.linspace(.035, .95, 9)]
    m.piece("table_barre", tube("or", ch, [.3 - .012 * i for i in range(9)], 4, (0, .05, 1, .95)))
    # épine d'or au dos de la caisse, avec ses pierres
    ch = [A_CAISSE + (B_CAISSE - A_CAISSE) * t + Nn * prof(t) for t in np.linspace(.12, .97, 10)]
    m.piece("caisse_epine", tube("or", ch, [.3 - .012 * i for i in range(10)], 5, (0, .05, 1, .95)))
    for q, (t, coul) in enumerate([(.3, "rubis"), (.52, "saphir"), (.72, "emeraude")]):
        c = A_CAISSE + (B_CAISSE - A_CAISSE) * t + Nn * (prof(t) + .18)
        gemme(m, f"caisse_gemme_{q}", c, Nn, .62 - .1 * q, coul)
        for d in (-1, 1):
            feuille(m, f"caisse_feuille_{q}_{d}", c + T * d * .75 - Nn * .1, T * d, Nn, 1.9 - .2 * q, 1.0, -.03)
    # ornements sculptés sur les flancs
    for s in (-1, 1):
        for q, (t, l) in enumerate([(.24, 2.3), (.46, 2.1), (.68, 1.8)]):
            c = A_CAISSE + (B_CAISSE - A_CAISSE) * t + Nn * prof(t) * .3 + V(0, 0, s * larg(t) * .985)
            gemme(m, f"flanc_gemme_{s}_{q}", c, (0, 0, s), .4 - .05 * q, ["amethyste", "rubis", "saphir"][q])
            for d in (-1, 1):
                feuille(m, f"flanc_feuille_{s}_{q}_{d}", c + T * d * .45, T * d + Nn * .12, (0, 0, s), l, .85)

    # --- Console (courbe harmonique)
    ann = []
    for i, p in enumerate(CONSOLE):
        t = i / (len(CONSOLE) - 1)
        Tg = CONSOLE[min(i + 1, len(CONSOLE) - 1)] - CONSOLE[max(i - 1, 0)]; Tg /= np.linalg.norm(Tg)
        No = V(-Tg[1], Tg[0], 0)
        if i > 6 and No[1] < 0 or i <= 6 and No[0] < 0: No = -No
        h, w = 1.2 + .25 * math.sin(math.pi * t), 1.05 + .15 * math.sin(math.pi * t)
        ann.append([p + No * a * h + V(0, 0, b * w) for a, b in
                    [(-.95, -.5), (-.62, -1), (.62, -1), (.95, -.5), (.95, .5), (.62, 1), (-.62, 1), (-.95, .5)]])
    B8 = []
    for i in range(len(ann) - 1):
        va, vb = .02 + .96 * i / (len(ann) - 1), .02 + .96 * (i + 1) / (len(ann) - 1)
        for j in range(8):
            k = (j + 1) % 8
            flanc = j in (1, 5)
            ua, ub = ((.77, .98) if j == 1 else (.98, .77)) if flanc else (.05 + j * .04, .09 + j * .04)
            B8.append(("grave" if flanc else "bois", [ann[i][j], ann[i][k], ann[i + 1][k], ann[i + 1][j]], [(ua, va), (ub, va), (ub, vb), (ua, vb)]))
    B8 += eventail("bois", ann[0][::-1], [(.5, .5)] * 8) + eventail("bois", ann[-1], [(.5, .5)] * 8)
    m.piece("console", B8)
    dessus = [np.mean([r[3], r[4]], 0) for r in ann]
    m.piece("console_faitage", tube("or", dessus[1:-1], .3, 5, (0, .02, 1, .98)))
    for s, j in ((-1, 0), (1, 7)):
        m.piece(f"console_filet_{s}", tube("or", [r[j] for r in ann[2:-1]], .13, 4, (0, .02, 1, .98)))
    for i, (x, _, _, _, _) in enumerate(cordes()):           # chevilles d'accord
        y = y_console(x) + .1
        m.piece(f"cheville_{i}", tour_z("or", x, y, Z0 - 1.6, Z0 + 1.6, .2))
    # volutes de l'épaule
    ce = V(17.0, 25.9, Z0)
    for s in (-1, 1):
        sp = [ce + V((2.05 - .062 * k) * math.cos(.45 * k - 1.2), (2.05 - .062 * k) * math.sin(.45 * k - 1.2), s * (.95 + .012 * k)) for k in range(29)]
        m.piece(f"epaule_volute_{s}", tube("or", sp, [.34 - .006 * k for k in range(29)], 5, (0, .02, 1, .98)))
        m.piece(f"epaule_disque_{s}", disque("bois", ce + V(0, 0, s * .8), s, 1.95, .35))
        gemme(m, f"epaule_rubis_{s}", ce + V(0, 0, s * 1.25), (0, 0, s), .55, "rubis")
    # tambour de bois entre les deux volutes, cerclé d'or
    amb = [[ce + V(1.9 * math.cos(2 * math.pi * j / 16), 1.9 * math.sin(2 * math.pi * j / 16), z) for j in range(16)] for z in (-1.1, 1.1)]
    m.piece("epaule_tambour", nappe("bois", amb, (.1, .1, .9, .2), bouts=(False, False)))
    dos = [ce + V(1.92 * math.cos(a), 1.92 * math.sin(a), 0) for a in np.linspace(-1.35, 1.75, 11)]
    m.piece("epaule_arete", tube("or", dos, [.12, .26, .34, .4, .42, .42, .42, .4, .34, .28, .22], 5, (0, .05, 1, .95)))
    for q, a in enumerate((-.35, .75)):
        rr = V(math.cos(a), math.sin(a), 0); tt = V(-rr[1], rr[0], 0)
        for s in (-1, 1):
            feuille(m, f"epaule_feuille_{q}_{s}", ce + rr * 1.88 + V(0, 0, s * .25), tt * .8 + V(0, 0, s * .55), rr, 1.5, .8, .05)
    return m

def tour_z(mat, x, y, z0, z1, r, n=5):
    ann = [[V(x + r * math.cos(2 * math.pi * j / n), y + r * math.sin(2 * math.pi * j / n), z) for j in range(n)] for z in (z0, z1)]
    return nappe(mat, ann, (0, .1, .6, .4))

def disque(mat, c, s, r, e, n=16):
    ann = [[c + V(q * math.cos(2 * math.pi * j / n), q * math.sin(2 * math.pi * j / n), s * h) for j in range(n)]
           for q, h in ((r, -.8), (r, e * .5), (r * .9, e))]
    return nappe(mat, ann, (.1, .3, .9, .5))

def ajouter_cordes(m):
    for i, (x, y0, y1, c, r) in enumerate(cordes()):
        u = .04 + c / 3
        pr = [(x - r, Z0 - r), (x - r, Z0 + r), (x + r, Z0 + r), (x + r, Z0 - r)]
        f = []
        for j in range(4):
            a, b = pr[j], pr[(j + 1) % 4]
            f.append(("cordes", [V(a[0], y0, a[1]), V(b[0], y0, b[1]), V(b[0], y1, b[1]), V(a[0], y1, a[1])],
                      [(u, 0.02), (u + .25, 0.02), (u + .25, .98), (u, .98)]))
        m.piece(f"corde_{i}", f, ferme=False)

# ------------------------------------------------------------------ textures (256×256)

T = 256
def bruit(rng, ech_x, ech_y):
    g = rng.random((max(2, T // ech_y) + 1, max(2, T // ech_x) + 1)).astype(np.float32)
    return np.asarray(Image.fromarray(g).resize((T, T), Image.BICUBIC))

def bois(rng, sombre, clair, veine=1.0):
    y, x = np.mgrid[0:T, 0:T] / T
    ond = bruit(rng, 64, 128) * .55 + bruit(rng, 24, 90) * .2
    anneaux = .5 + .5 * np.sin((x * 9 + ond * 5) * 2 * np.pi)
    fib = bruit(rng, 2, 40) * .6 + bruit(rng, 1, 14) * .4
    t = np.clip(.42 * anneaux ** 2 * veine + .55 * fib - .05, 0, 1)[..., None]
    im = np.array(sombre) * (1 - t) + np.array(clair) * t
    pores = (rng.random((T // 8, T)) > .965).repeat(8, 0)[..., None]
    return np.where(pores, im * .72, im)

def relief(h, force=2.2):
    """Ombre de gravure : lumière venant du haut à gauche."""
    gy, gx = np.gradient(h)
    return np.clip(1 + force * (gx + gy), .35, 1.9)[..., None]

def dessin(fn):
    s = cairo.ImageSurface(cairo.FORMAT_A8, T, T); c = cairo.Context(s)
    c.set_line_cap(cairo.LINE_CAP_ROUND); fn(c); s.flush()
    a = np.frombuffer(bytes(s.get_data()), np.uint8).reshape(T, s.get_stride())[:, :T]
    return a.astype(np.float32) / 255

def rinceau(c, cx, amp, periode, ep):
    """Tige ondulante verticale, volutes et feuilles alternées."""
    c.set_line_width(ep)
    c.move_to(cx, -4)
    for y in range(-4, T + 5, 2): c.line_to(cx + amp * math.sin(2 * math.pi * y / periode), y)
    c.stroke()
    k = 0
    y = periode / 4
    while y < T:
        s = 1 if k % 2 == 0 else -1
        x0 = cx + amp * s
        c.set_line_width(ep * .8)
        for i in range(34):                                  # volute vers l'intérieur
            a, r = i * .22, amp * .92 * (1 - i / 38)
            px, py = x0 - s * amp * .95 + s * r * math.cos(a), y + periode * .1 + r * math.sin(a)
            c.line_to(px, py) if i else c.move_to(px, py)
        c.stroke()
        c.arc(x0 - s * amp * .95, y + periode * .1, ep * 1.05, 0, 7); c.fill()
        for d in (-1, 1):                                    # feuilles
            c.save(); c.translate(x0, y - periode * .02 + d * periode * .1); c.rotate(math.atan2(d * .9, s * .8))
            L = amp * .8
            c.move_to(0, 0); c.curve_to(L * .3, -L * .42, L * .75, -L * .3, L, 0); c.curve_to(L * .75, L * .3, L * .3, L * .42, 0, 0); c.fill(); c.restore()
        y += periode / 2; k += 1

def textures():
    rng = np.random.default_rng(1207)
    out = {}
    noyer = bois(rng, (34, 17, 10), (92, 50, 27))
    out["bois"] = noyer
    out["table"] = bois(rng, (108, 62, 30), (170, 110, 58), .7)
    # bois gravé et incrusté d'or : 0..192 caisse, 192..256 bande console/socle
    def motif(c):
        rinceau(c, 95, 34, 84, 4.2)
        for x in (10, 180): c.set_line_width(3); c.move_to(x, 0); c.line_to(x, T); c.stroke()
        for x in (20, 170):
            for y in range(6, T, 13): c.arc(x, y, 2.3, 0, 7); c.fill()
        rinceau(c, 224, 12.5, 42, 2.8)
        for x in (199, 249): c.set_line_width(2.6); c.move_to(x, 0); c.line_to(x, T); c.stroke()
    h = dessin(motif)
    flou = np.asarray(Image.fromarray((h * 255).astype(np.uint8)).resize((128, 128), Image.BILINEAR).resize((T, T), Image.BICUBIC)) / 255.
    fond = bois(rng, (27, 13, 8), (78, 41, 23))
    orr = np.array((205, 158, 68)) * (.82 + .3 * bruit(rng, 6, 6)[..., None])
    creux = 1 - .55 * np.clip(flou * 1.6 - h, 0, 1)[..., None]          # sillon sombre autour de l'incrustation
    out["grave"] = (fond * creux * (1 - h[..., None]) + orr * relief(flou, 3.2) * h[..., None])
    # or patiné : reflets autour des moulures, martelage léger
    x = np.arange(T) / T
    refl = .5 + .5 * np.sin(2 * np.pi * (x * 3 + .1)); refl = np.tile(refl, (T, 1))
    t = np.clip(.22 + .5 * refl + .38 * (bruit(rng, 5, 5) - .5) + .3 * (bruit(rng, 40, 40) - .5), 0, 1)[..., None]
    a, b, c_ = np.array((122, 78, 24)), np.array((212, 160, 62)), np.array((255, 226, 142))
    out["or"] = np.where(t < .55, a + (b - a) * t / .55, b + (c_ - b) * (t - .55) / .45)
    rayures = (rng.random((T, T)) > .985)[..., None]
    out["or"] = np.where(rayures, out["or"] * .8, out["or"])
    # gemmes
    g = np.zeros((T, T, 3)); yy, xx = np.mgrid[0:128, 0:128] / 128.
    for (gu, gv), (fo, mo, cl) in zip(GEMMES.values(), [((92, 4, 18), (205, 22, 48), (255, 170, 176)), ((8, 24, 98), (30, 84, 214), (172, 214, 255)),
                                                         ((2, 66, 34), (20, 168, 88), (182, 255, 206)), ((50, 12, 92), (138, 58, 206), (232, 196, 255))]):
        fac = (np.floor(xx * 128 / 14) * 37 % 11) / 11                    # une teinte par facette
        haut = .25 + .55 * fac + .2 * yy
        r = np.hypot((xx - .5) / .42, (yy - .75) / .24)
        ang = np.floor((np.arctan2(yy - .75, xx - .5) + np.pi) / (np.pi / 4))
        tab = np.clip(.45 + .28 * ((ang * 5 % 8) / 8) + .45 * np.clip(.42 - np.hypot(xx - .4, yy - .7) * 3, 0, 1) + .12 * (r < .5), 0, 1)
        t = np.where(yy < .5, haut, tab)[..., None]
        fo, mo, cl = map(np.array, (fo, mo, cl))
        im = np.where(t < .5, fo + (mo - fo) * t * 2, mo + (cl - mo) * (t - .5) * 2)
        g[int(gv * T):int(gv * T) + 128, int(gu * T):int(gu * T) + 128] = im
    out["gemmes"] = g
    # cordes : boyau, do rouge, fa bleu nuit, torsade fine
    co = np.zeros((T, T, 3)); tors = .86 + .14 * np.sin(np.arange(T) * .9)[:, None, None]
    for i, col in enumerate([(236, 222, 184), (190, 40, 34), (52, 70, 140)]):
        co[:, i * T // 3:(i + 1) * T // 3 + 1] = np.array(col)
    out["cordes"] = co * tors
    d = os.path.join(ASSETS, "textures/block"); os.makedirs(d, exist_ok=True); os.makedirs(os.path.join(SOURCES, "textures"), exist_ok=True)
    for n, im in out.items():
        im = Image.fromarray(np.clip(im, 0, 255).astype(np.uint8))
        if n in ("cordes", "gemmes"): im = im.resize((64, 64), Image.LANCZOS)
        elif n in ("table", "or"): im = im.resize((128, 128), Image.LANCZOS)
        im.save(os.path.join(d, f"harpe_{n}.png")); im.save(os.path.join(SOURCES, "textures", f"harpe_{n}.png"))

# ------------------------------------------------------------------ exports

def obj(m, chemin, mtl):
    L = [f"mtllib {mtl}"]; nv = nt = nn = 0
    for nom, faces in m.parts:
        L.append(f"o {nom}")
        iv, it, cour, corps = {}, {}, None, []
        for mat, ps, us in faces:
            n = np.cross(ps[1] - ps[0], ps[2] - ps[0])
            if len(ps) == 4: n = np.cross(ps[2] - ps[0], ps[3] - ps[1])
            n = n / (np.linalg.norm(n) or 1)
            nn += 1; L.append("vn %.4f %.4f %.4f" % tuple(n))
            ref = []
            for p, u in zip(ps, us):
                kp = tuple(np.round(p / 16, 5)); ku = (round(float(u[0]), 4), round(1 - float(u[1]), 4))
                if kp not in iv: nv += 1; iv[kp] = nv; L.append("v %.5f %.5f %.5f" % kp)
                if ku not in it: nt += 1; it[ku] = nt; L.append("vt %.4f %.4f" % ku)
                ref.append(f"{iv[kp]}/{it[ku]}/{nn}")
            if mat != cour: corps.append(f"usemtl {mat}"); cour = mat
            corps.append("f " + " ".join(ref))
        L += corps
    open(chemin, "w").write("\n".join(L) + "\n")

def bbmodel(m, chemin):
    tex = []
    for i, n in enumerate(MATS):
        p = os.path.join(SOURCES, "textures", f"harpe_{n}.png"); w = Image.open(p).width
        tex.append({"name": f"harpe_{n}.png", "folder": "block", "namespace": "citizenmusique", "id": str(i), "width": w, "height": w,
                    "uv_width": 16, "uv_height": 16, "particle": i == 0, "visible": True, "mode": "bitmap", "saved": False, "uuid": str(uuid.uuid5(uuid.NAMESPACE_URL, n)),
                    "source": "data:image/png;base64," + base64.b64encode(open(p, "rb").read()).decode()})
    els, groupes = [], {}
    for nom, faces in m.parts:
        idx, verts, fs = {}, {}, {}
        for q, (mat, ps, us) in enumerate(faces):
            vs, uv = [], {}
            for p, u in zip(ps, us):
                k = tuple(np.round(p, 4))
                if k not in idx: idx[k] = f"v{len(idx)}"; verts[idx[k]] = [k[0] - 8, k[1], k[2] - 8]
                vs.append(idx[k]); uv[idx[k]] = [round(float(u[0]) * 16, 4), round(float(u[1]) * 16, 4)]
            fs[f"f{q}"] = {"uv": uv, "vertices": vs, "texture": MATS.index(mat)}
        id_ = str(uuid.uuid5(uuid.NAMESPACE_URL, "harpe/" + nom))
        els.append({"name": nom, "color": 0, "origin": [0, 0, 0], "rotation": [0, 0, 0], "export": True, "visibility": True, "locked": False,
                    "vertices": verts, "faces": fs, "type": "mesh", "uuid": id_})
        groupes.setdefault(nom.split("_")[0], []).append(id_)
    outl = [{"name": g, "origin": [0, 0, 0], "color": 0, "uuid": str(uuid.uuid5(uuid.NAMESPACE_URL, "g/" + g)), "export": True, "isOpen": False,
             "locked": False, "visibility": True, "autouv": 0, "children": c} for g, c in groupes.items()]
    json.dump({"meta": {"format_version": "4.10", "model_format": "free", "box_uv": False}, "name": "harpe_citizen", "model_identifier": "",
               "visible_box": [3, 3, 1], "variable_placeholders": "", "resolution": {"width": 16, "height": 16},
               "elements": els, "outliner": outl, "textures": tex}, open(chemin, "w"))

def java_cordes(chemin):
    L = ["package fr.citizen.musique.client;", "", "/** Position des cordes de la harpe, en pixels du modèle (généré par outils/harpe.py). */", "final class Cordes {",
         "    private Cordes() {}", "", "    /** x, y bas, y haut, couleur (0 boyau, 1 rouge, 2 bleu), demi-épaisseur. */", "    static final float[][] LISTE = {"]
    L += ["            {%.3fF, %.3fF, %.3fF, %d, %.4fF}," % c for c in cordes()] + ["    };", "}"]
    open(chemin, "w").write("\n".join(L) + "\n")

if __name__ == "__main__":
    textures()
    mb = os.path.join(ASSETS, "models/block"); os.makedirs(mb, exist_ok=True)
    corps = construire()
    obj(corps, os.path.join(mb, "harpe_sans_cordes.obj"), "harpe.mtl")
    ajouter_cordes(corps)
    obj(corps, os.path.join(mb, "harpe.obj"), "harpe.mtl")
    open(os.path.join(mb, "harpe.mtl"), "w").write("".join(f"newmtl {n}\nKd 1.0 1.0 1.0\nmap_Kd #{n}\n\n" for n in MATS))
    # export indépendant (Blockbench, Blender…) avec chemins de textures normaux
    obj(corps, os.path.join(SOURCES, "harpe.obj"), "harpe.mtl")
    open(os.path.join(SOURCES, "harpe.mtl"), "w").write("".join(f"newmtl {n}\nKd 1.0 1.0 1.0\nmap_Kd textures/harpe_{n}.png\n\n" for n in MATS))
    bbmodel(corps, os.path.join(SOURCES, "harpe.bbmodel"))
    jd = os.path.join(RACINE, "src/main/java/fr/citizen/musique/client"); os.makedirs(jd, exist_ok=True)
    java_cordes(os.path.join(jd, "Cordes.java"))
    P = np.array([p for _, fs in corps.parts for _, ps, _ in fs for p in ps])
    print("pieces", len(corps.parts), "faces", sum(len(f) for _, f in corps.parts), "min", P.min(0).round(2), "max", P.max(0).round(2))
    UV = np.array([u for _, fs in corps.parts for _, _, us in fs for u in us]); print("uv", UV.min(0), UV.max(0))
