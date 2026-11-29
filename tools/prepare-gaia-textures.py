"""Rebuild Gaia's maps with Pillow and the Android SDK's etc1tool."""
import argparse
import io
import json
import struct
import subprocess
import tempfile
from pathlib import Path
from urllib.parse import urljoin
from urllib.request import urlopen

from PIL import Image, ImageDraw

NASA = "https://assets.science.nasa.gov/content/dam/science/esd/eo/"
MAPS = [
    ("surface", "images/bmng/bmng-base/july/world.200407.3x21600x10800.jpg", 8192),
    ("clouds", "https://raw.githubusercontent.com/voltura/voltura-worlds/"
               "065414079f6d4f6294d32a9806fec27e516ef47c/assets/orbit/earth-clouds-8192.tif", 4096),
    ("cities", "images/imagerecords/144000/144897/BlackMarble_2016_3km_gray.jpg", 8192),
]
NATURAL_EARTH = "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/"
# NASA's full July composite exceeds Pillow's default input limit.
Image.MAX_IMAGE_PIXELS = 21600 * 10800


def nasa_map(name, source, width, source_directory=None):
    if source_directory is None:
        with urlopen(urljoin(NASA, source), timeout=120) as response:
            original = io.BytesIO(response.read())
    else:
        original = source_directory / Path(source).name
    size = (width, width // 2)
    with Image.open(original) as image:
        if image.width < width or image.width != 2 * image.height:
            raise ValueError(f"Expected a global map at least {width} pixels wide: {source}")
        mode = "RGB" if name == "surface" else "L"
        image.draft(mode, size)
        return image.convert(mode).resize(size, Image.Resampling.LANCZOS)


def water_map(width, source_directory=None):
    # Rasterize at twice the output resolution and average fractional shoreline coverage.
    mask = Image.new("L", (2 * width, width), 255)
    draw = ImageDraw.Draw(mask)
    for layer, fill in (("land", 0), ("lakes", 255)):
        if source_directory is None:
            with urlopen(NATURAL_EARTH + f"ne_50m_{layer}.geojson", timeout=60) as response:
                shapes = json.load(response)
        else:
            shapes = json.loads((source_directory / f"{layer}.geojson").read_bytes())
        for feature in shapes["features"]:
            geometry = feature["geometry"]
            coordinates = geometry["coordinates"]
            polygons = [coordinates] if geometry["type"] == "Polygon" else coordinates
            for exterior, *holes in polygons:
                for ring, value in [(exterior, fill), *((hole, 255 - fill) for hole in holes)]:
                    pixels = [((lon + 180.) * width / 180., (90. - lat) * width / 180.) for lon, lat in ring]
                    draw.polygon(pixels, fill=value)
    return mask.resize((width, width // 2), Image.Resampling.BOX)


def encode(encoder, output, scratch, name, image):
    width, height = image.size
    levels = width.bit_length()
    # KTX 1, RGB8 ETC2. An ETC1 block is valid ETC2, mandatory in GLES 3.
    data = bytearray(b"\xabKTX 11\xbb\r\n\x1a\n")
    data += struct.pack("<13I", 0x04030201, 0, 1, 0, 0x9274, 0x1907,
                        width, height, 0, 0, 1, levels, 0)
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
    args.add_argument("--source-dir", type=Path, help="read downloaded NASA images, land.geojson and lakes.geojson here")
    options = args.parse_args()
    output = Path(__file__).resolve().parents[1] / "app/src/main/assets/gaia"
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        for name, source, width in MAPS:
            encode(options.etc1tool, output, Path(tmp), name, nasa_map(name, source, width, options.source_dir))
        encode(options.etc1tool, output, Path(tmp), "water", water_map(4096, options.source_dir))
