from PIL import Image, ImageDraw, ImageFilter, ImageChops
S = 4
N = 192 * S
img = Image.new("RGBA", (N, N), (0, 0, 0, 0))
# 绿色渐变圆角方底
grad = Image.new("RGBA", (N, N))
top = (10, 104, 60)
bot = (24, 190, 116)
px = grad.load()
for y in range(N):
    t = y / (N - 1)
    # 对角渐变（左上深、右下浅）
    pass
gd = ImageDraw.Draw(grad)
for i in range(2 * N):
    t = i / (2 * N - 1)
    c = tuple(int(top[k] + (bot[k] - top[k]) * t) for k in range(3)) + (255,)
    gd.line([(i, 0), (0, i)], fill=c)
# 按对角渐变填满：上面画的是对角线，重做更简单：逐行按 x+y 渐变
for y in range(N):
    for x in range(0, N, 2):
        t = min(1.0, (x + y) / (2.0 * (N - 1)))
        c = tuple(int(top[k] + (bot[k] - top[k]) * t) for k in range(3)) + (255,)
        gd.line([(x, y), (x + 1, y)], fill=c)
mask = Image.new("L", (N, N), 0)
ImageDraw.Draw(mask).rounded_rectangle((0, 0, N - 1, N - 1), radius=int(44 * S), fill=255)
img.paste(grad, (0, 0), mask)

# ---------- 圆润文件夹轮廓（有棱有型但拐角圆润） ----------
sil = Image.new("L", (N, N), 0)
d = ImageDraw.Draw(sil)
# 标签页（左上略高）与主体，均为圆角
d.rounded_rectangle((int(22 * S), int(28 * S), int(108 * S), int(80 * S)), radius=int(11 * S), fill=255)
d.rounded_rectangle((int(22 * S), int(48 * S), int(170 * S), int(164 * S)), radius=int(16 * S), fill=255)
# 腐蚀得到均匀描边
stroke = int(11 * S)
k = stroke * 2 + 1
inner = sil.filter(ImageFilter.MinFilter(k)) if k <= 9 else None
if inner is None:
    # 大核：先缩小再膨大近似腐蚀
    f = max(1, int(round(k / 9.0)))
    small = sil.resize((N // f, N // f), Image.BILINEAR).filter(ImageFilter.MinFilter(9)).resize((N, N), Image.BILINEAR)
    inner = small.point(lambda v: 255 if v > 200 else 0)
outline = ImageChops.subtract(sil, inner)

white = Image.new("L", (N, N), 0)
white = ImageChops.lighter(white, outline)

# ---------- 机器人头（圆顶 + 圆角下巴 + 圆头天线 + 镂空眼睛） ----------
robot = Image.new("L", (N, N), 0)
rd = ImageDraw.Draw(robot)
cx, cy = int(96 * S), int(124 * S)
R = int(35 * S)
# 半圆顶
rd.pieslice((cx - R, cy - R, cx + R, cy + R), 180, 360, fill=255)
# 下半圆角矩形（下巴）
rd.rounded_rectangle((int(62 * S), int(118 * S), int(130 * S), int(148 * S)), radius=int(5 * S), fill=255)
# 天线：圆头粗线
def rline(p1, p2, w):
    rd.line([p1, p2], fill=255, width=w)
    r = w // 2
    for (x, y) in (p1, p2):
        rd.ellipse((x - r, y - r, x + r, y + r), fill=255)
aw = int(9 * S)
rline((int(70 * S), int(100 * S)), (int(61 * S), int(88 * S)), aw)
rline((int(122 * S), int(100 * S)), (int(131 * S), int(88 * S)), aw)
# 眼睛镂空
for ex in (int(82 * S), int(110 * S)):
    ey = int(122 * S)
    er = int(7 * S)
    rd.ellipse((ex - er, ey - er, ex + er, ey + er), fill=0)
white = ImageChops.lighter(white, robot)

white_im = Image.new("RGBA", (N, N), (255, 255, 255, 255))
white_im.putalpha(white)
img = Image.alpha_composite(img, white_im)

out = img.resize((192, 192), Image.LANCZOS)
out.save("res/mipmap-xxhdpi/ic_launcher.png")
print("saved")
