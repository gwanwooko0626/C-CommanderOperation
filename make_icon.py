from PIL import Image, ImageDraw, ImageFont

img = Image.new("RGBA", (256, 256), (8, 8, 10, 255))
d = ImageDraw.Draw(img)

# 외곽 골드 테두리
d.rounded_rectangle([10, 10, 246, 246], radius=45, outline=(212, 175, 55, 255), width=10)

# Windows 기본 Times New Roman Italic(기울임체) 로드
try:
    font = ImageFont.truetype("timesi.ttf", 125)
except Exception:
    font = ImageFont.load_default()

# 정중앙 정렬 후 이탤릭 'CO' 렌더링
bbox = d.textbbox((0, 0), "CO", font=font)
w, h = bbox[2] - bbox[0], bbox[3] - bbox[1]
x = (256 - w) / 2 - bbox[0]
y = (256 - h) / 2 - bbox[1] - 4

d.text((x, y), "CO", font=font, fill=(255, 215, 0, 255))
img.save("co_gold.ico", format="ICO")
print("✅ Times New Roman 기울임체 골드 로고(co_gold.ico) 생성 완료!")
