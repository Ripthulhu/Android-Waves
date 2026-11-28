"""Rebuild the three Earth maps with Pillow and the Android SDK's etc1tool."""
import argparse
import io
import struct
import subprocess
import tempfile
from pathlib import Path
from urllib.request import urlopen

from PIL import Image

NASA = "https://assets.science.nasa.gov/content/dam/science/esd/eo/"
MAPS = [
    ("surface", "images/bmng/bmng-base/july/world.200407.3x5400x2700.jpg", 2048),
    ("clouds", "content-feature/bluemarble/images/cloud_combined_2048.jpg", 2048),
    ("cities", "images/imagerecords/0/896/earth_lights_lrg.jpg", 1024),
]


def encode(encoder, output, scratch, name, source, width):
    with urlopen(NASA + source, timeout=60) as response:
        image = Image.open(io.BytesIO(response.read())).convert("RGB" if name == "surface" else "L")
    image = image.resize((width, width // 2), Image.Resampling.LANCZOS)
    levels = width.bit_length()
    # KTX 1, RGB8 ETC2. An ETC1 block is valid ETC2, mandatory in GLES 3.
    data = bytearray(b"\xabKTX 11\xbb\r\n\x1a\n")
    data += struct.pack("<13I", 0x04030201, 0, 1, 0, 0x9274, 0x1907,
                        width, width // 2, 0, 0, 1, levels, 0)
    for _ in range(levels):
        image.convert("RGB").save(scratch / "level.png")
        subprocess.run([encoder, scratch / "level.png", "--encodeNoHeader", "-o", scratch / "level.etc"], check=True)
        level = (scratch / "level.etc").read_bytes()
        assert len(level) == ((image.width + 3) // 4) * ((image.height + 3) // 4) * 8
        data += struct.pack("<I", len(level)) + level
        image = image.resize((max(1, image.width // 2), max(1, image.height // 2)), Image.Resampling.BOX)
    (output / (name + ".ktx")).write_bytes(data)


if __name__ == "__main__":
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("etc1tool", help="path to etc1tool in Android SDK platform-tools")
    encoder = args.parse_args().etc1tool
    output = Path(__file__).resolve().parents[1] / "app/src/main/assets/gaia"
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        for texture in MAPS:
            encode(encoder, output, Path(tmp), *texture)
