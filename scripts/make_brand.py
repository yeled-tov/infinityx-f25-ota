#!/usr/bin/env python3
"""The mark of FilterPhone in this system: the picture while the phone starts, and the one in the settings.

The shape is that of the app's own icon (the shield with FP), drawn here from its lines, so that it is sharp in every size.
Run by hand when the mark changes; what it makes is in the repository:
  f25/system/media/bootanimation.zip      the picture of the start
  f25/brand/mark.png                      the shield alone: the version page of the settings (scripts/settings_brand.py)
  f25/brand/ic_mark.xml                   the shield in one colour, for the list of the settings (scripts/fix_overlays.py)

Why the picture of the start is so small: the one of Infinity-X has 450 pictures of 1080x1080, 60 in a second, for a screen of
480x640. All pictures of a part that repeats stay in the memory: 120 of them are more than half a gigabyte, while the phone is
starting; and its last part is always shown to the end, and Android waits for that before it shows its screen. Here a few pictures
move slowly, and nothing has to be shown to the end.

usage: make_brand.py FONT.ttf
"""
import io
import os
import re
import sys
import zipfile

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SHIELD = ('M512 170 C590 214 676 236 774 240 Q806 241 806 274 L806 500 C806 672 686 796 512 862 C338 796 218 672 218 500 '
          'L218 274 Q218 241 250 240 C348 236 434 214 512 170 Z')


def outline(d, n=60):
    t = re.findall(r'[MCQLZ]|-?[\d.]+', d)
    pts, i, cmd = [], 0, ''
    num = lambda k: [float(x) for x in t[i:i + k]]
    while i < len(t):
        if t[i].isalpha():
            cmd = t[i]
            i += 1
            if cmd == 'Z':
                break
        k = {'M': 2, 'L': 2, 'Q': 4, 'C': 6}[cmd]
        v = np.array(num(k)).reshape(-1, 2)
        i += k
        if cmd in 'ML':
            pts.append(v[0])
            continue
        p = np.vstack([pts[-1], v])
        for s in np.linspace(0, 1, n)[1:]:
            q = p
            while len(q) > 1:
                q = q[:-1] * (1 - s) + q[1:] * s
            pts.append(q[0])
    return np.array(pts)


def down(top, bottom, h):
    a, b = (np.array([int(c[i:i + 2], 16) for i in (1, 3, 5)], float) for c in (top, bottom))
    return a + (b - a) * np.linspace(0, 1, h)[:, None]


def mark(size, over=4):
    """the shield, SIZE pixels high, with nothing around it"""
    k = size * over / 640.0                               # the golden line reaches from 206 to 822 or so
    c = np.array([512, 516.0])
    n = size * over
    at = lambda p, scale: (((p - c) * scale) * k + n / 2)
    im = Image.new('RGBA', (n, n))
    p = outline(SHIELD)

    def lay(mask, top, bottom, box):
        y0, y1 = max(0, int(box[0])), min(n, int(box[1]))
        col = np.zeros((n, n, 4), np.uint8)
        col[y0:y1, :, :3] = down(top, bottom, y1 - y0)[:, None]
        col[:y0, :, :3], col[y1:, :, :3] = col[y0, 0, :3], col[y1 - 1, 0, :3]       # a line is wider than the path it follows
        col[..., 3] = mask
        im.alpha_composite(Image.fromarray(col))

    fix = lambda q: [np.round(q * 16).astype(np.int32)]
    m = np.zeros((n, n), np.uint8)
    q = at(p, .86)
    cv2.polylines(m, fix(q), True, 255, max(1, int(round(26 * .86 * k))), cv2.LINE_AA, 4)
    lay(m, '#FFD84D', '#F2A900', (q[:, 1].min(), q[:, 1].max()))
    m = np.zeros((n, n), np.uint8)
    q = at(p, .78)
    cv2.fillPoly(m, fix(q), 255, cv2.LINE_AA, 4)
    lay(m, '#FFFFFF', '#E4F1FB', (q[:, 1].min(), q[:, 1].max()))
    # F and P: translate(512 494) scale(.9) translate(-512 -480)
    letters = Image.new('L', (n, n))
    d = ImageDraw.Draw(letters)
    xy = lambda x, y: tuple((np.array([(x - 512) * .9 + 512, (y - 480) * .9 + 494]) - c) * k + n / 2)
    box = lambda x, y, w, h: xy(x, y) + xy(x + w, y + h)
    r = 18 * .9 * k
    for b in ((334, 330, 70, 300), (334, 330, 150, 66), (334, 450, 128, 60), (514, 330, 70, 300)):
        d.rounded_rectangle(box(*b), r, fill=255)
    d.rectangle(box(514 + 18, 330, 86 - 18, 178), fill=255)
    d.pieslice(box(511, 330, 178, 178), -90, 90, fill=255)
    d.rectangle(box(582, 392, 16, 54), fill=0)
    d.pieslice(box(571, 392, 54, 54), -90, 90, fill=0)
    lay(np.array(letters), '#1688D6', '#0A4C86', (xy(0, 330)[1], xy(0, 630)[1]))
    return im.resize((size, size), Image.LANCZOS)


