#!/usr/bin/env python3
"""
LASTSEEN 1.5 BETA — genera el resource pack (con sonidos de RELLENO).

    python3 tools/make_pack.py <carpeta-salida> <zip-salida>

Todo lo que suena aquí es un placeholder hecho con numpy (ruido filtrado, tonos, golpes) para que
el pack funcione YA. La idea es sustituir cada .ogg por el tuyo con el MISMO nombre y volver a
comprimir (o solo cambiar el .ogg dentro del zip). Reglas de Minecraft para los .ogg:
  - Ogg Vorbis; los sonidos con posición (pasos, motor, voces) en MONO, si no no se oye de dónde vienen;
  - la música puede ir en estéreo (en sounds.json va con "stream": true);
  - mejor sin silencio al principio (si no, llega tarde).

Necesita numpy, Pillow y ffmpeg con libvorbis.
"""
import json, math, os, shutil, subprocess, sys, tempfile, wave, zipfile, hashlib
import numpy as np
from PIL import Image, ImageDraw

SR = 32000
rng = np.random.default_rng(1914)

# ----------------------------------------------------------------------------------------------
#  utilidades de audio
# ----------------------------------------------------------------------------------------------

def t(sec):
    return np.arange(int(SR * sec)) / SR

def noise(sec):
    return rng.standard_normal(int(SR * sec))

def lp(x, cutoff):
    """Pasa-bajos rápido por FFT (para sonidos largos)."""
    X = np.fft.rfft(x)
    f = np.fft.rfftfreq(len(x), 1 / SR)
    X *= 1 / (1 + (f / cutoff) ** 4)
    return np.fft.irfft(X, len(x))

def bp(x, lo, hi):
    X = np.fft.rfft(x)
    f = np.fft.rfftfreq(len(x), 1 / SR)
    X *= (1 / (1 + (f / hi) ** 4)) * (1 / (1 + (lo / np.maximum(f, 1e-3)) ** 4))
    return np.fft.irfft(X, len(x))

def env(n, attack, release, shape=1.0):
    e = np.ones(n)
    a, r = int(SR * attack), int(SR * release)
    if a > 0: e[:a] = np.linspace(0, 1, a) ** shape
    if r > 0: e[-r:] *= np.linspace(1, 0, r) ** shape
    return e

def norm(x, peak=0.85):
    m = np.max(np.abs(x)) or 1
    return x / m * peak

def write_ogg(path, x, stereo=None, quality=3):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
        wav = tmp.name
    data = x if stereo is None else np.stack([x, stereo], axis=1).reshape(-1)
    pcm = (np.clip(data, -1, 1) * 32767).astype(np.int16)
    with wave.open(wav, "wb") as w:
        w.setnchannels(1 if stereo is None else 2)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-c:a", "libvorbis", "-q:a", str(quality), path], check=True)
    os.unlink(wav)

# ----------------------------------------------------------------------------------------------
#  los sonidos (placeholders)
# ----------------------------------------------------------------------------------------------

def motor(sec, base, rough):
    """Un motor grave que va y viene: diente de sierra + golpes de pistón + ruido."""
    tt = t(sec)
    wob = 1 + 0.04 * np.sin(2 * np.pi * 0.7 * tt)
    ph = np.cumsum(base * wob / SR)
    saw = 2 * (ph % 1) - 1
    piston = np.sign(np.sin(2 * np.pi * ph * 0.5)) * 0.3
    x = lp(saw + piston, 260 + rough * 400) + rough * bp(noise(sec), 80, 900) * 0.6
    x *= 0.75 + 0.25 * np.sin(2 * np.pi * 7.5 * tt) ** 2
    return norm(x * env(len(x), 0.25, 0.4), 0.8)

def thud(sec=0.35, f=55):
    tt = t(sec)
    body = np.sin(2 * np.pi * f * tt * (1 - 0.3 * tt)) * np.exp(-tt * 14)
    grit = bp(noise(sec), 200, 2500) * np.exp(-tt * 40) * 0.5
    return norm(body + grit, 0.9)

def breath(sec=1.6):
    tt = t(sec)
    n = bp(noise(sec), 300, 2200)
    e = np.sin(np.pi * np.clip(tt / sec, 0, 1)) ** 1.5
    e *= 0.6 + 0.4 * np.sin(2 * np.pi * 0.9 * tt + 1)
    return norm(n * e, 0.7)

