"""Makes a small JPEG copy of a screenshot (needs Pillow; the smoke test carries on without it)."""
import sys
from PIL import Image

im = Image.open(sys.argv[1]).convert("RGB")
im.thumbnail((400, 900))
im.save(sys.argv[2], quality=50)
