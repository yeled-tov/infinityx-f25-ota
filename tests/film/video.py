#!/usr/bin/env python3
"""Makes the video about the phone from the pictures of film.py: a phone with keys, its screen, fingers, captions, music.
usage: video.py FILM_DIR FONT OUT.mp4           the whole video (needs ffmpeg)
       video.py FILM_DIR FONT OUT.png T [T...]  the frames at these seconds side by side, to look at them"""
import functools
import glob
import json
import multiprocessing
import os
import subprocess
import sys
import wave

import cv2
import numpy as np
from bidi.algorithm import get_display
from PIL import Image, ImageDraw, ImageFont

FILM, FONT, OUT = sys.argv[1:4]
W, H, FPS = 1080, 1920, 30
SW, SH = 960, 1440                                       # the screen on the drawn phone
BW, BH, SX, SY = 1100, 2500, 70, 96                      # its body, and where the screen is on it
K = SW / 1280.0                                          # pictures are 1280 wide


def font(size, bold=True):
    f = ImageFont.truetype(FONT, size, layout_engine=ImageFont.Layout.BASIC)
    try:
        f.set_variation_by_axes([800 if bold else 400])
    except OSError:
        pass
    return f


def ease(x):
    x = min(1.0, max(0.0, x))
    return x * x * (3 - 2 * x)


def rgb(h):
    return np.array([int(h[i:i + 2], 16) for i in (1, 3, 5)], np.float32)


# ---------------------------------------------------------------- pictures of the screen

