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

from PIL import Image, ImageDraw, ImageFilter

NASA = "https://assets.science.nasa.gov/content/dam/science/esd/eo/"
MAPS = [
    ("surface", "images/bmng/bmng-base/july/world.200407.3x21600x10800.jpg", 8192),
    ("clouds", "https://raw.githubusercontent.com/voltura/voltura-worlds/"
               "065414079f6d4f6294d32a9806fec27e516ef47c/assets/orbit/earth-clouds-8192.tif", 4096),
    ("cities", "images/imagerecords/144000/144897/BlackMarble_2016_3km_gray.jpg", 8192),
]
NATURAL_EARTH = "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/"
ANDES_CLOUDS = ("https://github.com/matteason/daily-cloud-maps/releases/download/"
                "2023-03-12/8192x4096-clouds.jpg")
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


def blend_andes_clouds(base, source_directory):
    width, height = base.size
    observation = nasa_map("clouds", ANDES_CLOUDS, width, source_directory)
    # The Blue Marble bank traces the Pacific coastline. Blend a VIIRS observation
    # across the entire weather system, matching its brightness to the existing atlas.
    def pixel(lon, lat):
        return round((lon + 180) * width / 360), round((90 - lat) * height / 180)

    weight = Image.new("L", base.size)
    ImageDraw.Draw(weight).ellipse([pixel(-101, 11), pixel(-50, -51)], fill=255)
    weight = weight.filter(ImageFilter.GaussianBlur(width * 2.2 / 360))
    return Image.composite(observation.point(lambda v: round(v * .69)), base, weight)


def blend_date_line_clouds(base):
    # The tropical Pacific composite cuts through cloud banks at 180 degrees.
    # Extend each edge by one degree, then crossfade the overlapping fronts.
    width, height = base.size
    degree = round(width / 360)
    span = 4 * degree
    extended = (span + degree, height)
    west = base.crop((width - span, 0, width, height)).resize(extended)
    east = base.crop((0, 0, span, height)).resize(extended)
    fade = Image.new("L", (extended[0], 1), 255)
    for x in range(2 * degree):
        t = (x + .5) / (2 * degree)
        fade.putpixel((x, 0), round(255 * t * t * (3 - 2 * t)))
    strip = Image.new("L", (2 * span, height))
    strip.paste(west)
    strip.paste(east, (span - degree, 0), fade.resize(extended))

    # Feather only the affected latitudes before generating the mip chain.
    mask = Image.new("L", (1, height))
    equator = height // 2
    mask.paste(255, (0, equator - 2 * degree, 1, equator + 19 * degree))
    mask = mask.filter(ImageFilter.GaussianBlur(degree)).resize((span, height))
    result = base.copy()
    result.paste(strip.crop((0, 0, span, height)), (width - span, 0), mask)
    result.paste(strip.crop((span, 0, 2 * span, height)), (0, 0), mask)
    return result


def mipmaps(image, *, floating=False):
    yield image
    if floating:
        image = image.convert("F")
    while image.width > 1:
        size = (image.width // 2, max(1, image.height // 2))
        image = image.resize(size, Image.Resampling.BOX)
        if floating:
            # Round only the exported copy. Repeated 8-bit BOX rounding makes
            # sparse lights progressively brighter in the lower resolutions.
            samples = memoryview(image.tobytes()).cast("f")
            yield Image.frombytes("L", size, bytes(map(round, samples)))
        else:
            yield image


def city_mipmaps(streets):
    # Average the compact cores' radiance separately from the street network.
    cores = streets.point([round(255 * (value / 255) ** 3) for value in range(256)])
    for red, green in zip(mipmaps(streets, floating=True), mipmaps(cores, floating=True)):
        yield Image.merge("RGB", (red, green, green))


def encode(encoder, output, scratch, name, image):
    width, height = image.size
    levels = width.bit_length()
    # KTX 1, RGB8 ETC2. An ETC1 block is valid ETC2, mandatory in GLES 3.
    data = bytearray(b"\xabKTX 11\xbb\r\n\x1a\n")
    data += struct.pack("<13I", 0x04030201, 0, 1, 0, 0x9274, 0x1907,
                        width, height, 0, 0, 1, levels, 0)
    chain = city_mipmaps(image) if name == "cities" else mipmaps(image)
    for mip in chain:
        mip.convert("RGB").save(scratch / "level.png")
        subprocess.run([encoder, scratch / "level.png", "--encodeNoHeader", "-o", scratch / "level.etc"], check=True)
        level = (scratch / "level.etc").read_bytes()
        assert len(level) == ((mip.width + 3) // 4) * ((mip.height + 3) // 4) * 8
        data += struct.pack("<I", len(level)) + level
    (output / (name + ".ktx")).write_bytes(data)


if __name__ == "__main__":
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("etc1tool", help="path to etc1tool in Android SDK platform-tools")
    args.add_argument("--source-dir", type=Path, help="read the four source images, land.geojson and lakes.geojson here")
    options = args.parse_args()
    output = Path(__file__).resolve().parents[1] / "app/src/main/assets/gaia"
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        for name, source, width in MAPS:
            image = nasa_map(name, source, width, options.source_dir)
            if name == "clouds":
                image = blend_andes_clouds(image, options.source_dir)
                image = blend_date_line_clouds(image)
            encode(options.etc1tool, output, Path(tmp), name, image)
        encode(options.etc1tool, output, Path(tmp), "water", water_map(4096, options.source_dir))