def purr(sec=1.8):
    tt = t(sec)
    pulse = (0.5 + 0.5 * np.sin(2 * np.pi * 24 * tt)) ** 3
    x = lp(noise(sec), 180) * pulse + 0.4 * np.sin(2 * np.pi * 48 * tt) * pulse
    return norm(x * env(len(x), 0.2, 0.5), 0.8)

def creak(sec=0.5):
    tt = t(sec)
    f = 140 + 80 * np.sin(2 * np.pi * 3 * tt)
    ph = np.cumsum(f / SR)
    x = (2 * (ph % 1) - 1) * (0.5 + 0.5 * (rng.random(len(tt)) > 0.6))
    return norm(bp(x, 300, 3000) * env(len(x), 0.02, 0.2), 0.6)

def blackout(sec=0.9):
    tt = t(sec)
    sub = np.sin(2 * np.pi * (70 - 40 * tt) * tt) * np.exp(-tt * 4)
    hit = lp(noise(sec), 400) * np.exp(-tt * 25)
    return norm(sub + hit, 0.95)

def corruption(sec=0.9):
    n = noise(sec)
    steps = (np.floor(np.arange(len(n)) / 37) % 7 > 3).astype(float)
    crushed = np.round(bp(n, 600, 6000) * 4) / 4 * steps
    tone = np.sign(np.sin(2 * np.pi * 1180 * t(sec))) * 0.2 * (1 - steps)
    gate = np.resize((rng.random(int(sec * 25) + 2) > 0.4).repeat(int(SR / 25) + 1), len(n))
    return norm((crushed + tone) * gate * env(len(n), 0.005, 0.15), 0.55)

def shutter(sec=0.3):
    x = np.zeros(int(SR * sec))
    for at, g in ((0.0, 1.0), (0.085, 0.7)):
        i = int(at * SR)
        k = bp(noise(0.03), 1500, 9000) * np.exp(-np.arange(int(SR * 0.03)) / SR * 180) * g
        x[i:i + len(k)] += k
    return norm(x, 0.8)

def drip(sec=0.4):
    tt = t(sec)
    f = 1400 * np.exp(-tt * 6) + 600
    x = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-tt * 18)
    return norm(x, 0.7)

def water(sec=4.0):
    n = bp(noise(sec), 250, 3500)
    gurgle = 0.6 + 0.4 * lp(rng.standard_normal(len(n)), 3) * 30
    return norm(n * np.clip(gurgle, 0.2, 1.4) * env(len(n), 0.4, 0.6), 0.6)

def voice(sec=1.6):
    """Un murmullo que no se entiende (ruido con formantes que cambian)."""
    tt = t(sec)
    f0 = 105 + 12 * np.sin(2 * np.pi * 1.3 * tt)
    ph = np.cumsum(f0 / SR)
    src = (2 * (ph % 1) - 1) * 0.6 + noise(sec) * 0.15
    out = np.zeros_like(src)
    sylls = 5
    for k in range(sylls):
        a, b = int(len(src) * k / sylls), int(len(src) * (k + 1) / sylls)
        lo, hi = [(300, 900), (500, 1500), (250, 700), (600, 1900), (350, 1100)][k]
        seg = bp(src[a:b], lo, hi)
        out[a:b] = seg * np.sin(np.pi * np.linspace(0, 1, b - a)) ** 0.8
    return norm(lp(out, 1300), 0.55)   # amortiguado: "detrás de la pared"

def rumble(sec=3.0):
    tt = t(sec)
    x = lp(noise(sec), 70) * 6 + 0.4 * np.sin(2 * np.pi * 31 * tt)
    return norm(x * env(len(x), 0.5, 1.2), 0.9)

def hit(kind):
    if kind == "below-one":
        tt = t(0.4)
        x = bp(noise(0.4), 400, 5000) * np.exp(-tt * 20) + 0.5 * np.sin(2 * np.pi * 90 * tt) * np.exp(-tt * 12)
    else:
        tt = t(0.45)
        x = thud(0.45, 70) + 0.4 * bp(noise(0.45), 900, 4000) * np.exp(-tt * 30)
    return norm(x, 0.9)

def brk(kind):
    sec = 1.6
    tt = t(sec)
    x = np.zeros(len(tt))
    for k in range(9):
        at = int(SR * (0.04 * k + rng.random() * 0.05))
        g = bp(noise(0.25), 300 + 200 * k, 6000) * np.exp(-np.arange(int(SR * 0.25)) / SR * 22) * (1 - k / 11)
        x[at:at + len(g)] += g[:len(x) - at]
    x += np.sin(2 * np.pi * (60 - 25 * tt) * tt) * np.exp(-tt * 2.5) * (0.9 if kind == "theprooferia" else 0.5)
    return norm(x, 0.95)