@functools.lru_cache(None)
def pic(name):
    for d in (FILM, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'pictures')):
        p = os.path.join(d, name + '.png')
        if os.path.exists(p):
            im = Image.open(p).convert('RGB')
            if im.width == 1280:                         # the emulator's network signs, "3G" and "no internet", are not the phone's
                a = np.asarray(im).copy()
                k = np.linspace(0, 1, 146)[None, :, None]
                a[6:70, 158:304] = (a[6:70, 157:158] * (1 - k) + a[6:70, 304:305] * k).astype(np.uint8)
                im = Image.fromarray(a)
            return np.asarray(im.resize((SW, im.height * SW // im.width), Image.LANCZOS))
    raise FileNotFoundError(name)


@functools.lru_cache(None)
def where(name, text):
    for x in json.load(open(os.path.join(FILM, name + '.json'), encoding='utf-8')):
        if x['text'] == text:
            return [v * K for v in x['box']]
    raise KeyError((name, text))


def around(name, text):
    """the card that holds this text"""
    b = where(name, text)
    boxes = [[v * K for v in x['box']] for x in json.load(open(os.path.join(FILM, name + '.json'), encoding='utf-8'))]
    return min((x for x in boxes if x[0] <= b[0] and x[1] <= b[1] and x[2] >= b[2] and x[3] >= b[3] and x[2] - x[0] > SW * 0.85),
               key=lambda x: (x[2] - x[0]) * (x[3] - x[1]))


def mix(a, b, k):
    return a if k <= 0 else b if k >= 1 else cv2.addWeighted(a, 1 - k, b, k, 0)


def show(*steps, fade=0.22):
    """(second, picture), ... one after the other"""
    def f(u):
        now = pic(steps[0][1])[:SH]
        for t, name in steps[1:]:
            if u >= t:
                now = mix(now, pic(name)[:SH], (u - t) / fade if fade else 1)
        return now
    return f


def long_page(states, moves, top=66):
    """a page longer than the screen: states = (second, picture), moves = (from second, to second, from y, to y)"""
    def f(u):
        page = pic(states[0][1])
        for t, name in states[1:]:
            if u >= t:
                page = mix(page, pic(name), (u - t) / 0.18)
        y = moves[0][2]
        for a, b, y0, y1 in moves:
            if u >= a:
                y = y0 + (y1 - y0) * ease((u - a) / (b - a))
        y = int(max(0, min(y, page.shape[0] - SH)))
        out = page[y:y + SH].copy()
        out[:top] = page[:top]                           # the line with the clock stays
        return out
    return f


# ---------------------------------------------------------------- the phone

def key_boxes():
    boxes, y = {}, SY + SH + 60
    for i, k in enumerate(('call', 'ok', 'end')):
        x = 70 + i * 330
        boxes[k] = (x, y, x + 300, y + 130)
    for r, row in enumerate(('123', '456', '789', '*0#')):
        for i, k in enumerate(row):
            x = 70 + i * 330
            boxes[k] = (x, y + 165 + r * 165, x + 300, y + 165 + r * 165 + 138)
    return boxes


KEYS = key_boxes()
LETTERS = {'2': 'ABC', '3': 'DEF', '4': 'GHI', '5': 'JKL', '6': 'MNO', '7': 'PQRS', '8': 'TUV', '9': 'WXYZ', '0': '+'}


@functools.lru_cache(None)
def body():
    im = Image.new('RGBA', (BW, BH), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.rounded_rectangle((0, 0, BW - 1, BH - 1), 120, fill=(58, 64, 76, 255))
    d.rounded_rectangle((7, 7, BW - 8, BH - 8), 114, fill=(17, 20, 27, 255))
    d.rounded_rectangle((BW / 2 - 90, 40, BW / 2 + 90, 54), 7, fill=(44, 50, 62, 255))
    for k, b in KEYS.items():
        d.rounded_rectangle(b, 44, fill=(34, 39, 50, 255), outline=(52, 59, 74, 255), width=3)
        cx, cy = (b[0] + b[2]) / 2, (b[1] + b[3]) / 2
        if k == 'call' or k == 'end':
            c = (52, 199, 89, 255) if k == 'call' else (255, 69, 58, 255)
            d.rounded_rectangle((cx - 44, cy - 11, cx + 44, cy + 11), 11, fill=c)
            for s in (-1, 1):
                d.rounded_rectangle((cx + s * 34 - 15, cy - 14, cx + s * 34 + 15, cy + 24 if k == 'end' else cy + 14), 8, fill=c)
        elif k == 'ok':
            d.ellipse((cx - 34, cy - 34, cx + 34, cy + 34), outline=(150, 160, 180, 255), width=6)
        else:
            l = LETTERS.get(k)
            d.text((cx - (32 if l else 0), cy + (14 if k == '*' else 0)), k, font=font(78), fill=(236, 240, 248, 255), anchor='mm')
            if l:
                d.text((cx + 46, cy + 4), l, font=font(32, False), fill=(140, 150, 172, 255), anchor='mm')
    a = np.asarray(im).copy()
    return a[..., :3], a[..., 3]


@functools.lru_cache(None)
def screen_mask():
    m = Image.new('L', (SW, SH), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, SW - 1, SH - 1), 38, fill=255)
    return (np.asarray(m).astype(np.float32) / 255)[..., None]


def finger(img, x, y, k):
    """a touch at k = 0..1 of its time"""
    over = img.copy()
    r = int(30 + 46 * ease(k))
    cv2.circle(over, (int(x), int(y)), r, (66, 133, 244), -1, cv2.LINE_AA)
    a = 0.45 * (1 - ease(max(0, (k - 0.35) / 0.65)))
    out = cv2.addWeighted(over, a, img, 1 - a, 0)
    if k < 0.6:
        ring = out.copy()
        cv2.circle(ring, (int(x), int(y)), 30, (255, 255, 255), 5, cv2.LINE_AA)
        out = cv2.addWeighted(ring, 0.9, out, 0.1, 0)
    return out


# ---------------------------------------------------------------- captions

def fit(d, s, size, width, bold=True):
    while True:
        f = font(size, bold)
        if d.textlength(s, font=f) <= width or size < 24:
            return f
        size -= 2


@functools.lru_cache(None)
def caption(title, sub, accent):
    im = Image.new('RGBA', (W, 330), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    t = get_display(title)
    f = fit(d, t, 88, W - 110)
    d.text((W / 2, 95), t, font=f, fill=(255, 255, 255, 255), anchor='mm')
    n = d.textlength(t, font=f)
    c = tuple(int(v) for v in rgb(accent)) + (255,)
    d.rounded_rectangle((W / 2 - min(90, n / 2), 162, W / 2 + min(90, n / 2), 172), 5, fill=c)
    for i, line in enumerate(sub.split('\n')):
        s = get_display(line)
        d.text((W / 2, 222 + i * 58), s, font=fit(d, s, 46, W - 110, False), fill=(204, 214, 232, 255), anchor='mm')
    a = np.asarray(im).astype(np.float32)
    return a[..., :3], a[..., 3:] / 255


@functools.lru_cache(None)
def ending():
    im = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.text((W / 2, 360), 'F25', font=font(260), fill=(255, 255, 255, 255), anchor='mm')
    s = get_display('טלפון אחד. חמש גרסאות.')
    d.text((W / 2, 560), s, font=fit(d, s, 76, W - 120), fill=(204, 214, 232, 255), anchor='mm')
    for i, (name, c) in enumerate((('טלפון רגיל', '#1E8E3E'), ('מסונן עם פילטרפון', '#00838F'), ('מותאם אישית', '#1A73E8'),
                                   ('כשר עם נגן ומצלמה', '#E37400'), ('כשר לגמרי', '#5F6368'))):
        y = 690 + i * 152
        d.rounded_rectangle((130, y, W - 130, y + 124), 62, fill=tuple(int(v) for v in rgb(c)) + (255,))
        d.text((W / 2, y + 62), get_display(name), font=font(58), fill=(255, 255, 255, 255), anchor='mm')
    s = get_display('לפרטים ולהזמנות – דברו איתנו')
    d.text((W / 2, 1570), s, font=fit(d, s, 64, W - 120), fill=(255, 255, 255, 255), anchor='mm')
    d.text((W / 2, 1840), get_display('המסכים צולמו מתוך המערכת. גוף הטלפון מצויר להמחשה.'), font=font(30, False), fill=(130, 142, 166, 255), anchor='mm')
    a = np.asarray(im).astype(np.float32)
    return a[..., :3], a[..., 3:] / 255


# ---------------------------------------------------------------- what happens, one after the other

NEAR, FAR = (0.86, 372), (0.585, 398)                    # how big the phone is, and where its top is
GREEN, TEAL, BLUE, ORANGE, GREY, GOLD, VIOLET = '#34C759', '#26C6DA', '#4C8DFF', '#FF9F0A', '#AAB4C8', '#FFD166', '#B388FF'
CODE = '*#*#246810#*#'


def middle(b):
    return (b[0] + b[2]) / 2, (b[1] + b[3]) / 2


def parts():
    steps = [os.path.basename(p)[:-4] for p in sorted(glob.glob(os.path.join(FILM, 'steps-*.png')))]
    cards = [around('choose', t) for t in ('טלפון רגיל', 'מסונן עם פילטרפון', 'מותאם אישית', 'כשר עם נגן ומצלמה', 'כשר לגמרי')]
    yes = middle(where('filter-sure', 'כן, להגדיר'))
    picks = ('בלי נקודה חמה', 'בלי חנות Google Play', 'בלי דפדפן', 'בלי YouTube', 'בלי מיקום')        # as in film.py
    y = [middle(where('custom-long-0', t))[1] for t in picks]
    custom = [(0, 'custom-long-0')]
    moves, touches, at, scroll = [(0, 0.1, 0, 0)], [], 1.0, 0.0
    for i in range(len(picks)):
        want = max(0.0, y[i] - 760)
        moves.append((at, at + 0.75, scroll, want))
        scroll = want
        touches.append((at + 0.95, 118, y[i] - want))
        custom.append((at + 1.02, 'custom-long-%d' % (i + 1)))
        at += 1.35
    p = []
    add = lambda dur, title, sub, accent, cam, screen, **k: p.append(dict(dur=dur, title=title, sub=sub, accent=accent, cam=cam, screen=screen, **k))
    add(4.6, 'F25', 'טלפון קטן עם מקשים.\nאנדרואיד 17 מלא, בעברית.', BLUE, FAR, show((0, 'home-ZmanimActivity')), rise=True)
    add(6.6, 'בחירה אחת בהדלקה הראשונה', 'איזה טלפון זה יהיה? החנות בוחרת,\nוהטלפון מסתדר לבד.', GOLD, NEAR, show((0, 'choose')), cards=cards)
    add(4.2, 'טלפון רגיל', 'הכול פתוח, עם Google Play', GREEN, NEAR, show((0, 'choose'), (0.75, 'open-result')), taps=[(0.45,) + middle(cards[0])])
    n = max(1, len(steps) - 1)
    add(9.4, 'מסונן עם פילטרפון', 'הסינון יורד ומותקן לבד, כמנהל המכשיר', TEAL, NEAR,
        show((0, 'choose'), (0.8, 'filter-sure'), *[(2.6 + 3.7 * i / n, s) for i, s in enumerate(steps[:-1])], (6.6, 'filter-result')),
        taps=[(0.5,) + middle(cards[1]), (2.2,) + yes])
    add(8.6, 'מותאם אישית', '25 חסימות. מדליקים רק מה שרוצים.', BLUE, NEAR, long_page(custom, moves), taps=touches)
    add(4.0, 'כשר עם נגן ומצלמה', 'שיחות, הודעות, תמונות ומוזיקה. בלי אינטרנט.', ORANGE, NEAR, show((0, 'choose'), (0.75, 'media-result')),
        taps=[(0.45,) + middle(cards[3])])
    add(5.4, 'נגן מובנה', 'שירים ושיעורים, תיקיות ומהירות.\nבשיעור ארוך הוא זוכר איפה עצרתם.', ORANGE, NEAR,
        show((0, 'player-list'), (1.7, 'player-plays'), (3.7, 'player-folders')), taps=[(1.4,) + middle(where('player-list', 'הדף היומי'))])
    add(4.2, 'כשר לגמרי', 'שיחות, אנשי קשר, שעון ומחשבון. וזהו.', GREY, NEAR, show((0, 'choose'), (0.75, 'kosher-result')), taps=[(0.45,) + middle(cards[4])])
    press = [(1.0 + 0.24 * i, c) for i, c in enumerate(CODE)]
    end = press[-1][0] + 0.5
    add(end + 2.4, 'משנים רק עם קוד', 'מחייגים קוד סודי, והתפריט נפתח שוב.\nבלי הקוד – שום דבר לא משתנה.', GOLD, FAR,
        show((0, 'dial-0'), *[(t + 0.08, 'dial-%d' % (i + 1)) for i, (t, c) in enumerate(press)], (end, 'choose'), fade=0.1), keys=press)
    add(6.8, 'בנוי לבית יהודי', 'תאריך עברי, כל זמני היום,\nושקט אוטומטי בשבת, בכולל ובלילה.', VIOLET, NEAR, show((0, 'home-ZmanimActivity'), (2.0, 'zmanim'), (4.3, 'modes')))
    add(6.4, 'גם הדברים הקטנים', 'היפוך להשתקה, הקלטת שיחות,\nשיחות ברורות ושמירה על הסוללה.', GREEN, NEAR, show((0, 'quiet'), (2.1, 'speaker'), (4.2, 'battery')))
    add(5.6, 'תרגום מסך בלי אינטרנט', 'לחיצה ארוכה, וכל המסך בעברית', TEAL, NEAR, show((0, 'translate-before'), (2.2, 'translate-after'), fade=0.5))
    add(4.4, 'עדכונים ישר לטלפון', 'מערכת שממשיכה להשתפר, בלי מחשב', BLUE, NEAR, show((0, 'updates')))
    add(6.0, '', '', BLUE, (0.585, 2100), show((0, 'updates')), ending=True)
    t = 0
    for s in p:
        s['at'] = t
        t += s['dur']
    return p, t


PARTS, LENGTH = parts()


@functools.lru_cache(None)
def ground(accent):
    y, x = np.mgrid[0:H, 0:W].astype(np.float32)
    v = (y / H)[..., None]
    base = rgb('#0A1020') * (1 - v) + rgb('#141E36') * v
    glow = np.exp(-(((x - W / 2) / 620) ** 2 + ((y - 1000) / 760) ** 2))[..., None]
    return base + (rgb(accent) - base) * glow * 0.30


def over(frame, layer, dx, dy, k):
    """a caption with its alpha, moved and faded"""
    c, a = layer
    h = min(c.shape[0], H - dy)
    f = frame[dy:dy + h]
    frame[dy:dy + h] = f + (c[:h] - f) * a[:h] * k


def frame(t):
    i = max(j for j, s in enumerate(PARTS) if t >= s['at'])
    s, before = PARTS[i], PARTS[max(0, i - 1)]
    u = t - s['at']
    k = ease(u / 0.6)
    img = ground(before['accent']) * (1 - k) + ground(s['accent']) * k if u < 0.6 else ground(s['accent']).copy()
    # the screen
    scr = s['screen'](u)
    if u < 0.3 and i:
        scr = mix(before['screen'](before['dur']), scr, u / 0.3)
    scr = scr.copy()
    for tap in s.get('taps', ()):
        if 0 <= u - tap[0] < 0.5:
            scr = finger(scr, tap[1], tap[2], (u - tap[0]) / 0.5)
    if 'cards' in s and u > 1.3:
        j = min(4, int((u - 1.3) / 0.9))
        b = s['cards'][j]
        x0, y0, x1, y1 = (int(v) for v in b)
        m = Image.new('L', (SW, SH), 0)
        ImageDraw.Draw(m).rounded_rectangle((x0, y0, x1, y1), 50, fill=255)
        m = (np.asarray(m).astype(np.float32) / 255)[..., None]
        scr = mix(scr, (scr * (0.42 + 0.58 * m)).astype(np.uint8), ease((u - 1.3) / 0.3) * (1 - ease((u - s['dur'] + 0.4) / 0.35)))
    rgb_, a = body()
    phone = rgb_.copy()
    m = screen_mask()
    spot = phone[SY:SY + SH, SX:SX + SW]
    phone[SY:SY + SH, SX:SX + SW] = (spot * (1 - m) + scr[:SH] * m).astype(np.uint8)
    for kt, c in s.get('keys', ()):
        q = u - kt
        if 0 <= q < 0.32:
            b = [int(v) for v in KEYS[c]]
            m = Image.new('L', (b[2] - b[0], b[3] - b[1]), 0)
            ImageDraw.Draw(m).rounded_rectangle((3, 3, m.width - 4, m.height - 4), 41, fill=255)
            lit = phone[b[1]:b[3], b[0]:b[2]].astype(np.float32)
            glow = rgb(s['accent']) * (0.75 * (1 - q / 0.32)) * (np.asarray(m).astype(np.float32) / 255)[..., None]
            phone[b[1]:b[3], b[0]:b[2]] = np.clip(lit + glow, 0, 255).astype(np.uint8)
    # where it is
    (s0, y0), (s1, y1) = before['cam'], s['cam']
    e = ease(u / 0.8)
    z, top = s0 + (s1 - s0) * e, y0 + (y1 - y0) * e
    if s.get('rise'):
        top += (1 - ease(u / 1.1)) * 1500
    z *= 1 + 0.012 * np.sin(t * 0.8)
    M = np.float32([[z, 0, W / 2 - BW * z / 2], [0, z, top]])
    p = cv2.warpAffine(phone, M, (W, H), flags=cv2.INTER_LINEAR).astype(np.float32)
    al = cv2.warpAffine(a, M, (W, H), flags=cv2.INTER_LINEAR).astype(np.float32)[..., None] / 255
    img += (p - img) * al
    # words
    if s.get('ending'):
        over(img, ending(), 0, 0, ease((u - 0.4) / 0.7))
    else:
        show_ = ease((u - 0.15) / 0.45) * (1 - ease((u - s['dur'] + 0.28) / 0.28))
        over(img, caption(s['title'], s['sub'], s['accent']), 0, 40 + int(28 * (1 - ease((u - 0.15) / 0.5))), show_)
    if t > LENGTH - 0.8:
        img *= max(0.0, (LENGTH - t) / 0.8)
    return np.clip(img, 0, 255).astype(np.uint8)


# ---------------------------------------------------------------- music: ours, made of sines

def music(path):
    R = 44100
    n = int(LENGTH * R)
    out = np.zeros((n, 2), np.float32)
    beat = 60 / 92.0
    chords = [(48, 55, 64, 67, 71), (45, 52, 60, 64, 67), (41, 48, 57, 60, 64), (43, 50, 59, 62, 67)]     # C, Am, F, G
    hz = lambda m: 440 * 2 ** ((m - 69) / 12)

    def put(at, sound, left, right):
        a = int(at * R)
        if a >= n:
            return
        s = sound[:n - a]
        out[a:a + len(s), 0] += s * left
        out[a:a + len(s), 1] += s * right

    def note(m, length, attack, decay, shape):
        t = np.arange(int(length * R)) / R
        env = np.minimum(1, t / attack) * np.exp(-t * decay) * np.minimum(1, (length - t) / 0.05)
        return sum(g * np.sin(2 * np.pi * hz(m) * h * t) for h, g in shape) * env

    bar = 0
    while bar * 4 * beat < LENGTH:
        c, at = chords[bar % 4], bar * 4 * beat
        for m in c[1:]:
            put(at, note(m, 4 * beat + 0.4, 0.5, 0.25, ((1, 1), (2, .25), (3.003, .08))), 0.035, 0.035)
        put(at, note(c[0] - 12, 4 * beat, 0.02, 0.8, ((1, 1), (2, .4))), 0.10, 0.10)
        if bar >= 1:
            for j, x in enumerate((1, 3, 2, 4, 3, 2, 4, 3)):
                side = 0.6 + 0.4 * np.sin(j + bar)
                put(at + j * beat / 2, note(c[x] + 12, 0.9, 0.004, 6, ((1, 1), (2, .5), (4, .12))), 0.055 * side, 0.055 * (1.4 - side))
        if bar >= 2:
            for j in range(4):
                t = np.arange(int(0.22 * R)) / R
                put(at + j * beat, np.sin(2 * np.pi * (45 * t + 6 * (1 - np.exp(-t * 32)))) * np.exp(-t * 17), 0.16, 0.16)
                r = np.random.default_rng(j).normal(0, 1, int(0.05 * R)) * np.exp(-np.arange(int(0.05 * R)) / R * 90)
                put(at + (j + .5) * beat, np.diff(r, prepend=0), 0.018, 0.018)
        bar += 1
    tick = np.sin(2 * np.pi * 1300 * np.arange(1800) / R) * np.exp(-np.arange(1800) / R * 170)
    for s in PARTS:
        for x in s.get('taps', ()):
            put(s['at'] + x[0], tick, 0.10, 0.10)
        for kt, _ in s.get('keys', ()):
            put(s['at'] + kt, tick, 0.10, 0.10)
    t = np.arange(n) / R
    out *= (np.minimum(1, t / 1.5) * np.minimum(1, (LENGTH - t) / 2.5))[:, None]
    out = np.tanh(out * 1.1) * 0.8
    w = wave.open(path, 'wb')
    w.setnchannels(2); w.setsampwidth(2); w.setframerate(R)
    w.writeframes((out * 32767).astype('<i2').tobytes()); w.close()


def piece(a):
    n, first, last = a
    name = '%s.%02d.mkv' % (OUT, n)
    p = subprocess.Popen(['ffmpeg', '-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', '%dx%d' % (W, H), '-r', str(FPS), '-i', '-',
                          '-c:v', 'libx264', '-preset', 'medium', '-crf', '18', '-pix_fmt', 'yuv420p', name], stdin=subprocess.PIPE)
    for f in range(first, last):
        p.stdin.write(frame(f / FPS).tobytes())
    p.stdin.close()
    assert p.wait() == 0
    return name


if __name__ == '__main__':
    print('%.1f seconds, %d parts' % (LENGTH, len(PARTS)))
    if OUT.endswith('.png'):
        ims = [Image.fromarray(frame(float(t))).resize((540, 960), Image.LANCZOS) for t in sys.argv[4:]]
        sheet = Image.new('RGB', (len(ims) * 550, 960), (255, 0, 255))
        for i, im in enumerate(ims):
            sheet.paste(im, (i * 550, 0))
        sheet.save(OUT)
        sys.exit()
    total, step = int(LENGTH * FPS), 90
    with multiprocessing.Pool() as pool:
        names = pool.map(piece, [(n, a, min(total, a + step)) for n, a in enumerate(range(0, total, step))], 1)
    music(OUT + '.wav')
    open(OUT + '.txt', 'w').write(''.join("file '%s'\n" % os.path.abspath(n) for n in names))
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'concat', '-safe', '0', '-i', OUT + '.txt', '-i', OUT + '.wav', '-map', '0:v', '-map', '1:a', '-c:v', 'libx264',
                    '-preset', 'slow', '-crf', '21', '-c:a', 'aac', '-b:a', '160k', '-movflags', '+faststart', '-shortest', OUT], check=True)
    for n in names + [OUT + '.txt', OUT + '.wav']:
        os.remove(n)
