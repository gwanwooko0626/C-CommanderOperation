from PIL import Image, ImageDraw
img = Image.new("RGBA", (256, 256), (8, 8, 10, 255))
d = ImageDraw.Draw(img)
d.rounded_rectangle([8, 8, 248, 248], radius=45, outline=(212, 175, 55, 255), width=12)
d.text((52, 78), "CO", fill=(255, 215, 0, 255))
img.save("co_gold.ico", format="ICO")