def music(stage, sec=60):
    """Música de relleno: un pedal grave y notas sueltas, con MUCHO silencio. Más tensa por etapa."""
    tt = t(sec)
    root = [55.0, 51.9, 49.0, 46.2, 43.7, 41.2, 38.9][stage]
    pad = np.zeros(len(tt))
    for mult, g in ((1, 1.0), (1.5 if stage < 3 else 1.414, 0.4), (2, 0.25)):
        pad += g * np.sin(2 * np.pi * root * mult * tt + rng.random() * 6)
    breathe = 0.5 + 0.5 * np.sin(2 * np.pi * tt / (14 - stage))
    pad *= breathe ** 2 * (0.25 + 0.06 * stage)
    # notas sueltas, cada vez más desafinadas
    notes = np.zeros(len(tt))
    n_notes = 3 + stage * 2
    for _ in range(n_notes):
        at = rng.uniform(4, sec - 6)
        f = root * 4 * 2 ** (rng.integers(0, 12) / 12) * (1 + rng.normal(0, 0.004 * stage))
        dur = rng.uniform(2.5, 5)
        i = int(at * SR)
        ln = int(dur * SR)
        tn = np.arange(ln) / SR
        k = np.sin(2 * np.pi * f * tn) * np.exp(-tn * 1.2) * 0.35
        notes[i:i + ln] += k[:len(notes) - i]
    hiss = bp(noise(sec), 2000, 8000) * 0.015 * stage
    x = lp(pad + notes, 2500) + hiss
    # silencios largos: la mitad de la pista, casi nada
    gate = np.clip(0.15 + 0.85 * (np.sin(2 * np.pi * tt / sec * 2 - 1) > -0.2), 0, 1)
    gate = lp(gate, 0.5)
    x = norm(x * np.clip(gate, 0, 1) * env(len(x), 3, 6), 0.5)
    right = np.roll(x, int(SR * 0.013)) * 0.92
    return x, right

def finale(sec=75):
    x, r = music(6, sec)
    tt = t(sec)
    swell = np.clip((tt - sec * 0.6) / (sec * 0.3), 0, 1) ** 2
    tone = np.sin(2 * np.pi * 38.9 * tt) * swell * 0.4
    end = int(SR * (sec - 4))
    x = x + tone
    r = r + tone
    x[end:] *= np.linspace(1, 0, len(x) - end)
    r[end:] *= np.linspace(1, 0, len(r) - end)
    return norm(x, 0.6), norm(r, 0.6)

SOUNDS = {
    # nombre del evento : (archivo, generador, ¿stream?, subtítulo)
    "chase.motor":        ("chase/motor", lambda: motor(3.2, 38, 0.3), False, "Un motor, cerca"),
    "chase.motor_close":  ("chase/motor_close", lambda: motor(2.0, 52, 1.0), False, "Un motor, encima"),
    "tibicena.step":      ("tibicena/step", lambda: thud(0.35, 48), False, "Pasos pesados"),
    "tibicena.breath":    ("tibicena/breath", breath, False, "Algo respira"),
    "tibicena.purr":      ("tibicena/purr", purr, False, "Un ronroneo grave"),
    "tibicena.creak":     ("tibicena/creak", creak, False, "Crujido"),
    "fx.blackout":        ("fx/blackout", blackout, False, None),
    "fx.corruption":      ("fx/corruption", corruption, False, None),
    "camera.shutter":     ("camera/shutter", shutter, False, "Obturador"),
    "mine.drip":          ("mine/drip", drip, False, "Gotea"),
    "mine.water":         ("mine/water", water, False, "Agua"),
    "mine.voice":         ("mine/voice", voice, False, "Una voz, lejos"),
    "mine.rumble":        ("mine/rumble", rumble, False, "Retumba"),
    "hit.theprooferia":   ("hit/theprooferia", lambda: hit("theprooferia"), False, None),
    "hit.below-one":      ("hit/below_one", lambda: hit("below-one"), False, None),
    "break.theprooferia": ("break/theprooferia", lambda: brk("theprooferia"), False, None),
    "break.below-one":    ("break/below_one", lambda: brk("below-one"), False, None),
}
for s in range(1, 7):
    SOUNDS["music.stage%d" % s] = ("music/stage%d" % s, (lambda s=s: music(s - 1)), True, None)
