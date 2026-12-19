"""Generate the rabbit r1 install QR code and app icon.
Usage: python3 tools/make_qr.py https://<user>.github.io/timedeck-r1/
"""
import json, sys
import qrcode
from PIL import Image, ImageDraw

url = sys.argv[1] if len(sys.argv) > 1 else 'https://shekharsingh.github.io/stride-r1/timedeck/'
base = url.rstrip('/') + '/'

# Icon: an orange clock face with a yellow post-it in the corner.
icon = Image.new('RGB', (128, 128), '#000000')
d = ImageDraw.Draw(icon)
d.ellipse([10, 10, 100, 100], outline='#ff7a00', width=9)
d.line([55, 55, 55, 28], fill='#ff7a00', width=8)
d.line([55, 55, 76, 66], fill='#ff7a00', width=8)
d.polygon([(74, 74), (122, 74), (122, 110), (110, 122), (74, 122)], fill='#FFD54F')
d.polygon([(110, 122), (110, 110), (122, 110)], fill='#c9a52c')
icon.save('assets/icon.png')

payload = {
    'title': 'TimeDeck',
    'url': base,
    'description': 'Post-its, reminders and timers (pomodoro, visual, routines, micro-breaks, laps, countdowns) with an effectiveness dashboard.',
    'iconUrl': base + 'assets/icon.png',
    'themeColor': '#FF7A00',
}
img = qrcode.make(json.dumps(payload, separators=(',', ':')), box_size=8, border=2)
img.save('assets/install-qr.png')
with open('assets/install-qr.json', 'w') as f:
    json.dump(payload, f, indent=2)
print(json.dumps(payload, indent=2))
