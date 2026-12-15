from PIL import Image, ImageDraw
import os

def icon(size):
    s = size * 4
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # tło: zaokrąglony kwadrat w ciemnym grafitzie
    r = int(s * 0.22)
    d.rounded_rectangle([0, 0, s - 1, s - 1], radius=r, fill=(31, 36, 40, 255))
    # akcent - zielony pasek
    d.rounded_rectangle([0, int(s*0.78), s, s - 1], radius=r, fill=(46, 160, 122, 255))
    d.rectangle([0, int(s*0.78), s, int(s*0.88)], fill=(46, 160, 122, 255))
    # dymek czatu
    bx0, by0, bx1, by1 = int(s*0.18), int(s*0.20), int(s*0.82), int(s*0.62)
    d.rounded_rectangle([bx0, by0, bx1, by1], radius=int(s*0.10), fill=(240, 244, 246, 255))
    # ogonek dymka
    d.polygon([(int(s*0.32), by1 - 2), (int(s*0.32), int(s*0.72)), (int(s*0.52), by1 - 2)],
              fill=(240, 244, 246, 255))
    # kropki
    cy = int((by0 + by1) / 2)
    for cx in (0.38, 0.50, 0.62):
        rr = int(s * 0.045)
        d.ellipse([int(s*cx) - rr, cy - rr, int(s*cx) + rr, cy + rr], fill=(31, 36, 40, 255))
    return img.resize((size, size), Image.LANCZOS)

for folder, px in [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)]:
    icon(px).save(f"res/mipmap-{folder}/ic_launcher.png")
print("ikony ok")
