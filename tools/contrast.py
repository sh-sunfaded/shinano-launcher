#!/usr/bin/env python3
"""静止画から、文字と背景のコントラスト比(WCAG)を測る(SPEC-M16 完了条件 5。読み取り専用)。

使い方:
  tools/contrast.py <shot.png> <ui.xml> <文字色 #RRGGBB> [--only 語 ...]

`tools/capture.sh shot` の PNG と、同じ画面の `ui` の XML(`</hierarchy>` 以降は切って読む)を使う。
`ui` の各テキストの箱(px)の中で、文字の色に近い画素を「文字」、それ以外を「背景」として、背景の相対輝度の中央値と、
文字色(既知)のコントラスト比を出す。文字が本当にその色で描かれているかは、箱の中の「文字色に近い画素」の割合で確かめる。
"""
import html
import re
import sys

from PIL import Image


def lin(c):
    c /= 255.0
    return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4


def lum(rgb):
    r, g, b = rgb
    return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)


def ratio(l1, l2):
    hi, lo = max(l1, l2), min(l1, l2)
    return (hi + 0.05) / (lo + 0.05)


def main():
    args = sys.argv[1:]
    if len(args) < 3:
        print(__doc__)
        return 1
    png, xml, color = args[0], args[1], args[2].lstrip('#')
    only = []
    if '--only' in args:
        only = args[args.index('--only') + 1:]
    ink = tuple(int(color[i:i + 2], 16) for i in (0, 2, 4))
    ink_l = lum(ink)
    im = Image.open(png).convert('RGB')
    x = open(xml, encoding='utf-8', errors='ignore').read().split('</hierarchy>')[0]
    print(f'{"テキスト":28s} {"文字(px)":>8s} {"背景の輝度":>10s} {"比":>6s}  判定(4.5:1)')
    for m in re.finditer(r'<node ([^>]*)>', x):
        a = m.group(1)
        t = html.unescape((re.search(r'text="([^"]*)"', a) or [0, ''])[1]).strip()
        if not t or (only and not any(o in t for o in only)):
            continue
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', a)
        x0, y0, x1, y1 = map(int, b.groups())
        x0, y0, x1, y1 = max(0, x0), max(0, y0), min(im.width, x1), min(im.height, y1)
        if x1 - x0 < 4 or y1 - y0 < 4:
            continue
        raw = im.crop((x0, y0, x1, y1)).tobytes()
        px = list(zip(raw[0::3], raw[1::3], raw[2::3]))
        near = [p for p in px if sum(abs(p[i] - ink[i]) for i in range(3)) < 60]
        bg = sorted(lum(p) for p in px if sum(abs(p[i] - ink[i]) for i in range(3)) >= 60)
        if not bg:
            continue
        bgl = bg[len(bg) // 2]
        r = ratio(ink_l, bgl)
        print(f'{t[:26]:28s} {len(near):8d} {bgl:10.3f} {r:6.2f}  {"○" if r >= 4.5 else "×"}')
    return 0


if __name__ == '__main__':
    sys.exit(main())