SOUNDS["music.finale"] = ("music/finale", finale, True, None)

# ----------------------------------------------------------------------------------------------
#  texturas
# ----------------------------------------------------------------------------------------------

def fur_texture():
    im = Image.new("RGBA", (16, 16))
    px = im.load()
    for y in range(16):
        for x in range(16):
            v = 10 + int(rng.integers(0, 14))
            if rng.random() < 0.12: v += 14              # pelos sueltos que brillan un poco
            px[x, y] = (v, v - 2 if v > 2 else 0, v - 3 if v > 3 else 0, 255)
    d = ImageDraw.Draw(im)
    for _ in range(10):                                  # mechones verticales
        x = int(rng.integers(0, 16)); y = int(rng.integers(0, 12)); ln = int(rng.integers(2, 5))
        d.line([(x, y), (x + int(rng.integers(-1, 2)), y + ln)], fill=(4, 3, 3, 255))
    return im

def horn_texture():
    im = Image.new("RGBA", (16, 16))
    px = im.load()
    for y in range(16):
        ring = 6 if y % 3 == 0 else 0
        for x in range(16):
            v = 26 + ring + int(rng.integers(0, 8)) + y // 3
            px[x, y] = (v + 4, v + 2, v, 255)
    return im

def nose_texture():
    im = Image.new("RGBA", (16, 16), (8, 8, 9, 255))
    d = ImageDraw.Draw(im)
    d.rectangle([3, 9, 6, 11], fill=(2, 2, 2, 255))      # las fosas
    d.rectangle([9, 9, 12, 11], fill=(2, 2, 2, 255))
    d.line([(4, 7), (11, 7)], fill=(26, 24, 26, 255))    # brillo húmedo
    return im

def claw_texture():
    im = fur_texture()
    d = ImageDraw.Draw(im)
    for x in (2, 6, 10, 13):
        d.polygon([(x, 0), (x + 2, 0), (x + 1, 5)], fill=(96, 92, 84, 255))
    return im

def icon_png(size=128):
    im = Image.new("RGBA", (size, size), (6, 6, 8, 255))
    d = ImageDraw.Draw(im)
    s = size / 64
    # dos ojos rojos muy pequeños, nada más
    d.rectangle([22 * s, 30 * s, 25 * s, 32 * s], fill=(150, 18, 18, 255))
    d.rectangle([38 * s, 30 * s, 41 * s, 32 * s], fill=(150, 18, 18, 255))
    return im

def glyph_blackout():
    return Image.new("RGBA", (64, 16), (0, 0, 0, 255))

