"""Generate the rabbit r1 install QR code and app icon.
Usage: python3 tools/make_qr.py https://<user>.github.io/stride-r1/reading/
"""
import json, sys
import qrcode
from PIL import Image, ImageDraw

url = sys.argv[1] if len(sys.argv) > 1 else 'https://shekharsingh.github.io/stride-r1/reading/'
base = url.rstrip('/') + '/'

icon = Image.new('RGB', (128, 128), '#ff7a00')
d = ImageDraw.Draw(icon)
d.rectangle([28, 30, 62, 98], fill='#000'); d.rectangle([66, 30, 100, 98], fill='#000')
d.rectangle([62, 30, 66, 98], fill='#ff7a00')
for y in range(42, 90, 10):
    d.line([34, y, 56, y], fill='#ff7a00', width=2); d.line([72, y, 94, y], fill='#ff7a00', width=2)
icon.save('assets/icon.png')

payload = {
    'title': 'Reading Tracker',
    'url': base,
    'description': 'Voice log for books, magazines and games: start/stop sessions, pace, predictions, suggestions.',
    'iconUrl': base + 'assets/icon.png',
    'themeColor': '#FF7A00',
}
img = qrcode.make(json.dumps(payload, separators=(',', ':')), box_size=8, border=2)
img.save('assets/install-qr.png')
with open('assets/install-qr.json', 'w') as f:
    json.dump(payload, f, indent=2)
print(json.dumps(payload, indent=2))