# the letters as lines, for the mark in one colour: F, P, and the hole in the P
LETTERS = ('M334 330 L484 330 L484 396 L404 396 L404 450 L462 450 L462 510 L404 510 L404 630 L334 630 Z',
           'M514 330 L600 330 A89 89 0 0 1 600 508 L584 508 L584 630 L514 630 Z',
           'M584 392 L598 392 A27 27 0 0 1 598 446 L584 446 Z')


def vector(big=1.12, high=22.0):
    """an Android vector of 24x24: the shield in white, and the letters are holes in it"""
    k = high / 692
    move = lambda s, x, y: ((x - 512) * s * k + 12, (y - (480 if s != 1 else 516)) * s * k + (11.2 if s != 1 else 12))

    def line(d, s):
        t, out, i, cmd = re.findall(r'[MCQLAZ]|-?[\d.]+', d), [], 0, ''
        num = lambda v: ('%.2f' % v).rstrip('0').rstrip('.')
        while i < len(t):
            if t[i].isalpha():
                cmd = t[i]
                i += 1
                out.append(cmd)
                continue
            if cmd == 'A':
                out += [num(float(t[i]) * s * k), num(float(t[i + 1]) * s * k)] + t[i + 2:i + 5]
                i += 5
            out += [num(v) for v in move(s, float(t[i]), float(t[i + 1]))]
            i += 2
        return ' '.join(out)
    path = ' '.join([line(SHIELD, 1)] + [line(d, big) for d in LETTERS])
    return ('<?xml version="1.0" encoding="utf-8"?>\n<!-- made by scripts/make_brand.py -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp"\n'
            '    android:viewportWidth="24" android:viewportHeight="24">\n'
            '    <path android:fillColor="#ffffffff" android:fillType="evenOdd"\n        android:pathData="%s" />\n</vector>\n' % path)


def word(text, font, px, colour):
    f = ImageFont.truetype(font, px * 4)
    l, t, r, b = f.getbbox(text)
    i = Image.new('RGBA', (r - l + 8, b - t + 8))
    ImageDraw.Draw(i).text((4 - l, 4 - t), text, font=f, fill=colour)
    return i.resize((i.width // 4, i.height // 4), Image.LANCZOS)


def start(font):
    w, h, fps = 400, 440, 12
    shield, name = mark(300), word('FilterPhone', font, 42, (255, 255, 255, 255))
    y, x = np.mgrid[0:h, 0:w]
    away = np.sqrt(((x - w / 2) / 190.0) ** 2 + ((y - 160) / 190.0) ** 2)
    light = np.clip(1 - away, 0, 1) ** 2

    def picture(glow, seen):
        a = np.zeros((h, w, 3), float)
        a[:] = light[..., None] * np.array([26, 155, 232]) * glow
        i = Image.fromarray(a.astype(np.uint8)).convert('RGBA')
        i.alpha_composite(shield, ((w - 300) // 2, 10))
        i.alpha_composite(name, ((w - name.width) // 2, 350))
        i = i.convert('RGB')
        return i if seen >= 1 else Image.blend(Image.new('RGB', (w, h)), i, seen)

    parts = [('part0', [picture(.25, (k + 1) / 6.0) for k in range(6)]),
             ('part1', [picture(.25 + .30 * (1 - np.cos(2 * np.pi * k / 24)), 1) for k in range(24)])]
    out = os.path.join(HERE, 'f25', 'system', 'media', 'bootanimation.zip')
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_STORED) as z:            # Android reads it only when nothing in it is packed
        def put(name, data):
            z.writestr(zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)), data)
        # "p": it ends as soon as the phone is up; the second part repeats until then
        put('desc.txt', '%d %d %d\np 1 0 part0\np 0 0 part1\n' % (w, h, fps))
        for d, pics in parts:
            for k, i in enumerate(pics):
                b = io.BytesIO()
                i.quantize(192, Image.MEDIANCUT, dither=Image.NONE).convert('RGB').save(b, 'PNG', optimize=True)
                put('%s/%03d.png' % (d, k), b.getvalue())
    print(out, os.path.getsize(out))


def main():
    font = sys.argv[1]
    brand = os.path.join(HERE, 'f25', 'brand')
    os.makedirs(brand, exist_ok=True)
    mark(512).save(os.path.join(brand, 'mark.png'), optimize=True)
    with open(os.path.join(brand, 'ic_mark.xml'), 'w', encoding='utf-8', newline='\n') as f:
        f.write(vector())
    start(font)


if __name__ == '__main__':
    main()