def glyph_viewfinder():
    w, h = 96, 64
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    c = (235, 235, 235, 220)
    L = 12
    for (x, y, dx, dy) in ((1, 1, 1, 1), (w - 2, 1, -1, 1), (1, h - 2, 1, -1), (w - 2, h - 2, -1, -1)):
        d.line([(x, y), (x + dx * L, y)], fill=c)
        d.line([(x, y), (x, y + dy * L)], fill=c)
    d.line([(w // 2 - 4, h // 2), (w // 2 + 4, h // 2)], fill=c)
    d.line([(w // 2, h // 2 - 4), (w // 2, h // 2 + 4)], fill=c)
    d.rectangle([w - 14, 4, w - 10, 7], fill=(200, 30, 30, 230))    # el punto rojo de grabación
    return im

def glyph_phone():
    im = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.rectangle([2, 0, 5, 7], outline=(200, 200, 200, 255))
    d.point([(3, 6), (4, 6)], fill=(120, 200, 120, 255))
    return im

def glyph_message():
    im = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.rectangle([0, 1, 7, 6], outline=(200, 200, 200, 255))
    d.line([(0, 1), (3, 4), (4, 4), (7, 1)], fill=(200, 200, 200, 255))
    return im

# ----------------------------------------------------------------------------------------------
#  modelos de la Tibicena (cubo unidad 0..16: el plugin lo escala a cada pieza)
# ----------------------------------------------------------------------------------------------

def face_all(tex, uv=(0, 0, 16, 16)):
    return {f: {"texture": tex, "uv": list(uv)} for f in ("north", "south", "east", "west", "up", "down")}

def el(fr, to, faces):
    return {"from": fr, "to": to, "faces": faces}

def tufts(n, seed):
    r = np.random.default_rng(seed)
    out = []
    for _ in range(n):
        side = r.integers(0, 4)
        y = float(r.uniform(2, 13))
        a = float(r.uniform(2, 12))
        if side == 0: fr, to = [a, y, -0.6], [a + 2.5, y + 2, 0]
        elif side == 1: fr, to = [a, y, 16], [a + 2.5, y + 2, 16.6]
        elif side == 2: fr, to = [-0.6, y, a], [0, y + 2, a + 2.5]
        else: fr, to = [16, y, a], [16.6, y + 2, a + 2.5]
        out.append(el(fr, to, face_all("#fur", (0, 0, 4, 4))))
    return out

def model(textures, elements):
    return {"textures": textures, "elements": elements}

def models():
    fur = {"fur": "lastseen:item/tib_fur", "particle": "lastseen:item/tib_fur"}
    m = {}
    m["tib_torso"] = model(fur, [el([0, 0, 0], [16, 16, 16], face_all("#fur"))] + tufts(8, 1))
    m["tib_neck"] = model(fur, [el([0, 0, 0], [16, 16, 16], face_all("#fur"))] + tufts(3, 2))
    m["tib_head"] = model(fur, [el([0, 0, 0], [16, 16, 16], face_all("#fur")),
                                el([1, 13, 1], [15, 16.8, 15], face_all("#fur", (0, 0, 16, 4)))] + tufts(3, 3))   # el pelo de la nuca
    m["tib_leg"] = model(fur, [el([0, 0, 0], [16, 16, 16], face_all("#fur"))] + tufts(2, 4))
    arm_t = {"fur": "lastseen:item/tib_fur", "claw": "lastseen:item/tib_claw", "particle": "lastseen:item/tib_fur"}
    arm = face_all("#fur")
    arm["down"] = {"texture": "#claw", "uv": [0, 0, 16, 16]}
    m["tib_arm"] = model(arm_t, [el([0, 0, 0], [16, 16, 16], arm),
                                 el([1, -1.2, 9], [15, 0, 16], face_all("#claw", (0, 0, 16, 6)))])                 # las garras
    nose_t = {"skin": "lastseen:item/tib_fur", "nose": "lastseen:item/tib_nose", "particle": "lastseen:item/tib_nose"}
    sn = face_all("#skin")
    sn["south"] = {"texture": "#nose", "uv": [0, 0, 16, 16]}
    m["tib_snout"] = model(nose_t, [el([0, 0, 0], [16, 16, 16], sn)])
    horn_t = {"horn": "lastseen:item/tib_horn", "particle": "lastseen:item/tib_horn"}
    m["tib_horn"] = model(horn_t, [el([0, 0, 0], [16, 6, 16], face_all("#horn")),
                                   el([1.5, 6, 1.5], [14.5, 11, 14.5], face_all("#horn")),
                                   el([3, 11, 3], [13, 16, 13], face_all("#horn"))])
    m["tib_horn_tip"] = model(horn_t, [el([2, 0, 2], [14, 7, 14], face_all("#horn")),
                                       el([4, 7, 4], [12, 12, 12], face_all("#horn")),
                                       el([6, 12, 6], [10, 16, 10], face_all("#horn"))])
    m["tib_tail"] = model(fur, [el([0, 0, 0], [16, 16, 16], face_all("#fur")),
                                el([-1, -1, 12], [17, 17, 17.5], face_all("#fur", (0, 0, 8, 8)))])                 # el penacho
    return m

PARTS = ["tib_head", "tib_torso", "tib_arm", "tib_leg", "tib_neck", "tib_snout", "tib_horn", "tib_horn_tip", "tib_tail"]

def item_def(vanilla_model):
    cases = [{"when": "lastseen:" + p, "model": {"type": "minecraft:model", "model": "lastseen:item/" + p}} for p in PARTS]
    return {"model": {"type": "minecraft:select", "property": "minecraft:custom_model_data", "index": 0,
                      "cases": cases, "fallback": {"type": "minecraft:model", "model": vanilla_model}}}

# ----------------------------------------------------------------------------------------------

def main(out, zip_path, version):
    if os.path.isdir(out): shutil.rmtree(out)
    os.makedirs(out)
    A = os.path.join(out, "assets")
    j = lambda p, d: (os.makedirs(os.path.dirname(p), exist_ok=True), open(p, "w", encoding="utf-8").write(json.dumps(d, ensure_ascii=False, indent=1)))

    j(os.path.join(out, "pack.mcmeta"), {"pack": {
        "description": "§8LASTSEEN §7" + version + "\n§8sonidos de relleno (beta)",
        "pack_format": 97, "min_format": 97, "max_format": 120}})
    icon_png().save(os.path.join(out, "pack.png"))

    # sonidos
    sj = {}
    for ev, (file, gen, stream, sub) in SOUNDS.items():
        r = gen()
        path = os.path.join(A, "lastseen", "sounds", file + ".ogg")
        if isinstance(r, tuple): write_ogg(path, r[0], r[1], quality=2)
        else: write_ogg(path, r)
        entry = {"name": "lastseen:" + file}
        if stream: entry["stream"] = True
        sj[ev] = {"sounds": [entry]}
        if sub: sj[ev]["subtitle"] = "lastseen.subtitle." + ev
    j(os.path.join(A, "lastseen", "sounds.json"), sj)
    j(os.path.join(A, "lastseen", "lang", "es_es.json"), {"lastseen.subtitle." + k: v[3] for k, v in SOUNDS.items() if v[3]})
    j(os.path.join(A, "lastseen", "lang", "en_us.json"), {"lastseen.subtitle." + k: v[3] for k, v in SOUNDS.items() if v[3]})

    # texturas y modelos
    tex = os.path.join(A, "lastseen", "textures", "item")
    os.makedirs(tex, exist_ok=True)
    fur_texture().save(os.path.join(tex, "tib_fur.png"))
    horn_texture().save(os.path.join(tex, "tib_horn.png"))
    nose_texture().save(os.path.join(tex, "tib_nose.png"))
    claw_texture().save(os.path.join(tex, "tib_claw.png"))
    for name, m in models().items():
        j(os.path.join(A, "lastseen", "models", "item", name + ".json"), m)
    for item, vanilla in (("black_wool", "minecraft:block/black_wool"), ("black_concrete", "minecraft:block/black_concrete"),
                          ("blackstone", "minecraft:block/blackstone")):
        j(os.path.join(A, "minecraft", "items", item + ".json"), item_def(vanilla))

    # fuente: apagón, visor, móvil, mensaje
    ft = os.path.join(A, "lastseen", "textures", "font")
    os.makedirs(ft, exist_ok=True)
    glyph_blackout().save(os.path.join(ft, "blackout.png"))
    glyph_viewfinder().save(os.path.join(ft, "viewfinder.png"))
    glyph_phone().save(os.path.join(ft, "phone.png"))
    glyph_message().save(os.path.join(ft, "message.png"))
    j(os.path.join(A, "lastseen", "font", "ui.json"), {"providers": [
        {"type": "bitmap", "file": "lastseen:font/blackout.png", "height": 256, "ascent": 128, "chars": [""]},
        {"type": "bitmap", "file": "lastseen:font/viewfinder.png", "height": 56, "ascent": 28, "chars": [""]},
        {"type": "bitmap", "file": "lastseen:font/phone.png", "height": 8, "ascent": 7, "chars": [""]},
        {"type": "bitmap", "file": "lastseen:font/message.png", "height": 8, "ascent": 7, "chars": [""]},
    ]})

    with open(os.path.join(out, "LEEME.txt"), "w", encoding="utf-8") as f:
        f.write("LASTSEEN " + version + " — resource pack\n\n"
                "Los sonidos son de RELLENO. Para poner los tuyos, cambia cada .ogg de assets/lastseen/sounds/\n"
                "por el tuyo con el MISMO nombre (Ogg Vorbis; mono salvo la música). Si cambias el zip,\n"
                "cambia también resource-pack.sha1 en config.yml (o déjalo vacío).\n\n"
                + "\n".join("  %-20s -> sounds/%s.ogg" % (k, v[0]) for k, v in SOUNDS.items()) + "\n")

    # zip determinista (mismo contenido = mismo sha1)
    if os.path.exists(zip_path): os.unlink(zip_path)
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as z:
        for root, _, files in sorted(os.walk(out)):
            for fn in sorted(files):
                full = os.path.join(root, fn)
                arc = os.path.relpath(full, out).replace(os.sep, "/")
                zi = zipfile.ZipInfo(arc, date_time=(2016, 11, 19, 20, 7, 0))
                zi.compress_type = zipfile.ZIP_STORED if fn.endswith(".ogg") else zipfile.ZIP_DEFLATED
                with open(full, "rb") as fh: z.writestr(zi, fh.read())
    sha1 = hashlib.sha1(open(zip_path, "rb").read()).hexdigest()
    print(sha1)

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else "1.5.0-beta")
