"""Only the two curated panel captures are published for visual review. No page chrome or sessions."""
from pathlib import Path
import os
import base64
from io import BytesIO
try:
    from PIL import Image
except ImportError:
    import subprocess
    import sys
    subprocess.check_call([sys.executable,"-m","pip","-q","install","pillow"])
    from PIL import Image
folder=Path(os.environ["QA_EVIDENCE"])/"interactive"
for path in sorted(folder.glob("public-review-*.png")):
    with Image.open(path) as source:
        source=source.convert("RGB")
        crop=source.crop((0,0,source.width,min(source.height,1100)))
        crop.thumbnail((950,950))
        image=BytesIO()
        crop.save(image,format="JPEG",quality=47,optimize=True)
        encoded=base64.b64encode(image.getvalue()).decode()
        print("BEGIN_LAND_QA_IMAGE",path.stem)
        for start in range(0,len(encoded),3600):print("LAND_IMAGE_CHUNK",encoded[start:start+3600])
        print("END_LAND_QA_IMAGE",path.stem)
